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

import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.swing.JOptionPane;

/**
 * What FrostWire says when its own files cannot be read: a plain instruction to download and
 * install it again, instead of a stack trace. A class the JVM rejects as malformed (a
 * ClassFormatError), or a jar it cannot read (a ZipError), is not a bug in FrostWire's code: the
 * bytes on disk are not the ones we shipped (an interrupted install or update, a disk error, a
 * security product that rewrote or locked the file). Icebase #a33293143f1e,
 * frostwire/frostwire#1541.
 *
 * <p>Uses nothing of FrostWire's own, only the JDK: the files that would load it may be the damaged
 * ones.
 */
public final class DamagedInstallation {
  static final String DOWNLOAD_URL = "https://www.frostwire.com/download";
  static final String SHARED_ARCHIVE_NAME = "frostwire.jsa";
  private static final String SHARED_ARCHIVE_OPTION = "-XX:SharedArchiveFile=";

  private DamagedInstallation() {}

  /** Whether the problem, or something it was caused by, says FrostWire's files are damaged. */
  public static boolean isDamaged(Throwable problem) {
    for (int depth = 0; problem != null && depth < 8; depth++) {
      if (isMalformedClass(problem) || isZipError(problem) || isMissingOwnClass(problem)) {
        return true;
      }
      problem = problem.getCause();
    }
    return false;
  }

  /** What Windows says when an Application Control policy refuses to load a DLL. */
  private static final String BLOCKED_PHRASE =
      "an application control policy has blocked this file";

  /**
   * Whether Windows refused to load one of the runtime's files because of an Application Control
   * policy (Smart App Control, Windows Defender Application Control, AppLocker): an error whose
   * message says so, anywhere in the cause chain (Icebase #662ab45d2a7e: fontmanager.dll,
   * frostwire/frostwire#1620). The files are not damaged and reinstalling does not help.
   */
  public static boolean isBlockedByApplicationControl(Throwable problem) {
    return blockedFile(problem) != null;
  }

  /** The file the blocked-by-policy error names, "" when it names none, null when not blocked. */
  static String blockedFile(Throwable problem) {
    for (int depth = 0; problem != null && depth < 8; depth++) {
      String message = problem.getMessage();
      if (message != null) {
        int at = message.toLowerCase(Locale.ROOT).indexOf(BLOCKED_PHRASE);
        if (at >= 0) {
          String file = message.substring(0, at).trim();
          return file.endsWith(":") ? file.substring(0, file.length() - 1).trim() : file;
        }
      }
      problem = problem.getCause();
    }
    return null;
  }

  /**
   * A ClassFormatError, but not its subclass UnsupportedClassVersionError: that one means a Java
   * too old for the class, which reinstalling FrostWire would not fix.
   */
  private static boolean isMalformedClass(Throwable problem) {
    return problem instanceof ClassFormatError
        && !(problem instanceof UnsupportedClassVersionError);
  }

  /**
   * A NoClassDefFoundError for one of FrostWire's own classes, which the JVM cannot find or read in
   * the jar it loaded the rest from (Icebase #a7f2ecbc9597: {@code com/limegroup/gnutella/gui/I18n}
   * missing 13 s after start, frostwire/frostwire#1541). The JDK's own classes are not ours to
   * blame, and "Could not initialize class X" means X's static initializer failed once, which can
   * be a bug in it, not damage.
   */
  private static boolean isMissingOwnClass(Throwable problem) {
    if (!(problem instanceof NoClassDefFoundError)) {
      return false;
    }
    String message = problem.getMessage();
    if (message == null) {
      return false;
    }
    return message.startsWith("com/limegroup/")
        || message.startsWith("com/frostwire/")
        || message.startsWith("org/limewire/")
        || isMissingRuntimeClass(message);
  }

  /**
   * A class of the bundled Java runtime's public packages that cannot be found at all: a runtime
   * that ships a class cannot lose it unless its files are damaged (Icebase #69e248a3e3ca:
   * java/awt/GraphicsEnvironment$LocalGE missing 7 s after start, frostwire/frostwire#1541). The
   * internal packages (sun/, jdk/) stay out: their classes come and go between JDK builds.
   */
  private static boolean isMissingRuntimeClass(String message) {
    return message.startsWith("java/") || message.startsWith("javax/");
  }

  /** ZipError is deprecated for removal: named, not referenced, so it compiles on any JDK. */
  private static boolean isZipError(Throwable problem) {
    return problem instanceof Error
        && "java.util.zip.ZipError".equals(problem.getClass().getName());
  }

  /** The message for a runtime file Windows blocked: what happened, which file, what to do. */
  static String blockedMessage(String file) {
    return tr("Windows blocked a file FrostWire needs, so it can't start.")
        + (file == null || file.isEmpty() ? "" : "\n\n" + file)
        + "\n\n"
        + tr(
            "An Application Control policy on this computer (Smart App Control, Windows Defender Application Control or AppLocker) refused to load it. FrostWire's files are not damaged.")
        + "\n\n"
        + tr(
            "To fix it, turn off Smart App Control (Windows Security > App & browser control > Smart App Control settings), or ask the administrator of this computer to allow FrostWire's program folder, then start FrostWire again.");
  }

  /** The plain message users see, in the user's language when the translations can be read. */
  static String message() {
    return tr(
            "FrostWire's files are damaged, so it can't start. This can happen when an installation or an update was interrupted, or when a security program changed the files.")
        + "\n\n"
        + tr(
            "Please download FrostWire again from the address below and install it, even if FrostWire is already installed. Your settings are kept in your user folder, not in FrostWire's program folder.")
        + "\n\n"
        + DOWNLOAD_URL;
  }

  /**
   * The text in the user's language, or as written (English) when I18n or its translations cannot
   * be loaded: they live in the jar that may be the damaged one. Named {@code tr} so the string
   * extraction and the translations completeness test see its literals.
   */
  private static String tr(String english) {
    try {
      String text = I18n.tr(english);
      return text == null || text.isBlank() ? english : text;
    } catch (Throwable unreadable) {
      return english;
    }
  }

  /**
   * Removes the per-user AppCDS archive ({@code frostwire.jsa}) on a best-effort basis so the next
   * launch rebuilds it cleanly.
   *
   * <p>The desktop launchers pass {@code -XX:SharedArchiveFile=<per-user>/frostwire.jsa} with
   * {@code -XX:+AutoCreateSharedArchive} (Windows {@code %LOCALAPPDATA%\FrostWire}, macOS {@code
   * ~/Library/Caches/FrostWire}). Because that archive lives in the user profile, it survives a
   * reinstall, and HotSpot validates it by jar size and timestamp rather than content hash. On
   * macOS and Linux an active mapping unlinks immediately; on Windows, deletion succeeds when the
   * corrupt archive failed to map and is skipped silently if the running JVM still holds the file
   * mapped. Never throws.
   */
  public static void clearSharedArchive() {
    clearSharedArchive(
        jvmInputArguments(),
        System.getProperty("os.name", ""),
        System.getenv("LOCALAPPDATA"),
        System.getProperty("user.home", ""));
  }

  /**
   * Deletes any regular {@code frostwire.jsa} files found among the JVM arguments or the platform's
   * standard launcher cache location. Never throws.
   *
   * @param jvmArgs JVM input arguments (may be null)
   * @param osName value of {@code os.name} (may be null)
   * @param localAppData value of {@code LOCALAPPDATA} on Windows (may be null)
   * @param userHome value of {@code user.home} (may be null)
   * @return {@code true} if at least one regular {@code frostwire.jsa} file was deleted
   */
  static boolean clearSharedArchive(
      List<String> jvmArgs, String osName, String localAppData, String userHome) {
    boolean deleted = false;
    for (Path candidate : sharedArchiveCandidates(jvmArgs, osName, localAppData, userHome)) {
      if (deleteSharedArchive(candidate)) {
        deleted = true;
      }
    }
    return deleted;
  }

  /**
   * Returns deduplicated candidate paths for {@code frostwire.jsa}: any matching path(s) passed via
   * {@code -XX:SharedArchiveFile=} (including two-archive {@code base:top} / {@code base;top}
   * values) followed by the platform's standard Windows or macOS launcher cache path. Paths whose
   * file name is not {@code frostwire.jsa} are ignored so unrelated archives are never touched.
   */
  static List<Path> sharedArchiveCandidates(
      List<String> jvmArgs, String osName, String localAppData, String userHome) {
    Set<Path> candidates = new LinkedHashSet<>();
    String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
    boolean windows = os.contains("win");
    String pathSep = windows ? ";" : ":";
    if (jvmArgs != null) {
      for (String arg : jvmArgs) {
        if (arg == null || !arg.startsWith(SHARED_ARCHIVE_OPTION)) {
          continue;
        }
        String raw = stripQuotes(arg.substring(SHARED_ARCHIVE_OPTION.length()).trim());
        for (String part : raw.split(pathSep, -1)) {
          Path parsed = toPathOrNull(stripQuotes(part.trim()));
          if (hasSharedArchiveName(parsed)) {
            candidates.add(parsed);
          }
        }
      }
    }
    if (windows && localAppData != null && !localAppData.isBlank()) {
      Path winPath = toPathOrNull(localAppData, "FrostWire", SHARED_ARCHIVE_NAME);
      if (winPath != null) {
        candidates.add(winPath);
      }
    } else if (os.contains("mac") && userHome != null && !userHome.isBlank()) {
      Path macPath = toPathOrNull(userHome, "Library", "Caches", "FrostWire", SHARED_ARCHIVE_NAME);
      if (macPath != null) {
        candidates.add(macPath);
      }
    }
    return List.copyOf(candidates);
  }

  /**
   * Deletes {@code path} only if it is an existing regular file (not a directory or symlink) named
   * {@code frostwire.jsa}. Never throws.
   */
  static boolean deleteSharedArchive(Path path) {
    if (!hasSharedArchiveName(path)) {
      return false;
    }
    try {
      if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
        return false;
      }
      return Files.deleteIfExists(path);
    } catch (Throwable ignored) {
      return false;
    }
  }

  private static List<String> jvmInputArguments() {
    try {
      return ManagementFactory.getRuntimeMXBean().getInputArguments();
    } catch (Throwable unavailable) {
      return List.of();
    }
  }

  private static String stripQuotes(String value) {
    if (value.length() >= 2
        && ((value.startsWith("\"") && value.endsWith("\""))
            || (value.startsWith("'") && value.endsWith("'")))) {
      return value.substring(1, value.length() - 1).trim();
    }
    return value;
  }

  private static Path toPathOrNull(String first, String... more) {
    if (first == null || first.isBlank()) {
      return null;
    }
    try {
      return Path.of(first, more);
    } catch (InvalidPathException ignored) {
      return null;
    }
  }

  private static boolean hasSharedArchiveName(Path path) {
    if (path == null) {
      return false;
    }
    Path fileName = path.getFileName();
    return fileName != null && SHARED_ARCHIVE_NAME.equalsIgnoreCase(fileName.toString());
  }

  /**
   * Shows the message with a button that opens the download page, after clearing any stale {@code
   * frostwire.jsa} archive. Never throws and does nothing without a display.
   */
  public static void show() {
    show(null);
  }

  /**
   * Like {@link #show()}, but says what Windows blocked when {@code problem} is that (a blocked
   * runtime DLL, frostwire/frostwire#1620); otherwise clears {@code frostwire.jsa} and shows the
   * damaged-installation message.
   */
  public static void show(Throwable problem) {
    final String blocked = blockedFile(problem);
    if (blocked == null) {
      clearSharedArchive();
    }
    final String text = blocked != null ? blockedMessage(blocked) : message();
    System.err.println(text);
    if (blocked != null) {
      // fontmanager.dll is typically the blocked file, and Swing cannot draw text without it
      showNatively(text);
      return;
    }
    try {
      if (GraphicsEnvironment.isHeadless()) {
        return;
      }
    } catch (Throwable awtIsBroken) {
      // The damaged files may be AWT's own: go straight to the system's dialog.
      showNatively(text);
      return;
    }
    try {
      Object[] options = {tr("Download FrostWire"), tr("Close")};
      int choice =
          JOptionPane.showOptionDialog(
              null,
              text,
              tr("FrostWire can't start"),
              JOptionPane.DEFAULT_OPTION,
              JOptionPane.ERROR_MESSAGE,
              null,
              options,
              options[0]);
      if (choice == 0 && Desktop.isDesktopSupported()) {
        Desktop.getDesktop().browse(new URI(DOWNLOAD_URL));
      }
    } catch (Throwable swingFailed) {
      // Swing could not show it (a damaged runtime): ask the operating system instead.
      showNatively(text);
    }
  }

  /**
   * The same message in the operating system's own dialog, run as a separate process because the
   * runtime that would draw it is the damaged one. Never throws; the message is on stderr anyway.
   */
  private static void showNatively(String text) {
    try {
      String title = tr("FrostWire can't start");
      List<String> command = nativeDialogCommand(System.getProperty("os.name", ""), title, text);
      if (!command.isEmpty()) {
        ProcessBuilder dialog = new ProcessBuilder(command).redirectErrorStream(true);
        // The Windows script reads its text from the environment, so no quoting is involved.
        dialog.environment().put("FW_DIALOG_TEXT", text);
        dialog.environment().put("FW_DIALOG_TITLE", title);
        dialog.start();
      }
    } catch (Throwable ignored) {
      // Nothing else can be done.
    }
  }

  /**
   * The command that shows {@code text} in a native dialog for {@code osName}; empty on a system
   * without a known one. Arguments, never a shell line: the text is not parsed by a shell.
   */
  static List<String> nativeDialogCommand(String osName, String title, String text) {
    String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
    if (os.contains("win")) {
      String script =
          "Add-Type -AssemblyName PresentationFramework; "
              + "[System.Windows.MessageBox]::Show($env:FW_DIALOG_TEXT, $env:FW_DIALOG_TITLE) | Out-Null";
      return List.of("powershell", "-NoProfile", "-NonInteractive", "-Command", script);
    }
    if (os.contains("mac")) {
      return List.of(
          "osascript",
          "-e",
          "on run argv",
          "-e",
          "display dialog (item 1 of argv) with title (item 2 of argv) buttons {\"OK\"} "
              + "default button 1 with icon stop",
          "-e",
          "end run",
          text,
          title);
    }
    if (os.contains("linux") || os.contains("nix") || os.contains("bsd")) {
      return List.of("zenity", "--error", "--title=" + title, "--text=" + text);
    }
    return List.of();
  }
}
