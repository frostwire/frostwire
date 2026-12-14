// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! Windows only: starts the engine so it inherits exactly the handles it is given.
//!
//! `std::process::Command` creates the child with blanket inheritance: it gets every
//! inheritable handle of this process. When `fw start` runs with its output captured (a script,
//! a CI step, `fw start | cat`), the write ends of those pipes are inheritable, so the engine
//! would keep them open for as long as it lives and the reader would wait for end-of-file
//! forever. [`windows_spawn::Command`] passes a `PROC_THREAD_ATTRIBUTE_HANDLE_LIST` instead: the
//! engine receives `NUL` and `daemon.log` and nothing else, and this crate stays free of
//! `unsafe`.

use std::fs::File;
use std::io;
use std::path::Path;
use windows_spawn::{Child, Command, CreationFlags, SpawnOptions, Stdio};

/// Starts `exe --home <home> daemon` detached from the caller's console and in its own process
/// group (Ctrl-C in the terminal that ran `fw start` does not reach it), with stdin on `NUL` and
/// stdout and stderr appended to `log`. Dropping the returned [`Child`] leaves the engine
/// running. `CREATE_NO_WINDOW` is not needed: a detached process has no console to show.
///
/// # Errors
/// The error of duplicating `log` or of `CreateProcessW`.
pub fn spawn_engine(exe: &Path, home: &Path, log: &File) -> io::Result<Child> {
    Command::new(exe)
        .arg("--home")
        .arg(home)
        .arg("daemon")
        .stdin(Stdio::null())
        .stdout(Stdio::from_borrowed(log)?)
        .stderr(Stdio::from_borrowed(log)?)
        .spawn_with(
            SpawnOptions::new()
                .creation_flags(CreationFlags::DETACHED_PROCESS | CreationFlags::NEW_PROCESS_GROUP),
        )
}
