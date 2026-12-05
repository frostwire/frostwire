/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import static com.frostwire.bittorrent.LocalEngine.await;
import static com.frostwire.bittorrent.LocalEngine.torrentFile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.jlibtorrent.SettingsPack;
import com.frostwire.jlibtorrent.TorrentBuilder;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.swig.settings_pack;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * frostwire/frostwire#1304: the engine keeps each torrent's network mode, loads it when it starts
 * and writes it when it changes and when it stops.
 */
@Timeout(120)
class BTEngineNetworkPolicyTest {

  @TempDir Path dir;
  private LocalEngine local;

  @AfterEach
  void stopEngine() {
    if (local != null) {
      local.close();
    }
  }

  @Test
  void aTorrentWithoutAChoiceIsMixed() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("plain");

    assertEquals(
        TorrentNetworkMode.MIXED, local.engine.getNetworkMode(local.engine.canonicalInfoHash(ti)));
    assertFalse(local.engine.networkPolicyFile().exists(), "nothing to write for the default");
  }

  @Test
  void theChoiceIsWrittenInTheBackgroundAndSurvivesARestart() throws Exception {
    local = LocalEngine.start(dir);
    String hash = local.engine.canonicalInfoHash(album("kept"));

    assertTrue(local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY));
    assertEquals(TorrentNetworkMode.I2P_ONLY, local.engine.getNetworkMode(hash));
    await(() -> local.engine.networkPolicyFile().isFile(), "the policy file was written");

    local.restart();

    assertEquals(TorrentNetworkMode.I2P_ONLY, local.engine.getNetworkMode(hash));
  }

  @Test
  void aChoiceMadeJustBeforeShuttingDownIsStillWritten() throws Exception {
    local = LocalEngine.start(dir);
    String hash = local.engine.canonicalInfoHash(album("late"));

    local.engine.setNetworkMode(hash, TorrentNetworkMode.CLEARNET_ONLY);
    local.restart();

    assertEquals(TorrentNetworkMode.CLEARNET_ONLY, local.engine.getNetworkMode(hash));
  }

  @Test
  void aCorruptPolicyFileDoesNotKeepTheEngineFromStarting() throws Exception {
    local = LocalEngine.create(dir);
    Files.write(
        local.engine.networkPolicyFile().toPath(), new byte[] {(byte) 0xff, 0, '=', '\n', '#'});

    local.engine.start();

    assertTrue(local.engine.isRunning());
    assertEquals(
        TorrentNetworkMode.MIXED,
        local.engine.getNetworkMode("0123456789abcdef0123456789abcdef01234567"));
  }

  @Test
  void invalidHashesAndAnEngineThatNeverStartedAreRefused() throws Exception {
    local = LocalEngine.create(dir);
    assertFalse(
        local.engine.setNetworkMode(
            "0123456789abcdef0123456789abcdef01234567", TorrentNetworkMode.I2P_ONLY),
        "no store before start");
    local.engine.start();
    assertFalse(local.engine.setNetworkMode("nope", TorrentNetworkMode.I2P_ONLY));
    assertFalse(local.engine.setNetworkMode(null, TorrentNetworkMode.I2P_ONLY));
  }

  @Test
  void theCanonicalHashOfAHybridTorrentIsItsV1HashAndSharesTheStoresKey() throws Exception {
    local = LocalEngine.create(dir);
    TorrentInfo hybrid = album("hybrid");

    assertEquals(
        TorrentNetworkPolicyStore.canonicalKey(
            hybrid.infoHashV1().toString(), hybrid.infoHashV2().toString()),
        local.engine.canonicalInfoHash(hybrid));
    assertEquals(hybrid.infoHashV1().toHex(), local.engine.canonicalInfoHash(hybrid));
  }

  private static final String SEED = "http://127.0.0.1:9/seed/";

  @Test
  void theReasonToHoldAnI2pOnlyTorrentBackNamesWhatIsMissing() {
    assertTrue(BTEngine.blockReason(false, null).contains("not enabled"));
    assertTrue(
        BTEngine.blockReason(false, "boom").contains("not enabled"), "not enabled comes first");
    assertTrue(BTEngine.blockReason(true, "connection refused").contains("connection refused"));
    assertEquals(null, BTEngine.blockReason(true, null));
  }

  @Test
  void anI2pOnlyTorrentWithoutI2pNeverConnectsToAClearnetPeer() throws Exception {
    // The control: the same transfer, mixed, finishes from the clearnet seeder.
    TorrentInfo ti = album("closed");
    File seedData = dir.resolve("content").toFile();
    local = LocalEngine.start(dir);
    com.frostwire.jlibtorrent.SessionManager seeder = LocalEngine.seed(ti, seedData);
    try {
      var peer = LocalEngine.endpoint(seeder);
      String hash = local.engine.canonicalInfoHash(ti);
      local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);

      local.engine.download(ti, dir.resolve("save").toFile(), null, java.util.List.of(peer));

      BTDownload dl = LocalEngine.Events.next(local.events.added, "closed");
      TorrentHandle th = dl.getTorrentHandle();
      await(() -> local.engine.getNetworkBlockReason(hash) != null, "held back");
      assertTrue(local.engine.getNetworkBlockReason(hash).contains("not enabled"));
      await(() -> LocalEngine.isPaused(dl), "paused");

      dl.resume(); // the user presses resume
      local.engine.download(
          ti, dir.resolve("save").toFile(), null, java.util.List.of(peer)); // and adds it again
      Thread.sleep(3000);

      assertTrue(LocalEngine.isPaused(dl), "still paused");
      assertEquals(0, th.status(true).numPeers(), "no peer, clearnet or otherwise");
      assertFalse(th.status(true).isSeeding() || th.status(true).isFinished());

      // Choosing mixed releases it and it finishes from the seeder.
      local.engine.setNetworkMode(hash, TorrentNetworkMode.MIXED);
      await(() -> local.engine.getNetworkBlockReason(hash) == null, "released");
      // (the peer given at add time was dropped while the torrent was I2P only: hand it over again)
      th.swig().connect_peer(peer.swig());
      await(() -> th.status(true).isSeeding(), "downloaded once allowed");
    } finally {
      seeder.stop();
    }
  }

  @Test
  void aDownloadReadsAndChangesItsOwnNetworkModeAndSaysWhyItIsHeld() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("viadownload");
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.added, "viadownload");
    assertEquals(TorrentNetworkMode.MIXED, dl.getNetworkMode());
    assertEquals(null, dl.getNetworkHold());

    assertTrue(dl.setNetworkMode(TorrentNetworkMode.I2P_ONLY));

    assertEquals(TorrentNetworkMode.I2P_ONLY, dl.getNetworkMode());
    await(() -> dl.getNetworkHold() == BTEngine.NetworkHold.I2P_NOT_ENABLED, "held: no I2P");
    local.engine.applySettings(
        new SettingsPack()
            .setString(settings_pack.string_types.i2p_hostname.swigValue(), "127.0.0.1")
            .setInteger(settings_pack.int_types.i2p_port.swigValue(), 1));
    await(
        () -> dl.getNetworkHold() == BTEngine.NetworkHold.BRIDGE_NOT_USABLE,
        "held: the bridge is unusable");
  }

  @Test
  void aTorrentTheUserPausedStaysPausedWhenTheHoldEnds() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("userpaused");
    String hash = local.engine.canonicalInfoHash(ti);
    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.added, "userpaused");
    await(() -> local.engine.getNetworkBlockReason(hash) != null, "held back");
    dl.pause(); // the user's own pause

    local.engine.setNetworkMode(hash, TorrentNetworkMode.MIXED);
    await(() -> local.engine.getNetworkBlockReason(hash) == null, "released");
    Thread.sleep(1500);

    assertTrue(LocalEngine.isPaused(dl), "the user's pause is respected");
  }

  @Test
  void aMixedTorrentIsNeverHeldBackWhateverI2pIsDoing() throws Exception {
    TorrentInfo ti = album("open");
    File seedData = dir.resolve("content").toFile();
    local = LocalEngine.start(dir);
    com.frostwire.jlibtorrent.SessionManager seeder = LocalEngine.seed(ti, seedData);
    try {
      var peer = LocalEngine.endpoint(seeder);

      local.engine.download(ti, dir.resolve("save").toFile(), null, java.util.List.of(peer));

      BTDownload dl = LocalEngine.Events.next(local.events.added, "open");
      assertEquals(null, local.engine.getNetworkBlockReason(local.engine.canonicalInfoHash(ti)));
      await(() -> dl.getTorrentHandle().status(true).isSeeding(), "downloaded from the seeder");
    } finally {
      seeder.stop();
    }
  }

  @Test
  void aBridgeThatFailsHoldsAnI2pOnlyTorrentBackAndANewBridgeGetsAnotherChance() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("bridge");
    String hash = local.engine.canonicalInfoHash(ti);
    // I2P configured, but nothing listens on the SAM port.
    local.engine.applySettings(
        new SettingsPack()
            .setString(settings_pack.string_types.i2p_hostname.swigValue(), "127.0.0.1")
            .setInteger(settings_pack.int_types.i2p_port.swigValue(), 1));
    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);

    local.engine.download(ti, dir.resolve("content").toFile(), null, null);

    LocalEngine.Events.next(local.events.added, "bridge");
    await(
        () -> {
          String reason = local.engine.getNetworkBlockReason(hash);
          return reason != null && reason.contains("not usable");
        },
        "held back because the SAM bridge failed");
  }

  private static final int ALLOW_MIXED = settings_pack.bool_types.allow_i2p_mixed.swigValue();

  private boolean sessionAllowsMixed() {
    return local.engine.settings().getBoolean(ALLOW_MIXED);
  }

  private void userSetsMixed(boolean on) {
    local.engine.applySettings(new SettingsPack().setBoolean(ALLOW_MIXED, on));
  }

  @Test
  void anI2pOnlyTorrentForcesMixedModeOffAndTheUsersChoiceComesBack() throws Exception {
    local = LocalEngine.start(dir);
    String hash = local.engine.canonicalInfoHash(album("rule"));
    userSetsMixed(true);
    assertTrue(sessionAllowsMixed(), "no I2P only torrent: the user's choice stands");

    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    await(() -> !sessionAllowsMixed(), "mixed mode forced off");

    local.engine.setNetworkMode(hash, TorrentNetworkMode.MIXED);
    await(this::sessionAllowsMixed, "the user's mixed mode is back");
  }

  @Test
  void whileAnI2pOnlyTorrentExistsTheUsersOptionsChangeIsRememberedButNotApplied()
      throws Exception {
    local = LocalEngine.start(dir);
    String hash = local.engine.canonicalInfoHash(album("remembered"));
    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);

    userSetsMixed(true);
    assertFalse(sessionAllowsMixed(), "forced off while I2P only exists");

    local.engine.setNetworkMode(hash, TorrentNetworkMode.CLEARNET_ONLY);
    await(this::sessionAllowsMixed, "the choice made meanwhile applies once none is left");
    userSetsMixed(false);
    assertFalse(sessionAllowsMixed());
  }

  @Test
  void removingTheLastI2pOnlyTorrentGivesTheUsersMixedModeBack() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("gone");
    String hash = local.engine.canonicalInfoHash(ti);
    userSetsMixed(true);
    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    await(() -> !sessionAllowsMixed(), "forced off");

    local.engine.markRemoved(hash);

    await(this::sessionAllowsMixed, "back after the torrent was removed");
    assertEquals(TorrentNetworkMode.MIXED, local.engine.getNetworkMode(hash));
  }

  @Test
  void aSettingsChangeThatLeavesMixedModeAloneDoesNotTouchIt() throws Exception {
    local = LocalEngine.start(dir);
    String hash = local.engine.canonicalInfoHash(album("other"));
    userSetsMixed(true);
    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    await(() -> !sessionAllowsMixed(), "forced off");

    local.engine.applySettings(new SettingsPack().connectionsLimit(123));

    assertFalse(sessionAllowsMixed());
    assertEquals(123, local.engine.settings().connectionsLimit());
  }

  @Test
  void withoutAnyI2pOnlyTorrentTheSessionKeepsTheUsersMixedModeExactly() throws Exception {
    local = LocalEngine.start(dir);
    userSetsMixed(true);
    local.engine.setNetworkMode(
        local.engine.canonicalInfoHash(album("clear")), TorrentNetworkMode.CLEARNET_ONLY);
    local.engine.setNetworkMode(
        local.engine.canonicalInfoHash(album("mix")), TorrentNetworkMode.MIXED);
    local.engine.setNetworkMode(
        local.engine.canonicalInfoHash(album("mix2")), TorrentNetworkMode.MIXED);
    assertTrue(sessionAllowsMixed());
    userSetsMixed(false);
    assertFalse(sessionAllowsMixed());
  }

  @Test
  void theSessionStartsWithMixedModeOffWhenAnI2pOnlyTorrentWasSaved() throws Exception {
    local = LocalEngine.create(dir);
    local.ctx.i2pEnabled = true;
    local.ctx.i2pHostname = "127.0.0.1";
    local.ctx.i2pPort = 1; // nothing listens here: the SAM bridge is unreachable
    local.ctx.i2pAllowMixed = true;
    Files.writeString(
        local.engine.networkPolicyFile().toPath(),
        "0123456789abcdef0123456789abcdef01234567=I2P_ONLY\n");

    local.engine.start();

    assertFalse(sessionAllowsMixed());
    local.engine.setNetworkMode(
        "0123456789abcdef0123456789abcdef01234567", TorrentNetworkMode.MIXED);
    await(this::sessionAllowsMixed, "the user's choice (mixed) is back");
  }

  @Test
  void onlyAnI2pOnlyTorrentIsAddedWithTheI2pFlag() throws Exception {
    local = LocalEngine.start(dir);
    String hash = local.engine.canonicalInfoHash(album("flags"));
    var paused = com.frostwire.jlibtorrent.TorrentFlags.PAUSED;

    assertEquals(paused, local.engine.networkAddFlags(hash, paused), "mixed: untouched");
    local.engine.setNetworkMode(hash, TorrentNetworkMode.CLEARNET_ONLY);
    assertEquals(paused, local.engine.networkAddFlags(hash, paused), "clearnet only: untouched");
    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    var flags = local.engine.networkAddFlags(hash, paused);

    assertTrue(flags.and_(TorrentNetworkFlags.i2pTorrent()).nonZero());
    assertTrue(flags.and_(paused).nonZero(), "the caller's flags are kept");
    assertFalse(paused.and_(TorrentNetworkFlags.i2pTorrent()).nonZero(), "the base is not mutated");
  }

  @Test
  void anI2pOnlyTorrentIsAddedAsAnI2pTorrentWithoutWebSeeds() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = albumWithWebSeed("i2ponly");
    local.engine.setNetworkMode(local.engine.canonicalInfoHash(ti), TorrentNetworkMode.I2P_ONLY);

    local.engine.download(ti, dir.resolve("content").toFile(), null, null);

    TorrentHandle th = LocalEngine.Events.next(local.events.added, "i2ponly").getTorrentHandle();
    await(() -> TorrentNetworkFlags.isI2pTorrent(th), "the torrent is flagged as I2P");
    await(() -> th.urlSeeds().isEmpty(), "its web seeds are gone");
  }

  @Test
  void aMixedTorrentIsExactlyWhatItWasBeforeTheChoiceExisted() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = albumWithWebSeed("mixed");

    local.engine.download(ti, dir.resolve("content").toFile(), null, null);

    TorrentHandle th = LocalEngine.Events.next(local.events.added, "mixed").getTorrentHandle();
    assertFalse(TorrentNetworkFlags.isI2pTorrent(th));
    assertEquals(List.of(SEED), th.urlSeeds());
    local.engine.applyNetworkPolicy(th);
    assertFalse(TorrentNetworkFlags.isI2pTorrent(th), "applying the default changes nothing");
    assertEquals(List.of(SEED), th.urlSeeds());
  }

  @Test
  void aClearnetOnlyTorrentIsNotFlaggedAndKeepsItsWebSeeds() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = albumWithWebSeed("clearnet");
    local.engine.setNetworkMode(
        local.engine.canonicalInfoHash(ti), TorrentNetworkMode.CLEARNET_ONLY);

    local.engine.download(ti, dir.resolve("content").toFile(), null, null);

    TorrentHandle th = LocalEngine.Events.next(local.events.added, "clearnet").getTorrentHandle();
    assertFalse(TorrentNetworkFlags.isI2pTorrent(th));
    assertEquals(List.of(SEED), th.urlSeeds());
  }

  @Test
  void changingTheModeOfARunningTorrentFlipsTheFlagBothWays() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = albumWithWebSeed("flip");
    String hash = local.engine.canonicalInfoHash(ti);
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    TorrentHandle th = LocalEngine.Events.next(local.events.added, "flip").getTorrentHandle();
    assertFalse(TorrentNetworkFlags.isI2pTorrent(th));

    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    await(() -> TorrentNetworkFlags.isI2pTorrent(th), "flagged after choosing I2P only");
    await(() -> th.urlSeeds().isEmpty(), "web seeds removed after choosing I2P only");

    local.engine.setNetworkMode(hash, TorrentNetworkMode.MIXED);
    await(() -> !TorrentNetworkFlags.isI2pTorrent(th), "flag cleared after choosing mixed");
  }

  @Test
  void aTorrentWithAnI2pTrackerKeepsItsFlagWhenTheModeGoesBackToMixed() throws Exception {
    local = LocalEngine.start(dir);
    Path folder = dir.resolve("content").resolve("native");
    LocalEngine.content(folder.resolve("one.mp3"), 64 * 1024, 7);
    TorrentInfo ti =
        TorrentInfo.bdecode(
            new TorrentBuilder()
                .path(folder.toFile())
                .addTracker("http://tracker.example.i2p/announce")
                .generate()
                .entry()
                .bencode());

    local.engine.download(ti, dir.resolve("content").toFile(), null, null);

    TorrentHandle th = LocalEngine.Events.next(local.events.added, "native").getTorrentHandle();
    String hash = local.engine.canonicalInfoHash(ti);
    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    await(() -> TorrentNetworkFlags.isI2pTorrent(th), "flagged after choosing I2P only");

    local.engine.setNetworkMode(hash, TorrentNetworkMode.MIXED);
    local.engine.applyNetworkPolicy(th);
    assertTrue(TorrentNetworkFlags.isI2pTorrent(th), "an .i2p tracker keeps libtorrent's flag");
  }

  @Test
  void aRestoredTorrentGetsItsChoiceBeforeAnyoneHearsOfIt() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = albumWithWebSeed("restored");
    File torrent = torrentFile(ti, dir.resolve("in/restored.torrent"));
    String hash = ti.infoHashV1().toHex();
    local.engine.download(torrent, dir.resolve("save").toFile(), null);
    LocalEngine.Events.next(local.events.added, "restored");
    await(() -> local.engine.resumeTorrentFile(hash).isFile(), "the session copy of the torrent");
    await(() -> local.engine.readSavePath(hash) != null, "the resume data was written");

    local.restart(
        () -> Files.writeString(local.engine.networkPolicyFile().toPath(), hash + "=I2P_ONLY\n"));
    local.engine.restoreDownloads();

    TorrentHandle th = LocalEngine.Events.next(local.events.added, "restored").getTorrentHandle();
    assertTrue(TorrentNetworkFlags.isI2pTorrent(th), "flagged by the time it was announced");
    await(() -> th.urlSeeds().isEmpty(), "web seeds removed");
  }

  /**
   * The choice file is damaged at the next start: every torrent then looks mixed, but the flag an
   * earlier session put on an I2P only torrent must not be cleared (its address would leak).
   */
  @Test
  void aTorrentKeepsItsI2pFlagWhenThePolicyFileCannotBeRead() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = albumWithWebSeed("damaged");
    File torrent = torrentFile(ti, dir.resolve("in/damaged.torrent"));
    String hash = ti.infoHashV1().toHex();
    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    local.engine.download(torrent, dir.resolve("save").toFile(), null);
    TorrentHandle first = LocalEngine.Events.next(local.events.added, "damaged").getTorrentHandle();
    await(() -> TorrentNetworkFlags.isI2pTorrent(first), "flagged");
    await(() -> local.engine.resumeTorrentFile(hash).isFile(), "the session copy of the torrent");
    await(() -> local.engine.readSavePath(hash) != null, "the resume data was written");

    local.restart(
        () ->
            Files.write(
                local.engine.networkPolicyFile().toPath(),
                new byte[] {(byte) 0xff, 0, '=', '\n', 'x'}));
    local.engine.restoreDownloads();

    TorrentHandle th = LocalEngine.Events.next(local.events.added, "damaged").getTorrentHandle();
    assertEquals(TorrentNetworkMode.MIXED, local.engine.getNetworkMode(hash));
    Thread.sleep(2000);
    assertTrue(TorrentNetworkFlags.isI2pTorrent(th), "the I2P flag survives an unreadable policy");
  }

  /**
   * libtorrent posts an i2p_alert only on failure and retries silently, so a router that was still
   * starting when the first connect failed must not hold I2P only torrents back forever.
   */
  @Test
  void aBridgeErrorExpiresSoARouterThatCameUpGetsAnotherChance() throws Exception {
    long ttl = BTEngine.BRIDGE_ERROR_TTL_MS;
    BTEngine.BRIDGE_ERROR_TTL_MS = 300;
    try {
      local = LocalEngine.start(dir);

      local.engine.bridgeFailed("connection refused");

      assertEquals("connection refused", local.engine.bridgeError());
      await(() -> local.engine.bridgeError() == null, "the error expired");
    } finally {
      BTEngine.BRIDGE_ERROR_TTL_MS = ttl;
    }
  }

  @Test
  void aNewerBridgeErrorIsNotClearedByTheTimerOfAnOlderOne() throws Exception {
    long ttl = BTEngine.BRIDGE_ERROR_TTL_MS;
    BTEngine.BRIDGE_ERROR_TTL_MS = 1500;
    try {
      local = LocalEngine.start(dir);
      local.engine.bridgeFailed("first");
      Thread.sleep(1000);
      local.engine.bridgeFailed("second");
      Thread.sleep(900); // the first timer fired at 1500, the second one has 1100 ms to go

      assertEquals("second", local.engine.bridgeError());
    } finally {
      BTEngine.BRIDGE_ERROR_TTL_MS = ttl;
    }
  }

  /**
   * Choosing I2P only for a torrent that is already connected to clearnet peers must end those
   * connections: the I2P flag alone only stops new ones. A SAM bridge that never answers stands in
   * for a router, so the torrent is not held back.
   */
  @Test
  void choosingI2pOnlyForARunningTorrentDisconnectsItsClearnetPeers() throws Exception {
    // big enough, and the seeder slow enough, that the transfer is still running when we choose
    Path folder = dir.resolve("content").resolve("running");
    LocalEngine.content(folder.resolve("one.mp3"), 16 * 1024 * 1024, 7);
    TorrentInfo ti = LocalEngine.torrent(folder.toFile(), null);
    File seedData = dir.resolve("content").toFile();
    local = LocalEngine.start(dir);
    com.frostwire.jlibtorrent.SessionManager seeder = LocalEngine.seed(ti, seedData);
    try (java.net.ServerSocket silentSam = new java.net.ServerSocket(0)) {
      local.engine.applySettings(
          new SettingsPack()
              .setString(settings_pack.string_types.i2p_hostname.swigValue(), "127.0.0.1")
              .setInteger(settings_pack.int_types.i2p_port.swigValue(), silentSam.getLocalPort()));
      var peer = LocalEngine.endpoint(seeder);
      String hash = local.engine.canonicalInfoHash(ti);
      local.engine.download(ti, dir.resolve("save").toFile(), null, java.util.List.of(peer));
      TorrentHandle th = LocalEngine.Events.next(local.events.added, "running").getTorrentHandle();
      th.setDownloadLimit(1000); // a 16 MB transfer that takes hours: the peer stays connected
      await(() -> th.status(true).numPeers() > 0, "connected to the clearnet seeder");

      local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);

      await(() -> TorrentNetworkFlags.isI2pTorrent(th), "flagged");
      await(() -> th.status(true).numPeers() == 0, "the clearnet connection was ended");
      assertEquals(null, local.engine.getNetworkBlockReason(hash), "not held back: I2P is set up");
    } finally {
      seeder.stop();
    }
  }

  @Test
  void modesChangedFromManyThreadsWhileTorrentsAreAddedSettleOnTheFinalChoice() throws Exception {
    local = LocalEngine.start(dir);
    int count = 6;
    List<TorrentInfo> torrents = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      torrents.add(albumWithWebSeed("race" + i));
    }
    ExecutorService pool = Executors.newFixedThreadPool(4);
    List<Future<?>> work = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      TorrentInfo ti = torrents.get(i);
      String hash = local.engine.canonicalInfoHash(ti);
      boolean finalI2p = i % 2 == 0;
      work.add(
          pool.submit(
              () -> {
                for (int n = 0; n < 20; n++) {
                  local.engine.setNetworkMode(
                      hash, n % 2 == 0 ? TorrentNetworkMode.I2P_ONLY : TorrentNetworkMode.MIXED);
                }
                local.engine.setNetworkMode(
                    hash, finalI2p ? TorrentNetworkMode.I2P_ONLY : TorrentNetworkMode.MIXED);
              }));
      work.add(
          pool.submit(
              () -> local.engine.download(ti, dir.resolve("content").toFile(), null, null)));
    }
    for (Future<?> f : work) {
      f.get(60, TimeUnit.SECONDS);
    }
    pool.shutdownNow();

    String[] names = new String[count];
    for (int i = 0; i < count; i++) {
      names[i] = "race" + i;
    }
    Map<String, BTDownload> added = LocalEngine.Events.nextEach(local.events.added, names);
    for (int i = 0; i < count; i++) {
      boolean i2p = i % 2 == 0;
      TorrentHandle th = added.get("race" + i).getTorrentHandle();
      await(
          () -> TorrentNetworkFlags.isI2pTorrent(th) == i2p,
          "torrent " + th.infoHash() + " settled on I2P only = " + i2p);
    }
  }

  /**
   * setNetworkMode() turns the session's mixed mode off on a background queue; a torrent added
   * right after must not be added while it is still on (it would reach the DHT and clearnet
   * trackers).
   */
  @Test
  void anI2pOnlyTorrentIsNeverAddedWhileMixedModeIsStillOn() throws Exception {
    local = LocalEngine.start(dir);
    userSetsMixed(true);
    assertTrue(sessionAllowsMixed());
    TorrentInfo ti = album("nomix");
    String hash = local.engine.canonicalInfoHash(ti);
    java.lang.reflect.Field f = BTEngine.class.getDeclaredField("networkPolicyQueue");
    f.setAccessible(true);
    ExecutorService queue = (ExecutorService) f.get(local.engine);
    java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
    queue.execute(
        () -> {
          try {
            release.await(30, TimeUnit.SECONDS);
          } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
          }
        });
    try {
      local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY); // its refresh waits behind us

      local.engine.networkAddFlags(hash, com.frostwire.jlibtorrent.TorrentFlags.PAUSED);

      assertFalse(sessionAllowsMixed(), "mixed mode is off before the torrent can be added");
    } finally {
      release.countDown();
    }
  }

  @Test
  void aRemovedTorrentIsNoLongerHeldBack() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("gone");
    String hash = local.engine.canonicalInfoHash(ti);
    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    LocalEngine.Events.next(local.events.added, "gone");
    await(() -> local.engine.getNetworkBlockReason(hash) != null, "held back");

    local.engine.markRemoved(hash);

    assertEquals(null, local.engine.getNetworkBlockReason(hash), "the hold goes with the torrent");
    assertEquals(TorrentNetworkMode.MIXED, local.engine.getNetworkMode(hash));
  }

  // ---- frostwire/frostwire#1304: the default network for new torrents ----

  private void defaultIs(TorrentNetworkMode mode) {
    local.ctx.newTorrentNetworkMode = () -> mode;
  }

  @Test
  void withAnI2pOnlyDefaultANewTorrentIsAddedI2pOnlyAndKeepsItWhenTheDefaultChanges()
      throws Exception {
    local = LocalEngine.start(dir);
    defaultIs(TorrentNetworkMode.I2P_ONLY);
    TorrentInfo ti = albumWithWebSeed("newdefault");
    String hash = local.engine.canonicalInfoHash(ti);

    local.engine.download(ti, dir.resolve("content").toFile(), null, null);

    TorrentHandle th = LocalEngine.Events.next(local.events.added, "newdefault").getTorrentHandle();
    assertEquals(TorrentNetworkMode.I2P_ONLY, local.engine.getNetworkMode(hash));
    await(() -> TorrentNetworkFlags.isI2pTorrent(th), "flagged as I2P from the add");
    await(() -> th.urlSeeds().isEmpty(), "its web seeds are gone");
    await(() -> local.engine.networkPolicyFile().isFile(), "the resolved mode was written");

    defaultIs(TorrentNetworkMode.MIXED);
    local.restart();

    assertEquals(
        TorrentNetworkMode.I2P_ONLY,
        local.engine.getNetworkMode(hash),
        "changing the default later does not flip a torrent that was added under it");
  }

  @Test
  void aClearnetOnlyDefaultIsRecordedForNewTorrentsToo() throws Exception {
    local = LocalEngine.start(dir);
    defaultIs(TorrentNetworkMode.CLEARNET_ONLY);
    TorrentInfo ti = albumWithWebSeed("clearnetdefault");

    local.engine.download(ti, dir.resolve("content").toFile(), null, null);

    LocalEngine.Events.next(local.events.added, "clearnetdefault");
    assertEquals(
        TorrentNetworkMode.CLEARNET_ONLY,
        local.engine.getNetworkMode(local.engine.canonicalInfoHash(ti)));
  }

  @Test
  void aTorrentAlreadyInTheSessionIsNotChangedByANewDefault() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = albumWithWebSeed("existing");
    String hash = local.engine.canonicalInfoHash(ti);
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    LocalEngine.Events.next(local.events.added, "existing");

    defaultIs(TorrentNetworkMode.I2P_ONLY);
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);

    assertEquals(TorrentNetworkMode.MIXED, local.engine.getNetworkMode(hash));
    assertFalse(local.engine.networkPolicyFile().exists(), "nothing written for it");
  }

  @Test
  void aTorrentRestoredFromAnEarlierSessionNeverTakesTheDefault() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = albumWithWebSeed("restoredmixed");
    File torrent = torrentFile(ti, dir.resolve("in/restoredmixed.torrent"));
    String hash = ti.infoHashV1().toHex();
    local.engine.download(torrent, dir.resolve("save").toFile(), null);
    LocalEngine.Events.next(local.events.added, "restoredmixed");
    await(() -> local.engine.resumeTorrentFile(hash).isFile(), "the session copy of the torrent");
    await(() -> local.engine.readSavePath(hash) != null, "the resume data was written");

    defaultIs(TorrentNetworkMode.I2P_ONLY);
    defaultIs(TorrentNetworkMode.I2P_ONLY);
    local.restart();
    local.engine.restoreDownloads();

    TorrentHandle th =
        LocalEngine.Events.next(local.events.added, "restoredmixed").getTorrentHandle();
    assertEquals(TorrentNetworkMode.MIXED, local.engine.getNetworkMode(hash));
    assertFalse(TorrentNetworkFlags.isI2pTorrent(th));
  }

  @Test
  void aMixedChoiceMadeWhileAddingBeatsAnI2pOnlyDefaultOnce() throws Exception {
    local = LocalEngine.start(dir);
    defaultIs(TorrentNetworkMode.I2P_ONLY);
    TorrentInfo ti = albumWithWebSeed("chosenmixed");
    String hash = local.engine.canonicalInfoHash(ti);

    assertTrue(local.engine.setNetworkModeBeforeAdd(hash, TorrentNetworkMode.MIXED));
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);

    TorrentHandle th =
        LocalEngine.Events.next(local.events.added, "chosenmixed").getTorrentHandle();
    assertEquals(TorrentNetworkMode.MIXED, local.engine.getNetworkMode(hash));
    assertFalse(TorrentNetworkFlags.isI2pTorrent(th));
    assertEquals(List.of(SEED), th.urlSeeds());

    // The choice is used up: the same torrent added again from scratch gets the default
    var sha1 = th.infoHash();
    local.engine.remove(th);
    await(() -> local.engine.find(sha1) == null, "removed");
    TorrentInfo again = albumWithWebSeed("chosenmixed");
    local.engine.download(again, dir.resolve("content").toFile(), null, null);
    LocalEngine.Events.next(local.events.added, "chosenmixed");
    assertEquals(TorrentNetworkMode.I2P_ONLY, local.engine.getNetworkMode(hash));
  }

  @Test
  void aDefaultThatCannotBeRecordedRefusesTheTorrentInsteadOfAddingItClearnet() throws Exception {
    local = LocalEngine.start(dir);
    defaultIs(TorrentNetworkMode.I2P_ONLY);

    assertThrows(IllegalStateException.class, () -> local.engine.prepareNewTorrentMode(null));
    defaultIs(TorrentNetworkMode.MIXED);
    local.engine.prepareNewTorrentMode(null);
  }

  @Test
  void aBrokenDefaultSettingFailsClosed() throws Exception {
    local = LocalEngine.start(dir);
    local.ctx.newTorrentNetworkMode =
        () -> {
          throw new IllegalStateException("settings unreadable");
        };

    assertEquals(TorrentNetworkMode.I2P_ONLY, local.engine.newTorrentNetworkMode());
    local.ctx.newTorrentNetworkMode = () -> null;
    assertEquals(TorrentNetworkMode.MIXED, local.engine.newTorrentNetworkMode());
  }

  @Test
  void aMagnetMetadataFetchWithAnI2pOnlyDefaultNeverTouchesTheClearnetWithoutI2p()
      throws Exception {
    local = LocalEngine.start(dir);
    defaultIs(TorrentNetworkMode.I2P_ONLY);
    String hash = "89abcdef0123456789abcdef0123456789abcdef";
    String magnet = "magnet:?xt=urn:btih:" + hash + "&tr=http%3A%2F%2F127.0.0.1%3A1%2Fannounce";

    long start = System.nanoTime();
    byte[] metadata = local.engine.fetchMagnet(magnet, 30, dir.toFile());
    long seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start);

    assertEquals(null, metadata);
    assertTrue(seconds < 10, "no I2P: refused at once, not tried for 30 s over the clearnet");
    assertTrue(local.engine.metadataFetchIsI2pOnly(hash));
    assertEquals(0, local.engine.getTorrentHandles().length, "nothing was added to the session");
  }

  @Test
  void aMagnetAddedWithAnI2pOnlyDefaultHasNoWebSeedsPeersOrClearnetTrackers() throws Exception {
    local = LocalEngine.start(dir);
    defaultIs(TorrentNetworkMode.I2P_ONLY);
    String hash = "fedcba9876543210fedcba9876543210fedcba98";
    String magnet =
        "magnet:?xt=urn:btih:"
            + hash
            + "&dn=magnetdefault&ws=http%3A%2F%2F127.0.0.1%3A1%2Fseed"
            + "&x.pe=127.0.0.1%3A1&tr=http%3A%2F%2F127.0.0.1%3A1%2Fannounce"
            + "&tr=http%3A%2F%2Ftracker.example.i2p%2Fannounce";

    local.engine.download(magnet, dir.resolve("content").toFile(), null);

    TorrentHandle th =
        LocalEngine.Events.next(local.events.added, "magnetdefault").getTorrentHandle();
    assertEquals(TorrentNetworkMode.I2P_ONLY, local.engine.getNetworkMode(hash));
    assertTrue(TorrentNetworkFlags.isI2pTorrent(th));
    assertTrue(th.urlSeeds().isEmpty());
    for (var tracker : th.trackers()) {
      assertTrue(
          BTEngine.isI2pTrackerUrl(tracker.url()), "clearnet tracker kept: " + tracker.url());
    }
    await(() -> local.engine.getNetworkBlockReason(hash) != null, "held back without I2P");
  }

  @Test
  void stripClearnetKeepsOnlyI2pTrackers() {
    var params =
        com.frostwire.jlibtorrent.AddTorrentParams.parseMagnetUri(
            "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"
                + "&ws=http%3A%2F%2Fa.example%2Fs&x.pe=127.0.0.1%3A1"
                + "&tr=udp%3A%2F%2Ft.example%3A1%2Fannounce"
                + "&tr=http%3A%2F%2Ftracker.example.i2p%2Fannounce");

    BTEngine.stripClearnet(params);

    assertTrue(params.urlSeeds().isEmpty());
    assertTrue(params.peers().isEmpty());
    assertEquals(List.of("http://tracker.example.i2p/announce"), params.trackers());
    assertFalse(BTEngine.isI2pTrackerUrl("http://t.example/announce"));
    assertFalse(BTEngine.isI2pTrackerUrl(null));
    assertFalse(BTEngine.isI2pTrackerUrl("not a url"));
    assertTrue(BTEngine.isI2pTrackerUrl("http://X.I2P/announce"));
  }

  private TorrentInfo albumWithWebSeed(String name) throws Exception {
    TorrentInfo ti = album(name);
    ti.addUrlSeed(SEED);
    return ti;
  }

  private TorrentInfo album(String name) throws Exception {
    Path folder = dir.resolve("content").resolve(name);
    LocalEngine.content(folder.resolve("one.mp3"), 64 * 1024, name.hashCode());
    return LocalEngine.torrent(folder.toFile(), null);
  }
}
