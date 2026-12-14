// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! I2P: the SAM bridge probe, ported from FrostWire's `I2pSamProbe`.
//!
//! `fw` reaches I2P through a router it did not start (i2pd or the Java I2P router) over its
//! SAM bridge; libtorrent then talks SAM itself. The probe connects, says `HELLO`, and tells
//! apart "nothing listens there", "something else answers there" and "the SAM bridge is up".
//!
//! ```
//! use frostwire::i2p::{parse_hello_reply, Outcome};
//! assert_eq!(parse_hello_reply("HELLO REPLY RESULT=OK VERSION=3.3"), (Outcome::SamOk, "3.3".to_string()));
//! assert_eq!(parse_hello_reply("SSH-2.0-OpenSSH").0, Outcome::NotSam);
//! ```

use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::io::{BufRead, BufReader, Write};
use std::net::{SocketAddr, TcpStream, ToSocketAddrs};
use std::time::Duration;

/// The Java I2P router's console port: it answers even while its SAM bridge is switched off.
pub const CONSOLE_PORT: u16 = 7657;

/// The greeting sent to the bridge.
pub const HELLO: &str = "HELLO VERSION MIN=3.0 MAX=3.3\n";

/// What the probe found.
///
/// ```
/// assert_eq!(serde_json::to_string(&frostwire::i2p::Outcome::SamOk).unwrap(), "\"sam_ok\"");
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum Outcome {
    /// A SAM bridge answered the HELLO.
    SamOk,
    /// Nothing listens on the SAM address, but the router's console does: SAM is switched off.
    SamOffConsoleUp,
    /// Nothing listens on the address.
    Closed,
    /// Something listens there but it does not speak SAM.
    NotSam,
    /// The address did not answer in time or could not be reached.
    Unreachable,
}

impl Outcome {
    /// What to tell a person about this outcome.
    ///
    /// ```
    /// use frostwire::i2p::Outcome;
    /// assert!(Outcome::Closed.advice().contains("router"));
    /// ```
    #[must_use]
    pub fn advice(self) -> &'static str {
        match self {
            Outcome::SamOk => "the I2P router's SAM bridge is up",
            Outcome::SamOffConsoleUp => {
                "an I2P router is running but its SAM bridge is off: enable SAM in the router console (http://127.0.0.1:7657/configclients)"
            }
            Outcome::Closed => {
                "no I2P router listens there: install and start i2pd or the Java I2P router with its SAM bridge on"
            }
            Outcome::NotSam => {
                "something else answers on that port: check i2p.host and i2p.port (`fw settings`)"
            }
            Outcome::Unreachable => {
                "the address did not answer: check i2p.host, i2p.port and your firewall"
            }
        }
    }
}

/// The result of one probe.
///
/// ```
/// use frostwire::i2p::{Outcome, ProbeResult};
/// let r = ProbeResult { outcome: Outcome::SamOk, sam_version: "3.3".into() };
/// assert!(r.ok());
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct ProbeResult {
    /// What was found.
    pub outcome: Outcome,
    /// The SAM version the router answered with (only for [`Outcome::SamOk`]), else empty.
    pub sam_version: String,
}

impl ProbeResult {
    /// Whether the router is ready.
    ///
    /// ```
    /// use frostwire::i2p::{Outcome, ProbeResult};
    /// assert!(!ProbeResult { outcome: Outcome::Closed, sam_version: String::new() }.ok());
    /// ```
    #[must_use]
    pub fn ok(&self) -> bool {
        self.outcome == Outcome::SamOk
    }
}

/// Reads the bridge's answer to [`HELLO`]: `HELLO REPLY RESULT=OK VERSION=3.x` is a bridge.
///
/// ```
/// use frostwire::i2p::{parse_hello_reply, Outcome};
/// assert_eq!(parse_hello_reply("HELLO REPLY RESULT=NOVERSION").0, Outcome::NotSam);
/// ```
#[must_use]
pub fn parse_hello_reply(line: &str) -> (Outcome, String) {
    let line = line.trim_end();
    if line.starts_with("HELLO REPLY") && line.contains("RESULT=OK") {
        let version = line
            .split(' ')
            .find_map(|p| p.strip_prefix("VERSION="))
            .unwrap_or_default()
            .to_string();
        (Outcome::SamOk, version)
    } else {
        (Outcome::NotSam, String::new())
    }
}

fn resolve(host: &str, port: u16) -> Option<SocketAddr> {
    (host, port).to_socket_addrs().ok()?.next()
}

/// Probes a SAM bridge at `host:port`, looking at the console port when nothing listens on a
/// loopback address.
///
/// ```no_run
/// let r = frostwire::i2p::probe("127.0.0.1", 7656, std::time::Duration::from_secs(3));
/// println!("{:?}", r.outcome);
/// ```
#[must_use]
pub fn probe(host: &str, port: u16, timeout: Duration) -> ProbeResult {
    probe_with_console(host, port, CONSOLE_PORT, timeout)
}

/// Whether a failed connect means "nothing listens there". Loopback refuses at once on Unix,
/// but Windows retries the SYN for about two seconds and then reports a timeout, so on loopback
/// (where no packet is ever lost) a timeout means the same.
///
/// ```
/// use std::io::ErrorKind::{ConnectionRefused, TimedOut};
/// assert!(frostwire::i2p::is_closed_port(false, ConnectionRefused));
/// assert!(frostwire::i2p::is_closed_port(true, TimedOut));
/// assert!(!frostwire::i2p::is_closed_port(false, TimedOut));
/// ```
#[must_use]
pub fn is_closed_port(loopback: bool, kind: std::io::ErrorKind) -> bool {
    kind == std::io::ErrorKind::ConnectionRefused
        || (loopback && kind == std::io::ErrorKind::TimedOut)
}

/// [`probe`] with an explicit console port (tests use a free port).
///
/// ```
/// // Port 1 on loopback: nothing listens there.
/// let r = frostwire::i2p::probe_with_console("127.0.0.1", 1, 2, std::time::Duration::from_millis(500));
/// assert_eq!(r.outcome, frostwire::i2p::Outcome::Closed);
/// ```
#[must_use]
pub fn probe_with_console(
    host: &str,
    port: u16,
    console_port: u16,
    timeout: Duration,
) -> ProbeResult {
    let none = |outcome| ProbeResult {
        outcome,
        sam_version: String::new(),
    };
    let Some(addr) = resolve(host, port) else {
        return none(Outcome::Unreachable);
    };
    let stream = match TcpStream::connect_timeout(&addr, timeout) {
        Ok(s) => s,
        Err(e) if is_closed_port(addr.ip().is_loopback(), e.kind()) => {
            let console_up = addr.ip().is_loopback()
                && resolve(host, console_port)
                    .is_some_and(|a| TcpStream::connect_timeout(&a, timeout).is_ok());
            return none(if console_up {
                Outcome::SamOffConsoleUp
            } else {
                Outcome::Closed
            });
        }
        Err(_) => return none(Outcome::Unreachable),
    };
    let _ = stream.set_read_timeout(Some(timeout));
    let _ = stream.set_write_timeout(Some(timeout));
    let mut writer = &stream;
    if writer.write_all(HELLO.as_bytes()).is_err() {
        return none(Outcome::NotSam);
    }
    let mut line = String::new();
    let mut reader = BufReader::new((&stream).take_limited());
    match reader.read_line(&mut line) {
        Ok(n) if n > 0 => {
            let (outcome, sam_version) = parse_hello_reply(&line);
            ProbeResult {
                outcome,
                sam_version,
            }
        }
        _ => none(Outcome::NotSam),
    }
}

/// Reads at most 4 KiB from the bridge, so a hostile server cannot make the probe buffer a
/// line without end.
trait TakeLimited: std::io::Read + Sized {
    fn take_limited(self) -> std::io::Take<Self> {
        self.take(4096)
    }
}

impl<R: std::io::Read> TakeLimited for R {}
