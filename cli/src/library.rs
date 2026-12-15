// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! The library: the files in the save folder, by media type, with local search, open and
//! delete (desktop's Library and its `Library*` MCP tools). Media types come from desktop's
//! `MediaType` extension lists.
//!
//! ```
//! use frostwire::library::{MediaKind, kind_of};
//! assert_eq!(kind_of(std::path::Path::new("a/Song.MP3")), MediaKind::Audio);
//! assert_eq!(kind_of(std::path::Path::new("film.mkv")), MediaKind::Video);
//! assert_eq!(kind_of(std::path::Path::new("x.torrent")), MediaKind::Torrents);
//! assert_eq!(kind_of(std::path::Path::new("README")), MediaKind::Other);
//! ```

use crate::error::{ErrorCode, FwError, Result};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};

/// The most files a scan looks at.
pub const MAX_FILES: usize = 200_000;

/// How deep a scan goes into folders.
pub const MAX_DEPTH: usize = 32;

const AUDIO: &[&str] = &[
    "mp3", "mpa", "mp1", "mpga", "mp2", "ra", "rm", "ram", "rmj", "wma", "wav", "m4a", "m4p",
    "lqt", "ogg", "med", "aif", "aiff", "aifc", "au", "snd", "s3m", "aud", "mid", "midi", "rmi",
    "mod", "kar", "ac3", "shn", "fla", "flac", "cda", "mka", "aac", "opus",
];
const VIDEO: &[&str] = &[
    "mpg", "mpeg", "mpe", "mng", "mpv", "m1v", "vob", "mpv2", "mp2v", "m2p", "m2v", "mpgv", "vcd",
    "mp4", "dv", "dvd", "div", "divx", "dvx", "smi", "smil", "rv", "rmm", "rmvb", "avi", "asf",
    "asx", "wmv", "qt", "mov", "fli", "flc", "flx", "flv", "wml", "vrml", "swf", "dcr", "jve",
    "nsv", "mkv", "ogm", "cdg", "srt", "sub", "idx", "webm", "3gp", "m4v", "ts",
];
const IMAGES: &[&str] = &[
    "gif", "png", "jpg", "jpeg", "jpe", "jif", "jiff", "jfif", "tif", "tiff", "iff", "lbm", "ilbm",
    "eps", "mac", "drw", "pct", "img", "bmp", "dib", "rle", "ico", "ani", "icl", "cur", "emf",
    "wmf", "pcx", "pcd", "tga", "pic", "fig", "psd", "wpg", "dcx", "cpt", "mic", "pbm", "pnm",
    "ppm", "xbm", "xpm", "xwd", "sgi", "fax", "rgb", "ras", "webp", "heic", "avif", "svg",
];
const DOCUMENTS: &[&str] = &[
    "html", "htm", "xhtml", "mht", "mhtml", "xml", "txt", "ans", "asc", "diz", "eml", "pdf", "ps",
    "epsf", "dvi", "rtf", "wri", "doc", "mcw", "wps", "xls", "wk1", "dif", "csv", "ppt", "tsv",
    "hlp", "chm", "lit", "tex", "texi", "latex", "info", "man", "wp", "wpd", "wp5", "wk3", "wk4",
    "shw", "sdd", "sdw", "sdp", "sdc", "sxd", "sxw", "sxp", "sxc", "abw", "kwd", "mobi", "azw",
    "aeh", "lrf", "lrx", "cbr", "cbz", "cb7", "dnl", "djvu", "epub", "pdb", "fb2", "xeb", "ceb",
    "prc", "pkg", "opf", "pdg", "tr2", "tr3", "cbt", "cba", "docx", "xlsx", "pptx", "odt", "ods",
    "odp", "md",
];
const PROGRAMS: &[&str] = &[
    "exe", "zip", "jar", "cab", "msi", "msp", "arj", "rar", "ace", "lzh", "lha", "bin", "nrg",
    "cue", "iso", "jnlp", "apk", "mdb", "sh", "csh", "awk", "pl", "rpm", "deb", "gz", "gzip", "z",
    "bz2", "zoo", "tar", "tgz", "taz", "shar", "hqx", "sit", "dmg", "7z", "xz", "appimage",
];

/// A file's media type.
#[derive(
    Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Serialize, Deserialize, JsonSchema,
)]
#[serde(rename_all = "snake_case")]
pub enum MediaKind {
    /// Music and other sound.
    Audio,
    /// Movies, shows, clips and subtitles.
    Video,
    /// Pictures.
    Images,
    /// Text, books, office files.
    Documents,
    /// Programs, installers, archives and disk images.
    Programs,
    /// `.torrent` files.
    Torrents,
    /// Anything else.
    Other,
}

impl MediaKind {
    /// The kind a person typed (`audio`, `videos`, `image`, `docs`, `apps`, ...), any case.
    ///
    /// ```
    /// use frostwire::library::MediaKind;
    /// assert_eq!(MediaKind::parse("Videos"), Some(MediaKind::Video));
    /// assert_eq!(MediaKind::parse("docs"), Some(MediaKind::Documents));
    /// assert_eq!(MediaKind::parse("all"), None);
    /// ```
    #[must_use]
    pub fn parse(text: &str) -> Option<Self> {
        Some(match text.trim().to_ascii_lowercase().as_str() {
            "audio" | "music" => MediaKind::Audio,
            "video" | "videos" => MediaKind::Video,
            "image" | "images" | "pictures" => MediaKind::Images,
            "document" | "documents" | "docs" => MediaKind::Documents,
            "program" | "programs" | "apps" | "applications" => MediaKind::Programs,
            "torrent" | "torrents" => MediaKind::Torrents,
            "other" => MediaKind::Other,
            _ => return None,
        })
    }
}

/// The media type of a file, by its extension.
#[must_use]
pub fn kind_of(path: &Path) -> MediaKind {
    let Some(ext) = path
        .extension()
        .and_then(|e| e.to_str())
        .map(str::to_ascii_lowercase)
    else {
        return MediaKind::Other;
    };
    let e = ext.as_str();
    if e == "torrent" {
        MediaKind::Torrents
    } else if AUDIO.contains(&e) {
        MediaKind::Audio
    } else if VIDEO.contains(&e) {
        MediaKind::Video
    } else if IMAGES.contains(&e) {
        MediaKind::Images
    } else if DOCUMENTS.contains(&e) {
        MediaKind::Documents
    } else if PROGRAMS.contains(&e) {
        MediaKind::Programs
    } else {
        MediaKind::Other
    }
}

/// One file of the library.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct LibraryFile {
    /// Its absolute path.
    pub path: PathBuf,
    /// Its path inside the library folder, `/`-separated.
    pub relative: String,
    /// Its size in bytes.
    pub size_bytes: u64,
    /// When it last changed, Unix seconds, when known.
    pub modified: Option<u64>,
    /// Its media type.
    pub kind: MediaKind,
}

/// How to order a listing.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, clap::ValueEnum)]
pub enum SortBy {
    /// By path, A to Z.
    #[default]
    Name,
    /// Biggest first.
    Size,
    /// Newest first.
    Date,
}

/// Every regular file under `dir` (links are not followed), at most [`MAX_FILES`], at most
/// [`MAX_DEPTH`] folders deep, skipping hidden files and folders and partial downloads
/// (`.parts`).
#[must_use]
pub fn scan(dir: &Path) -> Vec<LibraryFile> {
    let mut out = Vec::new();
    let mut pending = vec![(dir.to_path_buf(), 0usize)];
    while let Some((folder, depth)) = pending.pop() {
        let Ok(entries) = std::fs::read_dir(&folder) else {
            continue;
        };
        for entry in entries.flatten() {
            if out.len() >= MAX_FILES {
                return out;
            }
            let name = entry.file_name();
            let name = name.to_string_lossy();
            if name.starts_with('.') {
                continue;
            }
            let Ok(kind) = entry.file_type() else {
                continue;
            };
            let path = entry.path();
            if kind.is_dir() {
                if depth < MAX_DEPTH {
                    pending.push((path, depth + 1));
                }
            } else if kind.is_file() {
                let Ok(meta) = entry.metadata() else { continue };
                let relative = path.strip_prefix(dir).map_or_else(
                    |_| String::new(),
                    |r| crate::files::portable_path(&r.to_string_lossy()),
                );
                out.push(LibraryFile {
                    kind: kind_of(&path),
                    size_bytes: meta.len(),
                    modified: meta
                        .modified()
                        .ok()
                        .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
                        .map(|d| d.as_secs()),
                    relative,
                    path,
                });
            }
        }
    }
    out
}

/// Whether every word of `query` is in the file's path (any case).
///
/// ```
/// use frostwire::library::{LibraryFile, MediaKind, matches};
/// let f = LibraryFile { path: "/l/Big Buck Bunny/bbb.mp4".into(), relative: "Big Buck Bunny/bbb.mp4".into(),
///     size_bytes: 1, modified: None, kind: MediaKind::Video };
/// assert!(matches(&f, "bunny BIG"));
/// assert!(!matches(&f, "bunny sintel"));
/// ```
#[must_use]
pub fn matches(file: &LibraryFile, query: &str) -> bool {
    let haystack = file.relative.to_lowercase();
    query
        .split_whitespace()
        .all(|w| haystack.contains(&w.to_lowercase()))
}

/// Orders files in place.
pub fn sort(files: &mut [LibraryFile], by: SortBy) {
    match by {
        SortBy::Name => files.sort_by_key(|f| f.relative.to_lowercase()),
        SortBy::Size => files.sort_by_key(|f| std::cmp::Reverse(f.size_bytes)),
        SortBy::Date => files.sort_by_key(|f| std::cmp::Reverse(f.modified)),
    }
}

/// What `fw library list` and `fw library search` report.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct LibraryReport {
    /// The library folder.
    pub dir: PathBuf,
    /// How many files matched.
    pub total: usize,
    /// Their size in bytes.
    pub total_bytes: u64,
    /// The files shown (after `--offset` and `--limit`).
    pub files: Vec<LibraryFile>,
}

/// A path inside `dir` that names a regular file (not a link, not a folder): the only kind
/// `fw library delete` touches.
///
/// # Errors
/// [`ErrorCode::NotFound`] when it does not exist, [`ErrorCode::InvalidInput`] when it is
/// outside `dir`, a link or not a file.
pub fn inside(dir: &Path, path: &Path) -> Result<PathBuf> {
    let meta = std::fs::symlink_metadata(path).map_err(|_| {
        FwError::new(
            ErrorCode::NotFound,
            format!("{} does not exist", path.display()),
        )
    })?;
    if !meta.file_type().is_file() {
        return Err(FwError::invalid(format!(
            "{} is not a file (folders and links are never deleted)",
            path.display()
        )));
    }
    let root = dir
        .canonicalize()
        .map_err(|e| FwError::io(&format!("reading {}", dir.display()), &e))?;
    let real = path
        .canonicalize()
        .map_err(|e| FwError::io(&format!("reading {}", path.display()), &e))?;
    if !real.starts_with(&root) {
        return Err(FwError::invalid(format!(
            "{} is not in the library ({})",
            path.display(),
            dir.display()
        ))
        .with_hint("fw library only deletes files inside the save folder (or --dir)"));
    }
    Ok(real)
}

/// The program that opens files: `$FW_OPENER` when set, else the platform's own.
#[must_use]
pub fn opener() -> Vec<String> {
    if let Ok(custom) = std::env::var("FW_OPENER")
        && !custom.trim().is_empty()
    {
        return vec![custom];
    }
    if cfg!(target_os = "macos") {
        vec!["open".into()]
    } else if cfg!(windows) {
        vec!["cmd".into(), "/C".into(), "start".into(), String::new()]
    } else {
        vec!["xdg-open".into()]
    }
}

/// What `fw library open` reports.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct Opened {
    /// The file.
    pub path: PathBuf,
    /// The program that opened it.
    pub opener: String,
}

/// What `fw library delete` reports.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct Deleted {
    /// The library folder.
    pub dir: PathBuf,
    /// The files deleted.
    pub deleted: Vec<PathBuf>,
}
