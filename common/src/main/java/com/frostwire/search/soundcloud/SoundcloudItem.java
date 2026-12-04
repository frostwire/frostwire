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

/**
 * A SoundCloud API v2 track, deserialized by Gson. Public fields keep the JSON names (snake case)
 * of the API.
 *
 * @author gubatron
 * @author aldenml
 */
public class SoundcloudItem {
  /** SoundCloud track id; the result's hash is derived from it. */
  public long id;

  /** The uploader; may be null. */
  public SoundcloudUser user;

  /** API URI of the track. */
  public String uri;

  /** Track length in milliseconds; used to estimate the file size. */
  public int duration;

  /** URL slug of the track, used to build the download file name. */
  public String permalink;

  /** Track title, shown as the result's display name. */
  public String title;

  /**
   * Public web page URL of the track; the result's details URL. A track without it is not turned
   * into a search result.
   */
  public String permalink_url;

  /**
   * URL of the track's artwork image; when null the uploader's avatar is used for the thumbnail.
   */
  public String artwork_url;

  /**
   * Legacy stream URL field of the API; not used, streaming goes through {@link #media}
   * transcodings.
   */
  public String stream_url;

  /**
   * Creation time of the track as the API's date-time string; parsed into the result's creation
   * time.
   */
  public String created_at;

  /**
   * Whether the uploader allows downloads; only downloadable tracks with a usable transcoding are
   * valid results.
   */
  public boolean downloadable;

  /**
   * Legacy download URL field of the API; not used, downloads go through {@link #media}
   * transcodings.
   */
  public String download_url;

  /** The available transcodings of the track; may be null. */
  public SoundcloudMedia media;

  /**
   * Token that must be sent as {@code track_authorization} when resolving a transcoding URL; may be
   * null.
   */
  public String track_authorization;

  boolean isValidSearchResult() {
    return isValidSearchResult(false);
  }

  boolean isValidSearchResult(boolean fromPastedUrl) {
    return downloadable && getSupportedTranscoding() != null;
  }

  boolean hasProgressiveFormat() {
    return getProgressiveTranscoding() != null;
  }

  SoundcloudTranscodings getSupportedTranscoding() {
    SoundcloudTranscodings progressive = getProgressiveTranscoding();
    if (progressive != null) {
      return progressive;
    }
    if (media != null && media.transcodings != null) {
      for (SoundcloudTranscodings transcoding : media.transcodings) {
        if (isUsable(transcoding)
            && "hls".equals(transcoding.format.protocol)
            && transcoding.format.mime_type != null
            && "audio/mp4".equalsIgnoreCase(transcoding.format.mime_type.split(";", 2)[0].trim())) {
          return transcoding;
        }
      }
    }
    return null;
  }

  private SoundcloudTranscodings getProgressiveTranscoding() {
    if (media != null && media.transcodings != null) {
      for (SoundcloudTranscodings transcoding : media.transcodings) {
        if (isUsable(transcoding) && "progressive".equals(transcoding.format.protocol)) {
          return transcoding;
        }
      }
    }
    return null;
  }

  private boolean isUsable(SoundcloudTranscodings transcoding) {
    return transcoding != null
        && !transcoding.snipped
        && transcoding.format != null
        && transcoding.url != null
        && !transcoding.url.trim().isEmpty();
  }

  /**
   * Returns URL that fetches JSON with actual stream URL. You need to concatenate the
   * client_id=XXXX to this URL to obtain a valid JSON response.
   */
  String getProgressiveFormatJSONFetcherURL() {
    SoundcloudTranscodings progressive = getProgressiveTranscoding();
    return progressive != null ? progressive.url : null;
  }
}
