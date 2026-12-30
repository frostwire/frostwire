// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Helpers shared by the integration tests: private homes, `fw` invocations, a local HTTP
//! server and a fake I2P SAM bridge. Nothing here talks to the internet.
#![allow(dead_code)]

use assert_cmd::Command;
use serde_json::Value;
use std::collections::HashMap;
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

/// A private FrostWire home; stops its engine (if any) when dropped.
pub struct TestHome {
    pub dir: tempfile::TempDir,
}

impl TestHome {
    /// A new home with settings that keep the engine on loopback, off the DHT, LSD, UPnP and NAT-PMP.
    pub fn new() -> Self {
        let home = TestHome {
            dir: tempfile::tempdir().expect("temp dir"),
        };
        for (k, v) in [
            ("listen_interfaces", "127.0.0.1:0"),
            ("dht", "off"),
            ("lsd", "off"),
            ("upnp", "off"),
            ("natpmp", "off"),
            // No test reaches the public mesh by accident; those about the default reset it.
            ("icebridge.enabled", "off"),
        ] {
            home.fw(&["settings", "set", k, v]).assert().success();
        }
        let save = home.path().join("downloads");
        home.fw(&["settings", "set", "save_dir", save.to_str().unwrap()])
            .assert()
            .success();
        home
    }

    /// A home with no settings at all.
    pub fn bare() -> Self {
        TestHome {
            dir: tempfile::tempdir().expect("temp dir"),
        }
    }

    /// Gives the home a ready 20-bit identity (`n` is 1, 2 or 3), for loopback nodes only.
    /// Mining one takes minutes in the coverage build on a slow machine.
    pub fn mesh_key(&self, n: u8) {
        let mut seed = [n; 32];
        seed[29..].copy_from_slice(&match n {
            1 => [23, 111, 153],
            2 => [5, 211, 28],
            _ => [8, 10, 134],
        });
        let id = icebridge::identity_file::IdentityFile::new(seed, [n; 32]);
        std::fs::write(self.path().join("identity.dat"), id.encode()).unwrap();
        assert_eq!(self.ok(&["icebridge", "identity"])["valid"], true);
    }

    pub fn path(&self) -> &Path {
        self.dir.path()
    }

    /// `fw --home <home> <args>`, colors off, no inherited FW_* variables.
    pub fn fw(&self, args: &[&str]) -> Command {
        let mut c = Command::cargo_bin("fw").expect("fw binary");
        c.env_remove("FW_HOME")
            .env("HOME", self.path())
            .env("USERPROFILE", self.path())
            .env_remove("FW_JSON")
            .env("NO_COLOR", "1")
            .arg("--home")
            .arg(self.path())
            .args(args);
        c
    }

    /// Runs `fw --json <args>` and returns the parsed envelope and the exit status.
    pub fn json(&self, args: &[&str]) -> (Value, i32) {
        let mut all = vec!["--json"];
        all.extend_from_slice(args);
        let out = self.fw(&all).output().expect("run fw");
        let text = String::from_utf8_lossy(&out.stdout);
        let v: Value = serde_json::from_str(text.trim()).unwrap_or_else(|e| {
            panic!(
                "fw {args:?} printed no JSON ({e}): stdout={text} stderr={}",
                String::from_utf8_lossy(&out.stderr)
            )
        });
        (v, out.status.code().unwrap_or(-1))
    }

    /// `fw --json <args>` that must succeed; returns `data`.
    pub fn ok(&self, args: &[&str]) -> Value {
        let (v, code) = self.json(args);
        assert_eq!(code, 0, "fw {args:?} failed: {v}");
        assert_eq!(v["ok"], true, "{v}");
        assert_eq!(v["schema_version"], 1);
        v["data"].clone()
    }

    /// `fw --json <args>` that must fail; returns the error object and the exit status.
    pub fn err(&self, args: &[&str]) -> (Value, i32) {
        let (v, code) = self.json(args);
        assert_ne!(code, 0, "fw {args:?} should fail: {v}");
        assert_eq!(v["ok"], false, "{v}");
        (v["error"].clone(), code)
    }

    pub fn start(&self) {
        let d = self.ok(&["start"]);
        assert_eq!(d["already_running"], false, "{d}");
    }

    pub fn listen_port(&self) -> u16 {
        let deadline = Instant::now() + Duration::from_secs(10);
        loop {
            let d = self.ok(&["status"]);
            let port = d["engine"]["listen_port"].as_u64().unwrap_or(0);
            if port != 0 {
                return u16::try_from(port).unwrap();
            }
            assert!(
                Instant::now() < deadline,
                "the engine never listened; its log:\n{}",
                std::fs::read_to_string(self.path().join("daemon.log")).unwrap_or_default()
            );
            std::thread::sleep(Duration::from_millis(100));
        }
    }
}

impl Drop for TestHome {
    fn drop(&mut self) {
        if self.path().join("daemon.json").exists() {
            let _ = self.fw(&["stop"]).timeout(Duration::from_secs(60)).output();
        }
    }
}

/// Writes `len` deterministic pseudo-random bytes to `path`.
pub fn write_payload(path: &Path, len: usize, seed: u32) {
    let mut x = seed.wrapping_mul(2_654_435_761).max(1);
    let bytes: Vec<u8> = (0..len)
        .map(|_| {
            x ^= x << 13;
            x ^= x >> 17;
            x ^= x << 5;
            (x & 0xff) as u8
        })
        .collect();
    if let Some(p) = path.parent() {
        std::fs::create_dir_all(p).unwrap();
    }
    std::fs::write(path, bytes).unwrap();
}

/// Polls `f` until it is true or `timeout` passes.
pub fn wait_until(timeout: Duration, mut f: impl FnMut() -> bool) -> bool {
    let deadline = Instant::now() + timeout;
    while Instant::now() < deadline {
        if f() {
            return true;
        }
        std::thread::sleep(Duration::from_millis(100));
    }
    false
}

/// A response the test server sends for a path.
#[derive(Clone)]
pub struct Page {
    pub status: u16,
    pub content_type: String,
    pub body: Vec<u8>,
    /// Hang up after this many bytes of the body.
    pub cut: Option<usize>,
}

impl Page {
    pub fn new(content_type: &str, body: impl Into<Vec<u8>>) -> Self {
        Page {
            status: 200,
            content_type: content_type.into(),
            body: body.into(),
            cut: None,
        }
    }
}

/// A tiny HTTP/1.1 server on 127.0.0.1 serving fixed pages (with byte ranges), for tests.
pub struct HttpServer {
    pub port: u16,
    pages: Arc<Mutex<HashMap<String, Page>>>,
    pub hits: Arc<Mutex<Vec<String>>>,
    /// The bodies of the requests that carried one (POST), in arrival order.
    pub bodies: Arc<Mutex<Vec<String>>>,
}

impl HttpServer {
    pub fn start() -> Self {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        let pages: Arc<Mutex<HashMap<String, Page>>> = Arc::default();
        let hits: Arc<Mutex<Vec<String>>> = Arc::default();
        let bodies: Arc<Mutex<Vec<String>>> = Arc::default();
        let (p, h, b) = (Arc::clone(&pages), Arc::clone(&hits), Arc::clone(&bodies));
        std::thread::spawn(move || {
            for stream in listener.incoming().flatten() {
                let (p, h, b) = (Arc::clone(&p), Arc::clone(&h), Arc::clone(&b));
                std::thread::spawn(move || serve(&stream, &p, &h, &b));
            }
        });
        HttpServer {
            port,
            pages,
            hits,
            bodies,
        }
    }

    pub fn url(&self, path: &str) -> String {
        format!("http://127.0.0.1:{}{path}", self.port)
    }

    pub fn add(&self, path: &str, page: Page) {
        self.pages.lock().unwrap().insert(path.to_string(), page);
    }
}

fn serve(
    stream: &TcpStream,
    pages: &Mutex<HashMap<String, Page>>,
    hits: &Mutex<Vec<String>>,
    bodies: &Mutex<Vec<String>>,
) {
    let _ = stream.set_read_timeout(Some(Duration::from_secs(10)));
    let mut reader = BufReader::new(stream);
    let mut first = String::new();
    if reader.read_line(&mut first).unwrap_or(0) == 0 {
        return;
    }
    let mut range: Option<(u64, Option<u64>)> = None;
    let mut length = 0usize;
    loop {
        let mut line = String::new();
        if reader.read_line(&mut line).unwrap_or(0) == 0 || line.trim().is_empty() {
            break;
        }
        let lower = line.to_ascii_lowercase();
        if let Some(r) = lower.strip_prefix("range: bytes=") {
            let (a, b) = r.trim().split_once('-').unwrap_or((r.trim(), ""));
            range = a.parse().ok().map(|a| (a, b.parse().ok()));
        }
        if let Some(n) = lower.strip_prefix("content-length:") {
            length = n.trim().parse().unwrap_or(0);
        }
    }
    if length > 0 {
        let mut body = vec![0; length.min(1 << 20)];
        if reader.read_exact(&mut body).is_ok() {
            bodies
                .lock()
                .unwrap()
                .push(String::from_utf8_lossy(&body).into_owned());
        }
    }
    let mut parts = first.split_whitespace();
    let method = parts.next().unwrap_or("GET").to_string();
    let path = parts.next().unwrap_or("/").to_string();
    hits.lock().unwrap().push(path.clone());
    let page = pages.lock().unwrap().get(&path).cloned().unwrap_or(Page {
        status: 404,
        content_type: "text/plain".into(),
        body: b"not found".to_vec(),
        cut: None,
    });
    let total = page.body.len() as u64;
    let (status, body, extra) = match range {
        Some((a, b)) if page.status == 200 && a < total => {
            let end = b.unwrap_or(total - 1).min(total - 1);
            let (from, to) = (usize::try_from(a).unwrap(), usize::try_from(end).unwrap());
            let slice = page.body[from..=to].to_vec();
            (
                206,
                slice,
                format!("Content-Range: bytes {a}-{end}/{total}\r\n"),
            )
        }
        Some(_) if page.status == 200 => (
            416,
            Vec::new(),
            format!("Content-Range: bytes */{total}\r\n"),
        ),
        _ => (page.status, page.body.clone(), String::new()),
    };
    let reason = match status {
        200 => "OK",
        206 => "Partial Content",
        404 => "Not Found",
        _ => "Status",
    };
    let mut w = stream;
    let _ = write!(
        w,
        "HTTP/1.1 {status} {reason}\r\nContent-Type: {}\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\n{extra}Connection: close\r\n\r\n",
        page.content_type,
        body.len()
    );
    if method != "HEAD" {
        let _ = w.write_all(&body[..page.cut.unwrap_or(body.len()).min(body.len())]);
    }
    let _ = w.flush();
    let mut rest = Vec::new();
    let _ = stream.take(0).read_to_end(&mut rest);
}

/// A fake SAM bridge answering one fixed line to every connection; returns its port.
pub fn fake_sam(reply: &'static str) -> u16 {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    std::thread::spawn(move || {
        for stream in listener.incoming().flatten() {
            std::thread::spawn(move || {
                let mut reader = BufReader::new(&stream);
                let mut hello = String::new();
                let _ = reader.read_line(&mut hello);
                let mut w = &stream;
                let _ = w.write_all(reply.as_bytes());
                let _ = w.flush();
                std::thread::sleep(Duration::from_millis(200));
            });
        }
    });
    port
}

/// A port nothing listens on (bound, then released).
pub fn free_port() -> u16 {
    TcpListener::bind("127.0.0.1:0")
        .unwrap()
        .local_addr()
        .unwrap()
        .port()
}

/// The path of a fixture under tests/fixtures.
pub fn fixture(name: &str) -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("tests")
        .join("fixtures")
        .join(name)
}
