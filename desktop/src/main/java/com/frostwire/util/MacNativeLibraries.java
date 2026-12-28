/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Arrays;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Keeps the native libraries of FlatLaf and SQLite in the settings folder on macOS.
 *
 * <p>Both unpack their library to a new temporary file at every start, and macOS takes long to load
 * a library file it has not seen: 0.5 to 1.1 seconds each on a fast Mac. FlatLaf's froze the splash
 * window for 5 seconds on another (Icebase #7551a70ebb82). A file that stays is slow only once.
 */
public final class MacNativeLibraries {
  private static final Logger LOG = Logger.getLogger(MacNativeLibraries.class);

  static final String FLATLAF_PATH = "flatlaf.nativeLibraryPath";
  static final String SQLITE_PATH = "org.sqlite.lib.path";

  private MacNativeLibraries() {}

  /**
   * Loads both libraries on the calling thread, from the files of the last start if they are still
   * right, and tells FlatLaf and SQLite where they are. Call it before either is used and not on
   * the UI thread. Does nothing on other systems.
   *
   * @param settingsFolder FrostWire's settings folder
   */
  public static void loadFrom(File settingsFolder) {
    if (OSUtils.isMacOSX()) {
      loadFrom(settingsFolder, System.getProperty("os.arch"), System::load);
    }
  }

  static void loadFrom(File settingsFolder, String osArch, Consumer<String> loader) {
    if (othersCanWrite(settingsFolder)) {
      return; // a shared portable folder: another account could put its own code there
    }
    boolean arm = "aarch64".equals(osArch);
    // one folder for each: the same settings can be used by an Intel FrostWire under Rosetta
    File folder = new File(settingsFolder, "native/" + (arm ? "arm64" : "x86_64"));
    load(
        "/com/formdev/flatlaf/natives/libflatlaf-macos-" + (arm ? "arm64" : "x86_64") + ".dylib",
        folder,
        FLATLAF_PATH,
        loader);
    load(
        "/org/sqlite/native/Mac/" + (arm ? "aarch64" : "x86_64") + "/libsqlitejdbc.dylib",
        folder,
        SQLITE_PATH,
        loader);
  }

  /**
   * Sets the property only for a file that loads: FlatLaf does without its library if that file
   * fails. Without the property, each unpacks its library to a temporary file as it always did.
   */
  static void load(String resource, File folder, String pathProperty, Consumer<String> loader) {
    if (System.getProperty(pathProperty) != null) {
      return;
    }
    try (InputStream in = MacNativeLibraries.class.getResourceAsStream(resource)) {
      if (in == null) {
        LOG.warn("No " + resource + " in this build");
        return;
      }
      byte[] library = in.readAllBytes();
      Path file = folder.toPath().resolve(resource.substring(resource.lastIndexOf('/') + 1));
      if (!Files.isRegularFile(file) || !Arrays.equals(library, Files.readAllBytes(file))) {
        replace(file, library);
      }
      loader.accept(file.toAbsolutePath().toString());
      System.setProperty(pathProperty, folder.getAbsolutePath());
    } catch (IOException | UnsatisfiedLinkError e) {
      LOG.warn("Could not load " + resource + " from " + folder, e);
    }
  }

  /** Never in place, and with a name of its own: another FrostWire may be starting too. */
  private static void replace(Path file, byte[] library) throws IOException {
    Files.createDirectories(file.getParent());
    Path tmp = Files.createTempFile(file.getParent(), "library", ".tmp");
    try {
      Files.write(tmp, library);
      WholeFiles.replace(tmp, file);
    } finally {
      Files.deleteIfExists(tmp);
    }
  }

  private static boolean othersCanWrite(File folder) {
    try {
      Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(folder.toPath());
      return permissions.contains(PosixFilePermission.GROUP_WRITE)
          || permissions.contains(PosixFilePermission.OTHERS_WRITE);
    } catch (IOException | UnsupportedOperationException e) {
      return false; // no folder yet, or Windows, where only the tests get here
    }
  }
}
