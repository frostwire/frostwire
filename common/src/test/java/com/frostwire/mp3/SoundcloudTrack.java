/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mp3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.frostwire.search.soundcloud.SoundcloudItem;
import com.frostwire.search.soundcloud.SoundcloudSearchResult;
import com.frostwire.util.JsonUtils;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/** A SoundCloud MP3 shared by the tag writer and both download completion tests. */
public final class SoundcloudTrack {
  private static final String PAGE = "https://soundcloud.com/artist/song";

  private SoundcloudTrack() {}

  /** A track with no stream to resolve, for testing download completion. */
  public static SoundcloudSearchResult track(String artwork) {
    SoundcloudItem item =
        JsonUtils.toObject(
            "{\"title\":\"夜の歌\",\"user\":{\"username\":\"Мария\"}}", SoundcloudItem.class);
    item.permalink = "song";
    item.permalink_url = PAGE;
    item.artwork_url = artwork;
    return new SoundcloudSearchResult(item, "client", "version");
  }

  /** Writes ten MPEG-1 Layer III frames at 128 kbps and 44100 Hz. */
  public static void writeAudio(File file) throws IOException {
    Files.write(file.toPath(), Mp3FileTest.frames(Mp3FileTest.HEADER_128, 417, 10));
  }

  /** Checks the saved text tags and returns the tag for cover assertions. */
  public static ID3v2 assertTrackTags(File file) throws Exception {
    ID3v2 tag = new Mp3File(file.getAbsolutePath()).getId3v2Tag();
    assertNotNull(tag);
    assertEquals("夜の歌", tag.getTitle());
    assertEquals("Мария", tag.getArtist());
    assertEquals("Мария: 夜の歌 via SoundCloud.com", tag.getAlbum());
    assertEquals(PAGE, tag.getUrl());
    return tag;
  }
}
