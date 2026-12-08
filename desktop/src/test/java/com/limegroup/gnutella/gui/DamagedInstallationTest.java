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

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 6 Icebase reports of a ClassFormatError five seconds after start on one Windows machine
 * (#a33293143f1e, frostwire/frostwire#1541): a damaged jar, not a bug in our classes. Users get a
 * plain instruction to download FrostWire again.
 */
class DamagedInstallationTest {

  @Test
  void aMalformedClassMeansADamagedInstallation() {
    assertTrue(DamagedInstallation.isDamaged(new ClassFormatError("Truncated class file")));
  }

  @Test
  void aMissingClassOfFrostWireItselfMeansADamagedInstallation() {
    assertTrue(
        DamagedInstallation.isDamaged(new NoClassDefFoundError("com/limegroup/gnutella/gui/I18n")));
    assertTrue(
        DamagedInstallation.isDamaged(new NoClassDefFoundError("com/frostwire/util/UrlUtils")));
    assertTrue(
        DamagedInstallation.isDamaged(new NoClassDefFoundError("org/limewire/util/OSUtils")));
    assertTrue(
        DamagedInstallation.isDamaged(
            new ExceptionInInitializerError(
                new NoClassDefFoundError("com/limegroup/gnutella/gui/I18n"))));
  }

  /** Icebase #69e248a3e3ca: a public runtime class gone 7 s after start is a damaged runtime. */
  @Test
  void aMissingPublicClassOfTheBundledRuntimeMeansADamagedInstallation() {
    assertTrue(
        DamagedInstallation.isDamaged(
            new NoClassDefFoundError("java/awt/GraphicsEnvironment$LocalGE")));
    assertTrue(DamagedInstallation.isDamaged(new NoClassDefFoundError("javax/swing/JFrame")));
    assertFalse(
        DamagedInstallation.isDamaged(new NoClassDefFoundError("java.awt.GraphicsEnvironment")),
        "a dotted name is the 'Could not initialize class' kind");
  }

  @Test
  void theNativeDialogFallbackIsBuiltPerSystemWithoutAShell() {
    java.util.List<String> windows =
        DamagedInstallation.nativeDialogCommand("Windows 11", "Title", "Text");
    assertEquals("powershell", windows.get(0));
    assertFalse(
        String.join(" ", windows).contains("Text"), "the text goes through the environment");
    java.util.List<String> mac =
        DamagedInstallation.nativeDialogCommand("Mac OS X", "Title", "Text");
    assertEquals("osascript", mac.get(0));
    assertEquals("Text", mac.get(mac.size() - 2));
    java.util.List<String> linux =
        DamagedInstallation.nativeDialogCommand("Linux", "Title", "Text");
    assertEquals("zenity", linux.get(0));
    assertTrue(linux.contains("--text=Text"));
    assertTrue(DamagedInstallation.nativeDialogCommand("Plan 9", "Title", "Text").isEmpty());
    assertTrue(DamagedInstallation.nativeDialogCommand(null, "Title", "Text").isEmpty());
  }

  @Test
  void aMissingJdkClassOrAFailedInitializerIsNotCalledDamage() {
    assertFalse(DamagedInstallation.isDamaged(new NoClassDefFoundError("sun/nio/ch/Net")));
    assertFalse(
        DamagedInstallation.isDamaged(
            new NoClassDefFoundError(
                "Could not initialize class com.limegroup.gnutella.gui.I18n")));
    assertFalse(DamagedInstallation.isDamaged(new NoClassDefFoundError()));
  }

  @Test
  void aDamagedClassBehindOtherErrorsIsStillFound() {
    Throwable wrapped =
        new ExceptionInInitializerError(
            new RuntimeException("startup", new ClassFormatError("Truncated class file")));
    // ExceptionInInitializerError's cause is its exception: the chain is followed
    assertTrue(DamagedInstallation.isDamaged(wrapped));
  }

  @Test
  void otherProblemsAreNotCalledDamage() {
    assertFalse(DamagedInstallation.isDamaged(new NullPointerException()));
    assertFalse(DamagedInstallation.isDamaged(new NoClassDefFoundError("com/foo/Bar")));
    assertFalse(DamagedInstallation.isDamaged(new UnsupportedClassVersionError("too new")));
    assertFalse(DamagedInstallation.isDamaged(null));
  }

  @Test
  void aCauseLoopDoesNotHangTheCheck() {
    RuntimeException a = new RuntimeException("a");
    RuntimeException b = new RuntimeException("b", a);
    a.initCause(b);

    assertFalse(DamagedInstallation.isDamaged(a));
  }

  @Test
  void theMessageSaysWhatToDoAndWhere() {
    String message = DamagedInstallation.message();

    assertTrue(message.contains(DamagedInstallation.DOWNLOAD_URL), message);
    assertTrue(message.toLowerCase().contains("download frostwire again"), message);
    assertFalse(message.contains("Exception") || message.contains("\tat "), "no stack trace");
  }

  @Test
  void theReportNamesTheClassTheJvmRejectedButNothingElse() {
    assertEquals(
        "com.frostwire.util.UrlUtils",
        CrashReportSpooler.missingClass(
            new ClassFormatError(
                "Incompatible magic value 1234 in class file com/frostwire/util/UrlUtils")));
    assertEquals(
        "com.foo.Bar$Inner",
        CrashReportSpooler.missingClass(
            new ClassFormatError("Extra bytes at the end of class file com/foo/Bar$Inner")));
    assertNull(CrashReportSpooler.missingClass(new ClassFormatError("Truncated class file")));
    assertNull(CrashReportSpooler.missingClass(new ClassFormatError()));
    assertNull(
        CrashReportSpooler.missingClass(
            new ClassFormatError("in class file /Users/someone/secret path")));
  }

  private static Throwable blockedFontManager() {
    return new RuntimeException(
        "Unable to load theme at startup",
        new ExceptionInInitializerError(
            new UnsatisfiedLinkError(
                "C:\\FrostWire 7\\jre\\bin\\fontmanager.dll: An Application Control policy has blocked this file")));
  }

  /** Icebase #662ab45d2a7e, frostwire/frostwire#1620. */
  @Test
  void aRuntimeFileWindowsBlockedIsFoundBehindOtherErrors() {
    assertTrue(DamagedInstallation.isBlockedByApplicationControl(blockedFontManager()));
    assertEquals(
        "C:\\FrostWire 7\\jre\\bin\\fontmanager.dll",
        DamagedInstallation.blockedFile(blockedFontManager()));
    assertFalse(
        DamagedInstallation.isDamaged(blockedFontManager()),
        "the files are not damaged: reinstalling does not help");
  }

  @Test
  void otherLinkErrorsAreNotCalledBlocked() {
    assertFalse(
        DamagedInstallation.isBlockedByApplicationControl(
            new UnsatisfiedLinkError("no jlibtorrent in java.library.path")));
    assertFalse(DamagedInstallation.isBlockedByApplicationControl(null));
  }

  @Test
  void theBlockedMessageNamesTheFileAndWhatToDo() {
    String message =
        DamagedInstallation.blockedMessage("C:\\FrostWire 7\\jre\\bin\\fontmanager.dll");

    assertTrue(message.contains("fontmanager.dll"), message);
    assertTrue(message.contains("Smart App Control"), message);
    assertFalse(message.contains("download FrostWire again"), "a reinstall does not help here");
  }

  @Test
  void clearSharedArchiveDeletesArchiveFromJvmFlag(@TempDir Path tempDir) throws Exception {
    Path archive = tempDir.resolve("frostwire.jsa");
    Files.writeString(archive, "stale cds bytes");

    assertTrue(
        DamagedInstallation.clearSharedArchive(
            List.of("-Xmx512m", "-XX:SharedArchiveFile=" + archive), "Linux", null, null));
    assertFalse(Files.exists(archive), "stale frostwire.jsa must be deleted");
  }

  @Test
  void clearSharedArchiveDeletesQuotedAndPlatformFallbackPaths(@TempDir Path tempDir)
      throws Exception {
    Path quoted = tempDir.resolve("quoted").resolve("FrostWire.JSA");
    Files.createDirectories(quoted.getParent());
    Files.writeString(quoted, "quoted");

    Path winFallback = tempDir.resolve("winLocalApp").resolve("FrostWire").resolve("frostwire.jsa");
    Files.createDirectories(winFallback.getParent());
    Files.writeString(winFallback, "win");

    assertTrue(
        DamagedInstallation.clearSharedArchive(
            List.of("-XX:SharedArchiveFile=\"" + quoted + "\""),
            "Windows 11",
            tempDir.resolve("winLocalApp").toString(),
            tempDir.toString()));
    assertFalse(Files.exists(quoted), "quoted -XX:SharedArchiveFile target must be deleted");
    assertFalse(Files.exists(winFallback), "Windows fallback frostwire.jsa must be deleted");

    Path macFallback =
        tempDir
            .resolve("macHome")
            .resolve("Library")
            .resolve("Caches")
            .resolve("FrostWire")
            .resolve("frostwire.jsa");
    Files.createDirectories(macFallback.getParent());
    Files.writeString(macFallback, "mac");

    assertTrue(
        DamagedInstallation.clearSharedArchive(
            List.of(), "Mac OS X", null, tempDir.resolve("macHome").toString()));
    assertFalse(Files.exists(macFallback), "macOS fallback frostwire.jsa must be deleted");
  }

  @Test
  void clearSharedArchiveRefusesUnrelatedFilesAndDirectories(@TempDir Path tempDir)
      throws Exception {
    Path unrelated = tempDir.resolve("other.jsa");
    Files.writeString(unrelated, "keep me");

    Path dirNamedJsa = tempDir.resolve("dir").resolve("frostwire.jsa");
    Files.createDirectories(dirNamedJsa);

    assertFalse(
        DamagedInstallation.clearSharedArchive(
            List.of(
                "-XX:SharedArchiveFile=" + unrelated,
                "-XX:SharedArchiveFile=" + dirNamedJsa,
                "-XX:SharedArchiveFile=\0invalid"),
            "Linux",
            null,
            null));
    assertTrue(Files.exists(unrelated), "unrelated archive name must not be deleted");
    assertTrue(Files.isDirectory(dirNamedJsa), "directory named frostwire.jsa must not be deleted");
  }

  @Test
  void clearSharedArchiveRefusesSymlinks(@TempDir Path tempDir) throws Exception {
    Path target = tempDir.resolve("real-target.txt");
    Files.writeString(target, "do not follow symlink");
    Path symlink = tempDir.resolve("sym").resolve("frostwire.jsa");
    Files.createDirectories(symlink.getParent());
    try {
      Files.createSymbolicLink(symlink, target);
    } catch (IOException | UnsupportedOperationException unsupported) {
      assumeTrue(false, "symlinks require elevated privileges on this OS: " + unsupported);
    }

    assertFalse(
        DamagedInstallation.clearSharedArchive(
            List.of("-XX:SharedArchiveFile=" + symlink), "Linux", null, null));
    assertTrue(Files.exists(target), "symlink target must not be deleted");
    assertTrue(Files.isSymbolicLink(symlink), "symlink itself must not be deleted");
  }

  @Test
  void clearSharedArchiveHandlesTwoArchiveFlagsSingleQuotesNullsAndDedup(@TempDir Path tempDir)
      throws Exception {
    Path unixTop = tempDir.resolve("unix-top").resolve("frostwire.jsa");
    Files.createDirectories(unixTop.getParent());
    Files.writeString(unixTop, "unix");
    assertTrue(
        DamagedInstallation.clearSharedArchive(
            List.of("-XX:SharedArchiveFile=/opt/jre/classes.jsa:" + unixTop), "Linux", null, null));
    assertFalse(Files.exists(unixTop), "top archive in Unix base:top flag must be deleted");

    Path winTop = tempDir.resolve("win-top").resolve("frostwire.jsa");
    Files.createDirectories(winTop.getParent());
    Files.writeString(winTop, "win");
    assertTrue(
        DamagedInstallation.clearSharedArchive(
            List.of("-XX:SharedArchiveFile=C:\\jre\\classes.jsa;" + winTop),
            "Windows 11",
            null,
            null));
    assertFalse(Files.exists(winTop), "top archive in Windows base;top flag must be deleted");

    Path singleQuoted = tempDir.resolve("single").resolve("frostwire.jsa");
    Files.createDirectories(singleQuoted.getParent());
    Files.writeString(singleQuoted, "single");
    assertTrue(
        DamagedInstallation.clearSharedArchive(
            List.of("-XX:SharedArchiveFile='" + singleQuoted + "'"), "Linux", null, null));
    assertFalse(Files.exists(singleQuoted), "single-quoted archive path must be deleted");

    // Deduplication and ordering when JVM flag matches platform path or repeats.
    Path macPath =
        tempDir
            .resolve("home")
            .resolve("Library")
            .resolve("Caches")
            .resolve("FrostWire")
            .resolve("frostwire.jsa");
    List<Path> candidates =
        DamagedInstallation.sharedArchiveCandidates(
            Arrays.asList(
                null,
                "-XX:SharedArchiveFile=",
                "-XX:SharedArchiveFile=\"\"",
                "-XX:SharedArchiveFile=" + macPath,
                "-XX:SharedArchiveFile=" + macPath),
            "Mac OS X",
            "   ",
            tempDir.resolve("home").toString());
    assertEquals(List.of(macPath), candidates);

    // Absent files, nulls, root path (null fileName), and blank env vars never throw.
    assertFalse(DamagedInstallation.clearSharedArchive(null, null, null, null));
    assertFalse(DamagedInstallation.clearSharedArchive(List.of(), "Mac OS X", "", "  "));
    assertFalse(DamagedInstallation.deleteSharedArchive(null));
    assertFalse(DamagedInstallation.deleteSharedArchive(Path.of("/")));
    assertFalse(DamagedInstallation.deleteSharedArchive(tempDir.resolve("frostwire.jsa")));
  }
}
