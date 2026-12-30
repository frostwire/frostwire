// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The lock that an engine holds on its home for as long as it lives.
//!
//! An engine that does not answer may only be busy, still starting or saving its transfers.
//! Whether it lives is what the system says about the lock on `engine.lock`, which it frees when
//! the process ends, also after a crash.

use crate::error::{FwError, Result};
use crate::paths::Home;
use std::fs::{File, OpenOptions, TryLockError};
use std::time::Duration;

/// How often an engine tries again: a command that looks at the lock holds it for a moment.
const TRIES: u32 = 20;
const PAUSE: Duration = Duration::from_millis(50);

/// What an engine got when it asked for the lock.
pub(crate) enum Lock {
    /// The home is this process's, until the file is dropped.
    Mine(File),
    /// Another engine lives.
    Taken,
    /// The file system has no locks.
    Unsupported(std::io::Error),
}

/// Takes the home for this process.
///
/// # Errors
/// [`crate::error::ErrorCode::Io`] when `engine.lock` cannot be opened.
pub(crate) fn take(home: &Home) -> Result<Lock> {
    let file = OpenOptions::new()
        .create(true)
        .truncate(false)
        .write(true)
        .open(home.lock_file())
        .map_err(|e| FwError::io("opening engine.lock", &e))?;
    for _ in 0..TRIES {
        match file.try_lock() {
            Ok(()) => return Ok(Lock::Mine(file)),
            // Waiting for an engine to end would start a second one right after `fw stop`.
            Err(TryLockError::WouldBlock) if is_held(home) => return Ok(Lock::Taken),
            Err(TryLockError::WouldBlock) => std::thread::sleep(PAUSE),
            Err(TryLockError::Error(e)) => return Ok(Lock::Unsupported(e)),
        }
    }
    Ok(Lock::Taken)
}

/// Whether an engine lives in this home. False also when that can't be known: fw 0.1.3 and older
/// have no lock, and neither have some network drives.
pub(crate) fn is_held(home: &Home) -> bool {
    // Shared, so that two commands that look at the same time don't see each other.
    File::open(home.lock_file())
        .is_ok_and(|file| matches!(file.try_lock_shared(), Err(TryLockError::WouldBlock)))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_home_has_one_owner_at_a_time() {
        let dir = tempfile::tempdir().unwrap();
        let home = Home::at(dir.path());
        assert!(!is_held(&home), "nobody ever took it");

        let Ok(Lock::Mine(owner)) = take(&home) else {
            panic!("the home is free")
        };
        assert!(is_held(&home));
        assert!(matches!(take(&home), Ok(Lock::Taken)));

        // Not only dropped: a program that another test is starting has a copy of the file.
        owner.unlock().unwrap();
        assert!(!is_held(&home));
        assert!(matches!(take(&home), Ok(Lock::Mine(_))));
    }

    #[test]
    fn a_command_that_looks_does_not_keep_an_engine_out() {
        let dir = tempfile::tempdir().unwrap();
        let home = Home::at(dir.path());
        drop(take(&home).unwrap());
        let looking = File::open(home.lock_file()).unwrap();
        looking.lock_shared().unwrap();
        assert!(!is_held(&home), "another command is no engine");

        std::thread::scope(|s| {
            let engine = s.spawn(|| matches!(take(&home), Ok(Lock::Mine(_))));
            std::thread::sleep(PAUSE * 2);
            drop(looking);
            assert!(engine.join().unwrap());
        });
    }

    #[test]
    fn an_engine_does_not_wait_for_another_to_end() {
        let dir = tempfile::tempdir().unwrap();
        let home = Home::at(dir.path());
        let Ok(Lock::Mine(owner)) = take(&home) else {
            panic!("the home is free")
        };
        std::thread::scope(|s| {
            let second = s.spawn(|| matches!(take(&home), Ok(Lock::Taken)));
            std::thread::sleep(PAUSE * 4);
            drop(owner);
            assert!(second.join().unwrap(), "it took the home after a stop");
        });
    }

    #[test]
    fn an_engine_does_not_go_on_when_it_cannot_open_the_lock() {
        let home = Home::at("/nonexistent/fw");
        assert!(take(&home).is_err());
        assert!(!is_held(&home));
    }
}
