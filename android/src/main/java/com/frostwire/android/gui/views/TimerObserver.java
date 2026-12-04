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

package com.frostwire.android.gui.views;

/**
 * Receives periodic ticks from {@link TimerService}. Ticks are delivered on the UI thread.
 *
 * @author gubatron
 * @author aldenml
 */
public interface TimerObserver {
  /**
   * Called every interval of the subscription. Runs on the UI thread, so it must not block. For
   * views, fragments and activities the tick is skipped while they are hidden or paused, see {@link
   * TimerSubscription#onTime()}.
   */
  void onTime();
}
