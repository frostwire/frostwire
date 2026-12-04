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

package com.frostwire.android.gui.transfers;

import com.frostwire.search.SearchResult;

/**
 * Marker for placeholder transfers that could not be started. They stay in the transfers list
 * showing the reason, and the retry action uses their search result to try again.
 *
 * @author gubatron
 * @author aldenml
 */
public interface InvalidTransfer {
  /** Returns the string resource id of the message explaining why the transfer is invalid. */
  int getReasonResId();

  /** Returns the search result that could not be downloaded, or null if there is none. */
  SearchResult getSearchResult();
}
