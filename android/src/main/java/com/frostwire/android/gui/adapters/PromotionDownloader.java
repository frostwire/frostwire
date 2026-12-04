/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa)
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

package com.frostwire.android.gui.adapters;

import com.frostwire.frostclick.Slide;

/**
 * Callback through which promotion (featured download) views ask their host, currently {@code
 * SearchFragment}, to start downloading a promoted item.
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public interface PromotionDownloader {
  /**
   * Starts downloading the item advertised by a promotion slide. Called from a click handler, so on
   * the main thread.
   *
   * @param s the slide that was clicked
   */
  void startPromotionDownload(Slide s);
}
