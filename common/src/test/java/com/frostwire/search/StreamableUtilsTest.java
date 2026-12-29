/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.search;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class StreamableUtilsTest {
  @ParameterizedTest
  @ValueSource(strings = {"song.mp3", "Song.Mp3", "CLIP.MP4", "/a.b/clip.WebM"})
  void mediaFilesCanBeStreamedInAnyMixOfLetters(String name) {
    assertTrue(StreamableUtils.isStreamable(name));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"notes.TXT", "mp3", "MP3", "song.mp3.zip", "song."})
  void otherFilesCannot(String name) {
    assertFalse(StreamableUtils.isStreamable(name));
  }
}
