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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.frostwire.jlibtorrent.swig.address;
import com.frostwire.jlibtorrent.swig.error_code;
import com.frostwire.jlibtorrent.swig.ip_filter;
import com.frostwire.mcp.desktop.EngineContext;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.limewire.util.CommonUtils;

/** Importing a second block list erased the ranges of the first one from ip_filter.db. */
class SavedIPFilterTest {
  private static final IPRange A = new IPRange("list A", "10.0.0.1", "10.0.0.9");
  private static final IPRange B = new IPRange("list B", "192.0.2.0", "192.0.2.255");
  private static final IPRange C = new IPRange("list C", "2001:db8::1", "2001:db8::ff");
  private static final String ACCENTS = "Telefónica 日本 \uD83D\uDE00";

  @TempDir Path home;
  private String originalHome;
  private EngineContext engine;
  private File file;

  @BeforeEach
  void useATemporarySettingsFolder() throws IOException {
    originalHome = System.getProperty("user.home");
    System.setProperty("user.home", home.toString());
    File settings = CommonUtils.getUserSettingsDir();
    if (!settings.toPath().startsWith(home)) {
      System.setProperty("user.home", originalHome);
      assumeTrue(false, "the settings folder is fixed for this JVM: " + settings);
    }
    Files.createDirectories(settings.toPath());
    file = new File(settings, "ip_filter.db");
    engine = EngineContext.install(home.resolve("engine").toFile());
  }

  @AfterEach
  void restoreTheHomeFolder() {
    if (engine != null) {
      engine.close();
    }
    System.setProperty("user.home", originalHome);
  }

  @Test
  void aSecondListKeepsTheFirstOne() throws IOException {
    assertEquals(List.of(), SavedIPFilter.load(), "no file yet");

    assertEquals(1, SavedIPFilter.add(List.of(A)).size());
    assertEquals(2, SavedIPFilter.add(List.of(B, C)).size());

    assertEquals(List.of("list A", "list B", "list C"), descriptions(SavedIPFilter.load()));
    SavedIPFilter.blockAll(); // without a session there is nothing to tell
  }

  @Test
  void aRangeIsSavedOnceHoweverItsAddressIsWritten() throws IOException {
    SavedIPFilter.add(List.of(A, C));
    long size = file.length();

    IPRange sameAsC = new IPRange("again", "2001:0db8:0:0:0:0:0:1", "2001:DB8::FF");
    assertEquals(List.of(), SavedIPFilter.add(List.of(A, sameAsC)));

    assertEquals(size, file.length());
  }

  /** On Linux an address with leading zeros is none. */
  @Test
  void paddedAddressesAreRead() throws IOException {
    SavedIPFilter.add(List.of(new IPRange("padded", "010.000.000.001", "010.000.000.009"), A));

    assertEquals(List.of("padded"), descriptions(SavedIPFilter.load()));
    assertEquals("100.0.20.0", IPFilterRangeValidator.withoutLeadingZeros("100.000.020.00"));
    assertEquals("2001:0db8::01", IPFilterRangeValidator.withoutLeadingZeros("2001:0db8::01"));
  }

  @Test
  void whatIsNoRangeIsLeftOut() throws IOException {
    SavedIPFilter.add(
        List.of(
            new IPRange("a name", "localhost", "localhost"),
            new IPRange("backwards", "10.0.0.9", "10.0.0.1"),
            new IPRange("mixed", "10.0.0.1", "2001:db8::1"),
            B));

    assertEquals(List.of("list B"), descriptions(SavedIPFilter.load()));
    List<IPRange> none = List.of(new IPRange("a name", "localhost", "localhost"));
    assertThrows(IllegalArgumentException.class, () -> SavedIPFilter.add(none));
  }

  @Test
  void aRangeIsEditedInItsPlaceAndRemoved() throws IOException {
    SavedIPFilter.add(List.of(A, B, C));
    IPRange edited = new IPRange("B, corrected", "192.0.2.0", "192.0.2.127");

    SavedIPFilter.edit(B, edited);
    assertEquals(List.of("list A", "B, corrected", "list C"), descriptions(SavedIPFilter.load()));
    assertEquals("192.0.2.127", SavedIPFilter.load().get(1).endAddress());

    SavedIPFilter.remove(A);
    SavedIPFilter.remove(C);
    assertEquals(List.of(edited), SavedIPFilter.load());

    SavedIPFilter.edit(B, B);
    assertEquals(List.of(edited, B), SavedIPFilter.load(), "one that was not saved is added");
    assertThrows(
        IOException.class, () -> SavedIPFilter.edit(B, new IPRange("", "nowhere", "nowhere")));

    SavedIPFilter.clear();
    assertTrue(file.exists());
    assertEquals(0, file.length());
  }

  @Test
  void aNameWithAccentsDoesNotHideWhatComesAfterIt() throws IOException {
    IPRange tooLong = new IPRange("x" + "é".repeat(200), "10.2.0.0", "10.2.0.9");

    SavedIPFilter.add(List.of(new IPRange(ACCENTS, "10.1.0.0", "10.1.0.9"), tooLong, A));

    assertEquals(
        List.of(ACCENTS, "x" + "é".repeat(127), "list A"),
        descriptions(SavedIPFilter.load()),
        "a name has room for 255 bytes");
  }

  @Test
  void aFileFromAnOlderVersionIsReadPastTheAccents() throws IOException {
    ByteArrayOutputStream old = new ByteArrayOutputStream();
    writeAsUpTo723(old, new IPRange(ACCENTS, "10.1.0.0", "10.1.0.9"));
    writeAsUpTo723(old, new IPRange("Québec", "2001:db8::1", "2001:db8::2"));
    writeAsUpTo723(old, A);
    Files.write(file.toPath(), old.toByteArray());

    List<IPRange> loaded = SavedIPFilter.load();

    assertEquals(List.of(ACCENTS, "Québec", "list A"), descriptions(loaded));
    assertEquals("10.0.0.9", loaded.get(2).endAddress());
    SavedIPFilter.add(List.of(B));
    assertEquals(4, SavedIPFilter.load().size());
    assertFalse(new File(file + ".damaged").exists(), "nothing was lost");
  }

  @Test
  void aDamagedFileIsKeptBeforeItIsWritten() throws IOException {
    SavedIPFilter.add(List.of(A, B));
    byte[] whole = Files.readAllBytes(file.toPath());
    byte[] damaged = Arrays.copyOf(whole, whole.length - 3);
    Files.write(file.toPath(), damaged);

    assertEquals(List.of(A), SavedIPFilter.load());
    SavedIPFilter.add(List.of(C));

    assertEquals(2, SavedIPFilter.load().size());
    assertArrayEquals(damaged, Files.readAllBytes(Path.of(file + ".damaged")));
  }

  @Test
  void aFileThatCanNotBeReadIsReported() throws IOException {
    Files.createDirectories(file.toPath().resolve("not a file"));

    assertThrows(IOException.class, SavedIPFilter::load);
    assertThrows(IOException.class, () -> SavedIPFilter.add(List.of(A)));
    assertTrue(file.isDirectory());
  }

  @Test
  void theEngineBlocksBothEndsAndNothingElse() {
    IPRange backwards = new IPRange("saved long ago", "10.9.0.9", "10.9.0.1");

    ip_filter filter = SavedIPFilter.withRules(new ip_filter(), List.of(A, backwards, C));

    for (String blocked : List.of("10.0.0.1", "10.0.0.9", "2001:db8::1", "2001:db8::ff")) {
      assertEquals(ip_filter.access_flags.blocked.swigValue(), access(filter, blocked), blocked);
    }
    for (String allowed : List.of("10.0.0.0", "10.0.0.10", "10.9.0.5", "2001:db8::100")) {
      assertEquals(0, access(filter, allowed), allowed);
    }
  }

  private static long access(ip_filter filter, String text) {
    return filter.access(address.from_string(text, new error_code()));
  }

  private static List<String> descriptions(List<IPRange> ranges) {
    return ranges.stream().map(IPRange::description).toList();
  }

  /** The length was that of the text, not of its bytes. */
  private static void writeAsUpTo723(ByteArrayOutputStream out, IPRange range) throws IOException {
    out.write(range.description().length());
    out.write(range.description().getBytes(StandardCharsets.UTF_8));
    for (String text : List.of(range.startAddress(), range.endAddress())) {
      byte[] bytes = InetAddress.getByName(text).getAddress();
      out.write(bytes.length == 4 ? 4 : 6);
      out.write(bytes);
    }
  }
}
