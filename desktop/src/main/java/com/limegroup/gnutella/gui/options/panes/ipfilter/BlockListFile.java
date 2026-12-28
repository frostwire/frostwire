/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.options.panes.ipfilter;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipInputStream;

/** A block list as people get it: plain, or compressed as gzip or zip. */
public final class BlockListFile {
  private BlockListFile() {}

  /**
   * Decompresses a file that starts like a gzip or zip file.
   *
   * @param file the block list
   * @param folder where to put the plain copy
   * @param progress gets the percentage that is done
   * @return {@code file} itself if it is plain, else a new file that the caller deletes; the first
   *     one in a zip file
   * @throws IOException if the file is damaged or cut short, or can't be read or copied
   */
  public static File decompress(File file, File folder, IntConsumer progress) throws IOException {
    byte[] start;
    try (InputStream in = new FileInputStream(file)) {
      start = in.readNBytes(2);
    }
    boolean gzip = start.length == 2 && start[0] == (byte) 0x1f && start[1] == (byte) 0x8b;
    boolean zip = start.length == 2 && start[0] == 'P' && start[1] == 'K';
    if (!gzip && !zip) {
      return file;
    }
    File plain = File.createTempFile("blocklist", ".temp", folder);
    try (FileInputStream compressed = new FileInputStream(file);
        InputStream in = gzip ? new GZIPInputStream(compressed) : firstFileOf(compressed);
        FileOutputStream out = new FileOutputStream(plain)) {
      byte[] buffer = new byte[32768];
      for (int read; (read = in.read(buffer)) != -1; ) {
        out.write(buffer, 0, read);
        progress.accept((int) (compressed.getChannel().position() * 100 / file.length()));
      }
      return plain;
    } catch (IOException | RuntimeException e) {
      plain.delete();
      throw e;
    }
  }

  private static InputStream firstFileOf(InputStream compressed) throws IOException {
    ZipInputStream zip = new ZipInputStream(compressed);
    if (zip.getNextEntry() == null) {
      throw new IOException("No file in the zip file");
    }
    return zip;
  }

  /**
   * Reads all the ranges of a plain block list.
   *
   * @param plain the block list
   * @param format its format
   * @param progress gets the percentage that is done
   * @return the ranges, not checked
   */
  public static List<IPRange> read(File plain, IPFilterFormat format, IntConsumer progress) {
    IPFilterInputStreamReader reader =
        switch (format) {
          case P2P -> new P2PIPFilterInputStreamReader(plain);
          case DAT -> new DatFilterInputStreamReader(plain);
          case CIDR -> new CidrFilterInputStreamReader(plain);
          case HOSTS -> new HostsFilterInputStreamReader(plain);
        };
    try {
      List<IPRange> ranges = new ArrayList<>();
      while (true) {
        IPRange range;
        try {
          range = reader.readLine();
        } catch (IllegalArgumentException e) {
          continue; // a line without an address doesn't spoil the others
        }
        if (range == null) {
          return ranges;
        }
        ranges.add(range);
        if (ranges.size() % 1000 == 0) {
          progress.accept((int) (reader.bytesRead() * 100L / plain.length()));
        }
      }
    } finally {
      reader.close();
    }
  }
}
