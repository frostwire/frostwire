/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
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

package com.frostwire.search.soundcloud;

import com.frostwire.mp3.ID3Wrapper;
import com.frostwire.mp3.ID3v1Tag;
import com.frostwire.mp3.ID3v23Tag;
import com.frostwire.mp3.InvalidDataException;
import com.frostwire.mp3.Mp3File;
import com.frostwire.mp3.NotSupportedException;
import com.frostwire.mp3.UnsupportedTagException;
import com.frostwire.platform.Platforms;
import com.frostwire.search.AbstractFileSearchResult;
import com.frostwire.search.HttpSearchResult;
import com.frostwire.search.StreamableSearchResult;
import com.frostwire.util.DateParser;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.JsonUtils;
import com.frostwire.util.Logger;
import com.frostwire.util.UrlUtils;
import com.frostwire.util.http.HttpClient;
import java.io.IOException;
import java.util.function.BooleanSupplier;

/**
 * A downloadable SoundCloud track. The audio is either a progressive MP3 or an AAC HLS playlist;
 * the actual media URL is resolved lazily by {@link #getDownloadUrl()} because it needs a network
 * request. The size is only an estimate (duration at 128 kbit/s).
 *
 * @author gubatron
 * @author aldenml
 */
public final class SoundcloudSearchResult extends AbstractFileSearchResult
    implements HttpSearchResult, StreamableSearchResult {
  private static final Logger LOG = Logger.getLogger(SoundcloudSearchResult.class);
  private final String displayName;
  private final String username;
  private final String trackUrl;
  private final String filename;
  private final String source;
  private final String thumbnailUrl;
  private final long date;
  private volatile String downloadUrl;
  private final String transcodingResolverUrl;
  private final boolean hls;
  private final HttpClient client;
  private final BooleanSupplier uiThread;
  private final long size;
  private final String hash;

  /**
   * Creates the result using the shared DOWNLOAD HTTP client and the platform's UI-thread check.
   *
   * @param item the track; it should be a valid result, that is downloadable with a supported
   *     transcoding
   * @param clientId the API {@code client_id} appended to the transcoding resolver request
   * @param appVersion the {@code app_version} appended to the transcoding resolver request
   */
  public SoundcloudSearchResult(SoundcloudItem item, String clientId, String appVersion) {
    this(
        item,
        clientId,
        appVersion,
        HttpClientFactory.getInstance(HttpClientFactory.HttpContext.DOWNLOAD),
        () -> Platforms.get().isUIThread());
  }

  SoundcloudSearchResult(
      SoundcloudItem item,
      String clientId,
      String appVersion,
      HttpClient client,
      BooleanSupplier uiThread) {
    this.client = client;
    this.uiThread = uiThread;
    SoundcloudTranscodings transcoding = item.downloadable ? item.getSupportedTranscoding() : null;
    this.hls = transcoding != null && "hls".equals(transcoding.format.protocol);
    this.displayName = item.title;
    this.username = buildUsername(item);
    this.trackUrl = item.permalink_url;
    this.filename = item.permalink + "-soundcloud." + (hls ? "m4a" : "mp3");
    this.size = buildSize(item);
    this.source = buildSource(item);
    String userAvatarUrl = null;
    if (item.user != null) {
      userAvatarUrl = item.user.avatar_url;
    }
    this.thumbnailUrl =
        buildThumbnailUrl(item.artwork_url != null ? item.artwork_url : userAvatarUrl);
    this.date = buildDate(item.created_at);
    this.transcodingResolverUrl =
        transcoding == null
            ? null
            : transcoding.url
                + (transcoding.url.contains("?") ? "&" : "?")
                + "client_id="
                + UrlUtils.encode(clientId)
                + "&app_version="
                + UrlUtils.encode(appVersion)
                + (item.track_authorization == null
                    ? ""
                    : "&track_authorization=" + UrlUtils.encode(item.track_authorization));
    this.hash = Long.toHexString(item.id * 953 * 631);
  }

  /** Returns whether the selected download is an AAC fMP4 HLS playlist, not a direct MP3. */
  public boolean isHls() {
    return hls;
  }

  /**
   * Returns whether {@link #getDownloadUrl()} has already resolved and cached the media URL, so
   * that calling it will not touch the network.
   */
  public boolean fetchedDownloadUrl() {
    return downloadUrl != null;
  }

  @Override
  public String getFilename() {
    return filename;
  }

  @Override
  public long getSize() {
    return size;
  }

  @Override
  public long getCreationTime() {
    return date;
  }

  @Override
  public String getSource() {
    return source;
  }

  @Override
  public String getDetailsUrl() {
    return trackUrl;
  }

  @Override
  public String getDisplayName() {
    return displayName;
  }

  /**
   * Returns the same URL as {@link #getDownloadUrl()}, so it has the same threading restriction and
   * may resolve it over the network.
   */
  public String getStreamUrl() {
    return getDownloadUrl();
  }

  /**
   * Returns the 300x300 thumbnail URL derived from the artwork (or uploader avatar) URL, or null
   * when there is none or it is not in the expected "-large." form.
   */
  public String getThumbnailUrl() {
    return thumbnailUrl;
  }

  /** Returns the uploader's SoundCloud user name, or an empty string when unknown. */
  public String getUsername() {
    return username;
  }

  /**
   * Resolves and caches the direct MP3 URL or AAC HLS playlist URL; does not download audio. An
   * unresolved URL must be requested off the UI thread. Resolution failures return null.
   */
  @Override
  public String getDownloadUrl() {
    if (transcodingResolverUrl == null) {
      LOG.warn("getDownloadUrl(): no supported downloadable transcoding");
      return null;
    }
    if (downloadUrl != null) {
      return downloadUrl;
    }

    if (uiThread.getAsBoolean()) {
      throw new RuntimeException(
          "SoundcloudSearchResult.getDownloadUrl(): Do not invoke getDownloadUrl() from the main"
              + " thread if downloadUrl is null");
    }

    String json;
    try {
      json = client.get(transcodingResolverUrl);
    } catch (IOException | RuntimeException e) {
      // HTTP exceptions may include the signed request URL; do not log them.
      LOG.error("getDownloadUrl(): transcoding resolver request failed");
      return null;
    }
    if (json == null || json.isEmpty()) {
      LOG.error("getDownloadUrl(): empty transcoding resolver response");
      return null;
    }
    SoundcloudTrackURL soundcloudTrackURL;
    try {
      soundcloudTrackURL = JsonUtils.toObject(json, SoundcloudTrackURL.class);
    } catch (RuntimeException e) {
      LOG.error("getDownloadUrl(): invalid transcoding resolver response");
      return null;
    }
    if (soundcloudTrackURL == null) {
      LOG.error("getDownloadUrl(): missing transcoding resolver response");
      return null;
    }
    if (soundcloudTrackURL.url == null || soundcloudTrackURL.url.trim().isEmpty()) {
      LOG.error("getDownloadUrl(): missing resolved transcoding URL");
      return null;
    }
    downloadUrl = soundcloudTrackURL.url;
    return downloadUrl;
  }

  private String buildUsername(SoundcloudItem item) {
    if (item.user != null && item.user.username != null) {
      return item.user.username;
    } else {
      return "";
    }
  }

  private long buildSize(SoundcloudItem item) {
    // not bit optimized for clarity, compiler will do it
    int x = item.duration;
    int y = 128;
    return ((long) x * y) / 8;
  }

  private String buildSource(SoundcloudItem item) {
    if (item.user != null && item.user.username != null) {
      return "Soundcloud - " + item.user.username;
    } else {
      return "Soundcloud";
    }
  }

  private String buildThumbnailUrl(String str) {
    // http://i1.sndcdn.com/artworks-000019588274-le8r71-crop.jpg?be0edad
    // https://i1.sndcdn.com/artworks-000019588274-le8r71-t500x500.jpg
    // https://i1.sndcdn.com/avatars-000081692254-cxjo72-t500x500.jpg?2aaad5e
    String url = null;
    if (str != null) {
      try {
        url = str.substring(0, str.indexOf("-large.")) + "-t300x300.jpg";
      } catch (Throwable e) {
        // ignore
      }
    }
    return url;
  }

  private long buildDate(String str) {
    return DateParser.parseTorrentDate(str);
  }

  @Override
  public String toString() {
    return "SoundcloudSearchResult.getDisplayName(): " + getDisplayName();
  }

  @Override
  public boolean equals(Object o) {
    if (!(o instanceof SoundcloudSearchResult)) {
      return false;
    }
    SoundcloudSearchResult other = (SoundcloudSearchResult) o;
    return this.getDetailsUrl().equals(other.getDetailsUrl())
        && this.getDisplayName().equals(other.getDisplayName())
        && this.getHash().equals(other.getHash());
  }

  @Override
  public int hashCode() {
    return getHash().hashCode();
  }

  /**
   * Returns an identifier derived from the SoundCloud track id (hex of the id times a constant); it
   * is not a content hash.
   */
  public String getHash() {
    return hash;
  }

  /**
   * Rewrites a downloaded MP3 with fresh ID3 tags describing the SoundCloud track: an ID3v1 and an
   * ID3v2.3 tag with title, artist (the uploader), an album string "uploader: title via
   * SoundCloud.com", the track page URL, and the cover image, with padding enabled. The audio data
   * is kept.
   *
   * @param mp3Filename path of the downloaded MP3
   * @param mp3outputFilename path the tagged copy is written to
   * @param imageBytes cover image bytes, embedded as {@code image/jpg}
   * @param sr the track whose metadata is written
   * @return always {@code true}; failures are reported by exceptions
   * @throws IOException if reading or writing a file fails
   * @throws UnsupportedTagException if the source file has a tag the library cannot handle
   * @throws InvalidDataException if the source file is not valid MP3 data
   * @throws NotSupportedException if a tag cannot be written
   */
  public static boolean prepareMP3File(
      String mp3Filename, String mp3outputFilename, byte[] imageBytes, SoundcloudSearchResult sr)
      throws IOException, UnsupportedTagException, InvalidDataException, NotSupportedException {
    Mp3File mp3 = new Mp3File(mp3Filename);
    ID3Wrapper newId3Wrapper = new ID3Wrapper(new ID3v1Tag(), new ID3v23Tag());
    newId3Wrapper.setAlbum(sr.getUsername() + ": " + sr.getDisplayName() + " via SoundCloud.com");
    newId3Wrapper.setArtist(sr.getUsername());
    newId3Wrapper.setTitle(sr.getDisplayName());
    newId3Wrapper.setAlbumImage(imageBytes, "image/jpg");
    newId3Wrapper.setUrl(sr.getDetailsUrl());
    newId3Wrapper.getId3v2Tag().setPadding(true);
    mp3.setId3v1Tag(newId3Wrapper.getId3v1Tag());
    mp3.setId3v2Tag(newId3Wrapper.getId3v2Tag());
    mp3.save(mp3outputFilename);
    return true;
  }
}
