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

package com.limegroup.gnutella.gui.util;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/** Static helper class that allows background tasks to be scheduled from the GUI. */
public class BackgroundQueuedExecutorService {
  /**
   * Queue for items to be run in the background; its worker stays alive, see {@link WarmExecutors}.
   */
  private static final ExecutorService QUEUE =
      WarmExecutors.serialQueue("BackgroundQueuedExecutor");

  private BackgroundQueuedExecutorService() {}

  /** Runs the specified runnable in a different thread when it can. */
  public static void schedule(Runnable r) {
    QUEUE.execute(r);
  }

  /**
   * Queues a task that returns a value, to run in FIFO order on the same single daemon worker as
   * {@link #schedule(Runnable)}.
   *
   * @param c the task
   * @return a future for the task's result; waiting on it from the EDT blocks the EDT
   */
  @SuppressWarnings("unused")
  public static <T> Future<T> submit(Callable<T> c) {
    return QUEUE.submit(c);
  }
}
