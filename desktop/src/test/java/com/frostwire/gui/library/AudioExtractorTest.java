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

package com.frostwire.gui.library;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class AudioExtractorTest {
  @Test
  void invalidInputLeavesNoOutput(@TempDir Path directory) throws IOException {
    Path video = Files.createFile(directory.resolve("song.mp4"));
    assertNull(AudioExtractor.extract(video.toFile()));
    assertFalse(Files.exists(directory.resolve("song.m4a")));
  }

  private Path video(Path directory) throws IOException {
    Path video = directory.resolve("song.mp4");
    try (InputStream input = getClass().getResourceAsStream("/com/frostwire/mp4/test_video.mp4")) {
      assertNotNull(input);
      Files.copy(input, video);
    }
    return video;
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void skipsDanglingLink(@TempDir Path directory) throws IOException {
    Path target = directory.resolve("missing");
    Path link = Files.createSymbolicLink(directory.resolve("song.m4a"), target);
    File extracted = AudioExtractor.extract(video(directory).toFile());
    assertEquals(directory.resolve("song (1).m4a").toFile(), extracted);
    assertTrue(Files.isSymbolicLink(link));
    assertFalse(Files.exists(target));
  }

  @Test
  void keepsExistingSong(@TempDir Path directory) throws IOException {
    Path video = video(directory);
    byte[] original = {1, 2, 3};
    Path song = Files.write(directory.resolve("song.m4a"), original);

    File extracted = AudioExtractor.extract(video.toFile());

    assertArrayEquals(original, Files.readAllBytes(song));
    assertEquals(directory.resolve("song (1).m4a").toFile(), extracted);
    assertTrue(extracted.length() > 0);
  }
}
