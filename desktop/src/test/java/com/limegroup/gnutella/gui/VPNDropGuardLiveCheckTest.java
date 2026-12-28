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
 *     along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.limegroup.gnutella.settings.ConnectionSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * With VPN-Drop protection on, clicking Download looked for the VPN on the EDT, which lists network
 * adapters and routes and froze the window (Icebase #0750b835af37, frostwire/frostwire#1750).
 */
class VPNDropGuardLiveCheckTest {
  private final boolean savedProtection = ConnectionSettings.VPN_DROP_PROTECTION.getValue();
  private final BooleanSupplier savedVpnActive = VPNDropGuard.vpnActive;
  private final Consumer<Runnable> savedChecker = VPNDropGuard.checker;
  private final Consumer<Runnable> savedExplainer = VPNDropGuard.explainer;

  /** What happened, in order, with whether it happened on the EDT. */
  private final List<String> events = new CopyOnWriteArrayList<>();

  private final List<Runnable> checks = new CopyOnWriteArrayList<>();
  private volatile boolean vpnOn;

  @BeforeEach
  void recordEverything() {
    ConnectionSettings.VPN_DROP_PROTECTION.setValue(true);
    VPNDropGuard.vpnActive =
        () -> {
          record("check");
          return vpnOn;
        };
    VPNDropGuard.checker = checks::add;
    VPNDropGuard.explainer = onDisabled -> events.add("explain");
  }

  @AfterEach
  void restore() {
    ConnectionSettings.VPN_DROP_PROTECTION.setValue(savedProtection);
    VPNDropGuard.vpnActive = savedVpnActive;
    VPNDropGuard.checker = savedChecker;
    VPNDropGuard.explainer = savedExplainer;
  }

  private void record(String what) {
    events.add(what + (SwingUtilities.isEventDispatchThread() ? " on EDT" : " off EDT"));
  }

  private void clickThenRunChecks() throws Exception {
    SwingUtilities.invokeAndWait(() -> VPNDropGuard.runIfAllowed(() -> record("action")));
    checks.forEach(Runnable::run);
    SwingUtilities.invokeAndWait(() -> {});
  }

  @Test
  void aClickLooksForTheVpnOffTheEdtAndThenActsOnIt() throws Exception {
    vpnOn = true;
    clickThenRunChecks();
    assertEquals(List.of("check off EDT", "action on EDT"), events);
  }

  @Test
  void aClickWithoutAVpnExplainsAndDoesNotAct() throws Exception {
    vpnOn = false;
    clickThenRunChecks();
    assertEquals(List.of("check off EDT", "explain"), events);
  }

  @Test
  void withoutProtectionTheActionRunsAtOnceAndNothingIsChecked() throws Exception {
    ConnectionSettings.VPN_DROP_PROTECTION.setValue(false);
    SwingUtilities.invokeAndWait(
        () -> {
          VPNDropGuard.runIfAllowed(() -> record("action"));
          record("returned");
        });
    assertEquals(List.of("action on EDT", "returned on EDT"), events);
    assertTrue(checks.isEmpty());
  }

  @Test
  void aBackgroundCallerChecksAndActsOnItsOwnThread() {
    vpnOn = true;
    VPNDropGuard.runIfAllowed(() -> record("action"));
    assertEquals(List.of("check off EDT", "action off EDT"), events);
    assertTrue(checks.isEmpty());
  }

  @Test
  void aBackgroundCallerWithoutAVpnIsBlocked() {
    vpnOn = false;
    VPNDropGuard.runIfAllowed(() -> record("action"));
    assertEquals(List.of("check off EDT", "explain"), events);
  }

  /** The blocking check is left to the two places that only run on a background thread. */
  @Test
  void uiCodeDoesNotUseTheBlockingCheck() throws IOException {
    try (Stream<Path> sources = Files.walk(Path.of("src/main/java"))) {
      List<String> users =
          sources
              .filter(p -> p.toString().endsWith(".java"))
              .filter(p -> read(p).contains("VPNDropGuard.canUseBitTorrent("))
              .map(p -> p.getFileName().toString())
              .sorted()
              .toList();
      assertEquals(List.of("BTDownloadMediator.java", "TorrentFetcherDownload.java"), users);
    }
    String mediator =
        read(Path.of("src/main/java/com/frostwire/gui/bittorrent/BTDownloadMediator.java"))
            .replaceAll("\\s+", "");
    String check = "VPNDropGuard.canUseBitTorrent(";
    assertEquals(mediator.indexOf(check), mediator.lastIndexOf(check), "only one use");
    String forSeed =
        mediator.substring(
            mediator.indexOf("publicvoidopenTorrentFileForSeed("), mediator.indexOf(check));
    assertTrue(forSeed.contains("if(EventQueue.isDispatchThread()){"), "it leaves the EDT first");
  }

  private static String read(Path path) {
    try {
      return Files.readString(path);
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }
}
