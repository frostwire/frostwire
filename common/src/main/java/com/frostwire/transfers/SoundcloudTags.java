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

import com.frostwire.mp3.ID3Wrapper;
import com.frostwire.mp3.ID3v1Tag;
import com.frostwire.mp3.ID3v23Tag;
import com.frostwire.mp3.Mp3File;
import com.frostwire.search.soundcloud.SoundcloudSearchResult;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.Logger;
import java.io.File;

/** Writes SoundCloud track information into downloaded MP3s. */
public final class SoundcloudTags {
  private static final Logger LOG = Logger.getLogger(SoundcloudTags.class);

  private SoundcloudTags() {}

  /**
   * Writes a copy of the MP3 with the title, artist, album, track URL and any available cover.
   *
   * @param track the source of the tags
   * @param input the downloaded MP3
   * @param output a separate file for the tagged copy
   * @return true if the copy was saved, false if the caller should keep the original
   */
  public static boolean write(SoundcloudSearchResult track, File input, File output) {
    try {
      Mp3File mp3 = new Mp3File(input.getAbsolutePath());
      ID3Wrapper tags = new ID3Wrapper(new ID3v1Tag(), new ID3v23Tag());
      tags.setAlbum(track.getUsername() + ": " + track.getDisplayName() + " via SoundCloud.com");
      tags.setArtist(track.getUsername());
      tags.setTitle(track.getDisplayName());
      tags.setAlbumImage(downloadCoverArt(track.getThumbnailUrl()), "image/jpg");
      tags.setUrl(track.getDetailsUrl());
      tags.getId3v2Tag().setPadding(true);
      mp3.setId3v1Tag(tags.getId3v1Tag());
      mp3.setId3v2Tag(tags.getId3v2Tag());
      mp3.save(output.getAbsolutePath());
      return true;
    } catch (OutOfMemoryError e) {
      // Keep the original without allocating more memory for logging.
      return false;
    } catch (Exception e) {
      LOG.error("Error tagging SoundCloud download " + input, e);
      return false;
    }
  }

  private static byte[] downloadCoverArt(String url) {
    if (url == null) {
      return null;
    }
    try {
      return HttpClientFactory.getInstance(HttpClientFactory.HttpContext.MISC).getBytes(url, 3000);
    } catch (RuntimeException e) {
      LOG.warn("Error downloading SoundCloud cover art", e);
      return null;
    }
  }
}
