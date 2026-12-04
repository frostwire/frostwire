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

package com.frostwire.platform;

/**
 * Typed access to the application's persistent key/value settings, so that shared code can read and
 * write settings without knowing whether they live in the desktop's settings files or in Android's
 * shared preferences. Each overload pair reads a value by key, or stores one.
 *
 * @author gubatron
 * @author aldenml
 */
public interface AppSettings {
  /**
   * Reads a string setting.
   *
   * @param key the setting's name
   * @return the stored value, or the implementation's default (null for the stub implementations)
   *     when the key was never set
   */
  String string(String key);

  /**
   * Stores a string setting.
   *
   * @param key the setting's name
   * @param value the value to store
   */
  void string(String key, String value);

  /**
   * Reads a 32-bit integer setting.
   *
   * @param key the setting's name
   * @return the stored value, or the implementation's default (0 for the stub implementations) when
   *     the key was never set
   */
  int int32(String key);

  /**
   * Stores a 32-bit integer setting.
   *
   * @param key the setting's name
   * @param value the value to store
   */
  void int32(String key, int value);

  /**
   * Reads a 64-bit integer setting.
   *
   * @param key the setting's name
   * @return the stored value, or the implementation's default (0 for the stub implementations) when
   *     the key was never set
   */
  long int64(String key);

  /**
   * Stores a 64-bit integer setting.
   *
   * @param key the setting's name
   * @param value the value to store
   */
  void int64(String key, long value);

  /**
   * Reads a boolean setting.
   *
   * @param key the setting's name
   * @return the stored value, or the implementation's default (false for the stub implementations)
   *     when the key was never set
   */
  boolean bool(String key);

  /**
   * Stores a boolean setting.
   *
   * @param key the setting's name
   * @param value the value to store
   */
  void bool(String key, boolean value);
}
