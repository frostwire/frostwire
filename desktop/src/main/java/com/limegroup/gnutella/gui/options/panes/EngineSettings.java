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

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.i2p.I2pEngineSettings;
import com.frostwire.jlibtorrent.SettingsPack;
import com.limegroup.gnutella.gui.VPNs;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.settings.ConnectionSettings;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.limewire.util.NetworkUtils;

/**
 * The libtorrent side of the Options pages' OK button. Every call here goes to libtorrent's
 * session, which can take seconds to answer on a busy or starved machine, so the pages hand it to
 * the background queue and never make it on the EDT (frostwire/frostwire#1546,
 * frostwire/frostwire#1568). Pages call it only when one of their settings changed.
 */
public final class EngineSettings {
  /** The engine calls the Options pages make. */
  interface Engine {
    void applySettings(SettingsPack settings);

    void listenInterfaces(String listenInterfaces);

    void dht(boolean enabled);

    void vpnDropProtection(boolean enabled);
  }

  /** Where the engine's work runs; serial, so work queued by one OK runs in order. */
  static Consumer<Runnable> background = BackgroundQueuedExecutorService::schedule;

  static Supplier<Engine> engine =
      () -> {
        BTEngine btEngine = BTEngine.getInstance();
        return new Engine() {
          @Override
          public void applySettings(SettingsPack settings) {
            btEngine.applySettings(settings);
          }

          @Override
          public void listenInterfaces(String listenInterfaces) {
            btEngine.listenInterfaces(listenInterfaces);
          }

          @Override
          public void dht(boolean enabled) {
            applyDht(btEngine, enabled);
          }

          @Override
          public void vpnDropProtection(boolean enabled) {
            applyVpnDropProtection(btEngine, enabled);
          }
        };
      };

  private EngineSettings() {}

  /**
   * Turns the engine's DHT on or off. The choice always goes to libtorrent, also when the DHT
   * already seems to be as asked: right after a start it is still looking for its first computers
   * and says it is not running, so turning it off then did nothing and it started later.
   */
  static void applyDht(BTEngine btEngine, boolean enabled) {
    applyDht(enabled, btEngine::applySettings, btEngine::startDht, btEngine::stopDht);
  }

  static void applyDht(
      boolean enabled, Consumer<SettingsPack> settings, Runnable start, Runnable stop) {
    SettingsPack pack = new SettingsPack();
    pack.setEnableDht(enabled);
    settings.accept(pack);
    // These also keep the DHT state that Options shows.
    (enabled ? start : stop).run();
  }

  /**
   * Pauses the engine if the protection is on and there is no VPN; resumes it if it is off. Does
   * nothing before the engine has a session: it would be noted as paused and then start running.
   */
  static void applyVpnDropProtection(BTEngine btEngine, boolean enabled) {
    if (btEngine.swig() == null) {
      return;
    }
    if (enabled && !VPNs.isVPNActive()) {
      btEngine.pause();
    } else if (!enabled && btEngine.isPausedCached()) {
      btEngine.resume();
    }
  }

  /**
   * Fills a new settings pack with {@code fill} and applies it to the engine, in the background.
   */
  public static void apply(Consumer<SettingsPack> fill) {
    background.accept(
        () -> {
          SettingsPack settings = new SettingsPack();
          fill.accept(settings);
          engine.get().applySettings(settings);
        });
  }

  /**
   * Puts the I2P part of a settings pack: the SAM bridge's address and the tunnel options when
   * {@code enabled}, an empty host (which turns I2P off) otherwise.
   */
  public static void fillI2p(
      SettingsPack settings,
      boolean enabled,
      String host,
      int port,
      boolean allowMixed,
      int inboundQuantity,
      int outboundQuantity,
      int inboundLength,
      int outboundLength) {
    I2pEngineSettings.fill(
        settings,
        enabled,
        host,
        port,
        allowMixed,
        inboundQuantity,
        outboundQuantity,
        inboundLength,
        outboundLength);
  }

  /** The I2P settings the user saved in Options (an external router), or off. */
  public static void fillSavedI2p(SettingsPack settings) {
    fillI2p(
        settings,
        ConnectionSettings.I2P_ENABLED.getValue(),
        ConnectionSettings.I2P_HOSTNAME.getValue(),
        ConnectionSettings.I2P_PORT.getValue(),
        ConnectionSettings.I2P_ALLOW_MIXED.getValue(),
        ConnectionSettings.I2P_INBOUND_QUANTITY.getValue(),
        ConnectionSettings.I2P_OUTBOUND_QUANTITY.getValue(),
        ConnectionSettings.I2P_INBOUND_LENGTH.getValue(),
        ConnectionSettings.I2P_OUTBOUND_LENGTH.getValue());
  }

  /** Rebinds the engine to the saved network interface and port range, in the background. */
  static void rebindListenInterface() {
    background.accept(
        () -> {
          int port =
              NetworkUtils.getPortInRange(
                  ConnectionSettings.MANUAL_PORT_RANGE.getValue(),
                  ConnectionSettings.PORT_RANGE_0.getDefaultValue(),
                  ConnectionSettings.PORT_RANGE_1.getDefaultValue(),
                  ConnectionSettings.PORT_RANGE_0.getValue(),
                  ConnectionSettings.PORT_RANGE_1.getValue());
          engine
              .get()
              .listenInterfaces(
                  NetworkUtils.getLibtorrentFormattedNetworkInterface(
                      ConnectionSettings.USE_CUSTOM_NETWORK_INTERFACE.getValue(),
                      "0.0.0.0",
                      ConnectionSettings.CUSTOM_INETADRESS_NO_PORT.getValue(),
                      port));
        });
  }
}
