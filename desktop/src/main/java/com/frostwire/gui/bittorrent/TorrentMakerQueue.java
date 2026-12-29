/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2026, FrostWire(R). All rights reserved.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.frostwire.gui.bittorrent;

import com.limegroup.gnutella.gui.util.WarmExecutors;
import java.util.concurrent.ExecutorService;

/**
 * Where torrents are made, one at a time, in the order they were asked for. Hashing the content
 * reads all of it, which takes minutes for large files: on a shared worker that held up the
 * transfer rows, the sorting of tables and the saving of resume data.
 */
final class TorrentMakerQueue {
  private static final ExecutorService QUEUE = WarmExecutors.serialQueue("TorrentMaker");

  private TorrentMakerQueue() {}

  /** Runs {@code makeTorrent} after the torrents asked for before it; returns at once. */
  static void schedule(Runnable makeTorrent) {
    QUEUE.execute(makeTorrent);
  }
}
