/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import com.frostwire.transfers.speed.SpeedUnits;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import java.util.Locale;

/**
 * Texts of the transfer detail General card's values: share ratio, speed limits and speeds. Before
 * these the card showed "Share ratio NaN" for a torrent that downloaded nothing, "? KB" for no
 * limit, and speeds without "/s".
 */
final class TransferDetailFormat {
  private TransferDetailFormat() {}

  /**
   * The share ratio, uploaded over downloaded, with three decimals: "—" when nothing moved yet, "∞"
   * when the torrent uploaded without downloading (a seed from the start).
   */
  static String shareRatio(long sent, long received) {
    if (received <= 0) {
      return sent > 0 ? "∞" : "—";
    }
    return String.format(locale(), "%.3f", (double) Math.max(0, sent) / received);
  }

  /** A speed limit: "Unlimited" for 0 or less (libtorrent's no limit), else a speed. */
  static String limit(long bytesPerSecond) {
    if (bytesPerSecond <= 0) {
      return I18n.tr("Unlimited");
    }
    return speed(bytesPerSecond);
  }

  /** A speed in B/s, KB/s, MB/s or GB/s with the app's unit names. */
  static String speed(long bytesPerSecond) {
    return units().formatRate(bytesPerSecond);
  }

  /**
   * The app's unit names: the translations of B, KB, MB, GB and TB, and the "per second" suffix of
   * the translated "KB/s" ("/s", "/сек", "/秒"), so speeds read as the transfers list does.
   */
  static SpeedUnits units() {
    String kb = I18n.tr("KB");
    String kbps = I18n.tr("KB/s");
    String perSecond =
        kbps.startsWith(kb) && kbps.length() > kb.length() ? kbps.substring(kb.length()) : "/s";
    String[] names = {I18n.tr("B"), kb, I18n.tr("MB"), I18n.tr("GB"), I18n.tr("TB")};
    return new SpeedUnits(names, perSecond, locale());
  }

  private static Locale locale() {
    Locale locale = GUIMediator.getLocale();
    return locale != null ? locale : Locale.getDefault();
  }
}
