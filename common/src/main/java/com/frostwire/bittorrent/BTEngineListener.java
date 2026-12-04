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

package com.frostwire.bittorrent;

/**
 * Receives the lifecycle events of the {@link BTEngine} session and of the downloads it creates.
 * Callbacks arrive on engine or libtorrent alert threads, never on a UI thread.
 *
 * @author gubatron
 * @author aldenml
 */
public interface BTEngineListener {
  /**
   * The libtorrent session started and is ready to take downloads.
   *
   * @param engine the engine that started
   */
  void started(BTEngine engine);

  /**
   * The libtorrent session stopped.
   *
   * @param engine the engine that stopped
   */
  void stopped(BTEngine engine);

  /**
   * A new torrent was added to the session (a user download or a restored one).
   *
   * @param engine the engine the torrent was added to
   * @param dl wrapper of the new torrent
   */
  void downloadAdded(BTEngine engine, BTDownload dl);

  /**
   * A torrent that was already in the session was re-added or changed, for example its file
   * selection was adjusted or more peers were provided.
   *
   * @param engine the engine holding the torrent
   * @param dl wrapper of the updated torrent
   */
  void downloadUpdate(BTEngine engine, BTDownload dl);

  /**
   * A download finished: every wanted piece is on disk. Called on a libtorrent alert thread, so
   * implementations must return quickly and do any slow work elsewhere.
   */
  default void downloadFinished(BTEngine engine, BTDownload dl) {}
}
