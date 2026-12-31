/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import static com.frostwire.bittorrent.LocalEngine.await;
import static com.frostwire.bittorrent.LocalEngine.content;
import static com.frostwire.bittorrent.LocalEngine.torrent;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.bittorrent.LocalEngine.Events;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.transfers.TransferState;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * Removing a transfer from the transfers list: the download's listener must hear it, with the
 * partial files the transfer wrote, so the app can delete them and the folders they leave empty.
 */
@Timeout(120)
class BTDownloadRemoveTest {

  @TempDir Path dir;
  private LocalEngine local;

  @BeforeEach
  void startEngine() throws Exception {
    local = LocalEngine.start(dir);
  }

  @AfterEach
  void stopEngine() {
    local.close();
  }

  private BTDownload addAlbum(int seed) throws Exception {
    TorrentInfo ti = torrent(content(dir.resolve(seed + "/album"), 40_000, seed), null);
    local.engine.download(ti, dir.resolve("save" + seed).toFile(), null, null, true);
    return Events.next(local.events.added, "album");
  }

  @Test
  void removingTheSecondTorrentLeavesTheFirst() throws Exception {
    BTDownload first = addAlbum(1);
    File original = first.getTorrentFile();
    BTDownload second = addAlbum(2);
    File copy = second.getTorrentFile();
    second.remove(true, false);
    assertTrue(original.isFile());
    assertFalse(copy.exists());
    assertEquals(first.getV1InfoHash(), new TorrentInfo(original).infoHashV1().toHex());
  }

  @Test
  void aTorrentSavedBeforeTheTorrentsFolderChangedIsStillItsOwn() throws Exception {
    BTDownload dl = addAlbum(1);
    File original = dl.getTorrentFile();
    local.ctx.torrentsDir = Files.createDirectory(dir.resolve("new-folder")).toFile();
    assertEquals(original, dl.getTorrentFile());
    dl.remove(true, false);
    assertFalse(original.exists());
  }

  @Test
  void anOldPathNowHoldingAnotherTorrentIsNeitherReturnedNorDeleted() throws Exception {
    BTDownload first = addAlbum(1);
    File original = first.getTorrentFile();
    TorrentInfo other = torrent(content(dir.resolve("other/album"), 40_000, 2), null);
    Files.write(original.toPath(), other.bencode());
    File stale = first.getTorrentFile();
    first.remove(true, false);
    assertTrue(original.isFile());
    assertNull(stale);
    assertEquals(other.infoHashV1(), new TorrentInfo(original).infoHashV1());
  }

  @Test
  void removingAnUnfinishedTransferReportsThePartialFilesItWrote() throws Exception {
    Path folder = dir.resolve("content/partial");
    content(folder.resolve("one.mp3"), 64 * 1024, 1);
    content(folder.resolve("two.flac"), 128 * 1024, 2);
    TorrentInfo ti = torrent(folder.toFile(), null);
    // Half of two.flac is wrong: the transfer has the first file and half of the second.
    File two = folder.resolve("two.flac").toFile();
    byte[] bytes = Files.readAllBytes(two.toPath());
    for (int i = bytes.length / 2; i < bytes.length; i++) {
      bytes[i] = 0;
    }
    Files.write(two.toPath(), bytes);
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = Events.next(local.events.added, "partial");
    Recorder recorder = new Recorder(dl);
    await(() -> dl.getTorrentHandle().status(true).progress() > 0, "the data was checked");
    // The transfer wrote two.flac (libtorrent writes the pieces it downloads).
    assertTrue(two.setLastModified(System.currentTimeMillis() + 60_000));

    dl.remove(false);

    assertSame(dl, recorder.next(), "the download's listener heard it was removed");
    assertEquals(Set.of(two), recorder.incompleteFiles);
    assertTrue(two.isFile(), "the data stays: the app's listener deletes what it reports");
  }

  @Test
  void removingATransferWithItsDataDeletesWhatItLeftBehind() throws Exception {
    Path folder = dir.resolve("content/gone");
    content(folder.resolve("one.mp3"), 64 * 1024, 1);
    TorrentInfo ti = torrent(folder.toFile(), null);
    // Already has its data: it checks complete and seeds.
    local.engine.download(ti, dir.resolve("content").toFile(), null, null, true);
    BTDownload dl = Events.next(local.events.added, "gone");
    Recorder recorder = new Recorder(dl);
    String hash = ti.infoHashV1().toHex();
    await(() -> dl.isFinished(true), "the data was checked");
    await(() -> local.engine.resumeDataFile(hash).isFile(), "the resume data was saved");
    File torrentCopy = new File(local.ctx.torrentsDir, "gone.torrent");
    assertTrue(torrentCopy.isFile());

    dl.remove(true, true);

    assertSame(dl, recorder.next());
    assertTrue(recorder.incompleteFiles.isEmpty(), "a complete transfer has no partial files");
    assertFalse(local.engine.resumeDataFile(hash).exists(), "the resume data was deleted");
    assertFalse(local.engine.resumeTorrentFile(hash).exists(), "the session copy was deleted");
    assertFalse(torrentCopy.exists(), "the saved .torrent was deleted");
    await(() -> !folder.resolve("one.mp3").toFile().exists(), "the data was deleted");
    // libtorrent may hold the torrent a moment longer than the removal alert and the files.
    await(() -> !dl.getTorrentHandle().isValid(), "libtorrent let go of the torrent");
    assertEquals(TransferState.ERROR, dl.getState());
    assertEquals(0, dl.getProgress());
    assertFalse(dl.isFinished());
  }

  @Test
  void removalDuringPauseStopsTheRemainingCallsEvenAfterRebind() {
    FakeTorrentHandle handle = new FakeTorrentHandle(null);
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    FakeTorrentHandle replacement = new FakeTorrentHandle(null);
    handle.onControl =
        () -> {
          handle.valid = false;
          dl.rebind(new TorrentHandle(replacement));
          throw new RuntimeException("removed");
        };

    dl.pause();

    assertFalse(handle.valid);
    assertEquals(1, handle.calls().size());
    assertTrue(replacement.calls().isEmpty());
    assertTrue(dl.wasPaused(), "what the user asked for stays recorded");
  }

  @Test
  void removalDuringResumeStopsTheRemainingCalls() {
    FakeTorrentHandle handle = new FakeTorrentHandle(null);
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    handle.onControl =
        () -> {
          if (handle.calls().size() == 2) {
            handle.valid = false;
            throw new RuntimeException("removed");
          }
        };

    dl.resume();

    assertFalse(handle.valid);
    assertEquals(2, handle.calls().size());
  }

  @Test
  void failedPauseKeepsTheSuccessfulPauseAfterRebind() {
    assertActionSurvivesRebind(false, BTDownload::pause, "pause");
  }

  @Test
  void failedResumeKeepsTheSuccessfulResumeAfterRebind() {
    assertActionSurvivesRebind(true, BTDownload::resume, "resume");
  }

  private void assertActionSurvivesRebind(
      boolean initiallyPaused, Consumer<BTDownload> action, String call) {
    FakeTorrentHandle handle = new FakeTorrentHandle(null);
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    dl.getExtra().put(BTDownload.WAS_PAUSED_EXTRA_KEY, Boolean.toString(initiallyPaused));
    FakeTorrentHandle replacement = new FakeTorrentHandle(null);
    handle.onControl =
        () -> {
          if (handle.calls().size() == 2) {
            handle.valid = false;
            dl.rebind(new TorrentHandle(replacement));
            action.accept(dl);
            throw new RuntimeException("removed");
          }
        };

    action.accept(dl);

    assertTrue(replacement.calls().contains(call));
    assertEquals(!initiallyPaused, dl.wasPaused());
  }

  @Test
  void theUsersPauseIsRecordedBeforeTheTorrentPauses() {
    // I2P coming back in between must see it, or it would resume what the user just paused.
    FakeTorrentHandle handle = new FakeTorrentHandle(null);
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    local.engine.holdForI2p(dl.getInfoHash());
    java.util.List<Boolean> seen = new java.util.ArrayList<>();
    handle.onControl = () -> seen.add(dl.wasPaused() && !dl.isWaitingForI2p());

    dl.pause();

    assertFalse(seen.isEmpty());
    assertFalse(seen.contains(false));
  }

  @Test
  void aLiveTorrentsFailureReachesTheCallerUnchanged() {
    FakeTorrentHandle handle = new FakeTorrentHandle(null);
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    RuntimeException failure = new RuntimeException("still valid");
    handle.onControl =
        () -> {
          throw failure;
        };

    assertSame(failure, assertThrows(RuntimeException.class, dl::forceRecheck));
  }

  @Test
  void resumeSkipsAnInvalidHandle() {
    FakeTorrentHandle handle = new FakeTorrentHandle(null);
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    handle.valid = false;

    dl.resume();

    assertTrue(handle.calls().isEmpty());
  }

  @Test
  void theControlsOfATransferWhoseTorrentIsGoneDoNothing() throws Exception {
    BTDownload dl = addAlbum(1);
    dl.remove(true, false);
    await(() -> !dl.getTorrentHandle().isValid(), "libtorrent let go of the torrent");

    dl.setDownloadRateLimit(10_000);
    dl.setUploadRateLimit(10_000);
    dl.requestTrackerAnnounce();
    dl.requestTrackerScrape();
    dl.forceRecheck();
    boolean paused = dl.wasPaused();
    dl.pause();
    assertEquals(paused, dl.wasPaused());
    dl.resume();
    assertEquals(paused, dl.wasPaused());
    dl.setSequentialDownload(true);
    dl.setSequentialDownload(false);
    dl.trackers(Set.of("https://example.org/announce"));

    assertEquals(0, dl.getDownloadRateLimit());
    assertEquals(0, dl.getUploadRateLimit());
  }

  @Test
  void aResumeDataSaveUnderwayWhenTheTransferIsRemovedDoesNotBringItBack() throws Exception {
    BTDownload dl = seedingDownload("racing");
    Recorder recorder = new Recorder(dl);

    removeWhileASaveIsWriting(dl, dl, recorder, "racing");
  }

  @Test
  void anotherDownloadOfTheTorrentCannotSaveItsResumeDataBackAfterTheRemoval() throws Exception {
    BTDownload dl = seedingDownload("sibling");
    Recorder recorder = new Recorder(dl);
    // Opening the torrent again makes a second BTDownload, which hears the same save alerts.
    local.engine.download(
        dl.getTorrentHandle().torrentFile(), dir.resolve("content").toFile(), null, null, true);
    BTDownload newer = Events.next(local.events.updated, "sibling");

    removeWhileASaveIsWriting(newer, dl, recorder, "sibling");
  }

  /** A complete transfer of one file named {@code name}, seeding, with its resume data saved. */
  private BTDownload seedingDownload(String name) throws Exception {
    Path folder = dir.resolve("content/" + name);
    content(folder.resolve("one.mp3"), 64 * 1024, 1);
    TorrentInfo ti = torrent(folder.toFile(), null);
    local.engine.download(ti, dir.resolve("content").toFile(), null, null, true);
    BTDownload dl = Events.next(local.events.added, name);
    String hash = ti.infoHashV1().toHex();
    await(() -> dl.isFinished(true), "the data was checked");
    await(() -> local.engine.resumeDataFile(hash).isFile(), "the resume data was saved");
    return dl;
  }

  /**
   * Holds a resume-data save of {@code saving} just before it writes, removes {@code removed} (with
   * its data) meanwhile, then lets the save go on: the resume file must stay deleted. Saves and the
   * removal callback run on the same alert thread, so once the listener hears the removal the held
   * save has finished.
   */
  private void removeWhileASaveIsWriting(
      BTDownload saving, BTDownload removed, Recorder recorder, String name) throws Exception {
    String hash = removed.getTorrentHandle().torrentFile().infoHashV1().toHex();
    CountDownLatch writing = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    saving.beforeResumeDataWrite =
        () -> {
          writing.countDown();
          try {
            release.await(LocalEngine.TIMEOUT_SECONDS, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        };
    saving.getTorrentHandle().saveResumeData();
    assertTrue(
        writing.await(LocalEngine.TIMEOUT_SECONDS, TimeUnit.SECONDS),
        "a save of " + name + " reached its write");

    Thread remover = new Thread(() -> removed.remove(true, true), "remove " + name);
    remover.start();
    // The removal either finishes (nothing stops it overtaking the save) or waits for the save.
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(LocalEngine.TIMEOUT_SECONDS);
    while (remover.isAlive()
        && remover.getState() != Thread.State.BLOCKED
        && System.nanoTime() < deadline) {
      Thread.sleep(5);
    }
    release.countDown();
    remover.join(TimeUnit.SECONDS.toMillis(LocalEngine.TIMEOUT_SECONDS));
    assertFalse(remover.isAlive(), "the removal finished");

    assertSame(removed, recorder.next(), "the download's listener heard it was removed");
    assertFalse(local.engine.resumeDataFile(hash).exists(), "the resume data stays deleted");
    assertFalse(local.engine.resumeTorrentFile(hash).exists(), "the session copy stays deleted");
  }

  @Test
  void aTransferUpdatedAfterItWasAddedStillHearsItsRemoval() throws Exception {
    Path folder = dir.resolve("content/updated");
    content(folder.resolve("one.mp3"), 64 * 1024, 1);
    TorrentInfo ti = torrent(folder.toFile(), null);
    File saveDir = dir.resolve("save").toFile();
    local.engine.download(ti, saveDir, null, null);
    BTDownload dl = Events.next(local.events.added, "updated");
    Recorder recorder = new Recorder(dl);
    // Opening the torrent again makes a newer BTDownload; the transfers list keeps the first.
    local.engine.download(ti, saveDir, null, null);
    Events.next(local.events.updated, "updated");

    dl.remove();

    assertSame(dl, recorder.next());
  }

  /** Records what a download reports to its listener. */
  private static final class Recorder implements BTDownloadListener {
    private final BlockingQueue<BTDownload> removed = new LinkedBlockingQueue<>();
    private volatile Set<File> incompleteFiles;

    Recorder(BTDownload dl) {
      dl.setListener(this);
      assertSame(this, dl.getListener());
    }

    @Override
    public void finished(BTDownload dl) {}

    @Override
    public void removed(BTDownload dl, Set<File> incompleteFiles) {
      this.incompleteFiles = incompleteFiles;
      removed.add(dl);
    }

    BTDownload next() throws InterruptedException {
      BTDownload dl = removed.poll(LocalEngine.TIMEOUT_SECONDS, TimeUnit.SECONDS);
      assertNotNull(dl, "timed out waiting for the removal");
      return dl;
    }
  }
}
