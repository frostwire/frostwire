/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.search.telluride;

import com.frostwire.licenses.License;
import com.frostwire.search.HttpSearchResult;
import com.frostwire.util.StringUtils;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.apache.commons.io.FilenameUtils;

/**
 * A media file Telluride found on a page, ready to download over HTTP with the headers the site
 * requires. Rows from a video page carry the file URL; rows from a playlist only carry the entry's
 * page. {@link #getSource()} is {@code "Cloud:"} followed by the yt-dlp extractor name. A video row
 * may also carry a hidden audio sibling to mux in, or be flagged to be downloaded by running
 * Telluride itself.
 */
public class TellurideSearchResult implements HttpSearchResult {
  private final String id;
  private final String title;
  private final String filename;
  private final String source;
  private final String detailsUrl;
  private final String downloadUrl;
  private final String thumbnail;
  private final long fileSize;
  private final long creationTime;
  private final Map<String, String> httpHeaders;

  /**
   * Hidden DASH mux sibling: best MP4-container audio (m4a/AAC) for this video row, fetched
   * automatically at download time and muxed into the video so DASH video-only results play with
   * sound. Null when the video is already muxed or no MP4 audio exists. Never shown as its own row
   * (the visible audio row keeps the best audio regardless of container).
   */
  private String muxAudioUrl;

  /**
   * True for a page whose video is HLS only: {@link #getDownloadUrl()} is then the page, and
   * downloading it means running Telluride on the page, not saving a file over HTTP.
   */
  private boolean downloadedByTelluride;

  /** With {@link #isDownloadedByTelluride()}: Telluride keeps only the audio of the page. */
  private boolean tellurideAudioOnly;

  private String muxAudioExt;
  private long muxAudioFilesize;
  private Map<String, String> muxAudioHeaders;

  /**
   * Creates a downloadable row.
   *
   * @param _id the video id on its site
   * @param _title title shown to the user; double spaces and unicode characters outside the basic
   *     set are removed
   * @param _filename file name to save as; sanitized for the file system
   * @param _source source name, {@code "Cloud:"} plus the extractor
   * @param _detailsUrl the page the media is on
   * @param _downloadUrl direct URL of the file
   * @param _thumbnail thumbnail URL, may be null
   * @param _fileSize size in bytes, 0 when unknown
   * @param _creationTime upload time in milliseconds since the epoch
   * @param _httpHeaders request headers needed for the download, copied into an unmodifiable map;
   *     may be null
   */
  public TellurideSearchResult(
      String _id,
      String _title,
      String _filename,
      String _source,
      String _detailsUrl,
      String _downloadUrl,
      String _thumbnail,
      long _fileSize,
      long _creationTime,
      Map<String, String> _httpHeaders) {
    id = _id;
    title = StringUtils.removeDoubleSpaces(StringUtils.removeUnicodeCharacters(_title));
    filename = FilenameUtils.sanitizeFilename(_filename);
    source = _source;
    detailsUrl = _detailsUrl;
    downloadUrl = _downloadUrl;
    fileSize = _fileSize;
    thumbnail = _thumbnail;
    creationTime = _creationTime;
    httpHeaders = copyHttpHeaders(_httpHeaders);
  }

  /**
   * Creates a playlist entry row: it has no download URL and no size, and its file name is the
   * title, since it is only a pointer to a page that has to be searched again.
   *
   * @param _id the video id on its site
   * @param _title title shown to the user
   * @param _source source name, {@code "Cloud:"} plus the extractor
   * @param _detailsUrl the entry's page
   * @param _thumbnail thumbnail URL, may be null
   * @param _creationTime upload time in milliseconds since the epoch
   */
  public TellurideSearchResult(
      String _id,
      String _title,
      String _source,
      String _detailsUrl,
      String _thumbnail,
      long _creationTime) {
    id = _id;
    title = StringUtils.removeDoubleSpaces(StringUtils.removeUnicodeCharacters(_title));
    filename = _title;
    source = _source;
    detailsUrl = _detailsUrl;
    downloadUrl = null;
    fileSize = 0;
    thumbnail = _thumbnail;
    creationTime = _creationTime;
    httpHeaders = null;
  }

  /** Returns the video id on its site, as yt-dlp reports it. */
  public String getId() {
    return id;
  }

  @Override
  public String getDisplayName() {
    return title;
  }

  @Override
  public String getDetailsUrl() {
    return detailsUrl;
  }

  @Override
  public long getCreationTime() {
    return creationTime;
  }

  @Override
  public String getSource() {
    return source;
  }

  @Override
  public License getLicense() {
    return null;
  }

  @Override
  public String getThumbnailUrl() {
    return thumbnail;
  }

  @Override
  public String getDownloadUrl() {
    return downloadUrl;
  }

  @Override
  public String getFilename() {
    return filename;
  }

  @Override
  public long getSize() {
    return fileSize;
  }

  /**
   * Returns the unmodifiable headers to send when downloading, or null for playlist entries and
   * Telluride-downloaded rows.
   */
  public Map<String, String> getHttpHeaders() {
    return httpHeaders;
  }

  /**
   * Returns true if downloading this row means running Telluride on the details page instead of
   * fetching {@link #getDownloadUrl()} over HTTP.
   */
  public boolean isDownloadedByTelluride() {
    return downloadedByTelluride;
  }

  /**
   * Marks the row as one Telluride must download itself.
   *
   * @param value true to download through Telluride
   */
  public void setDownloadedByTelluride(boolean value) {
    downloadedByTelluride = value;
  }

  /**
   * Returns true if Telluride should keep only the audio of the page; only meaningful together with
   * {@link #isDownloadedByTelluride()}.
   */
  public boolean isTellurideAudioOnly() {
    return tellurideAudioOnly;
  }

  /**
   * Marks the row as audio-only for a Telluride download.
   *
   * @param value true to extract just the audio
   */
  public void setTellurideAudioOnly(boolean value) {
    tellurideAudioOnly = value;
  }

  /** Hidden mux sibling setter, called once by the performer for DASH video rows. */
  public void setMuxAudio(String url, String ext, long filesize, Map<String, String> headers) {
    muxAudioUrl = url;
    muxAudioExt = ext;
    muxAudioFilesize = filesize;
    muxAudioHeaders = copyHttpHeaders(headers);
  }

  /** Null unless this video row carries a hidden MP4-container audio sibling. */
  public String getMuxAudioUrl() {
    return muxAudioUrl;
  }

  /**
   * Returns the file extension of the hidden audio sibling, for example {@code m4a} or {@code
   * webm}; null when there is none.
   */
  public String getMuxAudioExt() {
    return muxAudioExt;
  }

  /**
   * Returns the size in bytes of the hidden audio sibling, 0 when there is none or it is unknown.
   */
  public long getMuxAudioFilesize() {
    return muxAudioFilesize;
  }

  /**
   * Returns the unmodifiable HTTP headers for downloading the audio sibling, null when there is
   * none.
   */
  public Map<String, String> getMuxAudioHeaders() {
    return muxAudioHeaders;
  }

  /** True when downloading this result should also fetch + mux the sibling audio. */
  public boolean needsAudioMux() {
    return muxAudioUrl != null && !muxAudioUrl.isEmpty();
  }

  private static Map<String, String> copyHttpHeaders(Map<String, String> headers) {
    if (headers == null) {
      return null;
    }
    return Collections.unmodifiableMap(new HashMap<>(headers));
  }
}
