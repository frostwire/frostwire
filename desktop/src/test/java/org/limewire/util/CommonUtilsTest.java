/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package org.limewire.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.frostwire.util.OSUtils;
import com.limegroup.gnutella.LimeCoreGlue;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class CommonUtilsTest {

  @Test
  void decodeHandlesPlusPercentAndPlainText() {
    assertEquals("hello world", CommonUtils.decode("hello+world"));
    assertEquals("a b/c", CommonUtils.decode("a%20b%2Fc"));
    assertEquals("plain", CommonUtils.decode("plain"));
    assertEquals("", CommonUtils.decode(""));
    assertThrows(IllegalArgumentException.class, () -> CommonUtils.decode("bad%zz"));
  }

  @Test
  void seconds2timeFormatsClockStyle() {
    assertEquals("0:00", CommonUtils.seconds2time(0));
    assertEquals("0:09", CommonUtils.seconds2time(9));
    assertEquals("1:05", CommonUtils.seconds2time(65));
    assertEquals("59:59", CommonUtils.seconds2time(3599));
    assertEquals("1:00:00", CommonUtils.seconds2time(3600));
    assertEquals("1:02:05", CommonUtils.seconds2time(3725));
    assertEquals("1:01:01:01", CommonUtils.seconds2time(90061));
    assertEquals("2:00:00:00", CommonUtils.seconds2time(2 * 86400));
  }

  @Test
  void convertFileNameReplacesIllegalCharacters() {
    assertEquals("a_b_c", CommonUtils.convertFileName("a/b\nc"));
    assertEquals("tab_here", CommonUtils.convertFileName("tab\there"));
    assertEquals("plain name.mp3", CommonUtils.convertFileName("plain name.mp3"));
    if (OSUtils.isMacOSX()) {
      assertEquals("a_b", CommonUtils.convertFileName("a:b"));
    }
  }

  @Test
  void convertFileNameTruncatesLongNamesKeepingTheExtension() {
    String longName = "x".repeat(400) + ".mp3";
    String converted = CommonUtils.convertFileName(longName);
    assertTrue(converted.getBytes().length <= 180);
    assertTrue(converted.endsWith(".mp3"));
    assertTrue(converted.startsWith("xxxx"));

    String noExtension = CommonUtils.convertFileName("y".repeat(400));
    assertEquals(180, noExtension.length());

    // a huge extension is cut so the base name survives
    String hugeExt = CommonUtils.convertFileName("name." + "e".repeat(300));
    assertTrue(hugeExt.getBytes().length <= 180);
    assertTrue(hugeExt.startsWith("name."));
  }

  @Test
  void directoriesComeFromSystemProperties() {
    assertEquals(new File(System.getProperty("user.home")), CommonUtils.getUserHomeDir());
    assertEquals(new File(System.getProperty("user.dir")), CommonUtils.getCurrentDirectory());
    assertNotNull(CommonUtils.getExecutableDirectory());
    assertFalse(CommonUtils.isPortable());
  }

  @Test
  void resourceStreamsLoadFromTheClasspath() throws IOException {
    try (InputStream in =
        CommonUtils.getResourceStream("org/limewire/util/CommonUtilsTest.class")) {
      assertTrue(in.read() >= 0);
    }
    assertThrows(IOException.class, () -> CommonUtils.getResourceStream("no/such/resource.bin"));
  }

  @Test
  void portableDirectoriesAreReadFromMetaProperties(@TempDir File tmp) {
    File settings = new File(tmp, "settings");
    Properties meta = new Properties();
    for (String os : new String[] {"windows", "mac", "posix"}) {
      meta.setProperty("user.settings.dir." + os, settings.getPath());
    }
    assertNull(CommonUtils.getPortableSettingsDir(new Properties()));
    File resolved = CommonUtils.getPortableSettingsDir(meta);
    if (OSUtils.isWindows() || OSUtils.isMacOSX() || OSUtils.isLinux()) {
      assertEquals(settings, resolved);
      assertTrue(settings.isDirectory(), "the portable directory is created on demand");
    } else {
      assertNull(resolved);
    }
  }

  @Test
  void theDefaultSettingsFolderIsClosedToOtherAccounts(@TempDir File tmp) throws IOException {
    File existing = folder(tmp, "existing", "rwxr-xr-x");
    assertEquals(existing, CommonUtils.openSettingsDir(existing, existing));
    assertEquals("rwx------", permissions(existing));

    File fresh = new File(tmp, "fresh");
    CommonUtils.openSettingsDir(fresh, fresh);
    assertEquals("rwx------", permissions(fresh));
  }

  /** In a process of its own, because the settings folder can be set only once in each. */
  @Test
  void startingClosesTheSettingsFolderInTheHome(@TempDir File home) throws Exception {
    folder(home, "probe", "rwx------");
    File log = new File(home, "log.txt");
    Process start =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Duser.home=" + home,
                "-Djava.awt.headless=true",
                "-cp",
                System.getProperty("java.class.path"),
                Start.class.getName())
            .directory(home)
            .redirectErrorStream(true)
            .redirectOutput(log)
            .start();
    try {
      assertTrue(start.waitFor(60, TimeUnit.SECONDS));
    } finally {
      start.destroyForcibly();
    }
    String output = Files.readString(log.toPath());
    assertEquals(0, start.exitValue(), output);
    File settings = new File(output.strip().lines().reduce((a, b) -> b).orElseThrow());
    assertTrue(settings.toPath().startsWith(home.toPath()), output);
    assertEquals("rwx------", permissions(settings));
  }

  /** What FrostWire does first when it starts. */
  static final class Start {
    public static void main(String[] args) {
      LimeCoreGlue.preinstall();
      System.out.println(CommonUtils.getUserSettingsDir());
    }
  }

  @Test
  void aPortableSettingsFolderThatExistsKeepsItsPermissions(@TempDir File tmp) throws IOException {
    File portable = folder(tmp, "portable", "rwxr-xr-x");
    assertEquals(portable, CommonUtils.getPortableSettingsDir(portableMeta(portable)));
    CommonUtils.openSettingsDir(portable, new File(tmp, "default"));
    assertEquals("rwxr-xr-x", permissions(portable));
  }

  @Test
  void aNewPortableSettingsFolderIsClosedToOtherAccounts(@TempDir File tmp) throws IOException {
    folder(tmp, "probe", "rwx------");
    File portable = new File(tmp, "portable");
    assertEquals(portable, CommonUtils.getPortableSettingsDir(portableMeta(portable)));
    assertEquals("rwx------", permissions(portable));
  }

  @Test
  void aFolderWhosePermissionsCannotBeChangedIsNoError(@TempDir File tmp) {
    assertDoesNotThrow(() -> CommonUtils.closeToOtherAccounts(new File(tmp, "missing")));
  }

  private static Properties portableMeta(File settings) {
    Properties meta = new Properties();
    for (String os : new String[] {"windows", "mac", "posix"}) {
      meta.setProperty("user.settings.dir." + os, settings.getPath());
    }
    return meta;
  }

  /** Makes a folder with these permissions, or skips the test where there are none. */
  private static File folder(File parent, String name, String permissions) throws IOException {
    assumeTrue(Files.getFileStore(parent.toPath()).supportsFileAttributeView("posix"));
    Path folder = Files.createDirectory(parent.toPath().resolve(name));
    Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString(permissions));
    return folder.toFile();
  }

  private static String permissions(File file) throws IOException {
    return PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath()));
  }
}
