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

package com.frostwire.transfers;

import com.frostwire.search.soundcloud.SoundcloudSearchResult;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.Logger;
import com.frostwire.util.http.HttpClient;
import java.io.File;
import java.io.IOException;
import java.util.Map;

/**
 * Download of a SoundCloud track. A progressive MP3 is downloaded as a plain file and, if it is at
 * most 20 MB, rewritten with ID3 tags and cover art before it is moved to its final place; an HLS
 * track is assembled by {@link HlsAudioDownloader} into an M4A file and is not tagged.
 *
 * @author gubatron
 * @author aldenml
 */
public class SoundcloudDownload extends HttpDownload {
  private static final Logger LOG = Logger.getLogger(SoundcloudDownload.class);
  private static final long COVERART_FETCH_THRESHOLD = 20971520; // 20MB
  private final SoundcloudSearchResult sr;

  /**
   * Creates the download for a track. The stream URL is resolved here through {@link
   * SoundcloudSearchResult#getStreamUrl()}, which may block on the network (it throws a
   * RuntimeException when called on the UI thread while the URL is still unresolved); if it cannot
   * be resolved the URL is null and the download will fail.
   *
   * @param sr the track to download
   */
  public SoundcloudDownload(SoundcloudSearchResult sr) {
    super(convert(sr));
    this.sr = sr;
  }

  private static void downloadAndUpdateCoverArt(SoundcloudSearchResult sr, File file) {
    if (file != null && file.exists() && file.length() <= COVERART_FETCH_THRESHOLD) {
      byte[] cover = downloadCoverArt(sr.getThumbnailUrl());
      if (cover != null && cover.length > 0) {
        File temp = new File(file.getAbsolutePath() + ".tmp");
        if (file.renameTo(temp)) {
          if (setAlbumArt(sr, cover, temp.getAbsolutePath(), file.getAbsolutePath())) {
            temp.delete();
          } else {
            temp.renameTo(file);
          }
        } else {
          LOG.warn("Error moving temporary file to stage one for cover update");
        }
      }
    }
  }

  /** Returns the whole picture, or null when it failed, broke off or is too large. */
  static byte[] downloadCoverArt(String url) {
    try {
      return HttpClientFactory.getInstance(HttpClientFactory.HttpContext.MISC).getBytes(url, 3000);
    } catch (Throwable e) {
      LOG.error("Error downloading SoundCloud cover art (url=" + url + ")", e);
    }
    return null;
  }

  private static boolean setAlbumArt(
      SoundcloudSearchResult sr, byte[] cover, String inPath, String outPath) {
    try {
      return SoundcloudSearchResult.prepareMP3File(inPath, outPath, cover, sr);
    } catch (Throwable e) {
      LOG.error("Error setting art information for soundcloud download", e);
      return false;
    }
  }

  private static Info convert(SoundcloudSearchResult sr) {
    String url = sr.getStreamUrl();
    if (url == null) {
      LOG.error(
          "SoundcloudDownload.convert(): getDownloadUrl() returned null for '"
              + sr.getDisplayName()
              + "' - stream URL resolution failed");
    }
    return new Info(url, sr.getFilename(), sr.getDisplayName(), sr.getSize());
  }

  @Override
  protected void save(
      HttpClient client, String url, File temp, boolean resume, Map<String, String> httpHeaders)
      throws IOException {
    if (sr.isHls()) {
      HlsAudioDownloader.save(client, url, temp);
    } else {
      super.save(client, url, temp, resume, httpHeaders);
    }
  }

  @Override
  protected void onFinishing() {
    LOG.info(
        "SoundcloudDownload.onFinishing() BEGIN for: "
            + getDisplayName()
            + " tempPath="
            + tempPath);
    // The HLS path produces AAC in an M4A container, not an MP3 with ID3 tags.
    if (!sr.isHls()) {
      downloadAndUpdateCoverArt(sr, tempPath);
    }
    LOG.info(
        "SoundcloudDownload.onFinishing() calling super.onFinishing() for: " + getDisplayName());
    super.onFinishing();
    LOG.info("SoundcloudDownload.onFinishing() END for: " + getDisplayName());
  }
}
