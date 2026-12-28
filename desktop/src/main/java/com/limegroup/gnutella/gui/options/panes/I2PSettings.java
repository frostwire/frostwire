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

import com.frostwire.bittorrent.TorrentNetworkMode;
import com.frostwire.i2p.BuiltinI2pRouter;
import com.limegroup.gnutella.settings.ConnectionSettings;
import java.util.function.BooleanSupplier;

/**
 * What the Options &gt; I2P pages (Router, Torrents, Tunnels) share: saving their choices and
 * applying the ones that changed to the engine, in the background, never on the EDT. Each page owns
 * some of the values and passes the others through unchanged, so applying one page never overwrites
 * what another page holds.
 */
final class I2PSettings {
  /**
   * Whether the engine is on the built-in router, read on the engine's thread; tests replace it.
   */
  static BooleanSupplier builtinRunning = BuiltinI2pRouter::isEngineOnBuiltin;

  /** Whether the built-in router is on its way to the engine; tests replace it. */
  static BooleanSupplier builtinStarting = BuiltinI2pRouter::isStarting;

  /** Stops FrostWire's router (the user chose an external one); tests replace it. */
  static Runnable stopBuiltin = () -> BuiltinI2pRouter.instance().turnOff();

  private I2PSettings() {}

  /** Saves the default network of new torrents; the engine reads it when a torrent is added. */
  static void applyDefaultNetwork(TorrentNetworkMode mode) {
    ConnectionSettings.I2P_DEFAULT_NETWORK_MODE.setValue(
        (mode == null ? TorrentNetworkMode.DEFAULT : mode).persistedName());
  }

  /**
   * Saves the page's choices and, only when one of them changed, applies them to the engine in the
   * background, never on the EDT (frostwire/frostwire#1568).
   */
  static void apply(
      boolean i2pEnabled,
      String i2pHost,
      int i2pPort,
      boolean i2pAllowMixed,
      int inboundQty,
      int outboundQty,
      int inboundLen,
      int outboundLen) {
    boolean changed =
        ConnectionSettings.I2P_ENABLED.getValue() != i2pEnabled
            || !ConnectionSettings.I2P_HOSTNAME.getValue().equals(i2pHost)
            || ConnectionSettings.I2P_PORT.getValue() != i2pPort
            || ConnectionSettings.I2P_ALLOW_MIXED.getValue() != i2pAllowMixed
            || ConnectionSettings.I2P_INBOUND_QUANTITY.getValue() != inboundQty
            || ConnectionSettings.I2P_OUTBOUND_QUANTITY.getValue() != outboundQty
            || ConnectionSettings.I2P_INBOUND_LENGTH.getValue() != inboundLen
            || ConnectionSettings.I2P_OUTBOUND_LENGTH.getValue() != outboundLen;
    if (!changed) {
      return;
    }
    ConnectionSettings.I2P_ENABLED.setValue(i2pEnabled);
    ConnectionSettings.I2P_HOSTNAME.setValue(i2pHost);
    ConnectionSettings.I2P_PORT.setValue(i2pPort);
    ConnectionSettings.I2P_ALLOW_MIXED.setValue(i2pAllowMixed);
    ConnectionSettings.I2P_INBOUND_QUANTITY.setValue(inboundQty);
    ConnectionSettings.I2P_OUTBOUND_QUANTITY.setValue(outboundQty);
    ConnectionSettings.I2P_INBOUND_LENGTH.setValue(inboundLen);
    ConnectionSettings.I2P_OUTBOUND_LENGTH.setValue(outboundLen);
    boolean starting = builtinStarting.getAsBoolean();
    boolean onBuiltin = builtinRunning.getAsBoolean();
    if (i2pEnabled && (starting || onBuiltin)) {
      // The user chose their own router: it excludes FrostWire's.
      stopBuiltin.run();
      if (onBuiltin) {
        // Stopping it pointed the engine back at the settings just saved, the external router.
        return;
      }
      // One that is still starting stops when it has started and never gets the engine, so the
      // engine is given the external router here.
    }
    EngineSettings.apply(
        settings -> {
          if (builtinRunning.getAsBoolean()) {
            // The built-in router is in use: it keeps the engine, with the mixed mode and tunnel
            // options just applied.
            EngineSettings.fillI2p(
                settings,
                true,
                "127.0.0.1",
                ConnectionSettings.I2P_BUILTIN_SAM_PORT.getValue(),
                i2pAllowMixed,
                inboundQty,
                outboundQty,
                inboundLen,
                outboundLen);
          } else {
            EngineSettings.fillI2p(
                settings,
                i2pEnabled,
                i2pHost,
                i2pPort,
                i2pAllowMixed,
                inboundQty,
                outboundQty,
                inboundLen,
                outboundLen);
          }
        });
  }

  /** Applies the Router page's choices; mixed mode and tunnels stay as saved. */
  static void applyRouter(boolean i2pEnabled, String i2pHost, int i2pPort) {
    apply(
        i2pEnabled,
        i2pHost,
        i2pPort,
        ConnectionSettings.I2P_ALLOW_MIXED.getValue(),
        ConnectionSettings.I2P_INBOUND_QUANTITY.getValue(),
        ConnectionSettings.I2P_OUTBOUND_QUANTITY.getValue(),
        ConnectionSettings.I2P_INBOUND_LENGTH.getValue(),
        ConnectionSettings.I2P_OUTBOUND_LENGTH.getValue());
  }

  /** Applies the Torrents page's mixed mode choice; the router and tunnels stay as saved. */
  static void applyMixedMode(boolean i2pAllowMixed) {
    apply(
        ConnectionSettings.I2P_ENABLED.getValue(),
        ConnectionSettings.I2P_HOSTNAME.getValue(),
        ConnectionSettings.I2P_PORT.getValue(),
        i2pAllowMixed,
        ConnectionSettings.I2P_INBOUND_QUANTITY.getValue(),
        ConnectionSettings.I2P_OUTBOUND_QUANTITY.getValue(),
        ConnectionSettings.I2P_INBOUND_LENGTH.getValue(),
        ConnectionSettings.I2P_OUTBOUND_LENGTH.getValue());
  }

  /** Applies the Tunnels page's choices; the router and mixed mode stay as saved. */
  static void applyTunnels(int inboundQty, int outboundQty, int inboundLen, int outboundLen) {
    apply(
        ConnectionSettings.I2P_ENABLED.getValue(),
        ConnectionSettings.I2P_HOSTNAME.getValue(),
        ConnectionSettings.I2P_PORT.getValue(),
        ConnectionSettings.I2P_ALLOW_MIXED.getValue(),
        inboundQty,
        outboundQty,
        inboundLen,
        outboundLen);
  }
}
