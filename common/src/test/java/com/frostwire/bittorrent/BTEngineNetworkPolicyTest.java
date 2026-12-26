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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.jlibtorrent.AddTorrentParams;
import com.frostwire.jlibtorrent.PeerNetworks;
import com.frostwire.jlibtorrent.SettingsPack;
import com.frostwire.jlibtorrent.TorrentBuilder;
import com.frostwire.jlibtorrent.TorrentFlags;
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
      // (added again as mixed: the handle is a new one, the download follows it)
      await(() -> networksOf(dl) == PeerNetworks.AUTO, "added again as mixed");
      dl.getTorrentHandle().swig().connect_peer(peer.swig());
      await(() -> dl.getTorrentHandle().status(true).isSeeding(), "downloaded once allowed");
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

  /**
   * libtorrent posts an i2p_alert only on failure and retries silently, so an error used to expire
   * on a timer, which resumed I2P only torrents while the router was still down (and paused them
   * again at the next error). Now only the router proving usable again ends it.
   */
  @Test
  void aBridgeErrorIsNotForgottenByTheClockOnlyByAUsableRouter() throws Exception {
    local = LocalEngine.start(dir);
    local.engine.applySettings(
        new SettingsPack()
            .setString(settings_pack.string_types.i2p_hostname.swigValue(), "127.0.0.1")
            .setInteger(settings_pack.int_types.i2p_port.swigValue(), 1));
    await(() -> local.engine.bridgeError() != null, "libtorrent reported the bridge failed");
    Thread.sleep(1500);
    assertTrue(local.engine.bridgeError() != null, "still failed: nothing answers");
    assertFalse(local.engine.isI2pUsable());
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

  @Test
  void aPauseJustBeforeAModeChangeIsKeptEvenWhenAnOlderSaveAnswersFirst() throws Exception {
    // frostwire/frostwire#1718: a resume save requested while the torrent ran answers before the
    // one the mode change asks for, and it says "running"; added from it, a torrent the user had
    // just paused started again.
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("stale");
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.added, "stale");
    await(() -> !LocalEngine.isPaused(dl), "running");
    TorrentHandle running = dl.getTorrentHandle();

    // After the capture listens, before it asks: a save of the running torrent, then the pause.
    local.engine.beforeResumeCapture =
        () -> {
          running.saveResumeData(TorrentHandle.SAVE_INFO_DICT);
          dl.pause();
        };
    try {
      assertTrue(dl.setNetworkMode(TorrentNetworkMode.CLEARNET_ONLY));
      await(() -> networksOf(dl) == PeerNetworks.CLEARNET_ONLY, "added again as clearnet only");
    } finally {
      local.engine.beforeResumeCapture = () -> {};
    }

    assertTrue(LocalEngine.isPaused(dl), "paused by the user stays paused");
    Thread.sleep(1500);
    assertTrue(LocalEngine.isPaused(dl), "and is not started by the queue a moment later");
  }

  @Test
  void aSaveWithoutTheTorrentsInfoThatAnswersFirstIsNotTakenForTheModeChange() throws Exception {
    // CI runs 50690697408 and 50874928967: the save BTDownload.pause() starts (without the info
    // dictionary) answered before the mode change's own; added from it, the paused torrent came
    // back as a bare info hash waiting for its metadata, with no progress, for good.
    TorrentHandle after = pausedTorrentReAddedAfter("noinfo", TorrentHandle::saveResumeData);

    assertTrue(after.status(true).hasMetadata(), "added again with its metadata");
    assertEquals(64 * 1024, after.status(true).totalWantedDone(), "and its progress");
  }

  @Test
  void aConditionalSaveThatFailsFirstDoesNotCancelTheModeChange() throws Exception {
    // A periodic save (only if modified) of an unchanged torrent fails "not modified"; that is not
    // the answer to the mode change's save, which must still go on.
    TorrentHandle after =
        pausedTorrentReAddedAfter(
            "notmodified",
            th -> {
              th.saveResumeData();
              th.saveResumeData(TorrentHandle.ONLY_IF_MODIFIED);
            });

    assertTrue(after.status(true).hasMetadata(), "added again with its metadata");
    assertEquals(64 * 1024, after.status(true).totalWantedDone(), "and its progress");
  }

  /**
   * The resume data only has the pieces that are in the files already. On Windows, where that takes
   * longer, a torrent changed right after its download lost up to all of its progress.
   */
  @Test
  void whatIsStillInMemoryIsWrittenBeforeTheProgressIsRead() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("flushed");
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.added, "flushed");
    TorrentHandle before = dl.getTorrentHandle();
    await(() -> before.status(true).isFinished(), "complete");
    var flushes = new java.util.concurrent.atomic.AtomicInteger();
    local.engine.addListener(
        new com.frostwire.jlibtorrent.AlertListener() {
          @Override
          public int[] types() {
            return new int[] {com.frostwire.jlibtorrent.alerts.AlertType.CACHE_FLUSHED.swig()};
          }

          @Override
          public void alert(com.frostwire.jlibtorrent.alerts.Alert<?> alert) {
            flushes.incrementAndGet();
          }
        });
    Thread.sleep(500); // the flush libtorrent does by itself when a torrent finishes
    int own = flushes.get();
    var whenRead = new java.util.concurrent.atomic.AtomicInteger(-1);
    local.engine.beforeResumeCapture = () -> whenRead.set(flushes.get());
    try {
      assertTrue(dl.setNetworkMode(TorrentNetworkMode.CLEARNET_ONLY));
      await(() -> networksOf(dl) == PeerNetworks.CLEARNET_ONLY, "added again as clearnet only");
    } finally {
      local.engine.beforeResumeCapture = () -> {};
    }

    assertTrue(whenRead.get() > own, "written to the disk first");
  }

  @Test
  void aTorrentStillWaitingForItsMetadataChangesItsMode() throws Exception {
    // It has no info dictionary to wait for: its resume data without one is the answer.
    local = LocalEngine.start(dir);
    local.engine.download(
        album("nometadata").makeMagnetUri(),
        dir.resolve("content").toFile(),
        new com.frostwire.jlibtorrent.swig.torrent_flags_t());
    BTDownload dl = LocalEngine.Events.next(local.events.added, "nometadata");
    assertFalse(dl.getTorrentHandle().status(true).hasMetadata(), "no metadata yet");

    long start = System.nanoTime();
    assertTrue(dl.setNetworkMode(TorrentNetworkMode.CLEARNET_ONLY));

    await(() -> networksOf(dl) == PeerNetworks.CLEARNET_ONLY, "added again as clearnet only");
    assertTrue(
        System.nanoTime() - start < BTEngine.RE_ADD_WAIT_MS * 1_000_000,
        "without waiting for files it doesn't have");
    assertEquals(TorrentNetworkMode.CLEARNET_ONLY, dl.getNetworkMode(), "and the mode is kept");
  }

  /**
   * Adds a complete torrent, pauses it, and changes it to clearnet only with {@code otherSaves}
   * queued after the capture listens and before it asks; returns the new handle once libtorrent
   * read its resume data.
   */
  private TorrentHandle pausedTorrentReAddedAfter(
      String name, java.util.function.Consumer<TorrentHandle> otherSaves) throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album(name);
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.added, name);
    TorrentHandle before = dl.getTorrentHandle();
    await(() -> before.status(true).isSeeding(), "its files checked");
    dl.pause();
    await(() -> LocalEngine.isPaused(dl), "paused by the user");

    local.engine.beforeResumeCapture = () -> otherSaves.accept(before);
    try {
      assertTrue(dl.setNetworkMode(TorrentNetworkMode.CLEARNET_ONLY));
      await(() -> networksOf(dl) == PeerNetworks.CLEARNET_ONLY, "added again as clearnet only");
    } finally {
      local.engine.beforeResumeCapture = () -> {};
    }
    TorrentHandle after = dl.getTorrentHandle();
    assertFalse(before.isValid(), "the old torrent is gone from the session");
    await(
        () ->
            after.status(true).state()
                != com.frostwire.jlibtorrent.TorrentStatus.State.CHECKING_RESUME_DATA,
        "the resume data read");
    assertTrue(LocalEngine.isPaused(dl), "still paused");
    return after;
  }

  @Test
  void aTorrentRemovedWhileItIsBeingHeldBackLeavesNoHold() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("racing");
    String hash = local.engine.canonicalInfoHash(ti);
    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.added, "racing");
    await(() -> local.engine.getNetworkBlockReason(hash) != null, "held back");

    // The user removes it after the policy read I2P only and before it recorded the hold.
    local.engine.beforeNetworkHold = () -> local.engine.markRemoved(hash);
    try {
      local.engine.applyNetworkPolicy(dl.getTorrentHandle());
    } finally {
      local.engine.beforeNetworkHold = () -> {};
    }

    assertEquals(null, local.engine.getNetworkBlockReason(hash), "no hold for a removed torrent");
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
    assertEquals(PeerNetworks.I2P_ONLY, th.peerNetworks(), "I2P only from the add itself");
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
    assertEquals(PeerNetworks.AUTO, th.peerNetworks());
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
    assertEquals(PeerNetworks.AUTO, th.peerNetworks());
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

  // ---- libtorrent#9259: the modes are the torrent's network flags, set when it is added ----

  /**
   * The networks the download's torrent runs with, or null while it is out of the session: a mode
   * change removes it before adding it again, and the handle of a removed torrent has no flags,
   * which reads as {@code AUTO}. Checked after the read, so the flags are a live torrent's.
   */
  private static PeerNetworks networksOf(BTDownload dl) {
    TorrentHandle th = dl.getTorrentHandle();
    PeerNetworks networks = th.peerNetworks();
    return th.isValid() ? networks : null;
  }

  @Test
  void everyModeIsAddedWithTheNetworkFlagsOfItsMode() throws Exception {
    local = LocalEngine.start(dir);
    String hash = local.engine.canonicalInfoHash(album("flags"));
    var paused = com.frostwire.jlibtorrent.TorrentFlags.PAUSED;

    var mixed = local.engine.networkAddFlags(hash, paused);
    assertEquals(PeerNetworks.AUTO, PeerNetworks.fromFlags(mixed), "mixed is as before: automatic");
    assertTrue(mixed.and_(paused).nonZero(), "the caller's flags are kept");
    local.engine.setNetworkMode(hash, TorrentNetworkMode.CLEARNET_ONLY);
    var clearnet = local.engine.networkAddFlags(hash, paused);
    assertEquals(PeerNetworks.CLEARNET_ONLY, PeerNetworks.fromFlags(clearnet));
    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    var i2p = local.engine.networkAddFlags(hash, paused);

    assertEquals(PeerNetworks.I2P_ONLY, PeerNetworks.fromFlags(i2p));
    assertTrue(i2p.and_(paused).nonZero());
    assertEquals(PeerNetworks.AUTO, PeerNetworks.fromFlags(paused), "the base is not mutated");
  }

  @Test
  void aTorrentIsAddedWithTheNetworksOfItsMode() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo i2p = albumWithWebSeed("addi2p");
    TorrentInfo clear = albumWithWebSeed("addclear");
    TorrentInfo mixed = albumWithWebSeed("addmixed");
    local.engine.setNetworkMode(local.engine.canonicalInfoHash(i2p), TorrentNetworkMode.I2P_ONLY);
    local.engine.setNetworkMode(
        local.engine.canonicalInfoHash(clear), TorrentNetworkMode.CLEARNET_ONLY);

    for (TorrentInfo ti : List.of(i2p, clear, mixed)) {
      local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    }

    assertEquals(
        PeerNetworks.I2P_ONLY, networksOf(LocalEngine.Events.next(local.events.added, "addi2p")));
    assertEquals(
        PeerNetworks.CLEARNET_ONLY,
        networksOf(LocalEngine.Events.next(local.events.added, "addclear")));
    TorrentHandle th = LocalEngine.Events.next(local.events.added, "addmixed").getTorrentHandle();
    assertEquals(PeerNetworks.AUTO, th.peerNetworks());
    assertEquals(List.of(SEED), th.urlSeeds(), "a mixed torrent is exactly what it always was");
  }

  /** A web seed that counts the requests it gets. */
  private static final class CountingWebSeed implements AutoCloseable {
    final com.sun.net.httpserver.HttpServer server;
    final java.util.concurrent.atomic.AtomicInteger requests =
        new java.util.concurrent.atomic.AtomicInteger();

    CountingWebSeed() throws Exception {
      server =
          com.sun.net.httpserver.HttpServer.create(
              new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0);
      server.createContext(
          "/",
          exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
          });
      server.start();
    }

    String url() {
      return "http://127.0.0.1:" + server.getAddress().getPort() + "/seed/";
    }

    @Override
    public void close() {
      server.stop(0);
    }
  }

  @Test
  void anI2pOnlyTorrentNeverAsksAWebSeedAndAMixedOneDoes() throws Exception {
    try (CountingWebSeed web = new CountingWebSeed();
        java.net.ServerSocket silentSam = new java.net.ServerSocket(0)) {
      local = LocalEngine.start(dir);
      // I2P is set up (a SAM bridge that never answers), so the torrent is not held back
      local.engine.applySettings(
          new SettingsPack()
              .setString(settings_pack.string_types.i2p_hostname.swigValue(), "127.0.0.1")
              .setInteger(settings_pack.int_types.i2p_port.swigValue(), silentSam.getLocalPort()));
      TorrentInfo closed = album("seedclosed");
      closed.addUrlSeed(web.url());
      TorrentInfo open = album("seedopen");
      open.addUrlSeed(web.url());
      local.engine.setNetworkMode(
          local.engine.canonicalInfoHash(closed), TorrentNetworkMode.I2P_ONLY);

      local.engine.download(closed, dir.resolve("save").toFile(), null, null);
      LocalEngine.Events.next(local.events.added, "seedclosed");
      Thread.sleep(3000);
      assertEquals(0, web.requests.get(), "I2P only: libtorrent never goes to the web seed");

      local.engine.download(open, dir.resolve("save2").toFile(), null, null);
      LocalEngine.Events.next(local.events.added, "seedopen");
      await(() -> web.requests.get() > 0, "the control (mixed) does ask its web seed");
    }
  }

  @Test
  void anI2pOnlyTorrentNeverConnectsToAClearnetPeerEvenWhenI2pIsUp() throws Exception {
    TorrentInfo ti = album("closedpeer");
    File seedData = dir.resolve("content").toFile();
    local = LocalEngine.start(dir);
    com.frostwire.jlibtorrent.SessionManager seeder = LocalEngine.seed(ti, seedData);
    long confirm = BTEngine.I2P_CONFIRM_EXTERNAL_MS;
    BTEngine.I2P_CONFIRM_EXTERNAL_MS = 300;
    try (com.frostwire.i2p.FakeSamBridge sam = com.frostwire.i2p.FakeSamBridge.start()) {
      // a usable third-party router (it answers SAM, libtorrent opens its session on it)
      local.engine.applySettings(
          new SettingsPack()
              .setString(settings_pack.string_types.i2p_hostname.swigValue(), "127.0.0.1")
              .setInteger(settings_pack.int_types.i2p_port.swigValue(), sam.port()));
      await(local.engine::isI2pUsable, "I2P is usable");
      var peer = LocalEngine.endpoint(seeder);
      String hash = local.engine.canonicalInfoHash(ti);
      local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);

      local.engine.download(ti, dir.resolve("save").toFile(), null, java.util.List.of(peer));

      BTDownload dl = LocalEngine.Events.next(local.events.added, "closedpeer");
      await(() -> local.engine.getNetworkBlockReason(hash) == null, "not held: I2P is usable");
      Thread.sleep(3000);
      assertEquals(0, dl.getTorrentHandle().status(true).numPeers(), "no clearnet peer");
      assertFalse(dl.getTorrentHandle().status(true).isFinished());
    } finally {
      BTEngine.I2P_CONFIRM_EXTERNAL_MS = confirm;
      seeder.stop();
    }
  }

  @Test
  void aClearnetOnlyTorrentStillDownloadsFromAClearnetPeer() throws Exception {
    TorrentInfo ti = album("clearpeer");
    File seedData = dir.resolve("content").toFile();
    local = LocalEngine.start(dir);
    com.frostwire.jlibtorrent.SessionManager seeder = LocalEngine.seed(ti, seedData);
    try {
      var peer = LocalEngine.endpoint(seeder);
      local.engine.setNetworkMode(
          local.engine.canonicalInfoHash(ti), TorrentNetworkMode.CLEARNET_ONLY);

      local.engine.download(ti, dir.resolve("save").toFile(), null, java.util.List.of(peer));

      BTDownload dl = LocalEngine.Events.next(local.events.added, "clearpeer");
      assertEquals(PeerNetworks.CLEARNET_ONLY, networksOf(dl));
      await(() -> dl.getTorrentHandle().status(true).isSeeding(), "downloaded from the seeder");
    } finally {
      seeder.stop();
    }
  }

  @Test
  void changingTheModeOfARunningTorrentAddsItAgainWithTheNewFlagsAndKeepsEverythingElse()
      throws Exception {
    // two files; the user wants the first only, has it downloaded and paused the torrent
    Path folder = dir.resolve("content").resolve("readd");
    LocalEngine.content(folder.resolve("one.mp3"), 64 * 1024, 1);
    LocalEngine.content(folder.resolve("two.mp3"), 64 * 1024, 2);
    TorrentInfo ti = LocalEngine.torrent(folder.toFile(), null);
    File seedData = dir.resolve("content").toFile();
    local = LocalEngine.start(dir);
    com.frostwire.jlibtorrent.SessionManager seeder = LocalEngine.seed(ti, seedData);
    try {
      var peer = LocalEngine.endpoint(seeder);
      String hash = local.engine.canonicalInfoHash(ti);
      File save = dir.resolve("save").toFile();
      local.engine.download(ti, save, new boolean[] {true, false}, java.util.List.of(peer));
      BTDownload dl = LocalEngine.Events.next(local.events.added, "readd");
      TorrentHandle before = dl.getTorrentHandle();
      await(() -> before.status(true).isFinished(), "the wanted file downloaded");
      long done = before.status(true).totalWantedDone();
      dl.pause();
      await(() -> LocalEngine.isPaused(dl), "paused by the user");
      dl.getExtra().put("a_note", "survives");

      assertTrue(dl.setNetworkMode(TorrentNetworkMode.CLEARNET_ONLY));

      await(() -> networksOf(dl) == PeerNetworks.CLEARNET_ONLY, "added again as clearnet only");
      TorrentHandle after = dl.getTorrentHandle();
      assertTrue(after.isValid());
      // The flags are set when the torrent is added, but libtorrent reads its resume data (with
      // the progress) afterwards: until then a slow machine sees a total of 0 for a moment.
      assertTrue(after.status(true).hasMetadata(), "added again with its metadata");
      await(
          () ->
              after.status(true).state()
                  != com.frostwire.jlibtorrent.TorrentStatus.State.CHECKING_RESUME_DATA,
          "the resume data read");
      assertFalse(before.isValid(), "the old torrent is gone from the session");
      assertEquals(1, local.engine.getTorrentHandles().length, "one torrent, not two");
      assertEquals(save.getAbsolutePath(), after.savePath());
      assertEquals(
          List.of(
              com.frostwire.jlibtorrent.Priority.NORMAL, com.frostwire.jlibtorrent.Priority.IGNORE),
          List.of(after.filePriorities()),
          "the selection of files");
      // The pieces of the resume data are the torrent's before its state leaves
      // CHECKING_RESUME_DATA (libtorrent sets both in one step): the progress is there now.
      assertEquals(done, after.status(true).totalWantedDone(), "the progress was not lost");
      assertTrue(LocalEngine.isPaused(dl), "paused by the user stays paused");
      assertTrue(dl.wasPaused());
      assertEquals("survives", dl.getExtra().get("a_note"), "its download extras");
      assertEquals(TorrentNetworkMode.CLEARNET_ONLY, dl.getNetworkMode());
      assertTrue(
          LocalEngine.Events.none(local.events.added, "readd", 1500),
          "the same download: no second one is announced");

      // the download works on the new handle: the user resumes it, then back to mixed
      dl.resume();
      await(() -> !LocalEngine.isPaused(dl), "resumed on the new handle");
      assertTrue(dl.setNetworkMode(TorrentNetworkMode.MIXED));
      await(() -> networksOf(dl) == PeerNetworks.AUTO, "added again as mixed");
      assertTrue(dl.getTorrentHandle().isValid());
      assertEquals(1, local.engine.getTorrentHandles().length);
    } finally {
      seeder.stop();
    }
  }

  @Test
  void aModeThatAlreadyRunsIsNotAddedAgain() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("same");
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.added, "same");
    TorrentHandle first = dl.getTorrentHandle();

    dl.setNetworkMode(TorrentNetworkMode.MIXED);
    Thread.sleep(1000);

    assertTrue(first.isValid(), "nothing to change, nothing removed");
    assertSame(first, dl.getTorrentHandle());
  }

  @Test
  void aTorrentThatWasReAddedIsRemovedForGoodByItsDownload() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("readdthenremove");
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.added, "readdthenremove");
    dl.setNetworkMode(TorrentNetworkMode.CLEARNET_ONLY);
    await(() -> networksOf(dl) == PeerNetworks.CLEARNET_ONLY, "added again");
    var listenerCalls = new java.util.concurrent.atomic.AtomicInteger();
    dl.setListener(
        new BTDownloadListener() {
          @Override
          public void finished(BTDownload d) {}

          @Override
          public void removed(BTDownload d, java.util.Set<File> incompleteFiles) {
            listenerCalls.incrementAndGet();
          }
        });

    dl.remove();

    await(() -> local.engine.getTorrentHandles().length == 0, "gone from the session");
    await(() -> listenerCalls.get() == 1, "the row hears of the removal, once");
  }

  @Test
  void aModeChangeNeverTellsTheRowsTheirTorrentWasRemoved() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("quietrow");
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.added, "quietrow");
    var removedCalls = new java.util.concurrent.atomic.AtomicInteger();
    dl.setListener(
        new BTDownloadListener() {
          @Override
          public void finished(BTDownload d) {}

          @Override
          public void removed(BTDownload d, java.util.Set<File> incompleteFiles) {
            removedCalls.incrementAndGet();
          }
        });

    dl.setNetworkMode(TorrentNetworkMode.I2P_ONLY);
    await(() -> networksOf(dl) == PeerNetworks.I2P_ONLY, "added again");
    Thread.sleep(500);

    assertEquals(0, removedCalls.get(), "the row would delete files or vanish");
  }

  @Test
  void aTorrentThatCannotBeAddedWithTheNewFlagsComesBackAsItWasAndTheModeSaysSo() throws Exception {
    long wait = BTEngine.RE_ADD_WAIT_MS;
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("cannot");
    String hash = local.engine.canonicalInfoHash(ti);
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.added, "cannot");
    local.engine.stop(); // the session is gone: nothing can be removed or added
    BTEngine.RE_ADD_WAIT_MS = 300;
    try {
      assertFalse(
          local.engine.reAddWithNetworkMode(
              dl.getTorrentHandle(), hash, TorrentNetworkMode.I2P_ONLY));
      assertFalse(local.engine.isReAdding(hash), "the marker does not leak");
    } finally {
      BTEngine.RE_ADD_WAIT_MS = wait;
    }
  }

  @Test
  void aTorrentChangedToI2pOnlyWithoutI2pIsHeldPausedAndTheUsersResumeDoesNotOpenTheClearnet()
      throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("failclosed");
    String hash = local.engine.canonicalInfoHash(ti);
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.added, "failclosed");
    await(() -> !LocalEngine.isPaused(dl), "running");

    dl.setNetworkMode(TorrentNetworkMode.I2P_ONLY);

    await(() -> networksOf(dl) == PeerNetworks.I2P_ONLY, "added again as I2P only");
    await(() -> local.engine.getNetworkBlockReason(hash) != null, "held back");
    await(() -> LocalEngine.isPaused(dl), "paused");
    dl.resume();
    Thread.sleep(1000);
    assertTrue(LocalEngine.isPaused(dl), "still paused");

    dl.setNetworkMode(TorrentNetworkMode.MIXED);
    await(() -> local.engine.getNetworkBlockReason(hash) == null, "released");
    await(() -> !LocalEngine.isPaused(dl), "running again");
    assertEquals(PeerNetworks.AUTO, networksOf(dl));
  }

  @Test
  void theRestoreOverridesTheFlagsOfAStaleResumeFile() throws Exception {
    // saved while I2P only; the policy says clearnet only by the next start, and then mixed
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("stale");
    File torrent = torrentFile(ti, dir.resolve("in/stale.torrent"));
    String hash = ti.infoHashV1().toHex();
    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    local.engine.download(torrent, dir.resolve("save").toFile(), null);
    assertEquals(
        PeerNetworks.I2P_ONLY, networksOf(LocalEngine.Events.next(local.events.added, "stale")));
    await(() -> local.engine.resumeTorrentFile(hash).isFile(), "the session copy of the torrent");
    await(() -> local.engine.readSavePath(hash) != null, "the resume data was written");

    local.restart(
        () ->
            Files.writeString(
                local.engine.networkPolicyFile().toPath(), hash + "=CLEARNET_ONLY\n"));
    local.engine.restoreDownloads();

    assertEquals(
        PeerNetworks.CLEARNET_ONLY,
        networksOf(LocalEngine.Events.next(local.events.added, "stale")),
        "the policy is authoritative, the resume data's own flags do not win");

    local.restart(() -> Files.writeString(local.engine.networkPolicyFile().toPath(), ""));
    local.engine.restoreDownloads();

    assertEquals(
        PeerNetworks.AUTO,
        networksOf(LocalEngine.Events.next(local.events.added, "stale")),
        "no choice is mixed: automatic");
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

    BTDownload dl = LocalEngine.Events.next(local.events.added, "restored");
    assertEquals(PeerNetworks.I2P_ONLY, networksOf(dl), "flagged by the time it was announced");
  }

  /**
   * The choice file is damaged at the next start: every torrent then looks mixed, but the flags an
   * earlier session put on an I2P only torrent must not be cleared (its address would leak).
   */
  @Test
  void aTorrentKeepsItsI2pFlagsWhenThePolicyFileCannotBeRead() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = albumWithWebSeed("damaged");
    File torrent = torrentFile(ti, dir.resolve("in/damaged.torrent"));
    String hash = ti.infoHashV1().toHex();
    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    local.engine.download(torrent, dir.resolve("save").toFile(), null);
    BTDownload first = LocalEngine.Events.next(local.events.added, "damaged");
    assertEquals(PeerNetworks.I2P_ONLY, networksOf(first));
    await(() -> local.engine.resumeTorrentFile(hash).isFile(), "the session copy of the torrent");
    await(() -> local.engine.readSavePath(hash) != null, "the resume data was written");

    local.restart(
        () ->
            Files.write(
                local.engine.networkPolicyFile().toPath(),
                new byte[] {(byte) 0xff, 0, '=', '\n', 'x'}));
    local.engine.restoreDownloads();

    BTDownload dl = LocalEngine.Events.next(local.events.added, "damaged");
    assertEquals(TorrentNetworkMode.MIXED, local.engine.getNetworkMode(hash));
    Thread.sleep(2000);
    assertEquals(
        PeerNetworks.I2P_ONLY, networksOf(dl), "the I2P only flags survive an unreadable policy");
  }

  @Test
  void aTorrentWithAnI2pTrackerStaysAutomaticSoTheUsersMixedSettingStillApplies() throws Exception {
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

    BTDownload dl = LocalEngine.Events.next(local.events.added, "native");
    assertEquals(PeerNetworks.AUTO, networksOf(dl), "no flag of ours: libtorrent decides");
    assertEquals(
        TorrentNetworkMode.MIXED, local.engine.getNetworkMode(local.engine.canonicalInfoHash(ti)));
  }

  private static final int ALLOW_MIXED = settings_pack.bool_types.allow_i2p_mixed.swigValue();

  @Test
  void anI2pOnlyTorrentNoLongerTurnsTheUsersMixedModeOffForTheOthers() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("keepmixed");
    String hash = local.engine.canonicalInfoHash(ti);
    local.engine.applySettings(new SettingsPack().setBoolean(ALLOW_MIXED, true));

    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    LocalEngine.Events.next(local.events.added, "keepmixed");
    Thread.sleep(1000);

    assertTrue(local.engine.settings().getBoolean(ALLOW_MIXED), "the user's setting is theirs");
    local.engine.applySettings(new SettingsPack().setBoolean(ALLOW_MIXED, false));
    assertFalse(local.engine.settings().getBoolean(ALLOW_MIXED));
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
      BTDownload dl = added.get("race" + i);
      await(
          () -> (networksOf(dl) == PeerNetworks.I2P_ONLY) == i2p,
          "torrent " + dl.getInfoHash() + " settled on I2P only = " + i2p);
    }
    assertEquals(count, local.engine.getTorrentHandles().length, "no torrent was lost or doubled");
  }

  @Test
  void aMagnetAddedWithAnI2pOnlyDefaultIsI2pOnlyFromTheAddAndHeldWithoutI2p() throws Exception {
    local = LocalEngine.start(dir);
    defaultIs(TorrentNetworkMode.I2P_ONLY);
    String hash = "fedcba9876543210fedcba9876543210fedcba98";
    String magnet =
        "magnet:?xt=urn:btih:"
            + hash
            + "&dn=magnetdefault&ws=http%3A%2F%2F127.0.0.1%3A1%2Fseed"
            + "&x.pe=127.0.0.1%3A1&tr=http%3A%2F%2F127.0.0.1%3A1%2Fannounce";

    local.engine.download(magnet, dir.resolve("content").toFile(), null);

    BTDownload dl = LocalEngine.Events.next(local.events.added, "magnetdefault");
    assertEquals(TorrentNetworkMode.I2P_ONLY, local.engine.getNetworkMode(hash));
    assertEquals(PeerNetworks.I2P_ONLY, networksOf(dl), "libtorrent drops the clearnet itself");
    await(() -> local.engine.getNetworkBlockReason(hash) != null, "held back without I2P");
  }

  @Test
  void rawResumeWithRuntimeTrackerDoesNotTurnAutoIntoI2pOnly() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("raw");
    AddTorrentParams saved = AddTorrentParams.parseMagnetUri(ti.makeMagnetUri());
    saved.savePath(dir.resolve("save").toString());
    saved.peerNetworks(PeerNetworks.I2P_ONLY);
    saved.trackers(List.of(I2pTracker.BACKUP));
    byte[] bytes = AddTorrentParams.writeResumeData(saved).bencode();
    assertTrue(
        TorrentFlags.has(AddTorrentParams.readResumeData(bytes).flags(), TorrentFlags.I2P_TORRENT),
        "the resume parser itself infers I2P from the live tracker");
    File resume = local.engine.resumeDataFile(ti.infoHashV1().toHex());
    Files.write(resume.toPath(), bytes);
    local.engine.download(
        ti, dir.resolve("save").toFile(), resume, null, null, TorrentFlags.PAUSED);
    TorrentHandle restored = LocalEngine.Events.next(local.events.added, "raw").getTorrentHandle();
    assertEquals(PeerNetworks.AUTO, restored.peerNetworks());
    assertFalse(restored.isI2pTorrent());
    assertTrue(restored.trackers().isEmpty());
  }

  @Test
  void fallbackIsLiveOnlyAndNeverChangesAutoOnReAddOrRestart() throws Exception {
    local = LocalEngine.start(dir);
    TorrentInfo ti = album("fallback");
    ti.addTracker("http://127.0.0.1:1/announce", 2);
    String hash = ti.infoHashV1().toHex();
    local.engine.setNetworkMode(hash, TorrentNetworkMode.I2P_ONLY);
    local.engine.download(ti, dir.resolve("save").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.added, "fallback");
    assertEquals(1, dl.getTorrentHandle().trackers().size(), "no fallback while disabled");
    long confirm = BTEngine.I2P_CONFIRM_EXTERNAL_MS;
    try (var sam = com.frostwire.i2p.FakeSamBridge.start()) {
      enableSam(sam);
      await(() -> dl.getTorrentHandle().trackers().size() == 2, "backup on I2P availability");
      TorrentHandle handle = dl.getTorrentHandle();
      assertFalse(handle.isI2pTorrent());
      assertEquals(1, dl.trackers().size());
      assertTrue(handle.torrentFile().trackers().isEmpty(), "session metadata used by IceBridge");
      assertEquals(
          List.of("http://127.0.0.1:1/announce"),
          AddTorrentParams.parseMagnetUri(dl.magnetUri()).trackers());
      assertEquals(
          1,
          TorrentInfo.bdecode(BTEngine.sessionTorrentBytes(handle, copy -> {})).trackers().size());
      assertEquals(
          1,
          TorrentInfo.bdecode(local.engine.fetchMagnet(ti.makeMagnetUri(), 5, dir.toFile()))
              .trackers()
              .size());
      assertTrue(dl.setNetworkMode(TorrentNetworkMode.MIXED));
      await(() -> networksOf(dl) == PeerNetworks.AUTO, "back to AUTO");
      assertFalse(dl.getTorrentHandle().isI2pTorrent());
      assertEquals(1, dl.getTorrentHandle().trackers().size());
      assertTrue(dl.setNetworkMode(TorrentNetworkMode.I2P_ONLY));
      await(() -> dl.getTorrentHandle().trackers().size() == 2, "backup restored");
      assertTrue(dl.setNetworkMode(TorrentNetworkMode.CLEARNET_ONLY));
      await(() -> networksOf(dl) == PeerNetworks.CLEARNET_ONLY, "clearnet only");
      assertFalse(dl.getTorrentHandle().isI2pTorrent());
      assertEquals(1, dl.getTorrentHandle().trackers().size());
      assertTrue(dl.setNetworkMode(TorrentNetworkMode.I2P_ONLY));
      await(() -> dl.getTorrentHandle().trackers().size() == 2, "backup before restart");
      dl.pause();
      await(() -> local.engine.readSavePath(hash) != null, "resume saved");
      local.restart(() -> Files.writeString(local.engine.networkPolicyFile().toPath(), ""));
      local.engine.restoreDownloads();
      TorrentHandle restored =
          LocalEngine.Events.next(local.events.added, "fallback").getTorrentHandle();
      assertEquals(PeerNetworks.AUTO, restored.peerNetworks());
      assertFalse(restored.isI2pTorrent());
      assertEquals(1, restored.trackers().size());
    } finally {
      BTEngine.I2P_CONFIRM_EXTERNAL_MS = confirm;
    }
  }

  private void enableSam(com.frostwire.i2p.FakeSamBridge sam) {
    BTEngine.I2P_CONFIRM_EXTERNAL_MS = 300;
    local.engine.applySettings(
        new SettingsPack()
            .setString(settings_pack.string_types.i2p_hostname.swigValue(), "127.0.0.1")
            .setInteger(settings_pack.int_types.i2p_port.swigValue(), sam.port()));
    await(local.engine::isI2pUsable, "fake router is usable");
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
