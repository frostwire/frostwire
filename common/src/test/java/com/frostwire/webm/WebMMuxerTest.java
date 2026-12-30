/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.webm;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.search.relay.ThreadAllocation;
import com.frostwire.util.Hex;
import java.io.File;
import java.io.RandomAccessFile;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * WebM merge tests on tiny synthetic fixtures ({@code v-in.webm}: VP9, 2 clusters x 2 blocks;
 * {@code a-in.webm}: Opus with a real OpusHead, 2 x 3, both files on track 1 to exercise
 * renumbering). Output is re-demuxed and every packet payload is byte-compared.
 */
class WebMMuxerTest {

  private static File fixture(String name) throws Exception {
    URL resource = WebMMuxerTest.class.getResource("/webm/" + name);
    assertNotNull(resource, "missing fixture " + name);
    File tmp = File.createTempFile("webmmuxer-test-", "-" + name);
    tmp.deleteOnExit();
    try (java.io.InputStream in = resource.openStream()) {
      Files.copy(in, tmp.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
    return tmp;
  }

  private static WebMDemuxer.WebMTrack trackByType(WebMDemuxer.Media media, int type) {
    for (WebMDemuxer.WebMTrack track : media.tracks) {
      if (track.type == type) {
        return track;
      }
    }
    return null;
  }

  private static List<byte[]> payloads(RandomAccessFile raf, WebMDemuxer.WebMTrack track)
      throws Exception {
    List<byte[]> out = new ArrayList<>();
    for (WebMDemuxer.Packet packet : track.packets) {
      byte[] payload = new byte[packet.size];
      raf.seek(packet.fileOffset);
      raf.readFully(payload);
      out.add(payload);
    }
    return out;
  }

  private static List<Long> timestamps(WebMDemuxer.WebMTrack track) {
    List<Long> out = new ArrayList<>();
    for (WebMDemuxer.Packet packet : track.packets) {
      out.add(packet.timestamp);
    }
    return out;
  }

  @Test
  void mergesVideoAndAudioTracks() throws Exception {
    File video = fixture("v-in.webm");
    File audio = fixture("a-in.webm");
    File out = File.createTempFile("webmmuxer-test-out-", ".webm");
    out.deleteOnExit();
    WebMMuxer.mux(video, audio, out);
    assertTrue(out.length() > 0);

    WebMDemuxer.Media media;
    try (RandomAccessFile raf = new RandomAccessFile(out, "r")) {
      media = WebMDemuxer.read(raf);
      assertEquals(2, media.tracks.size());
      assertEquals(1000000, media.timecodeScale);

      WebMDemuxer.WebMTrack v = trackByType(media, 1);
      WebMDemuxer.WebMTrack a = trackByType(media, 2);
      assertNotNull(v);
      assertNotNull(a);
      assertEquals(1, v.number);
      assertEquals(2, a.number);
      assertEquals("V_VP9", v.codecId);
      assertEquals("A_OPUS", a.codecId);
      assertArrayEquals(new byte[] {1, 2, 3, 4, 5, 6, 7, 8}, v.codecPrivate);

      assertEquals(List.of(0L, 42L, 35000L, 35042L), timestamps(v));
      assertEquals(List.of(0L, 20L, 40L, 35000L, 35020L, 35040L), timestamps(a));

      List<byte[]> vPayloads = payloads(raf, v);
      assertEquals(4, vPayloads.size());
      assertEquals(200, vPayloads.get(0).length);
      assertEquals((byte) 0xA0, vPayloads.get(0)[0]);
      assertEquals((byte) 0xA3, vPayloads.get(3)[0]);

      List<byte[]> aPayloads = payloads(raf, a);
      assertEquals(6, aPayloads.size());
      assertEquals(50, aPayloads.get(0).length);
      assertEquals((byte) 0xB0, aPayloads.get(0)[0]);
      assertEquals((byte) 0xB5, aPayloads.get(5)[0]);

      // Duration covers the longest track end (~35084ms).
      assertTrue(media.segmentDuration > 35000.0 && media.segmentDuration < 35100.0);
    }
  }

  /**
   * The same video with an empty stretch of 2 GB before its last cluster merges to the same file.
   */
  @Test
  void mergesAVideoLargerThanTwoGigabytes(@TempDir Path dir) throws Exception {
    File small = fixture("v-in.webm");
    File big = dir.resolve("big.webm").toFile();
    long padding = 1L << 31;
    byte[] bytes = Files.readAllBytes(small.toPath());
    int segment = 36;
    int segmentBody = segment + 6;
    int lastCluster = 503;
    try (FileChannel out =
        FileChannel.open(
            big.toPath(),
            StandardOpenOption.CREATE_NEW,
            StandardOpenOption.WRITE,
            StandardOpenOption.SPARSE)) {
      out.write(ByteBuffer.wrap(bytes, 0, segment + 4));
      out.write(eightByteSize(bytes.length - segmentBody + 9 + padding));
      out.write(ByteBuffer.wrap(bytes, segmentBody, lastCluster - segmentBody));
      out.write(ByteBuffer.wrap(new byte[] {(byte) 0xEC})); // Void: skipped by every reader
      out.write(eightByteSize(padding));
      out.position(out.position() + padding);
      out.write(ByteBuffer.wrap(bytes, lastCluster, bytes.length - lastCluster));
    }

    File audio = fixture("a-in.webm");
    File expected = dir.resolve("expected.webm").toFile();
    File merged = dir.resolve("merged.webm").toFile();
    WebMMuxer.mux(small, audio, expected);
    WebMMuxer.mux(big, audio, merged);
    assertArrayEquals(Files.readAllBytes(expected.toPath()), Files.readAllBytes(merged.toPath()));
  }

  /** Players and older files agree on these bytes: how the file is written must not change them. */
  @Test
  void theMergedFileStaysTheSameByteForByte(@TempDir Path dir) throws Exception {
    Path merged = dir.resolve("merged.webm");
    WebMMuxer.mux(fixture("v-in.webm"), fixture("a-in.webm"), merged.toFile());
    byte[] hash = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(merged));
    assertEquals(
        "8e36dd106f8dcc17b76d5e114a4eaa244e48fd7748d302efc45a773206ef8a40", Hex.encode(hash));
  }

  /** All the frames of a cluster, up to 30 seconds of video, were collected in memory. */
  @Test
  void mergingNeedsLittleMemoryForALotOfVideo(@TempDir Path dir) throws Exception {
    int frames = 160;
    int frameSize = 100_000;
    File video = dir.resolve("video.webm").toFile();
    writeOneCluster(video, frames, frameSize);
    File audio = fixture("a-in.webm");
    File merged = dir.resolve("merged.webm").toFile();

    long allocated = ThreadAllocation.least(() -> WebMMuxer.mux(video, audio, merged));

    assertTrue(allocated < 4_000_000, "allocated " + allocated);
    try (RandomAccessFile raf = new RandomAccessFile(merged, "r")) {
      List<byte[]> copied = payloads(raf, trackByType(WebMDemuxer.read(raf), 1));
      assertEquals(frames, copied.size());
      for (int i = 0; i < frames; i++) {
        assertArrayEquals(frame(i, frameSize), copied.get(i));
      }
    }
  }

  /** The header of the fixture followed by one cluster with a frame every 40 ms. */
  private static void writeOneCluster(File video, int frames, int frameSize) throws Exception {
    byte[] header = Files.readAllBytes(fixture("v-in.webm").toPath());
    int segment = 36;
    int segmentBody = segment + 6;
    int firstCluster = 100;
    long clusterBody = 3 + (long) frames * (1 + 8 + 4 + frameSize);
    try (FileChannel out =
        FileChannel.open(video.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
      out.write(ByteBuffer.wrap(header, 0, segment + 4));
      out.write(eightByteSize(firstCluster - segmentBody + 4 + 8 + clusterBody));
      out.write(ByteBuffer.wrap(header, segmentBody, firstCluster + 4 - segmentBody));
      out.write(eightByteSize(clusterBody));
      out.write(ByteBuffer.wrap(new byte[] {(byte) 0xE7, (byte) 0x81, 0})); // Timecode 0
      for (int i = 0; i < frames; i++) {
        out.write(ByteBuffer.wrap(new byte[] {(byte) 0xA3})); // SimpleBlock
        out.write(eightByteSize(4 + frameSize));
        out.write(
            ByteBuffer.allocate(4)
                .put((byte) 0x81)
                .putShort((short) (i * 40))
                .put((byte) 0)
                .flip());
        out.write(ByteBuffer.wrap(frame(i, frameSize)));
      }
    }
  }

  private static byte[] frame(int index, int size) {
    byte[] frame = new byte[size];
    new Random(index).nextBytes(frame);
    return frame;
  }

  private static ByteBuffer eightByteSize(long size) {
    return ByteBuffer.allocate(8).putLong(0, 1L << 56 | size);
  }

  @Test
  void mergePutsVideoFirstOnTimestampTies() {
    WebMDemuxer.WebMTrack video = new WebMDemuxer.WebMTrack();
    WebMDemuxer.WebMTrack audio = new WebMDemuxer.WebMTrack();
    WebMDemuxer.Packet vp = new WebMDemuxer.Packet();
    vp.timestamp = 100;
    video.packets.add(vp);
    WebMDemuxer.Packet ap = new WebMDemuxer.Packet();
    ap.timestamp = 100;
    audio.packets.add(ap);
    List<WebMMuxer.OutBlock> merged = WebMMuxer.merge(video, audio);
    assertEquals(2, merged.size());
    assertTrue(merged.get(0).video);
    assertTrue(!merged.get(1).video);
  }

  @Test
  void clusterizeSplitsBeyondInt16Range() {
    WebMDemuxer.WebMTrack video = new WebMDemuxer.WebMTrack();
    WebMDemuxer.WebMTrack audio = new WebMDemuxer.WebMTrack();
    for (long ts : new long[] {0, 40000}) {
      WebMDemuxer.Packet vp = new WebMDemuxer.Packet();
      vp.timestamp = ts;
      video.packets.add(vp);
    }
    List<WebMMuxer.OutBlock> merged = WebMMuxer.merge(video, audio);
    List<WebMMuxer.OutCluster> clusters = WebMMuxer.clusterize(merged);
    assertEquals(2, clusters.size());
    assertEquals(0, clusters.get(0).timecode);
    assertEquals(40000, clusters.get(1).timecode);
  }

  @Test
  void rejectsAudioAsVideo() throws Exception {
    File audio = fixture("a-in.webm");
    File out = File.createTempFile("webmmuxer-test-err-", ".webm");
    out.deleteOnExit();
    assertThrows(java.io.IOException.class, () -> WebMMuxer.mux(audio, audio, out));
  }
}
