/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.library.tags;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What the Library reads from audio files. The files are a second of sound that ffmpeg made and
 * tagged; only the ID3v1 tag was added by hand.
 */
class TagsReaderTest {
  @TempDir private Path dir;

  @ParameterizedTest
  @ValueSource(strings = {"id3v23.mp3", "id3v24.mp3", "song.flac", "song.ogg"})
  void readsEveryTag(String name) throws IOException {
    TagsData tags = parse(name, resource(name));

    assertEquals(
        List.of("Prueba ñ 日本", "The Artist", "The Album", "Rock", "7", "2021", "La la la"),
        List.of(
            tags.getTitle(),
            tags.getArtist(),
            tags.getAlbum(),
            tags.getGenre(),
            tags.getTrack(),
            tags.getYear(),
            tags.getLyrics()));
    assertEquals(1, tags.getDuration());
  }

  @ParameterizedTest
  @ValueSource(strings = {"song.wma", "song.wav"})
  void readsTheTagsThatWmaAndWavFilesCarry(String name) throws IOException {
    TagsData tags = parse(name, resource(name));

    // A WAV file pads its texts to an even length.
    assertEquals("Prueba ñ 日本", tags.getTitle().trim());
    assertEquals("The Artist", tags.getArtist().trim());
    assertEquals("The Album", tags.getAlbum().trim());
    assertEquals("Rock", tags.getGenre().trim());
  }

  @Test
  void readsAnOldId3v1Tag() throws IOException {
    TagsData tags = parse("id3v1.mp3", resource("id3v1.mp3"));

    assertEquals("Old title", tags.getTitle());
    assertEquals("Old artist", tags.getArtist());
    assertEquals("Old album", tags.getAlbum());
    assertEquals("1999", tags.getYear());
  }

  @ParameterizedTest
  @ValueSource(strings = {"id3v23.mp3", "id3v24.mp3", "song.flac"})
  void readsTheCover(String name) throws IOException {
    var cover = reader(name, resource(name)).getArtwork();

    assertNotNull(cover);
    assertEquals(16, cover.getWidth());
  }

  @ParameterizedTest
  @ValueSource(strings = {"id3v23.mp3", "song.flac", "song.ogg", "song.wma", "song.wav"})
  void capitalLettersInTheExtensionChangeNothing(String name) throws IOException {
    TagsData tags = parse(name.toUpperCase(Locale.ROOT), resource(name));

    assertNotNull(tags);
    assertEquals(parse(name, resource(name)).getTitle(), tags.getTitle());
  }

  @ParameterizedTest
  @ValueSource(strings = {"id3v23.mp3", "song.flac"})
  void readsTheCoverOfAFileNamedInCapitals(String name) throws IOException {
    assertNotNull(reader(name.toUpperCase(Locale.ROOT), resource(name)).getArtwork());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"id3v23.mp3", "id3v24.mp3", "song.flac", "song.ogg", "song.wma", "song.wav"})
  void aFileCutShortOrFullOfGarbageGivesNothing(String name) throws IOException {
    byte[] cut = Arrays.copyOf(resource(name), 40);
    assertGivesNothing(name, cut);

    byte[] garbage = new byte[2_000];
    Arrays.fill(garbage, (byte) 'x');
    assertGivesNothing(name, garbage);
  }

  /** The library reserves the memory that the file asks for, before it looks for that much text. */
  @Test
  void aTextThatClaimsToBeHugeGivesNothing() throws IOException {
    byte[] song = resource("song.ogg");
    String bytes = new String(song, StandardCharsets.ISO_8859_1);
    int length = bytes.indexOf("\u0003vorbis") + 7;
    song[length] = song[length + 1] = song[length + 2] = (byte) 0xff;
    song[length + 3] = 0x7f;

    assertGivesNothing("song.ogg", song);
  }

  /** Each box of an MP4 file can hold another one, and the reader follows them all the way down. */
  @Test
  void boxesInsideBoxesWithoutEndGiveNothing() throws IOException {
    int boxes = 100_000;
    ByteBuffer song = ByteBuffer.allocate(boxes * 8);
    while (song.hasRemaining()) {
      song.putInt(song.remaining()).put("moov".getBytes(StandardCharsets.US_ASCII));
    }

    assertGivesNothing("song.m4a", song.array());
  }

  private void assertGivesNothing(String name, byte[] data) throws IOException {
    assertNull(parse(name, data));
    assertNull(reader(name, data).getArtwork());
  }

  private TagsData parse(String name, byte[] data) throws IOException {
    return reader(name, data).parse();
  }

  private TagsReader reader(String name, byte[] data) throws IOException {
    return new TagsReader(Files.write(dir.resolve(name), data).toFile());
  }

  private static byte[] resource(String name) throws IOException {
    try (InputStream in = TagsReaderTest.class.getResourceAsStream(name)) {
      return in.readAllBytes();
    }
  }
}
