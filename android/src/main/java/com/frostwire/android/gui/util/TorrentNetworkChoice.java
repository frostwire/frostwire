/*
 *     Created by Angel Leon (@gubatron)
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

package com.frostwire.android.gui.util;

import android.content.res.Resources;
import androidx.annotation.StringRes;
import com.frostwire.android.R;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.TorrentNetworkMode;
import java.util.List;

/**
 * The per-torrent network choice (frostwire/frostwire#1304) as the Android screens show it: the
 * three modes in the order the chooser lists them, their names, and the text that explains why the
 * engine holds an I2P only torrent back. The Android counterpart of the desktop's {@code
 * TorrentNetworkChoice}. Pure data: no engine, no views.
 */
public final class TorrentNetworkChoice {

  /** The choices in the order the chooser lists them; the first is the default. */
  public static final List<TorrentNetworkMode> MODES =
      List.of(
          TorrentNetworkMode.MIXED, TorrentNetworkMode.I2P_ONLY, TorrentNetworkMode.CLEARNET_ONLY);

  private TorrentNetworkChoice() {}

  /** The string resource with the name of the mode; I2P stays I2P in every language. */
  @StringRes
  public static int labelRes(TorrentNetworkMode mode) {
    switch (mode == null ? TorrentNetworkMode.DEFAULT : mode) {
      case I2P_ONLY:
        return R.string.network_i2p_only;
      case CLEARNET_ONLY:
        return R.string.network_clearnet_only;
      default:
        return R.string.network_mixed;
    }
  }

  /** The string resource explaining a hold, or 0 when the torrent is not held. */
  @StringRes
  public static int holdTextRes(BTEngine.NetworkHold hold) {
    if (hold == null) {
      return 0;
    }
    switch (hold) {
      case I2P_NOT_ENABLED:
        return R.string.network_hold_i2p_off;
      case I2P_GETTING_READY:
        return R.string.network_hold_i2p_getting_ready;
      default:
        return R.string.network_hold_bridge;
    }
  }

  /** The position of the mode in {@link #MODES} (the default's when null). */
  public static int indexOf(TorrentNetworkMode mode) {
    int index = MODES.indexOf(mode == null ? TorrentNetworkMode.DEFAULT : mode);
    return Math.max(index, 0);
  }

  /** The mode at a chooser position; the default for a position that is not in the list. */
  public static TorrentNetworkMode modeAt(int index) {
    return index >= 0 && index < MODES.size() ? MODES.get(index) : TorrentNetworkMode.DEFAULT;
  }

  /**
   * Whether the transfers list shows a network tag for this torrent: only when the user chose
   * something other than the default, or the engine holds the torrent back.
   */
  public static boolean showsBadge(TorrentNetworkMode mode, BTEngine.NetworkHold hold) {
    return hold != null || (mode != null && mode != TorrentNetworkMode.DEFAULT);
  }

  /**
   * The short tag the transfers list shows next to a torrent's status: the mode's name, with "on
   * hold" when the engine holds the torrent back; empty when {@link #showsBadge} is false.
   */
  public static String badgeText(
      Resources resources, TorrentNetworkMode mode, BTEngine.NetworkHold hold) {
    if (!showsBadge(mode, hold)) {
      return "";
    }
    String label = resources.getString(labelRes(mode));
    return hold == null ? label : label + " (" + resources.getString(R.string.network_held) + ")";
  }

  /** Where the mode chosen in an add dialog is recorded: the engine's {@code setNetworkMode}. */
  @FunctionalInterface
  public interface ModeSink {
    /**
     * Stores the network mode for a torrent.
     *
     * @param canonicalHash the canonical info-hash of the torrent
     * @param mode the chosen mode
     * @return true when the mode was stored
     */
    boolean set(String canonicalHash, TorrentNetworkMode mode);
  }

  /**
   * Records the mode chosen in an add dialog before the torrent is added, so it is added with it.
   * The default is not recorded: a torrent with no choice is already mixed.
   *
   * @return true when something was recorded
   */
  public static boolean recordBeforeAdd(
      String canonicalHash, TorrentNetworkMode mode, ModeSink sink) {
    if (canonicalHash == null || mode == null || mode == TorrentNetworkMode.DEFAULT) {
      return false;
    }
    return sink.set(canonicalHash, mode);
  }
}
