/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import static com.frostwire.bittorrent.LocalEngine.await;
import static com.frostwire.bittorrent.LocalEngine.content;
import static com.frostwire.bittorrent.LocalEngine.peers;
import static com.frostwire.bittorrent.LocalEngine.torrent;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.frostwire.bittorrent.LocalEngine.Events;
import com.frostwire.jlibtorrent.SessionManager;
import com.frostwire.jlibtorrent.TorrentBuilder;
import com.frostwire.jlibtorrent.TorrentFlags;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.TorrentStatus;
import com.frostwire.jlibtorrent.Vectors;
import com.frostwire.jlibtorrent.swig.create_flags_t;
import com.frostwire.jlibtorrent.swig.entry;
import com.frostwire.transfers.TransferItem;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.OSUtils;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * A transfer's life on a real local session: downloading from a peer on 127.0.0.1, finishing and
 * seeding, coming back to its own folder after a restart, moving to another folder, and the
 * per-torrent settings the transfers list changes.
 */
@Timeout(120)
class BTDownloadTransferTest {

  @TempDir Path dir;
  private LocalEngine local;
  private SessionManager seeder;

  @BeforeEach
  void startEngine() throws Exception {
    local = LocalEngine.start(dir);
  }

  @AfterEach
  void stopSessions() {
    if (seeder != null) {
      seeder.stop();
    }
    local.close();
  }

  /** The clock stands where only a change that libtorrent reports makes the status be read. */
  @Test
  void aChangeThatLibtorrentReportsIsShownByEveryDownloadOfTheTorrent() throws Exception {
    TorrentInfo ti = album(dir.resolve("seed"), "reported", null);
    local.engine.download(ti, dir.resolve("save").toFile(), null, null, true);
    BTDownload first = Events.next(local.events.added, "reported");
    BTDownload second = new BTDownload(local.engine, first.getTorrentHandle());
    for (BTDownload dl : List.of(first, second)) {
      dl.clock = () -> 0;
      dl.refreshStatusCache();
      dl.clock = () -> 5000;
      assertFalse(dl.isSequentialDownload());
    }

    first.getTorrentHandle().setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD);

    await(first::isSequentialDownload, "the first download shows the change");
    await(second::isSequentialDownload, "the second one does too");
  }

  @Test
  void aTransferFromAPeerFinishesAndSeeds() throws Exception {
    // The seeder's copy lives elsewhere, so the download starts from nothing.
    TorrentInfo ti = album(dir.resolve("seed"), "song", null);
    seeder = LocalEngine.seed(ti, dir.resolve("seed").toFile());
    File saveDir = dir.resolve("save").toFile();
    Recorder recorder = new Recorder();
    // Paused, so the recorder is in place before the transfer can finish.
    local.engine.pause();
    local.engine.download(ti, saveDir, null, peers(seeder), true);
    BTDownload dl = Events.next(local.events.added, "song");
    dl.setListener(recorder);
    assertSame(recorder, dl.getListener());
    assertEquals(TransferState.PAUSED, dl.getState());

    local.engine.resume();

    assertSame(dl, poll(recorder.finished), "the download's listener heard it finish");
    Events.next(local.events.finished, "song");
    assertTrue(dl.isFinished(true));
    dl.refreshStatusCache();
    assertEquals(100, dl.getProgress());
    assertTrue(dl.isComplete());
    assertTrue(dl.isFinished());
    assertTrue(dl.isSeeding());
    assertFalse(dl.isPaused());
    assertEquals(TransferState.SEEDING, dl.getState());
    assertEquals(0, dl.getETA());
    assertEquals(0, dl.getDownloadSpeed(), "a seeding transfer downloads nothing");
    assertFalse(dl.isDownloading());
    assertEquals(ti.totalSize(), dl.getBytesReceived());
    assertTrue(dl.getIncompleteFiles().isEmpty());
    assertTrue(recorder.stateChanges.get() > 0, "state changes were reported");
    List<TransferItem> items = dl.getItems();
    assertEquals(2, items.size());
    for (int i = 0; i < items.size(); i++) {
      BTDownloadItem item = (BTDownloadItem) items.get(i);
      assertTrue(item.isComplete());
      assertEquals(100, item.getProgress());
      assertEquals(item.getSize(), item.getDownloaded());
      assertEquals(item.getSize(), item.getSequentialDownloaded());
      Path original = dir.resolve("seed/song").resolve(item.getName());
      Path copy = item.getFile().toPath();
      if (OSUtils.isWindows()) {
        // libtorrent says "finished" before its last write, which can be seen there.
        await(() -> sameContent(original, copy), item.getName() + " is on the disk");
      }
      assertArrayEquals(Files.readAllBytes(original), Files.readAllBytes(copy));
    }
    String hash = ti.infoHashV1().toHex();
    await(() -> saveDir.equals(local.engine.readSavePath(hash)), "the resume data has the folder");
    assertEquals(new File(local.ctx.torrentsDir, "song.torrent"), dl.getTorrentFile());
  }

  @Test
  void aTransferWhoseFilesCouldNotBeWrittenGoesOnWhenResumed() throws Exception {
    TorrentInfo ti = album(dir.resolve("seed"), "locked", null);
    seeder = LocalEngine.seed(ti, dir.resolve("seed").toFile());
    Path folder = Files.createDirectories(dir.resolve("save/locked"));
    assumeTrue(folder.toFile().setWritable(false) && !Files.isWritable(folder));
    try {
      local.engine.download(ti, dir.resolve("save").toFile(), null, peers(seeder), true);
      BTDownload dl = Events.next(local.events.added, "locked");

      // The write fails, and then reading the file that isn't there, which pauses the torrent.
      await(
          () -> LocalEngine.isPaused(dl) && dl.getState() == TransferState.ERROR,
          "the file error shows");
      assertTrue(dl.isStoppedByError());

      assertTrue(folder.toFile().setWritable(true));
      dl.resume();

      await(() -> dl.getState() == TransferState.SEEDING, "it finished once it could be written");
      assertFalse(dl.isStoppedByError());
    } finally {
      folder.toFile().setWritable(true);
    }
  }

  /**
   * The add alert's backfill ({@code ensureResumeTorrentFile}, on the alert thread) found no
   * session copy, and then the thread that added the transfer wrote the full one, with the saved
   * .torrent's path, before the backfill wrote its own: the transfer lost its .torrent ({@code
   * getTorrentFile()} null). Seen on CI as aTransferFromAPeerFinishesAndSeeds failing.
   */
  @Test
  void theAddAlertNeverReplacesTheSessionCopyThatNamesTheSavedTorrent() throws Exception {
    TorrentInfo ti = album("race");
    local.engine.download(ti, dir.resolve("save").toFile(), null, null, true);
    BTDownload dl = Events.next(local.events.added, "race");
    String hash = local.engine.canonicalInfoHash(ti);
    File saved = new File(local.ctx.torrentsDir, "race.torrent");
    assertEquals(saved, local.engine.readTorrentPath(hash));
    AtomicReference<Thread> adder = new AtomicReference<>();
    // The engine's own resume saves also backfill, on its threads; whichever backfill writes first
    // gets the interleaving.
    local.engine.beforeResumeTorrentBackfill =
        () -> {
          // The adding thread writes its full copy while the backfill is about to write.
          Thread thread = new Thread(() -> local.engine.saveResumeTorrent(ti, saved), "adder");
          if (!adder.compareAndSet(null, thread)) {
            return;
          }
          thread.start();
          await(
              () -> thread.getState() == Thread.State.BLOCKED || !thread.isAlive(),
              "the adding thread wrote its copy or waits to");
        };
    // As when the alert thread looks before the adding thread has written anything.
    assertTrue(local.engine.resumeTorrentFile(hash).delete());

    local.engine.ensureResumeTorrentFile(dl.getTorrentHandle());
    await(() -> adder.get() != null, "a backfill wrote the session copy");
    adder.get().join(10_000);

    assertFalse(adder.get().isAlive());
    assertEquals(saved, local.engine.readTorrentPath(hash), "the session copy names the .torrent");
    assertEquals(saved, dl.getTorrentFile());
  }

  @Test
  void aPolicyPauseIsNotRememberedAsTheUsersChoice() throws Exception {
    TorrentInfo ti = album("policy");
    local.engine.download(ti, dir.resolve("save").toFile(), null, null);
    BTDownload dl = Events.next(local.events.added, "policy");

    dl.pauseForPolicy();

    assertFalse(dl.wasPaused());
    awaitStatus(dl, () -> dl.isPaused(), "the torrent paused");
  }

  @Test
  void restoringBringsEveryTransferBackToItsOwnFolder() throws Exception {
    TorrentInfo first = album("first");
    TorrentInfo second = album("second");
    File firstDir = dir.resolve("save-1").toFile();
    File secondDir = dir.resolve("save-2").toFile();
    local.engine.download(first, firstDir, null, null);
    local.engine.download(second, secondDir, null, null);
    Events.nextEach(local.events.added, "first", "second");
    awaitResume(first);
    awaitResume(second);
    Files.write(new File(local.ctx.homeDir, "corrupt.torrent").toPath(), new byte[] {'x'});
    Files.write(new File(local.ctx.homeDir, "notes.txt").toPath(), new byte[] {'x'});

    local.restart();
    local.engine.restoreDownloads();

    // In the order the file system lists the session files, which is not alphabetical everywhere.
    Map<String, BTDownload> restored = Events.nextEach(local.events.added, "first", "second");
    assertEquals(firstDir, restored.get("first").getSavePath());
    assertEquals(secondDir, restored.get("second").getSavePath());
  }

  @Test
  void aTransferWhoseFolderIsGoneIsRestoredToTheDataFolder() throws Exception {
    TorrentInfo ti = album("moved");
    Path saveDir = dir.resolve("removable");
    local.engine.download(ti, saveDir.toFile(), null, null);
    Events.next(local.events.added, "moved");
    awaitResume(ti);
    local.restart(
        () -> {
          // The folder is now a file, as when a drive is unplugged and something else is there.
          deleteTree(saveDir);
          Files.write(saveDir, new byte[] {1});
        });
    local.engine.restoreDownloads();

    assertEquals(local.ctx.dataDir, Events.next(local.events.added, "moved").getSavePath());
  }

  @Test
  void aV2TransferSavedUnderItsOldResumeNameIsRestoredToItsFolder() throws Exception {
    TorrentInfo ti = album(dir.resolve("content"), "legacy", TorrentBuilder.V2_ONLY);
    File saveDir = dir.resolve("legacy-save").toFile();
    local.engine.download(ti, saveDir, null, null);
    Events.next(local.events.added, "legacy");
    String v2 = ti.infoHashV2().toHex();
    await(() -> local.engine.resumeDataFile(v2).isFile(), "the resume data was saved");
    // Before the naming was unified, the resume file of a v2 torrent had the truncated hash.
    local.restart(
        () ->
            Files.move(
                local.engine.resumeDataFile(v2).toPath(),
                local.engine.resumeDataFile(v2.substring(0, 40)).toPath()));
    local.engine.restoreDownloads();

    assertEquals(saveDir, Events.next(local.events.added, "legacy").getSavePath());
  }

  @Test
  void aTransferWhoseFilesWereDeletedWhileTheAppWasClosedStartsOver() throws Exception {
    TorrentInfo ti = album("deleted");
    Path saveDir = dir.resolve("content");
    local.engine.download(ti, saveDir.toFile(), null, null);
    BTDownload dl = Events.next(local.events.added, "deleted");
    await(() -> dl.isFinished(true), "the data was checked");
    File resume = local.engine.resumeDataFile(ti.infoHashV1().toHex());
    await(() -> hasEveryPiece(resume, ti.numPieces()), "the resume data has every piece");

    local.restart(() -> deleteTree(saveDir.resolve("deleted")));
    local.engine.restoreDownloads();

    BTDownload restored = Events.next(local.events.added, "deleted");
    await(
        () -> {
          var status = restored.getTorrentHandle().status(true);
          return status.state() == TorrentStatus.State.DOWNLOADING && status.progress() == 0f;
        },
        "it was checked again and has nothing");
    assertFalse(restored.isFinished(true));
  }

  @Test
  void movingTheStorageMovesUnfinishedTransfersAndRemembersTheNewFolder() throws Exception {
    TorrentInfo ti = album("moving");
    File saveDir = dir.resolve("save").toFile();
    local.engine.download(ti, saveDir, null, null);
    BTDownload dl = Events.next(local.events.added, "moving");
    String hash = ti.infoHashV1().toHex();
    awaitResume(ti);
    File elsewhere = Files.createDirectories(dir.resolve("elsewhere")).toFile();

    local.engine.moveStorage(elsewhere);

    await(() -> elsewhere.equals(local.engine.readSavePath(hash)), "the new folder was saved");
    assertEquals(elsewhere.getAbsolutePath(), dl.getTorrentHandle().savePath());
  }

  @Test
  void replacedTrackersAreKeptAcrossARestart() throws Exception {
    TorrentInfo ti = album("tracked");
    local.engine.download(ti, dir.resolve("save").toFile(), null, null);
    BTDownload dl = Events.next(local.events.added, "tracked");
    Set<String> trackers = Set.of("udp://127.0.0.1:65530/announce");

    dl.trackers(trackers);
    // Asking the tracker for peers or stats doesn't change the list.
    dl.requestTrackerAnnounce();
    dl.requestTrackerScrape();

    assertEquals(trackers, dl.trackers());
    File resume = local.engine.resumeDataFile(ti.infoHashV1().toHex());
    await(
        () -> {
          try {
            return new String(Files.readAllBytes(resume.toPath()), StandardCharsets.ISO_8859_1)
                .contains("udp://127.0.0.1:65530/announce");
          } catch (Exception notSavedYet) {
            return false;
          }
        },
        "the trackers were saved");
    local.restart();
    local.engine.restoreDownloads();
    assertEquals(trackers, Events.next(local.events.added, "tracked").trackers());
  }

  @Test
  void rateLimitsAndSequentialDownloadApplyToTheTorrent() throws Exception {
    TorrentInfo ti = album("limits");
    local.engine.download(ti, dir.resolve("save").toFile(), null, null);
    BTDownload dl = Events.next(local.events.added, "limits");

    dl.setDownloadRateLimit(50_000);
    dl.setUploadRateLimit(20_000);
    dl.setSequentialDownload(true);

    assertEquals(50_000, dl.getDownloadRateLimit());
    assertEquals(20_000, dl.getUploadRateLimit());
    awaitStatus(dl, () -> dl.isSequentialDownload(), "sequential download is on");

    dl.setSequentialDownload(false);

    awaitStatus(dl, () -> !dl.isSequentialDownload(), "sequential download is off");
    assertTrue(dl.magnetUri().contains(ti.infoHashV1().toHex()));
  }

  @Test
  void aRecheckIsReportedAsAStateChange() throws Exception {
    TorrentInfo ti = album("rechecked");
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = Events.next(local.events.added, "rechecked");
    await(() -> dl.isFinished(true), "the data was checked");
    Recorder recorder = new Recorder();
    dl.setListener(recorder);

    dl.forceRecheck();

    await(() -> recorder.stateChanges.get() > 0, "the recheck changed the state");
    await(() -> dl.isFinished(true), "the data checked complete again");
  }

  /** Waits for {@code condition} on fresh status; the handle caches status for half a second. */
  private static void awaitStatus(BTDownload dl, BooleanSupplier condition, String what) {
    await(
        () -> {
          dl.refreshStatusCache();
          return condition.getAsBoolean();
        },
        what);
  }

  private void awaitResume(TorrentInfo ti) {
    String hash = ti.infoHashV1().toHex();
    await(() -> local.engine.resumeDataFile(hash).isFile(), "the resume data of " + ti.name());
  }

  private static boolean sameContent(Path a, Path b) {
    try {
      return Files.exists(b) && Files.mismatch(a, b) == -1;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private TorrentInfo album(String name) throws Exception {
    return album(dir.resolve("content"), name, null);
  }

  private TorrentInfo album(Path parent, String name, create_flags_t flags) throws Exception {
    Path folder = parent.resolve(name);
    content(folder.resolve("one.mp3"), 64 * 1024, 1);
    content(folder.resolve("two.flac"), 128 * 1024, 2);
    return torrent(folder.toFile(), flags);
  }

  /** Whether the resume file says every piece is on disk. */
  private static boolean hasEveryPiece(File resume, int pieces) {
    try {
      entry e = entry.bdecode(Vectors.bytes2byte_vector(Files.readAllBytes(resume.toPath())));
      // libtorrent 2.1 packs the pieces we have into a bitfield, most significant bit first
      byte[] have = Vectors.byte_vector2bytes(e.dict().get("pieces").string_bytes());
      if (have.length != (pieces + 7) / 8) {
        return false;
      }
      for (int piece = 0; piece < pieces; piece++) {
        if ((have[piece / 8] & (0x80 >> (piece % 8))) == 0) {
          return false;
        }
      }
      return true;
    } catch (Exception notSavedYet) {
      return false;
    }
  }

  private static void deleteTree(Path path) throws Exception {
    try (var walk = Files.walk(path)) {
      walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
    }
  }

  private static <T> T poll(BlockingQueue<T> queue) throws InterruptedException {
    T value = queue.poll(LocalEngine.TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS);
    assertNotNull(value, "timed out waiting for the listener");
    return value;
  }

  /** Records what a download reports to its listener. */
  private static final class Recorder implements BTDownloadListener {
    final BlockingQueue<BTDownload> finished = new LinkedBlockingQueue<>();
    final BlockingQueue<Set<File>> removed = new LinkedBlockingQueue<>();
    final AtomicInteger stateChanges = new AtomicInteger();

    @Override
    public void finished(BTDownload dl) {
      finished.add(dl);
    }

    @Override
    public void removed(BTDownload dl, Set<File> incompleteFiles) {
      removed.add(incompleteFiles);
    }

    @Override
    public void stateChanged(BTDownload dl) {
      stateChanges.incrementAndGet();
    }
  }
}
