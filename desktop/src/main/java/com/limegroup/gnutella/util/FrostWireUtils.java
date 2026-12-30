/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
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

package com.limegroup.gnutella.util;

import com.frostwire.util.OSUtils;
import java.io.File;
import java.io.FileInputStream;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import org.apache.commons.io.IOUtils;
import org.limewire.setting.SettingsFactory;
import org.limewire.util.CodeLocation;
import org.limewire.util.CommonUtils;

/** This class handles common utility functions that many classes may want to access. */
public final class FrostWireUtils {
  /** Constant for the current version of FrostWire. */
  private static final String FROSTWIRE_VERSION = "7.2.4";

  /** Build number for the current version, gets reset to 1 on every version bump */
  private static final int BUILD_NUMBER = 344;

  private static final boolean IS_RUNNING_FROM_SOURCE = new File("README.md").exists();

  /** Make sure the constructor can never be called. */
  private FrostWireUtils() {}

  /** Returns the current version number of FrostWire as a string, e.g., "5.2.9". */
  public static String getFrostWireVersion() {
    return FROSTWIRE_VERSION;
  }

  /**
   * Returns the build number of this version, which restarts at 1 on every version bump. The setup
   * wizard compares it with the last build it ran for.
   */
  public static int getBuildNumber() {
    return BUILD_NUMBER;
  }

  /**
   * Returns true when the process was started from a source checkout, detected by a {@code
   * README.md} file existing in the working directory. The name is the accessor of the field {@code
   * IS_RUNNING_FROM_SOURCE}.
   */
  public static boolean isIsRunningFromSource() {
    return IS_RUNNING_FROM_SOURCE;
  }

  /** Returns whether or not failures were encountered in load/save settings on startup. */
  public static boolean hasSettingsLoadSaveFailures() {
    return SettingsFactory.hasLoadSaveFailure();
  }

  /** Clears the flag reported by {@link #hasSettingsLoadSaveFailures()}. */
  public static void resetSettingsLoadSaveFailures() {
    SettingsFactory.resetLoadSaveFailure();
  }

  /**
   * Returns the folder that holds FrostWire.jar. For a windows binary distribution this is also the
   * folder of FrostWire.exe since those files live together.
   */
  public static String getFrostWireJarPath() {
    return CodeLocation.of(FrostWireUtils.class).getParent().toString();
  }

  /** Returns the root folder from which all Saved/Shared/etc.. folders should be placed. */
  public static File getFrostWireRootFolder() {
    String documents = OSUtils.isWindows() ? WindowsDocumentsFolder.path() : null;
    return new File(
        documents == null || documents.isEmpty()
            ? CommonUtils.getUserHomeDir().getPath()
            : documents,
        "FrostWire");
  }

  /**
   * Returns the save directories configured in an old FrostWire 4 installation's {@code
   * frostwire.props}: the general one and the document, application, audio, video and image ones
   * that are set. Returns an empty set when that file does not exist or cannot be read.
   */
  public static Set<File> getFrostWire4SaveDirectories() {
    Set<File> result = new HashSet<>();
    try {
      File settingFile = new File(CommonUtils.getFrostWire4UserSettingsDir(), "frostwire.props");
      Properties props = new Properties();
      FileInputStream fis = new FileInputStream(settingFile);
      props.load(fis);
      IOUtils.closeQuietly(fis);
      if (props.containsKey("DIRECTORY_FOR_SAVING_FILES")) {
        result.add(new File(props.getProperty("DIRECTORY_FOR_SAVING_FILES")));
      }
      String[] types = new String[] {"document", "application", "audio", "video", "image"};
      for (String type : types) {
        String key = "DIRECTORY_FOR_SAVING_" + type + "_FILES";
        if (props.containsKey(key)) {
          result.add(new File(props.getProperty(key)));
        }
      }
    } catch (Exception e) {
      // ignore
    }
    return result;
  }

  /** Returns {@code Music} inside the user's home directory, whether or not it exists. */
  public static File getUserMusicFolder() {
    return new File(CommonUtils.getUserHomeDir(), "Music");
  }

  /**
   * Returns {@code Movies} inside the user's home directory on macOS and {@code Videos} on every
   * other platform, whether or not it exists.
   */
  public static File getUserVideoFolder() {
    return (OSUtils.isMacOSX())
        ? new File(CommonUtils.getUserHomeDir(), "Movies")
        : // Videos dir for macOS
        new File(CommonUtils.getUserHomeDir(), "Videos"); // Videos dir for all other platforms
  }

  /** update the 4 int result array with { MAJOR, MINOR, REVISION, BUILD } */
  public static void getFrostWireVersionBuild(final int[] result) {
    String[] vStrArray = getFrostWireVersion().split("\\.");
    result[0] = Integer.parseInt(vStrArray[0]);
    result[1] = Integer.parseInt(vStrArray[1]);
    result[2] = Integer.parseInt(vStrArray[2]);
    result[3] = getBuildNumber();
  }

  /**
   * Returns the absolute path of the {@code desktop} folder of a source checkout, derived from
   * where the code was loaded from: the parent of the {@code build} folder when run from the
   * command line, or two levels above the classes folder when run from an IDE. Only meaningful when
   * running from source.
   */
  public static String getDevelopmentFrostWireDesktopFolderPath() {
    File fwJarFolder = new File(FrostWireUtils.getFrostWireJarPath()).getParentFile();
    String pathPrefix;
    // From Command line:
    // fwJarFolder=.../frostwire/desktop/build
    if (fwJarFolder.getAbsolutePath().endsWith("build")) {
      pathPrefix = fwJarFolder.getParentFile().getAbsolutePath();
    } else {
      // From IntelliJ:
      // fwJarFolder=.../frostwire/desktop/build/classes
      pathPrefix = fwJarFolder.getParentFile().getParentFile().getAbsolutePath();
    }
    return pathPrefix;
  }

  /**
   * The file name of the Telluride program on this OS: {@code telluride.exe} on Windows, {@code
   * telluride} everywhere else. Installers, the development build and the release archives all use
   * this one name; the platform is never part of it.
   *
   * @return the executable's file name
   */
  public static String getTellurideExecutableName() {
    return OSUtils.isWindows() ? "telluride.exe" : "telluride";
  }

  /**
   * A program that is installed in the folder of frostwire.jar. The current folder is no place to
   * look: it is wherever FrostWire was started from, such as the folder of a torrent file.
   */
  static File besideTheJar(String executableName) {
    return new File(getFrostWireJarPath(), executableName).getAbsoluteFile();
  }

  /**
   * Determines the path of the telluride launcher relative to FrostWire and returns the
   * corresponding File object. It should determine it regardless of running from source or from a
   * binary distribution.
   */
  public static File getTellurideLauncherFile() {
    String executableName = getTellurideExecutableName();
    boolean isRelease =
        !FrostWireUtils.getFrostWireJarPath()
            .contains("frostwire" + File.separatorChar + "desktop");
    if (isRelease) {
      if (OSUtils.isWindows()) {
        return besideTheJar(executableName);
      } else if (OSUtils.isAnyMac()) {
        // java.home is /Path/To/FrostWire.app/Contents/PlugIns/jre/Contents/Home
        File f = new File(System.getProperty("java.home")).getAbsoluteFile();
        f = f.getParentFile(); // Contents
        f = f.getParentFile(); // jre
        f = f.getParentFile(); // PlugIns
        f = f.getParentFile(); // Contents
        return new File(f, "MacOS" + File.separator + executableName);
      } else if (OSUtils.isLinux()) {
        File candidate1 = new File("/usr/lib/frostwire", executableName);
        if (candidate1.exists()) {
          return candidate1;
        }
        // maybe running from extracted .tar.gz installer
        File candidate2 = besideTheJar(executableName);
        if (candidate2.exists()) {
          return candidate2;
        }
      }
    } else {
      // running from gradlew: buildTelluride copies the program into the telluride submodule
      String pathPrefix =
          getDevelopmentFrostWireDesktopFolderPath()
              + File.separatorChar
              + ".."
              + File.separatorChar
              + "telluride";
      if (OSUtils.isWindows() || OSUtils.isAnyMac() || OSUtils.isLinux()) {
        return new File(pathPrefix, executableName);
      }
    }
    return null;
  }
}
