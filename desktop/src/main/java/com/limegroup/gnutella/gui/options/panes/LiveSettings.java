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

package com.limegroup.gnutella.gui.options.panes;

import com.frostwire.gui.bittorrent.BTDownloadMediator;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.settings.ConnectionSettings;
import com.limegroup.gnutella.settings.SharingSettings;

/**
 * Changes settings the way the Options pages do, for callers that are not a page (the MCP settings
 * tools): the value is saved and the running engine gets it, instead of at the next start.
 */
public final class LiveSettings {
  /** Pauses the finished transfers, on the EDT; tests replace it. */
  static Runnable stopFinished = () -> GUIMediator.safeInvokeLater(LiveSettings::pauseFinished);

  private LiveSettings() {}

  /**
   * Saves whether finished torrents are shared. Turning it off pauses the ones being shared now, as
   * the Seeding page does.
   */
  public static void setSeedFinishedTorrents(boolean enabled) {
    SharingSettings.SEED_FINISHED_TORRENTS.setValue(enabled);
    if (!enabled) {
      stopFinished.run();
    }
  }

  private static void pauseFinished() {
    if (GUIMediator.isConstructed()) {
      BTDownloadMediator.instance().stopCompleted();
      GUIMediator.instance().getStatusLine().refresh();
    }
  }

  /** Saves whether the DHT is used, and starts or stops it in the background. */
  public static void setDht(boolean enabled) {
    SharingSettings.ENABLE_DISTRIBUTED_HASH_TABLE.setValue(enabled);
    EngineSettings.background.accept(() -> EngineSettings.engine.get().dht(enabled));
  }

  /**
   * Saves VPN-Drop protection and pauses or resumes the engine before it returns, so that nothing
   * is left running without a VPN after the caller is told the protection is on. It waits for the
   * engine: never call it on the EDT.
   */
  public static void setVpnDropProtection(boolean enabled) {
    ConnectionSettings.VPN_DROP_PROTECTION.setValue(enabled);
    EngineSettings.engine.get().vpnDropProtection(enabled);
  }

  /**
   * Saves the user's own I2P router, as the Router page does. Turning it on stops FrostWire's
   * built-in router: it is one or the other.
   */
  public static void setI2pRouter(boolean enabled, String host, int port) {
    I2PSettings.applyRouter(enabled, host, port);
  }

  /** Saves whether I2P torrents may also use the regular internet, as the Torrents page does. */
  public static void setI2pMixedMode(boolean allowMixed) {
    I2PSettings.applyMixedMode(allowMixed);
  }
}
