/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.options.panes.ipfilter;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.jlibtorrent.swig.ip_filter;
import com.frostwire.util.Logger;
import com.frostwire.util.WholeFiles;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.limewire.util.CommonUtils;

/**
 * The blocked ranges, which FrostWire keeps in {@code ip_filter.db} in the settings folder and in
 * the BitTorrent engine. The Options page and the tools for AI agents change them only through this
 * class, which reads the file before it changes it: what their table shows may be older, or not
 * loaded yet.
 *
 * <p>Every method reads or writes the file, so none belongs on the UI thread. One runs at a time.
 */
public final class SavedIPFilter {
  private static final Logger LOG = Logger.getLogger(SavedIPFilter.class);

  private SavedIPFilter() {}

  /** What the file holds; not whole if something after these ranges can't be read. */
  private record Content(Set<IPRange> ranges, boolean whole) {}

  /**
   * Reads the saved ranges.
   *
   * @return the ranges in the order they were added, each once
   * @throws IOException if the file could not be read
   */
  public static synchronized List<IPRange> load() throws IOException {
    return new ArrayList<>(read().ranges());
  }

  /**
   * Starts an engine that blocks the saved ranges. It keeps its filter in its own state too, but
   * that can be missing or out of date after a crash. If the ranges can't be read, it starts with
   * what it has.
   *
   * @param engine the engine, before it has any torrent
   */
  public static synchronized void startEngine(BTEngine engine) {
    engine.start();
    try {
      block(engine, load());
    } catch (IOException e) {
      LOG.error("The saved IP filter can't be read", e);
    }
  }

  /**
   * Adds ranges to the saved ones and blocks them.
   *
   * @param ranges the new ranges; those that are none, such as a host name, are left out
   * @return the ranges that were not saved yet, as they were saved
   * @throws IllegalArgumentException if none of them is a range
   * @throws IOException if they could not be saved; they are not blocked then
   */
  public static synchronized List<IPRange> add(Collection<IPRange> ranges) throws IOException {
    List<IPRange> valid = new ArrayList<>(ranges.size());
    for (IPRange range : ranges) {
      try {
        valid.add(asSaved(range));
      } catch (IOException e) {
        LOG.warn("Left out of the IP filter: " + e.getMessage());
      }
    }
    if (valid.isEmpty()) {
      throw new IllegalArgumentException("No IP address range");
    }
    Content saved = read();
    Set<IPRange> all = new LinkedHashSet<>(saved.ranges());
    List<IPRange> added = new ArrayList<>();
    for (IPRange range : valid) {
      if (all.add(range)) {
        added.add(range);
      }
    }
    if (!added.isEmpty()) {
      write(saved, all);
    }
    block(BTEngine.getInstance(), valid);
    return added;
  }

  /**
   * Saves and blocks a range in the place of another one, or as a new one if that is not saved.
   *
   * @param old the range as it was
   * @param edited the range as it is now
   * @throws IOException if {@code edited} is no range, or could not be saved
   */
  public static synchronized void edit(IPRange old, IPRange edited) throws IOException {
    IPRange before = asSavedOrAsIs(old);
    IPRange after = asSaved(edited);
    Content saved = read();
    Set<IPRange> all = new LinkedHashSet<>();
    for (IPRange range : saved.ranges()) {
      all.add(range.equals(before) ? after : range);
    }
    all.add(after);
    write(saved, all);
    blockOnly(all);
  }

  /**
   * Stops blocking a range, unless another one covers it.
   *
   * @param range the range to remove
   * @throws IOException if the others could not be saved
   */
  public static synchronized void remove(IPRange range) throws IOException {
    Content saved = read();
    Set<IPRange> all = new LinkedHashSet<>(saved.ranges());
    all.remove(asSavedOrAsIs(range));
    write(saved, all);
    blockOnly(all);
  }

  /**
   * Stops blocking all ranges, and leaves an empty file, even if the old one is damaged.
   *
   * @throws IOException if the file could not be written; the ranges are still blocked then
   */
  public static synchronized void clear() throws IOException {
    WholeFiles.writeAndSync(file(), new byte[0]);
    blockOnly(List.of());
  }

  private static File file() {
    return new File(CommonUtils.getUserSettingsDir(), "ip_filter.db");
  }

  /** The range as it is read back, so that two ways to write an address are the same range. */
  private static IPRange asSaved(IPRange range) throws IOException {
    try {
      IPFilterRangeValidator.parse(range);
    } catch (IllegalArgumentException e) {
      throw new IOException(e.getMessage(), e);
    }
    ByteArrayOutputStream record = new ByteArrayOutputStream();
    new IPRange(
            range.description(),
            IPFilterRangeValidator.withoutLeadingZeros(range.startAddress()),
            IPFilterRangeValidator.withoutLeadingZeros(range.endAddress()))
        .writeObjectTo(record);
    return IPRange.readObjectFrom(new ByteArrayInputStream(record.toByteArray()));
  }

  /** A range that an older version saved may be none, and can still be removed. */
  private static IPRange asSavedOrAsIs(IPRange range) {
    try {
      return asSaved(range);
    } catch (IOException e) {
      return range;
    }
  }

  private static Content read() throws IOException {
    Set<IPRange> ranges = new LinkedHashSet<>();
    File file = file();
    if (!file.exists()) {
      return new Content(ranges, true);
    }
    byte[] bytes = Files.readAllBytes(file.toPath());
    ByteArrayInputStream in = new ByteArrayInputStream(bytes);
    while (in.available() > 0) {
      int start = bytes.length - in.available();
      in.mark(0);
      try {
        ranges.add(IPRange.readObjectFrom(in));
      } catch (IOException e) {
        in.reset();
        try {
          ranges.add(readWithLengthInCharacters(bytes, start, in));
        } catch (IOException damaged) {
          LOG.error("ip_filter.db can't be read after " + ranges.size() + " ranges", e);
          return new Content(ranges, false);
        }
      }
    }
    return new Content(ranges, true);
  }

  /**
   * Up to 7.2.3 the length of a description was saved in characters. With an accent in it, that is
   * less than its bytes, and nothing from there on could be read.
   */
  private static IPRange readWithLengthInCharacters(
      byte[] bytes, int start, ByteArrayInputStream in) throws IOException {
    int end = start + 1;
    for (int left = bytes[start] & 0xff; left > 0 && end < bytes.length; left--) {
      int lead = bytes[end] & 0xff;
      end += lead < 0x80 ? 1 : lead < 0xe0 ? 2 : lead < 0xf0 ? 3 : 4;
      if (lead >= 0xf0) {
        left--; // two characters in Java
      }
    }
    end = Math.min(end, bytes.length);
    in.skipNBytes(end - start);
    String description = new String(bytes, start + 1, end - start - 1, StandardCharsets.UTF_8);
    return IPRange.readAddressesFrom(in, description);
  }

  private static void write(Content before, Collection<IPRange> ranges) throws IOException {
    File file = file();
    if (!before.whole()) {
      // It may hold ranges that a later version can read.
      Files.copy(
          file.toPath(), new File(file + ".damaged").toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    for (IPRange range : ranges) {
      range.writeObjectTo(bytes);
    }
    WholeFiles.writeAndSync(file, bytes.toByteArray());
  }

  private static void block(BTEngine engine, Collection<IPRange> ranges) {
    if (engine != null && engine.swig() != null && !ranges.isEmpty()) {
      engine.setIpFilter(withRules(engine.swig().get_ip_filter(), ranges));
    }
  }

  private static void blockOnly(Collection<IPRange> ranges) {
    BTEngine engine = BTEngine.getInstance();
    if (engine != null) {
      engine.setIpFilter(withRules(new ip_filter(), ranges));
    }
  }

  static ip_filter withRules(ip_filter filter, Collection<IPRange> ranges) {
    for (IPRange range : ranges) {
      try {
        IPFilterRangeValidator.ParsedRange parsed = IPFilterRangeValidator.parse(range);
        filter.add_rule(parsed.start(), parsed.end(), ip_filter.access_flags.blocked.swigValue());
      } catch (IllegalArgumentException e) {
        LOG.warn("Not blocked: " + e.getMessage()); // saved by an older version
      }
    }
    return filter;
  }
}
