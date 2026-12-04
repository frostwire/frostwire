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

import java.io.File;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Static access point to the current {@link Platform}, plus shortcuts to its file system, settings
 * and folders. The application sets the platform once at startup.
 *
 * @author gubatron
 * @author aldenml
 */
public final class Platforms {
  private static final AtomicReference<Platform> platform = new AtomicReference<>();

  private Platforms() {}

  /**
   * Returns the platform installed with {@link #set(Platform)}.
   *
   * @return the current platform, never null
   * @throws IllegalStateException if no platform was set yet
   */
  public static Platform get() {
    Platform p = platform.get();
    if (p == null) {
      throw new IllegalStateException("Platform can't be null");
    }
    return p;
  }

  /**
   * Installs the platform. Only the first call has an effect: later calls are ignored because the
   * reference is set atomically only while it is still empty.
   *
   * @param p the platform to install, not null
   * @throws IllegalArgumentException if {@code p} is null
   */
  public static void set(Platform p) {
    if (p == null) {
      throw new IllegalArgumentException("Platform can't be set to null");
    }
    platform.compareAndSet(null, p);
  }

  /** Shortcut to current platform file system. */
  public static FileSystem fileSystem() {
    return get().fileSystem();
  }

  /** Shortcut to current platform application settings. */
  public static AppSettings appSettings() {
    return get().appSettings();
  }

  /** Shortcut to the current platform file system data method. */
  public static File data() {
    return get().systemPaths().data();
  }

  /** Shortcut to the current platform file system torrents method. */
  public static File torrents() {
    return get().systemPaths().torrents();
  }

  /** Shortcut to the current platform file system temp method. */
  public static File temp() {
    return get().systemPaths().temp();
  }
}
