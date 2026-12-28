/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.gui.bittorrent.DesktopIpfs.Torrent;
import com.limegroup.gnutella.settings.ConnectionSettings;
import com.limegroup.gnutella.settings.IpfsSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.Action;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.limewire.setting.Setting;

/** What Options &gt; IPFS allows, and the IPFS actions of the Transfers menu. */
class DesktopIpfsTest {
  private static final Setting[] TOUCHED = {
    IpfsSettings.USE_GATEWAY,
    IpfsSettings.GATEWAY_ADDRESS,
    IpfsSettings.ONLY_LOCAL_GATEWAY,
    IpfsSettings.ADD_TO_NODE,
    IpfsSettings.NODE_ADDRESS,
    ConnectionSettings.CONNECTION_METHOD
  };

  private static final Torrent DONE = new Torrent("done", true, null, null);
  private static final Torrent ADDED = new Torrent("added", true, "Qm1", null);
  private static final Torrent ADDED_TOO = new Torrent("added too", true, "Qm2", null);
  private static final Torrent RUNNING = new Torrent("running", false, null, null);

  private final AtomicBoolean vpn = new AtomicBoolean(true);
  private final DesktopIpfs.SettingsPolicy policy = new DesktopIpfs.SettingsPolicy(vpn::get);
  private final List<Torrent> toAdd = new ArrayList<>();
  private final List<String> copied = new ArrayList<>();

  @BeforeEach
  @AfterEach
  void defaults() {
    for (Setting setting : TOUCHED) {
      setting.revertToDefault();
    }
  }

  @Test
  void everythingIsOffByDefault() {
    assertNull(policy.gateway());
    assertNull(policy.node());
    assertFalse(policy.onlyLocalGateway());
  }

  @Test
  void eachOptionAllowsOnlyItsPart() {
    IpfsSettings.USE_GATEWAY.setValue(true);
    assertEquals("http://127.0.0.1:8080", String.valueOf(policy.gateway()));
    assertNull(policy.node());
    IpfsSettings.USE_GATEWAY.setValue(false);
    IpfsSettings.ADD_TO_NODE.setValue(true);
    assertNull(policy.gateway());
    assertEquals("http://127.0.0.1:5001", String.valueOf(policy.node()));
    IpfsSettings.ONLY_LOCAL_GATEWAY.setValue(true);
    assertTrue(policy.onlyLocalGateway());
  }

  @Test
  void anAddressEditedByHandIntoSomethingElseCountsAsOff() {
    IpfsSettings.USE_GATEWAY.setValue(true);
    IpfsSettings.ADD_TO_NODE.setValue(true);
    IpfsSettings.GATEWAY_ADDRESS.setValue("file:///etc");
    IpfsSettings.NODE_ADDRESS.setValue("");
    assertNull(policy.gateway());
    assertNull(policy.node());
  }

  @Test
  void aProxyLeavesTheWebSeedsAlone() {
    IpfsSettings.USE_GATEWAY.setValue(true);
    for (int type :
        new int[] {
          ConnectionSettings.C_SOCKS4_PROXY,
          ConnectionSettings.C_SOCKS5_PROXY,
          ConnectionSettings.C_HTTP_PROXY
        }) {
      ConnectionSettings.CONNECTION_METHOD.setValue(type);
      assertNull(policy.gateway());
    }
  }

  @Test
  void vpnDropProtectionIsAskedEachTime() {
    assertTrue(policy.networkAllowed());
    vpn.set(false);
    assertFalse(policy.networkAllowed());
  }

  private List<Action> menu(Torrent... torrents) {
    return DesktopIpfs.actions(List.of(torrents), toAdd::addAll, copied::add);
  }

  private static List<Object> names(List<Action> actions) {
    return actions.stream().map(a -> a.getValue(Action.NAME)).toList();
  }

  @Test
  void theMenuOffersToAddFinishedTorrentsOnlyWhileTheOptionIsOn() {
    assertEquals(List.of(), names(menu(DONE, RUNNING)));
    IpfsSettings.ADD_TO_NODE.setValue(true);
    assertEquals(List.of(), names(menu(RUNNING)));
    assertEquals(List.of(), names(menu()));

    List<Action> actions = menu(RUNNING, DONE);
    assertEquals(List.of("Add to my IPFS node"), names(actions));
    actions.get(0).actionPerformed(null);
    assertEquals(List.of(DONE), toAdd);
  }

  @Test
  void theVpnIsLookedForInTheBackgroundAndNotByTheClick() {
    List<Runnable> background = new ArrayList<>();
    List<String> done = new ArrayList<>();
    DesktopIpfs.addToNode(
        () -> {
          done.add("vpn");
          return vpn.get();
        },
        background::add,
        () -> done.add("added"));
    assertEquals(List.of(), done, "the click itself does nothing");
    vpn.set(false);
    background.get(0).run();
    assertEquals(List.of("vpn"), done);
    vpn.set(true);
    background.get(0).run();
    assertEquals(List.of("vpn", "vpn", "added"), done);
  }

  @Test
  void theCidCanBeCopiedEvenAfterTheOptionIsTurnedOff() {
    List<Action> actions = menu(ADDED, DONE, ADDED_TOO);
    assertEquals(List.of("Copy IPFS CID"), names(actions));
    actions.get(0).actionPerformed(null);
    assertEquals(List.of("Qm1" + System.lineSeparator() + "Qm2"), copied);
  }

  @Test
  void theUserHearsOnceAboutTheWholeSelection() {
    List<String> success = new ArrayList<>();
    List<String> failure = new ArrayList<>();
    List<Consumer<String>> pending = new ArrayList<>();
    DesktopIpfs.addAll(
        List.of(DONE, RUNNING, ADDED),
        (dl, done) -> pending.add(done),
        dl -> false,
        success::add,
        failure::add);

    pending.get(0).accept("QmA");
    pending.get(1).accept(null);
    assertEquals(List.of(), success);
    pending.get(2).accept("QmB");

    assertEquals(1, success.size());
    assertTrue(success.get(0).endsWith("\n\ndone\nQmA\n\nadded\nQmB"), success.get(0));
    assertEquals(1, failure.size());
    assertTrue(failure.get(0).endsWith("\n\nrunning"), failure.get(0));
  }

  @Test
  void withoutFailuresThereIsNoError() {
    List<String> failure = new ArrayList<>();
    DesktopIpfs.addAll(
        List.of(DONE), (dl, done) -> done.accept("QmA"), dl -> false, m -> {}, failure::add);
    assertEquals(List.of(), failure);
  }

  @Test
  void aRefusedTorrentIsNotBlamedOnTheNode() {
    List<String> failure = new ArrayList<>();
    DesktopIpfs.addAll(
        List.of(DONE), (dl, done) -> done.accept(null), dl -> true, m -> {}, failure::add);
    assertEquals(List.of(DesktopIpfs.publicWarning() + "\n\ndone"), failure);
    assertTrue(failure.get(0).contains("I2P only are never added"));
  }

  @Test
  void aChangeOfTheOptionsReachesTheTransfersTheFilterHides() throws Exception {
    BTDownload shown = BTDownloadMediatorRemoveTest.download("shown", "aa", List.of());
    BTDownload hidden = BTDownloadMediatorRemoveTest.download("hidden", "bb", List.of());
    List<BTDownload> updated = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          BTDownloadRowFilteredModel table =
              new BTDownloadRowFilteredModel(line -> line.getInitializeObject() != hidden);
          table.add(shown);
          table.add(hidden);
          assertEquals(1, table.getRowCount());
          DesktopIpfs.updateWebSeeds(table, Runnable::run, updated::add);
        });
    assertEquals(List.of(shown, hidden), updated);
  }
}
