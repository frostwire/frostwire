// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Plain HTTP(S) downloads of one file, `fw get` (desktop's HTTP downloads): streamed to
//! `<name>.<code>.part` beside the final file, then renamed. The code stands for the link and
//! the version of the file on the server, so an interrupted download is only ever resumed, with
//! a byte range, by the same file. The name comes from `--name`, the server's `Content-Disposition`, or the URL.
//!
//! ```
//! use frostwire::fetch::{file_name, safe_file_name};
//! assert_eq!(file_name("https://x.example/a/Big%20Buck.mp4?x=1", None), "Big Buck.mp4");
//! assert_eq!(file_name("https://x.example/", Some("attachment; filename=\"r.zip\"")), "r.zip");
//! assert_eq!(safe_file_name("../../etc/passwd"), "passwd");
//! assert_eq!(safe_file_name("..."), "download");
//! ```

use crate::error::{ErrorCode, FwError, Result};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};

/// The longest file name `fw get` writes, in characters.
pub const MAX_NAME_CHARS: usize = 200;

/// A file name that is safe on every platform: its last path component, without control
/// characters or characters Windows refuses, not hidden, at most [`MAX_NAME_CHARS`];
/// `download` when nothing is left.
#[must_use]
pub fn safe_file_name(name: &str) -> String {
    let last = name.rsplit(['/', '\\']).next().unwrap_or_default();
    let cleaned: String = last
        .chars()
        .filter(|c| !c.is_control() && !"<>:\"|?*".contains(*c))
        .take(MAX_NAME_CHARS)
        .collect();
    let trimmed = cleaned
        .trim()
        .trim_start_matches('.')
        .trim_end_matches(['.', ' '])
        .to_string();
    if trimmed.is_empty() {
        "download".into()
    } else {
        trimmed
    }
}

/// The file name in a `Content-Disposition` header: `filename*=UTF-8''...` first, then
/// `filename=`.
///
/// ```
/// use frostwire::fetch::disposition_name;
/// assert_eq!(disposition_name("attachment; filename*=UTF-8''caf%C3%A9.txt; filename=x").as_deref(), Some("café.txt"));
/// assert_eq!(disposition_name("inline; filename=plain.txt").as_deref(), Some("plain.txt"));
/// assert_eq!(disposition_name("inline"), None);
/// ```
#[must_use]
pub fn disposition_name(header: &str) -> Option<String> {
    let params: Vec<(String, String)> = header
        .split(';')
        .filter_map(|p| p.split_once('='))
        .map(|(k, v)| (k.trim().to_ascii_lowercase(), v.trim().to_string()))
        .collect();
    if let Some((_, v)) = params.iter().find(|(k, _)| k == "filename*") {
        let encoded = v.split_once("''").map_or(v.as_str(), |(_, rest)| rest);
        let name = crate::magnet::percent_decode(encoded.trim_matches('"'));
        if !name.trim().is_empty() {
            return Some(name);
        }
    }
    params
        .iter()
        .find(|(k, _)| k == "filename")
        .map(|(_, v)| v.trim_matches('"').to_string())
        .filter(|n| !n.trim().is_empty())
}

/// The name to save `url` as: from `disposition` when it has one, else the URL's last path
/// segment, made safe by [`safe_file_name`].
#[must_use]
pub fn file_name(url: &str, disposition: Option<&str>) -> String {
    if let Some(name) = disposition.and_then(disposition_name) {
        return safe_file_name(&name);
    }
    let without_query = url.split(['?', '#']).next().unwrap_or_default();
    let path = without_query
        .split_once("://")
        .map_or(without_query, |(_, rest)| {
            rest.split_once('/').map_or("", |(_, p)| p)
        });
    let last = path.rsplit('/').find(|s| !s.is_empty()).unwrap_or_default();
    safe_file_name(&crate::magnet::percent_decode(last))
}

/// A short code that stands for `text` in a file name.
pub(crate) fn code(text: &str) -> String {
    crate::magnet::hex(&Sha256::digest(text)[..4])
}

type Response = ureq::http::Response<ureq::Body>;

fn header(response: &Response, name: &str) -> Option<String> {
    let value = response.headers().get(name)?;
    value.to_str().ok().map(str::to_string)
}

/// Whether `rest` holds the file that `first` announced, of `total` bytes, from byte `have` on.
fn continues(rest: &Response, first: &Response, have: u64, total: u64) -> bool {
    rest.status().as_u16() == 206
        && header(rest, "content-range").is_some_and(|range| {
            range.starts_with(&format!("bytes {have}-")) && range.ends_with(&format!("/{total}"))
        })
        && ["etag", "last-modified"]
            .iter()
            .all(|name| header(rest, name).is_none_or(|v| header(first, name) == Some(v)))
}

/// What `fw get` reports.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct FetchReport {
    /// The URL asked for.
    pub url: String,
    /// Where the file is.
    pub path: PathBuf,
    /// Its size in bytes.
    pub size_bytes: u64,
    /// Bytes that came from an earlier, interrupted `fw get`.
    pub resumed_bytes: u64,
    /// How long it took, in seconds.
    pub seconds: f64,
}

/// What [`get`] needs.
#[derive(Debug, Clone)]
pub struct FetchOptions {
    /// The folder to save in.
    pub dir: PathBuf,
    /// Use the dedicated torrent folder for .torrent files unless --dir was given.
    pub sort_torrents: bool,
    /// The file name, instead of the server's or the URL's.
    pub name: Option<String>,
    /// Replace a file that is already there.
    pub overwrite: bool,
    /// Give up after this long.
    pub timeout: Duration,
}

/// Downloads `url` into `options.dir`; `progress` is told the bytes so far and the total
/// when known.
///
/// # Errors
/// [`ErrorCode::InvalidInput`] for a URL that is not `http(s)://`; [`ErrorCode::Conflict`]
/// when the file is there and `overwrite` is off; [`ErrorCode::Network`] when the server
/// fails or the body ends short (the `.part` stays, for a later resume);
/// [`ErrorCode::Io`] when writing fails.
pub fn get(
    url: &str,
    options: &FetchOptions,
    progress: &mut dyn FnMut(u64, Option<u64>),
) -> Result<FetchReport> {
    let lower = url.to_ascii_lowercase();
    if !(lower.starts_with("http://") || lower.starts_with("https://")) {
        return Err(FwError::invalid(format!("`{url}` is not an http(s) URL")));
    }
    let started = Instant::now();
    let agent: ureq::Agent = ureq::Agent::config_builder()
        .timeout_global(Some(options.timeout))
        .user_agent(crate::engine::user_agent())
        .build()
        .into();
    let call = |range: Option<u64>| {
        let mut request = agent.get(url).header("Accept-Encoding", "identity");
        if let Some(from) = range {
            request = request.header("Range", format!("bytes={from}-"));
        }
        request.call()
    };
    let failed = |e| FwError::new(ErrorCode::Network, format!("fetching {url}: {e}"));
    let mut response = call(None).map_err(failed)?;
    let name = options.name.as_deref().map_or_else(
        || {
            let final_url = ureq::ResponseExt::get_uri(&response).to_string();
            file_name(
                &final_url,
                header(&response, "content-disposition").as_deref(),
            )
        },
        safe_file_name,
    );
    let dir = if options.sort_torrents && name.to_ascii_lowercase().ends_with(".torrent") {
        crate::paths::torrents_dir()
    } else {
        options.dir.clone()
    };
    std::fs::create_dir_all(&dir)
        .map_err(|e| FwError::io(&format!("creating {}", dir.display()), &e))?;
    let target = dir.join(&name);
    let taken = target
        .try_exists()
        .map_err(|e| FwError::io(&format!("saving {}", target.display()), &e))?;
    if taken && !options.overwrite {
        return Err(FwError::new(
            ErrorCode::Conflict,
            format!("{} is already there", target.display()),
        )
        .with_hint("pass --overwrite to replace it, or --name to save it as another file"));
    }
    let [etag, modified, length] = ["etag", "last-modified", "content-length"]
        .map(|name| header(&response, name).unwrap_or_default());
    let version = code(&[url, &etag, &modified, &length].join("\n"));
    // File systems allow names of 255 bytes; the code and `.part` need 14 of them.
    let stem = &name[..name.floor_char_boundary(240)];
    let part = dir.join(format!("{stem}.{version}.part"));
    let total: Option<u64> = length.trim().parse().ok();
    let have = std::fs::metadata(&part).map_or(0, |m| m.len());
    let complete = have > 0 && total == Some(have);
    let ranges =
        header(&response, "accept-ranges").is_some_and(|v| v.eq_ignore_ascii_case("bytes"));
    let mut start = if complete { have } else { 0 };
    if let Some(total) = total.filter(|t| ranges && (1..*t).contains(&have)) {
        match call(Some(have)) {
            Ok(rest) if continues(&rest, &response, have, total) => {
                response = rest;
                start = have;
            }
            Ok(_) | Err(ureq::Error::StatusCode(416)) => {}
            Err(e) => return Err(failed(e)),
        }
    }
    let mut rest = response.body_mut().as_reader();
    let reader: &mut dyn Read = if complete {
        &mut std::io::empty()
    } else {
        &mut rest
    };
    let got = save(url, reader, &part, start, total, progress)?;
    std::fs::rename(&part, &target)
        .map_err(|e| FwError::io(&format!("saving {}", target.display()), &e))?;
    Ok(FetchReport {
        url: url.to_string(),
        path: target,
        size_bytes: got,
        resumed_bytes: start,
        seconds: started.elapsed().as_secs_f64(),
    })
}

/// Writes `reader` to `part` after its first `start` bytes and returns its size, which must be
/// `total` when that is known.
fn save(
    url: &str,
    reader: &mut dyn Read,
    part: &Path,
    start: u64,
    total: Option<u64>,
    progress: &mut dyn FnMut(u64, Option<u64>),
) -> Result<u64> {
    let writing = |e: std::io::Error| FwError::io(&format!("writing {}", part.display()), &e);
    let cut = |what: String| {
        FwError::new(ErrorCode::Network, what).with_hint("run the same fw get again to resume it")
    };
    let mut file = std::fs::OpenOptions::new()
        .create(true)
        .write(true)
        .append(start > 0)
        .truncate(start == 0)
        .open(part)
        .map_err(writing)?;
    let got = copy_body(reader, &mut file, start, total, progress).map_err(|e| match e {
        Copy::Read(e) => cut(format!("reading {url}: {e}")),
        Copy::Write(e) => writing(e),
    })?;
    file.sync_all().map_err(writing)?;
    match total {
        Some(t) if got != t => Err(cut(format!("{url} ended after {got} of {t} bytes"))),
        _ => Ok(got),
    }
}

enum Copy {
    Read(std::io::Error),
    Write(std::io::Error),
}

/// Copies `reader` to `file`, telling `progress` the bytes so far (from `start`); returns
/// the bytes there are in all.
fn copy_body(
    reader: &mut dyn Read,
    file: &mut std::fs::File,
    start: u64,
    total: Option<u64>,
    progress: &mut dyn FnMut(u64, Option<u64>),
) -> std::result::Result<u64, Copy> {
    let mut got = start;
    let mut buffer = vec![0u8; 64 * 1024];
    progress(got, total);
    loop {
        let n = match reader.read(&mut buffer) {
            Ok(0) => return Ok(got),
            Ok(n) => n,
            Err(e) if e.kind() == std::io::ErrorKind::Interrupted => continue,
            Err(e) => return Err(Copy::Read(e)),
        };
        file.write_all(&buffer[..n]).map_err(Copy::Write)?;
        got += n as u64;
        progress(got, total);
    }
}
