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

package com.frostwire.android.gui.activities;

import com.frostwire.android.R;
import com.frostwire.android.gui.views.AbstractActivity;

/**
 * Static About screen (layout {@code activity_about}), opened by tapping the title, version or
 * build in the navigation drawer header. It has no logic of its own.
 *
 * @author gubatron
 * @author aldenml
 */
public final class AboutActivity extends AbstractActivity {

  /** Creates the activity bound to the {@code activity_about} layout. */
  public AboutActivity() {
    super(R.layout.activity_about);
  }
}
