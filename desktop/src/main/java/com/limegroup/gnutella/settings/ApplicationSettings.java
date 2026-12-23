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

package com.limegroup.gnutella.settings;

import com.frostwire.util.OSUtils;
import com.limegroup.gnutella.gui.options.OptionsConstructor;
import java.io.File;
import java.util.IllformedLocaleException;
import java.util.Locale;
import org.limewire.setting.BooleanSetting;
import org.limewire.setting.FileSetting;
import org.limewire.setting.IntSetting;
import org.limewire.setting.LongSetting;
import org.limewire.setting.StringSetting;
import org.limewire.util.CommonUtils;

/** Settings for FrostWire application */
public class ApplicationSettings extends LimeProps {
  /**
   * Specifies whether the program has been installed, either by a third-party installer, or by our
   * own. This is the old value for legacy InstallShield installers that set the save directory and
   * the connection speed.
   */
  public static final BooleanSetting INSTALLED = FACTORY.createBooleanSetting("INSTALLED", false);

  /** The width that the application should be. */
  public static final IntSetting APP_WIDTH = FACTORY.createIntSetting("APP_WIDTH", 1200);

  /** The height that the application should be. */
  public static final IntSetting APP_HEIGHT = FACTORY.createIntSetting("APP_HEIGHT", 700);

  /** A flag for whether or not the application has been run one time before this. */
  public static final BooleanSetting RUN_ONCE = FACTORY.createBooleanSetting("RUN_ONCE", false);

  /** The x position of the window for the next time the application is started. */
  public static final IntSetting WINDOW_X =
      (IntSetting) FACTORY.createIntSetting("WINDOW_X", 0).setAlwaysSave(true);

  /** The y position of the window for the next time the application is started. */
  public static final IntSetting WINDOW_Y =
      (IntSetting) FACTORY.createIntSetting("WINDOW_Y", 0).setAlwaysSave(true);

  /** Setting for whether or not LW should start maximized. */
  public static final BooleanSetting MAXIMIZE_WINDOW =
      FACTORY.createBooleanSetting("MAXIMIZE_WINDOW", false);

  /** A flag for whether or not to display the system tray icon while the application is visible. */
  public static final BooleanSetting DISPLAY_TRAY_ICON =
      FACTORY.createBooleanSetting("DISPLAY_TRAY_ICON", true);

  /** The language to use for the application. */
  public static final StringSetting LANGUAGE =
      FACTORY.createStringSetting("LANGUAGE", System.getProperty("user.language", ""));

  /** The country to use for the application. */
  public static final StringSetting COUNTRY =
      FACTORY.createStringSetting("COUNTRY", System.getProperty("user.country", ""));

  /** The locale variant to use for the application. */
  public static final StringSetting LOCALE_VARIANT =
      FACTORY.createStringSetting("LOCALE_VARIANT", System.getProperty("user.variant", ""));

  /** Setting for whether or not to create an additional manual GC thread. */
  public static final BooleanSetting AUTOMATIC_MANUAL_GC =
      FACTORY.createBooleanSetting("AUTOMATIC_MANUAL_GC", OSUtils.isMacOSX());

  /** Enable the MagnetClipboardListener on non Windows and Mac OS systems */
  public static final BooleanSetting MAGNET_CLIPBOARD_LISTENER =
      FACTORY.createBooleanSetting(
          "MAGNET_CLIPBOARD_LISTENER", !OSUtils.isWindows() && !OSUtils.isAnyMac());

  /** Whether LimeWire should handle magnets. */
  public static final BooleanSetting HANDLE_MAGNETS =
      FACTORY.createBooleanSetting("HANDLE_MAGNETS", true);

  /** Whether LimeWire should handle torrents. */
  public static final BooleanSetting HANDLE_TORRENTS =
      FACTORY.createBooleanSetting("HANDLE_TORRENTS", true);

  /** The last directory used for opening a file chooser. */
  public static final FileSetting LAST_FILECHOOSER_DIRECTORY =
      FACTORY.createFileSetting("LAST_FILECHOOSER_DIR", new File("")).setAlwaysSave(true);

  /** Width in pixels of the in-app file chooser dialog, saved every time the user resizes it. */
  public static final IntSetting FILECHOOSER_WIDTH =
      (IntSetting) FACTORY.createIntSetting("FILECHOOSER_WIDTH", 900).setAlwaysSave(true);

  /** Height in pixels of the in-app file chooser dialog, saved every time the user resizes it. */
  public static final IntSetting FILECHOOSER_HEIGHT =
      (IntSetting) FACTORY.createIntSetting("FILECHOOSER_HEIGHT", 700).setAlwaysSave(true);

  /**
   * Screen x coordinate of the file chooser dialog; -1 until the chooser is first shown, when it is
   * centered on the screen and the position is stored.
   */
  public static final IntSetting FILECHOOSER_X_POS =
      (IntSetting) FACTORY.createIntSetting("FILECHOOSER_X_POS", -1).setAlwaysSave(true);

  /**
   * Screen y coordinate of the file chooser dialog; -1 until the chooser is first shown, when it is
   * centered on the screen and the position is stored.
   */
  public static final IntSetting FILECHOOSER_Y_POS =
      (IntSetting) FACTORY.createIntSetting("FILECHOOSER_Y_POS", -1).setAlwaysSave(true);

  /**
   * A flag for whether or not the application should be minimized to the system tray on windows.
   */
  public static final BooleanSetting MINIMIZE_TO_TRAY =
      FACTORY.createBooleanSetting("MINIMIZE_TO_TRAY", OSUtils.supportsTray());

  /**
   * Whether closing the main window asks the user to choose between hiding to the tray and exiting.
   * Not consulted on macOS, where closing never asks.
   */
  public static final BooleanSetting SHOW_HIDE_EXIT_DIALOG =
      FACTORY.createBooleanSetting("SHOW_HIDE_EXIT_DIALOG", true);

  /**
   * Directory where application databases are kept, by default the {@code dbs} folder inside the
   * user settings directory.
   */
  public static final FileSetting APP_DATABASES_PATH =
      FACTORY.createFileSetting(
          "APP_DATABASES_PATH", new File(CommonUtils.getUserSettingsDir(), "dbs"));

  /**
   * Font size adjustment applied to the tables, in points relative to the theme's default; 0 means
   * no adjustment.
   */
  public static final IntSetting GUI_TABLES_FONT_SIZE =
      (IntSetting) FACTORY.createIntSetting("GUI_TABLES_FONT_SIZE", 0).setAlwaysSave(true);

  /**
   * Title key of the node last selected in the Options dialog tree, reselected when it is reopened.
   * Defaults to the basic BitTorrent options node.
   */
  public static final StringSetting OPTIONS_LAST_SELECTED_KEY =
      FACTORY.createStringSetting(
          "OPTIONS_LAST_SELECTED_KEY", OptionsConstructor.BITTORRENT_BASIC_KEY);

  /**
   * Performance mode the user chose: AUTOMATIC (decided at each start from the machine), FULL or
   * LITE. See com.frostwire.gui.PerformanceMode (frostwire/frostwire#1555).
   */
  public static final StringSetting PERFORMANCE_MODE =
      FACTORY.createStringSetting("PERFORMANCE_MODE", "AUTOMATIC");

  /**
   * How long the startup warm-up's JDK steps took last time, in ms; 0 until one has finished.
   * Automatic picks Lite after a very slow one.
   */
  public static final LongSetting LAST_WARM_UP_JDK_STEPS_MS =
      FACTORY.createLongSetting("LAST_WARM_UP_JDK_STEPS_MS", 0);

  /** Whether the user dismissed the suggestion to switch to Lite after repeated UI stalls. */
  public static final BooleanSetting PERFORMANCE_SUGGESTION_DISMISSED =
      FACTORY.createBooleanSetting("PERFORMANCE_SUGGESTION_DISMISSED", false);

  private ApplicationSettings() {}

  /** Build a startup locale from preferences or setup hints without rejecting valid prefixes. */
  public static Locale localeFromParts(String language, String country, String variant) {
    Locale.Builder builder = new Locale.Builder();
    try {
      builder
          .setLanguage(language.isEmpty() ? "en" : language)
          .setRegion(country)
          .setVariant(variant);
    } catch (IllformedLocaleException malformed) {
      // A rejected setter leaves the previous fields intact. Never fail class initialization
      // over a malformed preference, or expose the preference value in a diagnostic.
      Locale prefix = builder.build();
      return prefix.getLanguage().isEmpty() ? Locale.ENGLISH : prefix;
    }
    return builder.build();
  }

  /** Gets the current language setting. */
  public static String getLanguage() {
    String lc = LANGUAGE.getValue();
    String cc = COUNTRY.getValue();
    String lv = LOCALE_VARIANT.getValue();
    String lang = lc;
    if (cc != null && !cc.equals("")) lang += "_" + cc;
    if (lv != null && !lv.equals("")) lang += "_" + lv;
    return lang;
  }
}
