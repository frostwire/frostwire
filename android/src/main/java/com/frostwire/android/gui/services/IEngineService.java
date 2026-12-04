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

package com.frostwire.android.gui.services;

import android.app.Application;
import com.frostwire.android.core.player.CoreMediaPlayer;
import java.io.File;

/**
 * Contract of the engine that runs the BitTorrent and relay services: its lifecycle state, start
 * and stop requests, the download-finished notification and access to the media player.
 *
 * @author gubatron
 * @author aldenml
 */
public interface IEngineService {

  /** Initial state: the service object exists but the engine was never started. */
  byte STATE_UNSTARTED = 0;

  /** Returned by {@link Engine#getState()} when there is no usable service to ask. */
  byte STATE_INVALID = -1;

  /** The engine is up and running. */
  byte STATE_STARTED = 10;

  /** A start was requested and has not completed yet. */
  byte STATE_STARTING = 11;

  /** Stopped on request, for example a user shutdown. */
  byte STATE_STOPPED = 12;

  /** A stop was requested and has not completed yet. */
  byte STATE_STOPPING = 13;

  /**
   * Stopped because the network is not allowed (offline, or blocked by the Wi-Fi-only or VPN-only
   * settings); the engine starts again when the network returns.
   */
  byte STATE_DISCONNECTED = 14;

  /**
   * Returns the player used for local playback, or null if this implementation does not own one.
   */
  CoreMediaPlayer getMediaPlayer();

  /** Returns the current state, one of the {@code STATE_*} constants. */
  byte getState();

  /** Returns true when the state is {@link #STATE_STARTED}. */
  boolean isStarted();

  /** Returns true when the state is {@link #STATE_STARTING}. */
  boolean isStarting();

  /** Returns true when the state is {@link #STATE_STOPPED}. */
  boolean isStopped();

  /** Returns true when the state is {@link #STATE_STOPPING}. */
  boolean isStopping();

  /** Returns true when the state is {@link #STATE_DISCONNECTED}. */
  boolean isDisconnected();

  /**
   * Requests that the services start; the work may complete asynchronously or be deferred until the
   * service exists.
   */
  void startServices();

  /**
   * Requests that the services stop.
   *
   * @param disconnected true when the stop is due to the network being unavailable
   */
  void stopServices(boolean disconnected);

  /**
   * Posts a "download finished" notification that opens the app on the completed transfers.
   *
   * @param displayName the display name to show in the notification
   * @param file the finished file, whose path is carried by the notification's intent
   * @param infoHash the optional info hash if available, used to avoid notifying the same torrent
   *     twice; may be null
   */
  void notifyDownloadFinished(String displayName, File file, String infoHash);

  /** Returns the application, or null when the application context is not available yet. */
  Application getApplication();

  /** Stops everything for good, as when the user quits the app. */
  void shutdown();
}
