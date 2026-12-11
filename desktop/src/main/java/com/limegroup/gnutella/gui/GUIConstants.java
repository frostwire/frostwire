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

package com.limegroup.gnutella.gui;

import com.limegroup.gnutella.util.FrostWireUtils;
import java.io.File;

/** Constants used by gui classes. */
public final class GUIConstants {
  /** Standard number of pixels that should separate many different types of gui components. */
  public static final int SEPARATOR = 6;

  /** URL of the FrostWire profile on X, opened from the social links of the UI. */
  public static final String X_FROSTWIRE_URL = "https://x.com/frostwire";

  /**
   * Opens a new post on X that starts with "@frostwire ": FrostWire's feedback goes to the
   * FrostWire account on X, where it can be answered in public.
   */
  public static final String X_FEEDBACK_URL = "https://x.com/intent/post?text=%40frostwire%20";

  /** URL of the official FrostWire page on Facebook, opened from the social links of the UI. */
  public static final String FACEBOOK_FROSTWIRE_URL = "https://www.facebook.com/FrostwireOfficial";

  static final String FROSTWIRE_64x64_ICON = "frostwire64x64";
  static final String FROSTWIRE_256x256_ICON = "frostwire256x256";

  /** Constant for the path to the LimeWire Windows launcher. */
  static final File FROSTWIRE_EXE_FILE = new File("FrostWire.exe").getAbsoluteFile();

  /** The number of pixels in the margin of a padded panel. */
  static final int OUTER_MARGIN = 6;

  /**
   * Experimental features gated by {@link #enabled()}, switched on only when FrostWire runs from
   * source.
   */
  public enum Feature {
    /**
     * The VPN drop protection: blocks BitTorrent activity when the VPN connection is lost. Its
     * option pane is shown only when {@link #enabled()}.
     */
    VPN_DROP_GUARD;

    /**
     * Returns whether this feature is on: true only when FrostWire runs from source ({@code
     * FrostWireUtils.isIsRunningFromSource()}), so released builds never enable it. Prints an INFO
     * line to standard output on every call.
     */
    public boolean enabled() {
      // All features are enabled if running from source.
      boolean enabled = FrostWireUtils.isIsRunningFromSource();
      System.out.println("INFO: Feature." + this.name() + " enabled: " + enabled);
      return enabled;
    }
  }
}
