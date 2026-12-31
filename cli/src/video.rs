// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! `fw video`: video and audio downloads from web pages, through Telluride (`telluride-rs`).
//!
//! Telluride finds the media behind a page (dozens of supported sites plus a generic fallback
//! for any page with an `og:video`, a `<video>` tag or a direct media link), picks the best
//! format and downloads it, merging separate video and audio in pure Rust (no ffmpeg).
//!
//! ```
//! use frostwire::video::saved_file_from_log;
//! let log = "[download] Destination: clip-[42].mp4\n[download] 100% of 1.0MiB\n";
//! assert_eq!(saved_file_from_log(log).as_deref(), Some("clip-[42].mp4"));
//! ```

use crate::error::{ErrorCode, FwError, Result};
use crate::output::{Terminal, single_line};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::io::Write;
use std::path::{Path, PathBuf};
use telluride::extractor::Context;
use telluride::http::UreqFetcher;
use telluride::model::MAX_PLAYLIST_ENTRIES;

/// One downloadable format, as `fw video --info` lists it.
///
/// ```
/// let f = frostwire::video::FormatInfo { format_id: "18".into(), ext: "mp4".into(), width: Some(640), height: Some(360), vcodec: "avc1".into(), acodec: "mp4a".into(), filesize: None, note: None };
/// assert_eq!(f.height, Some(360));
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct FormatInfo {
    /// The format id.
    pub format_id: String,
    /// The file extension.
    pub ext: String,
    /// Width in pixels (video).
    pub width: Option<u32>,
    /// Height in pixels (video).
    pub height: Option<u32>,
    /// Video codec (`none` for audio only).
    pub vcodec: String,
    /// Audio codec (`none` for video only).
    pub acodec: String,
    /// Size in bytes, exact or approximate, when known.
    pub filesize: Option<u64>,
    /// The site's note (`720p`, `audio only`).
    pub note: Option<String>,
}

/// What `fw video --info` reports about a page.
///
/// ```
/// let v = frostwire::video::VideoInfo { title: "t".into(), id: "1".into(), extractor: "generic".into(), webpage_url: "https://x".into(), duration_seconds: None, thumbnail: None, uploader: None, formats: vec![] };
/// assert!(v.formats.is_empty());
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct VideoInfo {
    /// The title.
    pub title: String,
    /// The site's id of the media.
    pub id: String,
    /// The extractor that understood the page.
    pub extractor: String,
    /// The page URL.
    pub webpage_url: String,
    /// Length in seconds.
    pub duration_seconds: Option<u64>,
    /// Thumbnail URL.
    pub thumbnail: Option<String>,
    /// Who uploaded it.
    pub uploader: Option<String>,
    /// The formats, worst to best.
    pub formats: Vec<FormatInfo>,
}

/// What `fw video` reports after a download.
///
/// ```
/// let d = frostwire::video::VideoDownload { title: "t".into(), file: "/tmp/t.mp4".into(), bytes: 3, audio_only: false };
/// assert_eq!(d.bytes, 3);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct VideoDownload {
    /// The title.
    pub title: String,
    /// The saved file.
    pub file: PathBuf,
    /// Its size in bytes.
    pub bytes: u64,
    /// Whether only the audio was saved.
    pub audio_only: bool,
}

fn telluride_code(error: &telluride::Error, fallback: ErrorCode) -> ErrorCode {
    use telluride::Error;
    match error {
        Error::Network(_) | Error::Http { .. } | Error::Download(_) => ErrorCode::Network,
        Error::Io(_) => ErrorCode::Io,
        Error::InvalidUrl(_) => ErrorCode::InvalidInput,
        _ => fallback,
    }
}

fn extract(url: &str) -> Result<telluride::model::Info> {
    let fetcher = UreqFetcher::new(false);
    let ctx = Context {
        fetcher: &fetcher,
        max_entries: MAX_PLAYLIST_ENTRIES,
    };
    telluride::app::extract_video(&ctx, url).map_err(|e| {
        let code = telluride_code(&e, ErrorCode::NotFound);
        if code == ErrorCode::NotFound {
            FwError::new(code, format!("no video or audio found: {e}"))
                .with_hint("check the URL; `fw video --info <url>` shows what Telluride sees")
        } else {
            FwError::new(code, format!("could not read the page: {e}"))
        }
    })
}

fn check_url(url: &str) -> Result<()> {
    let lower = url.trim().to_ascii_lowercase();
    if lower.starts_with("http://") || lower.starts_with("https://") {
        Ok(())
    } else {
        Err(FwError::invalid(format!("`{url}` is not a web page URL"))
            .with_hint("give an http:// or https:// address"))
    }
}

/// Finds what Telluride sees on a page.
///
/// # Errors
/// [`ErrorCode::InvalidInput`] for an invalid or non-HTTP URL, [`ErrorCode::Network`] if
/// the page request fails, [`ErrorCode::Io`] for file errors and [`ErrorCode::NotFound`]
/// if no video or audio is found.
pub fn info(url: &str) -> Result<VideoInfo> {
    check_url(url)?;
    let i = extract(url)?;
    Ok(VideoInfo {
        title: single_line(&i.title),
        id: single_line(&i.id),
        extractor: single_line(&i.extractor),
        webpage_url: single_line(&i.webpage_url),
        duration_seconds: i.duration,
        thumbnail: i.thumbnail.as_deref().map(single_line),
        uploader: i.uploader.as_deref().map(single_line),
        formats: i
            .formats
            .iter()
            .map(|f| FormatInfo {
                format_id: single_line(&f.format_id),
                ext: single_line(&f.ext),
                width: f.width,
                height: f.height,
                vcodec: single_line(&f.vcodec),
                acodec: single_line(&f.acodec),
                filesize: f.filesize.or(f.filesize_approx),
                note: f.format_note.as_deref().map(single_line),
            })
            .collect(),
    })
}

/// Reads the saved file's name from Telluride's progress lines (the merged file wins over the
/// halves and the extracted audio over its video, which is deleted; an already complete file
/// counts too).
///
/// ```
/// use frostwire::video::saved_file_from_log;
/// let log = "[download] Destination: a.f1.mp4\n[download] Destination: a.f2.m4a\n[Merger] Merging formats into \"a.mp4\"\n";
/// assert_eq!(saved_file_from_log(log).as_deref(), Some("a.mp4"));
/// assert_eq!(saved_file_from_log("[download] x.mp4 has already been downloaded\n").as_deref(), Some("x.mp4"));
/// assert_eq!(saved_file_from_log("nothing"), None);
/// ```
#[must_use]
pub fn saved_file_from_log(log: &str) -> Option<String> {
    let mut found = None;
    for line in log.lines() {
        if let Some(rest) = line.strip_prefix("[Merger] Merging formats into \"") {
            found = rest.strip_suffix('"').map(str::to_string);
        } else if let Some(rest) = line
            .strip_prefix("[download] Destination: ")
            .or_else(|| line.strip_prefix("[ExtractAudio] Destination: "))
        {
            found = Some(rest.trim().to_string());
        } else if let Some(rest) = line
            .strip_prefix("[download] ")
            .and_then(|r| r.strip_suffix(" has already been downloaded"))
        {
            found = Some(rest.trim().to_string());
        }
    }
    found
}

/// Copies Telluride's output to `progress` (a person's terminal) while keeping it for
/// [`saved_file_from_log`].
struct Tee<'a> {
    kept: Vec<u8>,
    progress: Option<Terminal<&'a mut dyn Write>>,
}

impl Write for Tee<'_> {
    fn write(&mut self, buf: &[u8]) -> std::io::Result<usize> {
        self.kept.extend_from_slice(buf);
        if let Some(p) = self.progress.as_mut() {
            let _ = p.write_all(buf);
        }
        Ok(buf.len())
    }

    fn flush(&mut self) -> std::io::Result<()> {
        if let Some(p) = self.progress.as_mut() {
            let _ = p.flush();
        }
        Ok(())
    }
}

/// `info` with a title and an id that name a file of its own. Telluride names what it finds
/// without knowing the site after the link's last part alone, so `/1/video.mp4` and
/// `/2/video.mp4` would be one file: the id becomes a mark of the whole link, and the title is
/// kept short because Telluride cuts long names at the end, where the id is. The sites that it
/// knows have ids of their own.
fn with_own_name(info: &telluride::model::Info, url: &str) -> telluride::model::Info {
    let mut named = info.clone();
    if named.extractor == "generic" {
        named.title = named.title.chars().take(120).collect();
        named.id = crate::fetch::code(url.trim());
    }
    named
}

/// Downloads the best video (or, with `audio_only`, the best audio) of a page into `dir`,
/// copying progress lines to `progress` when given.
///
/// # Errors
/// The same errors as [`info`], plus [`ErrorCode::Network`] if the media download fails
/// and [`ErrorCode::Io`] if the folder cannot be created or the file cannot be written.
pub fn download(
    url: &str,
    dir: &Path,
    audio_only: bool,
    progress: Option<&mut dyn Write>,
) -> Result<VideoDownload> {
    check_url(url)?;
    std::fs::create_dir_all(dir)
        .map_err(|e| FwError::io(&format!("creating {}", dir.display()), &e))?;
    let i = extract(url)?;
    let fetcher = UreqFetcher::new(false);
    let ctx = Context {
        fetcher: &fetcher,
        max_entries: MAX_PLAYLIST_ENTRIES,
    };
    let mut cfg = telluride::download::Config::from_env();
    cfg.dir = dir.to_path_buf();
    let mut tee = Tee {
        kept: Vec::new(),
        progress: progress.map(Terminal::new),
    };
    let result = telluride::download::download_with(
        &ctx,
        &with_own_name(&i, url),
        audio_only,
        &mut tee,
        &cfg,
    );
    let _ = tee.flush();
    result.map_err(|e| {
        FwError::new(
            telluride_code(&e, ErrorCode::Network),
            format!("the download failed: {e}"),
        )
    })?;
    let log = String::from_utf8_lossy(&tee.kept).into_owned();
    let name = saved_file_from_log(&log).ok_or_else(|| {
        FwError::internal("Telluride finished without saying which file it saved")
    })?;
    let file = PathBuf::from(&name);
    let file = if file.is_absolute() || file.starts_with(dir) {
        file
    } else {
        dir.join(file)
    };
    let bytes = std::fs::metadata(&file).map_or(0, |m| m.len());
    Ok(VideoDownload {
        title: single_line(&i.title),
        file: crate::settings::absolute(file),
        bytes,
        audio_only,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_generic_links_are_marked() {
        let mut info = telluride::model::Info {
            id: "video".into(),
            extractor: "generic".into(),
            ..Default::default()
        };
        let id = |info: &telluride::model::Info, url: &str| with_own_name(info, url).id;
        let first = id(&info, "https://a.example/1/video.mp4");
        assert_eq!(first.len(), 8);
        assert_eq!(first, id(&info, " https://a.example/1/video.mp4\n"));
        assert_ne!(first, id(&info, "https://b.example/2/video.mp4"));
        info.extractor = "youtube".into();
        assert_eq!(id(&info, "https://a.example/watch"), "video");
    }
}
