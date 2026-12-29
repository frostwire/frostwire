/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.mcp.desktop.EngineContext;
import com.limegroup.gnutella.settings.ConnectionSettings;
import com.limegroup.gnutella.settings.StatusBarSettings;
import java.io.File;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What VPN-Drop protection does from the moment startup starts it. It acts on the reports of {@link
 * VPNStatusRefresher}. Only the status bar asked for them, and only while its VPN icon was shown:
 * with the icon hidden, torrents kept running after the VPN dropped.
 */
class VPNDropGuardStartTest {
  private final boolean iconShown = StatusBarSettings.VPN_DISPLAY_ENABLED.getValue();
  private final boolean protectionOn = ConnectionSettings.VPN_DROP_PROTECTION.getValue();
  private final AtomicInteger checks = new AtomicInteger();
  private final VPNStatusRefresher refresher =
      new VPNStatusRefresher() {
        @Override
        public void refresh() {
          checks.incrementAndGet();
        }
      };
  private EngineContext context;
  private BTEngine engine; // has no session, so nothing reaches the network

  @BeforeEach
  void setUpTheEngine(@TempDir File home) {
    context = EngineContext.install(home);
    engine = BTEngine.getInstance();
    engine.resume();
  }

  @AfterEach
  void restore() {
    engine.resume();
    context.close();
    StatusBarSettings.VPN_DISPLAY_ENABLED.setValue(iconShown);
    ConnectionSettings.VPN_DROP_PROTECTION.setValue(protectionOn);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void theVpnIsCheckedAtOnceAndOnEachGuiTickWithOrWithoutItsIcon(boolean shown) throws Exception {
    StatusBarSettings.VPN_DISPLAY_ENABLED.setValue(shown);
    VPNDropGuard.start(engine, refresher);
    assertEquals(1, checks.get(), "at once");
    SwingUtilities.invokeAndWait(GUIMediator::notifyRefreshListeners);
    assertEquals(2, checks.get(), "on the tick");
  }

  /** Startup restores the saved torrents after this: they must not run before the first report. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void torrentsWaitForTheFirstReportOnlyWithTheProtectionOn(boolean on) {
    ConnectionSettings.VPN_DROP_PROTECTION.setValue(on);
    VPNDropGuard.start(engine, refresher);
    assertEquals(on, engine.isPausedCached());
  }
}
