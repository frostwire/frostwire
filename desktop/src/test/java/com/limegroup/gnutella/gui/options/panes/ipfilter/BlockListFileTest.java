/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.options.panes.ipfilter;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The import read the first range of a short list, and lost the last ones of a long one. */
class BlockListFileTest {
  @TempDir Path folder;
  private Path copies;

  @BeforeEach
  void makeTheFolderForCopies() throws IOException {
    copies = Files.createDirectory(folder.resolve("copies"));
  }

  @Test
  void everyRangeOfAListIsRead() throws IOException {
    for (int size : new int[] {1, 5, 200, 20_000}) {
      StringBuilder p2p = new StringBuilder();
      StringBuilder dat = new StringBuilder();
      StringBuilder cidr = new StringBuilder();
      StringBuilder hosts = new StringBuilder();
      for (int i = 0; i < size; i++) {
        String ip = "10." + (i >> 16) + "." + (i >> 8 & 255) + "." + (i & 255);
        p2p.append("Corp ").append(i).append(':').append(ip).append('-').append(ip).append('\n');
        dat.append(ip).append(" - ").append(ip).append(" , 000 , Corp\n");
        cidr.append(ip).append("/32\n");
        hosts.append(ip).append(" host").append(i).append(".example\n");
      }
      assertEquals(size, read(p2p, IPFilterFormat.P2P));
      assertEquals(size, read(dat, IPFilterFormat.DAT));
      assertEquals(size, read(cidr, IPFilterFormat.CIDR));
      assertEquals(size, read(hosts, IPFilterFormat.HOSTS));
    }
  }

  private int read(CharSequence text, IPFilterFormat format) throws IOException {
    File list = Files.writeString(folder.resolve("list"), text).toFile();
    List<Integer> progress = new ArrayList<>();
    int size = BlockListFile.read(list, format, progress::add).size();
    assertTrue(progress.stream().allMatch(p -> p > 0 && p <= 100), progress::toString);
    return size;
  }

  @Test
  void spacesAroundTheAddressesAreAllowed() throws IOException {
    Path file = Files.writeString(folder.resolve("list"), "Corp : 1.2.3.4 - 1.2.3.5\n");

    IPRange range = BlockListFile.read(file.toFile(), IPFilterFormat.P2P, p -> {}).get(0);

    assertEquals("Corp", range.description());
    assertEquals(new IPRange("", "1.2.3.4", "1.2.3.5"), range);
  }

  /** The dialog refused short IPv6 addresses, and took any text with an address in it. */
  @Test
  void theDialogTakesEveryRangeAndNothingElse() {
    assertTrue(AddRangeManuallyDialog.isRange("::1", ""));
    assertTrue(AddRangeManuallyDialog.isRange("2001:db8::1", "2001:db8::ff"));
    assertTrue(AddRangeManuallyDialog.isRange("10.0.0.1", "10.0.0.9"));
    assertFalse(AddRangeManuallyDialog.isRange("10.0.0.9", "10.0.0.1"));
    assertFalse(AddRangeManuallyDialog.isRange("10.0.0.1x", ""));
    assertFalse(AddRangeManuallyDialog.isRange("10.0.0.1", "2001:db8::1"));
    assertFalse(AddRangeManuallyDialog.isRange("", ""));
  }

  /** Java would ask the network for the address of a name; localhost it knows by itself. */
  @Test
  void aNameInACidrListIsNotLookedUp() throws IOException {
    String list =
        "localhost/32\n256.0.0.1/32\n1.2.3/24\n010.000.000.255/8\n255.249.199.99/32\n0001.2.3.4/32\n";
    Path file = Files.writeString(folder.resolve("list"), list);

    assertEquals(
        List.of(
            new IPRange("", "10.0.0.0", "10.255.255.255"),
            new IPRange("", "255.249.199.99", "255.249.199.99")),
        BlockListFile.read(file.toFile(), IPFilterFormat.CIDR, p -> {}));
  }

  @Test
  void aCompressedListIsCopiedAndAPlainOneIsNot() throws IOException {
    byte[] text = "Corp:10.0.0.1-10.0.0.2\n".repeat(5000).getBytes();
    File plain = Files.write(folder.resolve("plain"), text).toFile();
    assertSame(plain, decompress(plain));

    for (byte[] compressed : List.of(gzip(text), zip(text))) {
      Path list = Files.write(folder.resolve("compressed"), compressed);
      File copy = decompress(list.toFile());
      assertArrayEquals(text, Files.readAllBytes(copy.toPath()));
      Files.delete(copy.toPath());
    }
  }

  private File decompress(File list) throws IOException {
    return BlockListFile.decompress(list, copies.toFile(), p -> assertTrue(p >= 0 && p <= 100));
  }

  /** The Options page got no file for one, and its import controls stayed disabled. */
  @Test
  void aDamagedArchiveIsAnErrorAndLeavesNoCopy() throws IOException {
    byte[] text = new byte[100_000];
    new java.util.Random(1).nextBytes(text);
    ByteArrayOutputStream noFile = new ByteArrayOutputStream();
    new ZipOutputStream(noFile).close();

    for (byte[] damaged : List.of(half(gzip(text)), half(zip(text)), noFile.toByteArray())) {
      Path list = Files.write(folder.resolve("damaged"), damaged);
      assertThrows(IOException.class, () -> decompress(list.toFile()));
    }

    try (Stream<Path> left = Files.list(copies)) {
      assertEquals(0, left.count());
    }
  }

  private static byte[] half(byte[] bytes) {
    return Arrays.copyOf(bytes, bytes.length / 2);
  }

  private static byte[] gzip(byte[] text) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
      gzip.write(text);
    }
    return bytes.toByteArray();
  }

  private static byte[] zip(byte[] text) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
      zip.putNextEntry(new ZipEntry("list.p2p"));
      zip.write(text);
    }
    return bytes.toByteArray();
  }
}
