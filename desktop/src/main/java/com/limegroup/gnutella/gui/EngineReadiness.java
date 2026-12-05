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

package com.limegroup.gnutella.gui;

import com.frostwire.bittorrent.BTEngine;

/**
 * Lets code that runs on the EDT ask for the torrent engine without ever touching the {@link
 * BTEngine} class before startup has done it.
 *
 * <p>Calling any static method of {@code BTEngine}, even {@code getInstanceIfReady()}, makes the
 * calling thread load and initialize the class, which reads it and the jlibtorrent classes it names
 * from the jar and initializes them. Startup does that on its own thread, but the status bar and
 * the VPN checks can run on the EDT first (the first run's setup wizard keeps the EDT busy for a
 * long time), and on a slow disk the window then freezes while the EDT does the class loading
 * (Icebase #3d9940e604e8, #57095c0f3115). Until {@link #markReady()}, which startup calls right
 * after it has set up the engine's context, {@link #engineIfReady()} answers {@code null} without
 * referencing {@code BTEngine} at all.
 */
public final class EngineReadiness {
  private static volatile boolean ready;

  private EngineReadiness() {}

  /** Startup calls this once {@code BTEngine.ctx} is set; from then on the class is initialized. */
  public static void markReady() {
    ready = true;
  }

  /**
   * Whether startup has set up the engine's context, which also means {@code BTEngine} is already
   * loaded and initialized.
   *
   * @return true once {@link #markReady()} was called
   */
  public static boolean isReady() {
    return ready;
  }

  /**
   * The engine, or {@code null} while startup has not set it up. Never waits.
   *
   * @return the engine or null
   */
  public static BTEngine engineIfReady() {
    return ready ? BTEngine.getInstanceIfReady() : null;
  }
}
