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

import com.frostwire.search.engines.SearchEngineAdapter;

/**
 * What the shared code needs from the host application: the file system, well-known paths,
 * settings, a VPN monitor and a UI-thread check. Implemented once by the desktop app and once by
 * the Android app, and installed with {@link Platforms#set(Platform)}.
 *
 * @author gubatron
 * @author aldenml
 */
public interface Platform {
  /** Returns the file system implementation. */
  FileSystem fileSystem();

  /** Returns the provider of the well-known folders. */
  SystemPaths systemPaths();

  /** Returns the persistent settings store. */
  AppSettings appSettings();

  /** Returns the VPN monitor, or null on a platform that has none (Android returns null). */
  VPNMonitor vpn();

  /**
   * Tells whether the calling thread is the UI thread: the Swing event dispatch thread on desktop,
   * the main looper thread on Android. Code that may block checks this before touching the network.
   */
  boolean isUIThread();

  /**
   * This client's side of the search engines both clients share: its settings, the engines it
   * offers and how it reaches Telluride (frostwire/frostwire#1002). Null on a platform without
   * search, such as a test stub.
   */
  default SearchEngineAdapter searchEngineAdapter() {
    return null;
  }
}
