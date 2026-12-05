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

package com.limegroup.gnutella.settings;

import java.io.File;
import org.limewire.util.CommonUtils;

/**
 * Settings for the update check
 *
 * @author gubatron
 * @author aldenml
 */
public final class UpdateSettings extends LimeProps {
  /**
   * The {@code updates} folder inside the user settings directory, where old FrostWire versions
   * downloaded installers. FrostWire no longer downloads installers; the folder is only used to
   * keep the update torrents an old version left in the saved session out of the Transfers.
   */
  public static final File UPDATES_DIR = new File(CommonUtils.getUserSettingsDir(), "updates");

  private UpdateSettings() {}
}
