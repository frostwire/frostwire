/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mp4;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class RegularDemuxTest {
  private enum Layout {
    MOOV_LAST,
    MOOV_FIRST,
    SEVERAL_RUNS,
    CO64,
    FIXED,
    COMPACT,
    TWO_MDATS,
    BACKWARDS,
    EXTRA_TRACKS,
    CTTS,
    BAD_CTTS,
    BAD_MOVIE_SCALE,
    BAD_MEDIA_SCALE,
    BAD_MISSING_MDHD,
    BAD_OFFSET,
    BAD_COUNT,
    NO_AUDIO
  }

  @TempDir Path directory;

  private static final Mp4Info TAGS = Mp4Info.audio("Title", null, null, null);

  @ParameterizedTest
  @EnumSource(
      value = Layout.class,
      mode = EnumSource.Mode.MATCH_NONE,
      names = {"BAD_.*", "NO_AUDIO"})
  void extractsEverySample(Layout layout) throws IOException {
    File output = directory.resolve("out.m4a").toFile();
    Mp4Demuxer.audio(movie(layout), output, TAGS, null);

    try (RandomAccessFile in = new RandomAccessFile(output, "r")) {
      LinkedList<Box> boxes = IsoFile.head(in, ByteBuffer.allocate(4096));
      assertEquals("[ftyp, moov, mdat]", boxes.toString());
      MovieBox moov = (MovieBox) boxes.get(1);
      assertEquals(1, moov.find(Box.trak).size());
      assertEquals(90, moov.<MovieHeaderBox>findFirst(Box.mvhd).duration);
      assertEquals(90, moov.<TrackHeaderBox>findFirst(Box.tkhd).duration);
      assertEquals(10, moov.<EditListBox>findFirst(Box.elst).entries[0].media_time);
      assertEquals("mp4a", moov.<SampleDescriptionBox>findFirst(Box.stsd).entries[0].toString());
      assertEquals("Title", moov.<AppleNameBox>findFirst(Box.Cnam).value());
      assertEquals("Album", moov.<AppleAlbumBox>findFirst(Box.Calb).value());

      if (layout == Layout.CTTS) {
        CompositionOffsetBox offsets = moov.findFirst(Box.ctts);
        assertEquals(2, offsets.entry_count);
        assertEquals(4, offsets.entries[1].sample_count);
        assertEquals(7, offsets.entries[1].sample_offset);
      }

      ChunkOffsetBox offsets = moov.findFirst(Box.stco);
      ChunkLargeOffsetBox large = moov.findFirst(Box.co64);
      SampleToChunkBox runs = moov.findFirst(Box.stsc);
      SampleSizeBox sizes = moov.findFirst(Box.stsz);
      CompactSampleSizeBox compact = moov.findFirst(Box.stz2);
      int chunks = offsets == null ? large.entry_count : offsets.entry_count;
      assertEquals(3, chunks);
      long position = 8L + boxes.getFirst().size + moov.size;
      int sample = 0;
      int run = 0;
      for (int i = 0; i < chunks; i++) {
        long offset =
            offsets == null
                ? large.entries[i].chunk_offset
                : Integer.toUnsignedLong(offsets.entries[i].chunk_offset);
        assertEquals(position, offset);
        in.seek(offset);
        if (run + 1 < runs.entry_count && runs.entries[run + 1].first_chunk == i + 1) {
          run++;
        }
        for (int j = 0; j < runs.entries[run].samples_per_chunk; j++) {
          int size =
              compact != null
                  ? compact.entries[sample].entry_size
                  : sizes.sample_size == 0 ? sizes.entries[sample].entry_size : sizes.sample_size;
          byte[] bytes = new byte[size];
          in.readFully(bytes);
          assertArrayEquals(payload(layout, sample++), bytes);
        }
        position = in.getFilePointer();
      }
      assertEquals(layout == Layout.SEVERAL_RUNS ? 5 : 6, sample);
      assertEquals(position, in.length());
      assertEquals(position - boxes.getFirst().size - moov.size, boxes.getLast().size);
    }
  }

  @ParameterizedTest
  @EnumSource(
      value = Layout.class,
      mode = EnumSource.Mode.MATCH_ANY,
      names = {"BAD_.*", "NO_AUDIO"})
  void rejectsBadInputWithoutCreatingOutput(Layout layout) throws IOException {
    File input = movie(layout);
    File output = directory.resolve("out.m4a").toFile();
    assertThrows(IOException.class, () -> Mp4Demuxer.audio(input, output, TAGS, null));
    assertFalse(output.exists());
  }

  @Test
  void silentVideoLeavesExistingOutputAlone() throws IOException {
    File input = movie(Layout.NO_AUDIO);
    byte[] song = {1, 2, 3};
    Path output = Files.write(directory.resolve("song.m4a"), song);
    assertThrows(IOException.class, () -> Mp4Demuxer.audio(input, output.toFile(), TAGS, null));
    assertArrayEquals(song, Files.readAllBytes(output));
  }

  @Test
  void exclusiveExtractionPreservesSongCreatedAfterNameSelection() throws IOException {
    File input = movie(Layout.MOOV_FIRST);
    File output = directory.resolve("song.m4a").toFile();
    byte[] song = {1, 2, 3};
    Files.write(output.toPath(), song);
    assertThrows(
        FileAlreadyExistsException.class, () -> Mp4Demuxer.audio(input, output, TAGS, null, true));
    assertArrayEquals(song, Files.readAllBytes(output.toPath()));
  }

  @Test
  void cancellationRemovesPartialOutput() throws IOException {
    File input = movie(Layout.MOOV_FIRST);
    File output = directory.resolve("out.m4a").toFile();
    assertThrows(
        CancellationException.class,
        () ->
            Mp4Demuxer.audio(
                input,
                output,
                TAGS,
                count -> {
                  throw new CancellationException();
                }));
    assertFalse(output.exists());
  }

  private static byte[] payload(Layout layout, int sample) {
    byte[] bytes = new byte[layout == Layout.FIXED ? 3 : sample + 1];
    Arrays.fill(bytes, (byte) (sample + 1));
    return bytes;
  }

  private File movie(Layout layout) throws IOException {
    byte[] ftyp = box("ftyp", words(Box.isom, 0, Box.isom));
    byte[] padding = join(box("free", words(0)), box("uuid", new byte[19]));
    int[] video = new int[3];
    int[] audio = new int[3];
    boolean first = layout == Layout.MOOV_FIRST;
    int start = ftyp.length + padding.length + (first ? moov(layout, video, audio).length : 0);
    ByteArrayOutputStream media = new ByteArrayOutputStream();
    ByteArrayOutputStream part = new ByteArrayOutputStream();
    for (int i = 0; i < 3; i++) {
      video[i] = start + media.size() + 8 + part.size();
      part.write(99);
      int chunk = layout == Layout.BACKWARDS ? 2 - i : i;
      audio[chunk] = video[i] + 1;
      if (layout != Layout.NO_AUDIO) {
        if (layout == Layout.SEVERAL_RUNS && chunk == 0) {
          part.write(payload(layout, 0));
        } else {
          int sample = 2 * chunk - (layout == Layout.SEVERAL_RUNS ? 1 : 0);
          part.write(payload(layout, sample));
          part.write(payload(layout, sample + 1));
        }
      }
      if (layout == Layout.TWO_MDATS && i == 0) {
        media.write(box("mdat", part.toByteArray()));
        media.write(padding);
        part.reset();
      }
    }
    media.write(box("mdat", part.toByteArray()));
    if (layout == Layout.BAD_OFFSET) {
      audio[2] = Integer.MAX_VALUE;
    }
    byte[] movie = moov(layout, video, audio);
    byte[] data = media.toByteArray();
    return Files.write(
            directory.resolve("in.mp4"),
            join(ftyp, padding, first ? movie : data, first ? data : movie, padding))
        .toFile();
  }

  private static byte[] moov(Layout layout, int[] video, int[] audio) {
    int scale = layout == Layout.BAD_MOVIE_SCALE ? 0 : 1000;
    byte[] header = box("mvhd", words(0, 0, 0, scale, 300), new byte[80]);
    byte[] album = box("©alb", box("data", words(1, 0), "Album".getBytes(StandardCharsets.UTF_8)));
    byte[] tags = box("udta", box("meta", words(0), box("ilst", album)));
    return box(
        "moov",
        header,
        track(layout, video, false),
        layout == Layout.EXTRA_TRACKS
            ? join(extraTrack("sbtl", "tx3g"), extraTrack("meta", "mett"))
            : new byte[0],
        layout == Layout.NO_AUDIO ? new byte[0] : track(layout, audio, true),
        tags);
  }

  private static byte[] extraTrack(String handler, String format) {
    byte[] hdlr = box("hdlr", words(0, 0, Bits.make4cc(handler), 0, 0, 0));
    byte[] stsd = box("stsd", words(0, 1), box(format, words(0, 1), new byte[30]));
    byte[] minf = box("minf", box("nmhd", words(0)), box("stbl", stsd));
    return box("trak", box("mdia", hdlr, minf));
  }

  private static byte[] track(Layout layout, int[] offsets, boolean audio) {
    int count = audio ? (layout == Layout.SEVERAL_RUNS ? 5 : 6) : 3;
    byte[] tkhd = box("tkhd", words(3, 0, 0, audio ? 2 : 1, 0, audio ? 90 : 300), new byte[60]);
    byte[] edit = audio ? box("edts", box("elst", words(0, 1, 90, 10, 65536))) : new byte[0];
    int scale = audio && layout == Layout.BAD_MEDIA_SCALE ? 0 : 1000;
    byte[] mdhd =
        audio && layout == Layout.BAD_MISSING_MDHD
            ? new byte[0]
            : box("mdhd", words(0, 0, 0, scale, audio ? 120 : 300, 0));
    byte[] handler = box("hdlr", words(0, 0, audio ? Box.soun : Box.vide, 0, 0, 0));
    byte[] info = audio ? box("smhd", words(0, 0)) : box("vmhd", words(1, 0, 0));
    byte[] entry = box(audio ? "mp4a" : "avc1", words(0, 1), new byte[audio ? 20 : 70]);
    byte[] stsd = box("stsd", words(0, 1), entry);
    byte[] stts = box("stts", words(0, 1, count, audio ? 120 / count : 100));
    byte[] ctts =
        audio && (layout == Layout.CTTS || layout == Layout.BAD_CTTS)
            ? box("ctts", words(0, 2, 2, 0, layout == Layout.CTTS ? 4 : 3, 7))
            : new byte[0];
    byte[] runs =
        audio && layout == Layout.SEVERAL_RUNS
            ? words(0, 2, 1, 1, 1, 2, 2, 1)
            : words(0, 1, 1, audio && layout != Layout.BAD_COUNT ? 2 : 1, 1);
    byte[] sizes;
    if (!audio || layout == Layout.FIXED) {
      sizes = box("stsz", words(0, audio ? 3 : 1, count));
    } else if (layout == Layout.COMPACT) {
      sizes = box("stz2", words(0, 8, count), new byte[] {1, 2, 3, 4, 5, 6});
    } else {
      sizes = box("stsz", words(0, 0, count), Arrays.copyOf(words(1, 2, 3, 4, 5, 6), count * 4));
    }
    byte[] locations =
        audio && layout == Layout.CO64
            ? box("co64", words(0, 3, 0, offsets[0], 0, offsets[1], 0, offsets[2]))
            : box("stco", words(0, 3), words(offsets));
    byte[] table = box("stbl", stsd, stts, ctts, box("stsc", runs), sizes, locations);
    return box("trak", tkhd, edit, box("mdia", mdhd, handler, box("minf", info, table)));
  }

  private static byte[] words(int... values) {
    ByteBuffer bytes = ByteBuffer.allocate(values.length * 4);
    for (int value : values) {
      bytes.putInt(value);
    }
    return bytes.array();
  }

  private static byte[] box(String type, byte[]... parts) {
    byte[] body = join(parts);
    return join(words(8 + body.length, Bits.make4cc(type)), body);
  }

  private static byte[] join(byte[]... parts) {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    for (byte[] part : parts) {
      bytes.write(part, 0, part.length);
    }
    return bytes.toByteArray();
  }
}
