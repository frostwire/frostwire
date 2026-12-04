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

package com.frostwire.android.gui.fragments;

import android.view.View;
import androidx.fragment.app.FragmentActivity;

/**
 * Implemented by the top-level screens (Search and Transfers) that {@code MainActivity} switches
 * between. The activity asks the shown fragment for its toolbar header and tells it when it becomes
 * the current screen.
 *
 * @author gubatron
 * @author aldenml
 */
public interface MainFragment {

  /**
   * Builds the view the activity installs in the toolbar while this fragment is shown. Called on
   * the main thread each time the header is updated.
   *
   * @param activity the host activity, used to inflate the header
   * @return the header view, or null to leave the toolbar unchanged
   */
  View getHeader(FragmentActivity activity);

  /**
   * Called on the main thread by {@code MainActivity} right after this fragment became the current
   * one and its header was updated. The fragment may still not report {@code isVisible()} at this
   * point.
   */
  void onShow();
}
