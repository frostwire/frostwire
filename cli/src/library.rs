// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The library: the files in the save folder, by media type, with local search, open and
//! delete (desktop's Library and its `Library*` MCP tools). Media types come from the
//! extension lists below, written for `fw`.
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
use std::process::{Command, Stdio};

/// The most files a scan looks at.
pub const MAX_FILES: usize = 200_000;

/// How deep a scan goes into folders.
pub const MAX_DEPTH: usize = 32;

const AUDIO: &[&str] = &[
    "aac", "ac3", "aif", "aifc", "aiff", "alac", "amr", "ape", "au", "caf", "dsf", "dts", "eac3",
    "flac", "kar", "m4a", "m4b", "m4p", "mid", "midi", "mka", "mp1", "mp2", "mp3", "mpc", "mpga",
    "oga", "ogg", "opus", "ra", "snd", "spx", "tta", "wav", "wma", "wv",
];
const VIDEO: &[&str] = &[
    "3g2", "3gp", "asf", "ass", "avi", "divx", "f4v", "flv", "idx", "m1v", "m2ts", "m2v", "m4v",
    "mk3d", "mkv", "mov", "mp4", "mpe", "mpeg", "mpg", "mts", "mxf", "nsv", "ogm", "ogv", "qt",
    "rm", "rmvb", "srt", "ssa", "sub", "ts", "vob", "vtt", "webm", "wmv", "y4m",
];
const IMAGES: &[&str] = &[
    "ai", "avif", "bmp", "cr2", "cur", "dng", "emf", "eps", "gif", "heic", "heif", "ico", "jfif",
    "jp2", "jpe", "jpeg", "jpg", "jxl", "nef", "pbm", "pcx", "pgm", "png", "pnm", "ppm", "psd",
    "ras", "svg", "tga", "tif", "tiff", "webp", "wmf", "xbm", "xcf", "xpm",
];
const DOCUMENTS: &[&str] = &[
    "asc", "azw", "azw3", "cb7", "cba", "cbr", "cbt", "cbz", "chm", "csv", "djvu", "doc", "docx",
    "eml", "epub", "fb2", "htm", "html", "info", "key", "lit", "log", "markdown", "md", "mht",
    "mhtml", "mobi", "numbers", "odp", "ods", "odt", "opf", "org", "pages", "pdb", "pdf", "ppt",
    "pptx", "prc", "ps", "rst", "rtf", "tex", "tsv", "txt", "wpd", "wps", "xhtml", "xls", "xlsx",
    "xml",
];
const PROGRAMS: &[&str] = &[
    "7z", "apk", "appimage", "bat", "bin", "bz2", "cab", "cmd", "com", "cue", "deb", "dmg", "exe",
    "flatpak", "gz", "img", "ipa", "iso", "jar", "lz", "lz4", "lzma", "mdf", "msi", "msix", "nrg",
    "pkg", "ps1", "rar", "rpm", "run", "sh", "snap", "tar", "tbz2", "tgz", "txz", "whl", "xpi",
    "xz", "zip", "zst",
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

/// What [`open`] hands to another program. A list of its own, because a kind that is fine to list
/// may not be safe to open: web pages and drawings with scripts, archives, help files, `PostScript`.
const OPENABLE: &[&str] = &[
    "3g2", "3gp", "aac", "ac3", "aif", "aifc", "aiff", "alac", "amr", "ape", "ass", "avi", "avif",
    "azw", "azw3", "bmp", "caf", "cbr", "cbz", "csv", "divx", "djvu", "doc", "docx", "dts", "epub",
    "f4v", "fb2", "flac", "flv", "gif", "heic", "heif", "jfif", "jp2", "jpe", "jpeg", "jpg", "jxl",
    "key", "log", "m1v", "m2ts", "m2v", "m4a", "m4b", "m4v", "markdown", "md", "mid", "midi",
    "mka", "mkv", "mobi", "mov", "mp2", "mp3", "mp4", "mpc", "mpe", "mpeg", "mpg", "mts",
    "numbers", "odp", "ods", "odt", "oga", "ogg", "ogm", "ogv", "opus", "pages", "pdf", "png",
    "ppt", "pptx", "psd", "qt", "rm", "rmvb", "rst", "rtf", "spx", "srt", "ssa", "sub", "tga",
    "tif", "tiff", "torrent", "ts", "tsv", "tta", "txt", "vob", "vtt", "wav", "webm", "webp",
    "wma", "wmv", "wv", "xls", "xlsx",
];

/// The real file behind `path`, if it is one that [`open`] may hand to another program.
///
/// # Errors
/// Returns an [`FwError`] with [`ErrorCode::NotFound`] if there is no such file, and with
/// [`ErrorCode::InvalidInput`] if it is a folder or could be a program, whatever a link to it is
/// called.
pub fn openable(path: &Path) -> Result<PathBuf> {
    let real = path.canonicalize().map_err(|e| match e.kind() {
        std::io::ErrorKind::NotFound => FwError::new(
            ErrorCode::NotFound,
            format!("{} does not exist", path.display()),
        ),
        _ => FwError::io(&format!("reading {}", path.display()), &e),
    })?;
    let known = real
        .extension()
        .and_then(|e| e.to_str())
        .is_some_and(|e| OPENABLE.contains(&e.to_ascii_lowercase().as_str()));
    if known && real.is_file() {
        return Ok(real);
    }
    let folder = path.parent().unwrap_or(path);
    Err(FwError::invalid(format!(
        "{} is not music, a video, a picture, a document or a torrent",
        path.display()
    ))
    .with_hint(format!(
        "it could be a program; if you trust it, open it yourself from {}",
        folder.display()
    )))
}

/// Opens a file with its usual program, or with `$FW_OPENER` when it is set.
///
/// # Errors
/// Returns the errors of [`openable`], and one with [`ErrorCode::Io`] if the file can't be opened.
pub fn open(path: &Path) -> Result<Opened> {
    let mut command = opener(&openable(path)?);
    let program = command.get_program().to_string_lossy().into_owned();
    let failed = |why: String| {
        FwError::new(ErrorCode::Io, why)
            .with_hint("set FW_OPENER to the program that should open files")
    };
    let status = command
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null())
        .status()
        .map_err(|e| failed(format!("running {program}: {e}")))?;
    if !status.success() {
        return Err(failed(format!(
            "{program} could not open {}",
            path.display()
        )));
    }
    Ok(Opened {
        path: path.to_path_buf(),
        opener: program,
    })
}

fn opener(file: &Path) -> Command {
    let custom = std::env::var("FW_OPENER")
        .ok()
        .filter(|c| !c.trim().is_empty());
    if custom.is_none() && cfg!(windows) {
        return windows_opener(file);
    }
    let usual = if cfg!(target_os = "macos") {
        "open"
    } else {
        "xdg-open"
    };
    let mut command = Command::new(custom.as_deref().unwrap_or(usual));
    command.arg(without_verbatim_prefix(file));
    command
}

/// The file's name goes in a variable, not in the command, so nothing in it can be a command.
fn windows_opener(file: &Path) -> Command {
    let mut command = Command::new("powershell.exe");
    command
        .args(["-NoProfile", "-NonInteractive", "-Command"])
        .arg("$ErrorActionPreference = 'Stop'; Invoke-Item -LiteralPath $env:FW_FILE_TO_OPEN")
        .env("FW_FILE_TO_OPEN", without_verbatim_prefix(file));
    command
}

/// Windows spells a real path `\\?\C:\x` or `\\?\UNC\server\x`, which few programs understand.
fn without_verbatim_prefix(file: &Path) -> PathBuf {
    let text = file.to_string_lossy();
    match text.strip_prefix(r"\\?\") {
        Some(rest) => match rest.strip_prefix(r"UNC\") {
            Some(share) => PathBuf::from(format!(r"\\{share}")),
            None => PathBuf::from(rest),
        },
        None => file.to_path_buf(),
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
