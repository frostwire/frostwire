/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import static com.frostwire.bittorrent.LocalEngine.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.i2p.FakeSamBridge;
import com.frostwire.i2p.dht.I2pDht;
import com.frostwire.jlibtorrent.AddTorrentParams;
import com.frostwire.jlibtorrent.AnnounceEntry;
import com.frostwire.jlibtorrent.PeerNetworks;
import com.frostwire.jlibtorrent.SettingsPack;
import com.frostwire.jlibtorrent.Sha256Hash;
import com.frostwire.jlibtorrent.TorrentBuilder;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.swig.settings_pack;
import com.frostwire.jlibtorrent.swig.sha256_hash;
import com.frostwire.jlibtorrent.swig.torrent_flags_t;
import com.frostwire.jlibtorrent.swig.torrent_handle;
import com.frostwire.transfers.TransferState;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * I2P only transfers that were running when the I2P router became unusable are paused, and resumed
 * when it is usable again; nothing else is touched. The router here is a third-party one (a fake
 * SAM bridge that libtorrent really talks to), which is the case libtorrent tells FrostWire least
 * about.
 */
@Timeout(180)
class BTEngineI2pAutoPauseTest {

  @TempDir Path dir;
  private LocalEngine local;
  private FakeSamBridge sam;

  private long confirmExternal;
  private long confirmBuiltin;
  private long check;
  private long checkUsable;

  @BeforeEach
  void quickChecks() {
    confirmExternal = BTEngine.I2P_CONFIRM_EXTERNAL_MS;
    confirmBuiltin = BTEngine.I2P_CONFIRM_BUILTIN_MS;
    check = BTEngine.I2P_CHECK_MS;
    checkUsable = BTEngine.I2P_CHECK_USABLE_MS;
    BTEngine.I2P_CONFIRM_EXTERNAL_MS = 1_000;
    BTEngine.I2P_CONFIRM_BUILTIN_MS = 500;
    BTEngine.I2P_CHECK_MS = 300;
    BTEngine.I2P_CHECK_USABLE_MS = 500;
  }

  @AfterEach
  void stop() {
    if (local != null) {
      local.close();
    }
    if (sam != null) {
      sam.close();
    }
    BTEngine.setBuiltinI2pReadiness(null);
    BTEngine.I2P_CONFIRM_EXTERNAL_MS = confirmExternal;
    BTEngine.I2P_CONFIRM_BUILTIN_MS = confirmBuiltin;
    BTEngine.I2P_CHECK_MS = check;
    BTEngine.I2P_CHECK_USABLE_MS = checkUsable;
  }

  private void useBridge(int port) {
    local.engine.applySettings(
        new SettingsPack()
            .setString(settings_pack.string_types.i2p_hostname.swigValue(), "127.0.0.1")
            .setInteger(settings_pack.int_types.i2p_port.swigValue(), port));
  }

  private void turnI2pOff() {
    local.engine.applySettings(
        new SettingsPack().setString(settings_pack.string_types.i2p_hostname.swigValue(), ""));
  }

  private BTDownload add(String name, TorrentNetworkMode mode) throws Exception {
    TorrentInfo ti = album(name);
    local.engine.setNetworkMode(local.engine.canonicalInfoHash(ti), mode);
    local.engine.download(ti, dir.resolve("save-" + name).toFile(), null, null);
    return LocalEngine.Events.next(local.events.added, name);
  }

  private String hash(BTDownload dl) {
    return local.engine.canonicalInfoHash(dl.getTorrentHandle());
  }

  @Test
  void bareMagnetAnnouncesThroughSamAndPrivateMetadataWithdrawsTheBackup() throws Exception {
    sam = FakeSamBridge.start();
    local = LocalEngine.start(dir);
    useBridge(sam.port());
    await(local.engine::isI2pUsable, "SAM is usable");
    Path file = dir.resolve("members.mp3");
    LocalEngine.content(file, 65536, 123);
    TorrentInfo ti =
        TorrentInfo.bdecode(
            new TorrentBuilder().path(file.toFile()).setPrivate(true).generate().entry().bencode());
    local.engine.setNetworkMode(local.engine.canonicalInfoHash(ti), TorrentNetworkMode.I2P_ONLY);
    var save = dir.resolve("save").toFile();
    local.engine.download(ti.makeMagnetUri(), save, new torrent_flags_t());
    BTDownload magnet = LocalEngine.Events.next(local.events.added, "members.mp3");
    TorrentHandle handle = magnet.getTorrentHandle();
    assertFalse(handle.status(true).hasMetadata());
    assertEquals(I2pTracker.BACKUP, handle.trackers().get(0).url());
    assertTrue(AddTorrentParams.parseMagnetUri(magnet.magnetUri()).trackers().isEmpty());
    String host = java.net.URI.create(I2pTracker.BACKUP).getHost();
    await(() -> sam.lookedUp(host), "tracker lookup over fake SAM before metadata");
    local.engine.download(ti, save, null, null);
    TorrentHandle full =
        LocalEngine.Events.next(local.events.added, "members.mp3").getTorrentHandle();
    assertEquals(PeerNetworks.I2P_ONLY, full.peerNetworks());
    assertTrue(full.trackers().isEmpty());
    // Same state as a magnet receiving the private info dictionary on its existing handle.
    full.addTracker(new AnnounceEntry(I2pTracker.BACKUP));
    assertEquals(1, full.trackers().size());
    I2pTracker.metadataReceived(full);
    assertTrue(full.trackers().isEmpty());
  }

  @Test
  void temporaryMetadataFetchUsesTheBackupEvenWithoutAnAddAlert() throws Exception {
    sam = FakeSamBridge.start();
    local = LocalEngine.start(dir);
    useBridge(sam.port());
    await(local.engine::isI2pUsable, "SAM is usable");
    TorrentInfo ti = album("fetch");
    local.engine.setNetworkMode(local.engine.canonicalInfoHash(ti), TorrentNetworkMode.I2P_ONLY);
    String uri = ti.makeMagnetUri();
    Thread fetch = new Thread(() -> local.engine.fetchMagnet(uri, 60, dir.toFile()), "fetch");
    fetch.start();
    try {
      String host = java.net.URI.create(I2pTracker.BACKUP).getHost();
      await(() -> sam.lookedUp(host), "temporary handle looked up DG2");
    } finally {
      fetch.interrupt();
      fetch.join();
    }
  }

  @Test
  void originalI2pTrackersSurviveEvenWhenTheyAreDg2() throws Exception {
    sam = FakeSamBridge.start();
    local = LocalEngine.start(dir);
    useBridge(sam.port());
    await(local.engine::isI2pUsable, "SAM is usable");
    for (boolean magnet : new boolean[] {false, true}) {
      String name = magnet ? "user-magnet" : "user-file";
      TorrentInfo ti = album(name);
      ti.addTracker(I2pTracker.BACKUP, 0);
      local.engine.setNetworkMode(local.engine.canonicalInfoHash(ti), TorrentNetworkMode.I2P_ONLY);
      var save = dir.resolve("save").toFile();
      if (magnet) local.engine.download(ti.makeMagnetUri(), save, new torrent_flags_t());
      else local.engine.download(ti, save, null, null);
      BTDownload dl = LocalEngine.Events.next(local.events.added, name);
      assertTrue(dl.getTorrentHandle().isI2pTorrent());
      assertEquals(
          java.util.List.of(I2pTracker.BACKUP),
          AddTorrentParams.parseMagnetUri(dl.magnetUri()).trackers());
      assertTrue(dl.setNetworkMode(TorrentNetworkMode.MIXED));
      // The old handle, dead until the torrent is added again, answers AUTO and no I2P.
      await(
          () ->
              dl.getTorrentHandle().peerNetworks() == PeerNetworks.AUTO
                  && dl.getTorrentHandle().inSession(),
          "back to AUTO");
      assertTrue(dl.getTorrentHandle().isI2pTorrent());
      assertEquals(java.util.Set.of(I2pTracker.BACKUP), dl.trackers());
    }
    TorrentInfo ti = album("other");
    ti.addTracker("http://other.I2P:8080/announce", 1);
    local.engine.setNetworkMode(local.engine.canonicalInfoHash(ti), TorrentNetworkMode.I2P_ONLY);
    local.engine.download(ti, dir.resolve("save").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.added, "other");
    assertEquals(1, dl.getTorrentHandle().trackers().size());
    assertFalse(dl.trackers().contains(I2pTracker.BACKUP));
  }

  @Test
  void backupFollowsRouterAndOnlyExplicitI2pOnlyHandles() throws Exception {
    sam = FakeSamBridge.start();
    local = LocalEngine.start(dir);
    useBridge(sam.port());
    await(local.engine::isI2pUsable, "SAM is usable");
    assertTrue(add("mixed", TorrentNetworkMode.MIXED).getTorrentHandle().trackers().isEmpty());
    assertTrue(
        add("clear", TorrentNetworkMode.CLEARNET_ONLY).getTorrentHandle().trackers().isEmpty());
    BTDownload dl = add("only", TorrentNetworkMode.I2P_ONLY);
    TorrentHandle handle = dl.getTorrentHandle();
    local.engine.applyNetworkPolicy(handle);
    assertEquals(1, handle.trackers().size());
    handle.addTracker(new AnnounceEntry("http://added.i2p/announce"));
    local.engine.applyNetworkPolicy(handle);
    assertEquals(1, handle.trackers().size());
    assertEquals("http://added.i2p/announce", handle.trackers().get(0).url());
    dl.trackers(java.util.Set.of());
    assertEquals(I2pTracker.BACKUP, handle.trackers().get(0).url());
    turnI2pOff();
    await(() -> handle.trackers().isEmpty(), "withdrawn when the router goes away");
  }

  @Test
  void dhtAllowsBareMagnetUntilPrivateMetadataAndHonorsModeAndShutdown() throws Exception {
    sam = FakeSamBridge.start();
    local = LocalEngine.start(dir);
    BTEngine.setBuiltinI2pReadiness(() -> true);
    useBridge(sam.port());
    await(local.engine::isI2pUsable, "SAM is usable");
    Path file = dir.resolve("private.mp3");
    LocalEngine.content(file, 65536, 123);
    TorrentInfo ti =
        TorrentInfo.bdecode(
            new TorrentBuilder().path(file.toFile()).setPrivate(true).generate().entry().bencode());
    String key = local.engine.canonicalInfoHash(ti);
    var save = dir.resolve("save").toFile();
    local.engine.download(ti.makeMagnetUri(), save, new torrent_flags_t());
    BTDownload magnet = LocalEngine.Events.next(local.events.added, "private.mp3");
    var lookup = local.engine.i2pDownload(magnet.getTorrentHandle(), key);
    await(lookup.allowed(), "a bare magnet can use the I2P DHT");
    assertEquals(I2pDht.State.MAGNET, lookup.state().get());
    assertFalse(lookup.state().get().canAnnounce());
    assertTrue(lookup.needsPeers().getAsBoolean());
    local.engine.download(ti, save, null, null);
    BTDownload full = LocalEngine.Events.next(local.events.added, "private.mp3");
    await(() -> !LocalEngine.isPaused(full), "the private torrent is running");
    assertFalse(lookup.allowed().getAsBoolean());
    assertFalse(local.engine.i2pDownload(full.getTorrentHandle(), key).allowed().getAsBoolean());

    BTDownload mixed = add("mixed-dht", TorrentNetworkMode.MIXED);
    var publicLookup = local.engine.i2pDownload(mixed.getTorrentHandle(), hash(mixed));
    await(publicLookup.allowed(), "public torrent is eligible");
    assertTrue(publicLookup.state().get().canAnnounce());
    local.engine.setNetworkMode(hash(mixed), TorrentNetworkMode.CLEARNET_ONLY);
    assertFalse(publicLookup.allowed().getAsBoolean());
    BTDownload only = add("only-dht", TorrentNetworkMode.I2P_ONLY);
    var onlyLookup = local.engine.i2pDownload(only.getTorrentHandle(), hash(only));
    await(onlyLookup.allowed(), "I2P only is eligible");
    turnI2pOff();
    await(() -> !onlyLookup.allowed().getAsBoolean(), "disabled I2P stops a lookup");
  }

  @Test
  void dhtConnectsUsingTheDestinationHashOverload() throws Exception {
    local = LocalEngine.start(dir);
    var received = new java.util.ArrayList<String>();
    torrent_handle handle =
        new torrent_handle(0, false) {
          @Override
          public void connect_peer(sha256_hash peer) {
            received.add(new Sha256Hash(peer).toString());
          }
        };
    byte[] peer = new byte[32];
    peer[31] = 17;
    local.engine.i2pDownload(new TorrentHandle(handle), "ab".repeat(20)).connect().accept(peer);
    assertEquals(java.util.List.of("00".repeat(31) + "11"), received);
  }

  @Test
  void aRunningI2pOnlyTorrentIsPausedWhenTheRouterDiesAndResumedWhenItComesBack() throws Exception {
    sam = FakeSamBridge.start();
    local = LocalEngine.start(dir);
    useBridge(sam.port());
    BTDownload i2p = add("dies", TorrentNetworkMode.I2P_ONLY);
    BTDownload mixed = add("diesmixed", TorrentNetworkMode.MIXED);
    await(() -> !LocalEngine.isPaused(i2p), "the I2P only torrent runs while the router is up");

    sam.kill(); // the router process dies: libtorrent only sees its SAM accept drop

    await(() -> LocalEngine.isPaused(i2p), "paused because the router went away");
    assertTrue(local.engine.getNetworkBlockReason(hash(i2p)) != null, "it says why");
    assertTrue(i2p.isWaitingForI2p(), "it waits for I2P");
    await(() -> i2p.getState() == TransferState.WAITING_FOR_I2P, "the list says so");
    assertFalse(LocalEngine.isPaused(mixed), "a Mixed torrent is never touched");
    Thread.sleep(5_000);
    assertTrue(LocalEngine.isPaused(i2p), "no flapping while the router is still gone");

    sam.revive();

    await(() -> !LocalEngine.isPaused(i2p), "resumed once the router is usable again");
    assertFalse(LocalEngine.isPaused(mixed));
    assertFalse(i2p.isWaitingForI2p());
  }

  @Test
  void theTorrentsWaitingForI2pAreRememberedAcrossARestart() throws Exception {
    sam = FakeSamBridge.start();
    local = LocalEngine.start(dir);
    useBridge(sam.port());
    BTDownload i2p = add("restart", TorrentNetworkMode.I2P_ONLY);
    String hash = hash(i2p);
    await(() -> !LocalEngine.isPaused(i2p), "runs while I2P is up");
    turnI2pOff();
    await(() -> local.engine.isWaitingForI2p(hash), "waits for I2P");

    local.restart(); // FrostWire quits and opens again, I2P still off
    local.engine.restoreDownloads();
    BTDownload restored = LocalEngine.Events.next(local.events.added, "restart");
    assertTrue(local.engine.isWaitingForI2p(hash), "still waiting after the restart");
    assertTrue(LocalEngine.isPaused(restored), "and still paused");

    useBridge(sam.port());

    await(() -> !LocalEngine.isPaused(restored), "resumed when I2P is usable");
  }

  @Test
  void aBuiltInRouterThatStartedButHasNoTunnelsYetResumesNothing() throws Exception {
    sam = FakeSamBridge.start();
    local = LocalEngine.start(dir);
    BTDownload i2p = add("tunnels", TorrentNetworkMode.I2P_ONLY);
    await(() -> i2p.isWaitingForI2p(), "added while I2P is off: it waits for I2P");
    AtomicBoolean tunnels = new AtomicBoolean(false);
    BTEngine.setBuiltinI2pReadiness(tunnels::get); // the built-in router has STARTED
    useBridge(sam.port());

    await(
        () -> i2p.getNetworkHold() == BTEngine.NetworkHold.I2P_GETTING_READY,
        "it says the router is getting ready");
    Thread.sleep(2_000);
    assertTrue(LocalEngine.isPaused(i2p), "STARTED is not ready: still paused");

    tunnels.set(true);

    await(() -> !LocalEngine.isPaused(i2p), "runs once the tunnels are up");
    assertEquals(null, i2p.getNetworkHold());
  }

  @Test
  void aWaitingTorrentTheUserPausesStaysPausedWhenI2pComesBack() throws Exception {
    sam = FakeSamBridge.start();
    local = LocalEngine.start(dir);
    useBridge(sam.port());
    BTDownload i2p = add("userpause", TorrentNetworkMode.I2P_ONLY);
    await(() -> !LocalEngine.isPaused(i2p), "runs while I2P is up");
    turnI2pOff();
    await(i2p::isWaitingForI2p, "waits for I2P");

    i2p.pause(); // the user takes it over

    assertFalse(i2p.isWaitingForI2p());
    useBridge(sam.port());
    await(() -> local.engine.isI2pUsable(), "I2P is usable again");
    Thread.sleep(1_500);
    assertTrue(LocalEngine.isPaused(i2p), "the user's pause wins");
    await(() -> i2p.getState() == TransferState.PAUSED, "shown as paused, not waiting");
  }

  @Test
  void aTorrentTheUserResumesWhileI2pIsDownWaitsAndRunsWhenItIsBack() throws Exception {
    sam = FakeSamBridge.start();
    local = LocalEngine.start(dir);
    BTDownload i2p = add("userresume", TorrentNetworkMode.I2P_ONLY);
    i2p.pause();
    assertFalse(i2p.isWaitingForI2p());

    i2p.resume(); // I2P is off: it cannot run yet

    assertTrue(i2p.isWaitingForI2p(), "it waits for I2P instead of doing nothing");
    assertTrue(LocalEngine.isPaused(i2p));
    useBridge(sam.port());
    await(() -> !LocalEngine.isPaused(i2p), "runs when I2P is usable");
    assertFalse(i2p.wasPaused());
  }

  @Test
  void aTorrentAlreadyPausedWhenI2pWentAwayStaysPausedWhenItComesBack() throws Exception {
    sam = FakeSamBridge.start();
    local = LocalEngine.start(dir);
    useBridge(sam.port());
    BTDownload running = add("wasrunning", TorrentNetworkMode.I2P_ONLY);
    BTDownload paused = add("waspaused", TorrentNetworkMode.I2P_ONLY);
    await(
        () -> !LocalEngine.isPaused(running) && !LocalEngine.isPaused(paused),
        "both run while I2P is up");
    paused.pauseForPolicy(); // paused by the app (data saving, VPN), not by the user's hand
    await(() -> LocalEngine.isPaused(paused), "paused before I2P went away");

    turnI2pOff();
    await(() -> LocalEngine.isPaused(running), "the running one is paused");

    useBridge(sam.port());

    await(() -> !LocalEngine.isPaused(running), "the running one comes back");
    Thread.sleep(2000);
    assertTrue(LocalEngine.isPaused(paused), "the one that was paused before stays paused");
  }

  /**
   * A router that dies while no torrent uses its session gives libtorrent nothing but a dropped SAM
   * accept, and libtorrent never reconnects to it by itself when it comes back: FrostWire has to
   * notice and ask for the reconnect, or every I2P only torrent added later sits on a dead session.
   */
  @Test
  void aRouterThatCameBackGetsANewSessionFromLibtorrent() throws Exception {
    sam = FakeSamBridge.start();
    local = LocalEngine.start(dir);
    useBridge(sam.port());
    await(() -> sam.accepts() == 1, "libtorrent has its session and waits for incoming peers");

    sam.kill();
    Thread.sleep(3000);
    sam.revive();

    await(() -> sam.sessions() >= 2, "libtorrent opened a new SAM session on the router");
    BTDownload later = add("later", TorrentNetworkMode.I2P_ONLY);
    await(() -> !LocalEngine.isPaused(later), "an I2P only torrent added now runs");
  }

  /** VPN-Drop protection pauses the engine, and a user can turn DHT off: both stop this DHT too. */
  @Test
  void theI2pDhtStopsWithAPausedEngineAndWithTheDhtSetting() throws Exception {
    sam = FakeSamBridge.start();
    local = LocalEngine.start(dir);
    local.engine.startDht();
    assertFalse(local.engine.i2pDhtAllowed(), "I2P is off");
    useBridge(sam.port());
    await(local.engine::i2pDhtAllowed, "I2P is usable");
    local.engine.pause();
    assertFalse(local.engine.i2pDhtAllowed(), "a paused engine");
    local.engine.resume();
    assertTrue(local.engine.i2pDhtAllowed());
    local.engine.stopDht();
    assertFalse(local.engine.i2pDhtAllowed(), "DHT turned off");
    local.engine.startDht();
    assertTrue(local.engine.i2pDhtAllowed());
  }

  /** The reconnect to a router that came back must not undo a settings change made meanwhile. */
  @Test
  void aCheckThatWasRunningDoesNotBringBackTheRouterTheUserTurnedOff() throws Exception {
    sam = FakeSamBridge.start();
    local = LocalEngine.start(dir);
    var turnOff = new java.util.concurrent.atomic.AtomicBoolean();
    var turnedOff = new java.util.concurrent.CountDownLatch(1);
    BTEngine.setBuiltinI2pReadiness(
        () -> {
          if (turnOff.getAndSet(false)) {
            turnI2pOff();
            turnedOff.countDown();
          }
          return true;
        });
    useBridge(sam.port());
    await(local.engine::isI2pUsable, "SAM is usable");
    sam.kill();
    await(() -> !local.engine.isI2pUsable(), "the router went away");
    turnOff.set(true);
    sam.revive();
    assertTrue(turnedOff.await(30, java.util.concurrent.TimeUnit.SECONDS));
    Thread.sleep(1_000);
    assertEquals(
        "",
        local.engine.settings().getString(settings_pack.string_types.i2p_hostname.swigValue()),
        "the old router's address came back");
  }

  private TorrentInfo album(String name) throws Exception {
    Path folder = dir.resolve("content").resolve(name);
    LocalEngine.content(folder.resolve("one.mp3"), 64 * 1024, name.hashCode());
    return LocalEngine.torrent(folder.toFile(), null);
  }
}
