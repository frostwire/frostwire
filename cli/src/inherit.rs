// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! Windows only: keeps the engine from inheriting this process's standard handles.
//!
//! `CreateProcess` hands the child every inheritable handle of the parent, and Rust's
//! `Command` asks for that. When `fw start` runs with its output captured (a script, a CI step,
//! `fw start | cat`), the write ends of those pipes are inheritable, so the engine would keep
//! them open for as long as it lives and the reader would wait for end-of-file forever. This is
//! the one place the crate needs `unsafe`: `SetHandleInformation` has no counterpart in `std`.

use std::io::{stderr, stdin, stdout};
use std::os::windows::io::{AsRawHandle, RawHandle};
use windows_sys::Win32::Foundation::{
    GetHandleInformation, HANDLE_FLAG_INHERIT, SetHandleInformation,
};

/// Runs `spawn` while this process's stdin, stdout and stderr are not inheritable, then makes
/// them inheritable again. Handles that are missing or already not inheritable are left alone.
pub fn without_inheritable_std_handles<T>(spawn: impl FnOnce() -> T) -> T {
    let handles = [
        stdin().as_raw_handle(),
        stdout().as_raw_handle(),
        stderr().as_raw_handle(),
    ];
    let changed: Vec<RawHandle> = handles
        .into_iter()
        .filter(|h| set_inheritable(*h, false))
        .collect();
    let out = spawn();
    for h in changed {
        set_inheritable(h, true);
    }
    out
}

/// Sets or clears the inherit flag of `handle`. True when the flag was changed, false when the
/// handle is invalid or already in the requested state.
fn set_inheritable(handle: RawHandle, inheritable: bool) -> bool {
    let want = if inheritable { HANDLE_FLAG_INHERIT } else { 0 };
    let mut flags = 0u32;
    // SAFETY: `handle` comes from a live standard stream of this process; an invalid or null
    // handle only makes the call fail, and `flags` is a valid out-pointer for the call.
    let known = unsafe { GetHandleInformation(handle.cast(), &raw mut flags) } != 0;
    if !known || flags & HANDLE_FLAG_INHERIT == want {
        return false;
    }
    // SAFETY: as above; the call only changes the inherit flag of that handle.
    unsafe { SetHandleInformation(handle.cast(), HANDLE_FLAG_INHERIT, want) != 0 }
}
