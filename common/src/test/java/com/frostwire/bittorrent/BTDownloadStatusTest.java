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
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.bittorrent.FakeTorrentHandle.FakeStatus;
import com.frostwire.jlibtorrent.Entry;
import com.frostwire.jlibtorrent.Priority;
import com.frostwire.jlibtorrent.TorrentBuilder;
import com.frostwire.jlibtorrent.TorrentFlags;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.alerts.Alert;
import com.frostwire.jlibtorrent.alerts.AlertType;
import com.frostwire.jlibtorrent.swig.alert;
import com.frostwire.jlibtorrent.swig.alert_category_t;
import com.frostwire.jlibtorrent.swig.torrent_flags_t;
import com.frostwire.jlibtorrent.swig.torrent_handle;
import com.frostwire.jlibtorrent.swig.torrent_status.state_t;
import com.frostwire.transfers.TransferItem;
import com.frostwire.transfers.TransferState;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * What the transfers list shows for a download (state, progress, speeds, ETA, peers, files) comes
 * from libtorrent's torrent status. A fake handle sets that status exactly, so each case is checked
 * without waiting for a real torrent to get there.
 */
@Timeout(60)
class BTDownloadStatusTest {

  @TempDir static Path engineDir;
  private static LocalEngine local;

  @TempDir Path dir;

  @BeforeAll
  static void startEngine() throws Exception {
    local = LocalEngine.start(engineDir);
  }

  @AfterAll
  static void stopEngine() {
    local.close();
  }

  @Test
  void eachLibtorrentStateShowsAsATransferState() throws Exception {
    assertEquals(TransferState.CHECKING, stateOf(s -> s.setState(state_t.checking_files)));
    assertEquals(
        TransferState.DOWNLOADING_METADATA, stateOf(s -> s.setState(state_t.downloading_metadata)));
    assertEquals(TransferState.DOWNLOADING, stateOf(s -> s.setState(state_t.downloading)));
    assertEquals(TransferState.FINISHED, stateOf(s -> s.setState(state_t.finished)));
    assertEquals(TransferState.SEEDING, stateOf(s -> s.setState(state_t.seeding)));
    assertEquals(TransferState.CHECKING, stateOf(s -> s.setState(state_t.checking_resume_data)));
  }

  @Test
  void aTransferWithEverythingItWantsShowsAsSeeding() throws Exception {
    assertEquals(TransferState.SEEDING, stateOf(s -> s.setIs_finished(true)));
    assertEquals(TransferState.SEEDING, stateOf(s -> s.setProgress(1f)));
    assertEquals(
        TransferState.SEEDING,
        stateOf(
            s -> {
              s.setTotal_wanted(100);
              s.setTotal_wanted_done(100);
            }));
    assertEquals(TransferState.DOWNLOADING, stateOf(s -> s.setTotal_wanted_done(100)));
  }

  @Test
  void aPausedTorrentShowsAsPausedAndMovesNothing() throws Exception {
    BTDownload dl =
        download(
            s -> {
              s.setFlags(TorrentFlags.PAUSED);
              s.setDownload_payload_rate(1000);
              s.setUpload_payload_rate(1000);
            });

    assertEquals(TransferState.PAUSED, dl.getState());
    assertTrue(dl.isPaused());
    assertEquals(0, dl.getDownloadSpeed());
    assertEquals(0, dl.getUploadSpeed());
  }

  @Test
  void aTorrentThatCannotBeWrittenShowsWhyUntilLibtorrentWritesAgain() throws Exception {
    FakeTorrentHandle handle = handle("full", s -> s.setFlags(TorrentFlags.UPLOAD_MODE));
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    assertEquals(TransferState.DOWNLOADING, dl.getState(), "no error was reported");
    assertFalse(dl.isStoppedByError());

    for (int diskFull : new int[] {28, 39, 112}) {
      dl.noteFileError(diskFull);
      assertEquals(TransferState.ERROR_DISK_FULL, dl.getState());
      assertTrue(dl.isStoppedByError());
    }
    dl.noteFileError(2); // the piece that was not written can't be read either
    assertEquals(TransferState.ERROR_DISK_FULL, dl.getState());

    dl.resume();
    dl.refreshStatusCache();
    dl.noteFileError(13); // not allowed to write there
    assertEquals(TransferState.ERROR, dl.getState());
    assertTrue(dl.isStoppedByError());

    handle.status = new FakeStatus();
    dl.refreshStatusCache();
    assertEquals(TransferState.DOWNLOADING, dl.getState());
    assertFalse(dl.isStoppedByError());
  }

  @Test
  void aFinishedTorrentWhoseLastPiecesWereNotWrittenIsAnErrorAndIsCheckedAgain() throws Exception {
    FakeTorrentHandle handle =
        handle(
            "late",
            s -> {
              s.setFlags(TorrentFlags.UPLOAD_MODE);
              s.setIs_finished(true);
            });
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));

    int saves = handle.resumeDataRequests.get();
    dl.fileFailed(28);
    dl.refreshStatusCache();

    assertEquals(TransferState.ERROR_DISK_FULL, dl.getState());
    assertTrue(dl.isStoppedByError());
    assertFalse(dl.isFinished(), "clearing finished transfers would remove it");
    assertFalse(dl.isFinished(true));
    assertEquals(List.of("recheck"), handle.calls());
    assertEquals(
        saves + 1, handle.resumeDataRequests.get(), "the saved progress says it has everything");
  }

  @Test
  void aTorrentPausedBecauseItFinishedRunsAgainWhenItsLastPiecesWereNotWritten() throws Exception {
    FakeTorrentHandle handle = unwritten("lateandpaused");
    BTDownload dl = finishedWithoutSeeding(handle);

    dl.fileFailed(28);

    assertTrue(handle.calls().contains("recheck"));
    assertTrue(handle.calls().contains("resume"), "a paused torrent is not checked");
    assertFalse(dl.wasPaused());
  }

  @Test
  void aPauseOfTheUserOrOfANetworkRuleStaysWhenTheLastPiecesWereNotWritten() throws Exception {
    FakeTorrentHandle byUser = unwritten("latebyuser");
    BTDownload user = finishedWithoutSeeding(byUser);
    user.pause();
    user.fileFailed(28);
    assertTrue(byUser.calls().contains("recheck"));
    assertFalse(byUser.calls().contains("resume"));
    assertTrue(user.wasPaused());

    FakeTorrentHandle byRule = unwritten("latebyrule");
    BTDownload rule = finishedWithoutSeeding(byRule);
    rule.pauseForPolicy();
    rule.fileFailed(28);
    assertFalse(byRule.calls().contains("resume"));
  }

  @Test
  void aTorrentThatWaitsForI2pIsNotResumedByAFailedWrite() throws Exception {
    FakeTorrentHandle handle = unwritten("latei2p");
    BTDownload dl = finishedWithoutSeeding(handle);
    java.lang.reflect.Field field = BTEngine.class.getDeclaredField("networkBlocked");
    field.setAccessible(true);
    @SuppressWarnings("unchecked")
    java.util.Map<String, String> blocked = (java.util.Map<String, String>) field.get(local.engine);
    String hash = local.engine.canonicalInfoHash(new TorrentHandle(handle));
    blocked.put(hash, "no I2P");
    try {
      dl.fileFailed(28);
    } finally {
      blocked.remove(hash);
    }

    assertFalse(handle.calls().contains("resume"));
    assertFalse(dl.wasPaused(), "it runs when I2P is back");
  }

  @Test
  void aCheckForgetsThePiecesThatAreNotOnDisk() throws Exception {
    TorrentInfo ti = metadata("recheckedpieces");
    FakeTorrentHandle handle = new FakeTorrentHandle(ti);
    handle.status.setSave_path(dir.toString());
    handle.status.pieces = ti.numPieces();
    handle.status.havePieces = 64 * 1024 / ti.pieceLength();
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    BTDownloadItem first = (BTDownloadItem) dl.getItems().get(0);
    assertEquals(64 * 1024, first.getSequentialDownloaded());

    handle.status.havePieces = 0;
    dl.torrentChecked();

    assertEquals(0, first.getSequentialDownloaded());
  }

  private FakeTorrentHandle unwritten(String name) throws Exception {
    return handle(
        name,
        s -> {
          s.setFlags(TorrentFlags.UPLOAD_MODE.or_(TorrentFlags.PAUSED));
          s.setIs_finished(true);
        });
  }

  /** As the apps do when finished torrents are not to be seeded. */
  private static BTDownload finishedWithoutSeeding(FakeTorrentHandle handle) {
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    dl.setListener(
        new BTDownloadListener() {
          @Override
          public void finished(BTDownload d) {
            d.pause();
          }

          @Override
          public void removed(BTDownload d, java.util.Set<File> incompleteFiles) {}
        });
    dl.torrentFinished();
    return dl;
  }

  @Test
  void resumingATorrentWithUnwrittenPiecesChecksItBeforeItWritesAgain() throws Exception {
    FakeTorrentHandle handle =
        handle(
            "resumedlate",
            s -> {
              s.setFlags(TorrentFlags.UPLOAD_MODE);
              s.setIs_finished(true);
            });

    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    dl.refreshStatusCache();
    dl.resume();

    assertEquals("recheck", handle.calls().get(0));
  }

  @Test
  void aFileErrorOfAnUnfinishedTorrentDoesNotCheckItsFiles() throws Exception {
    FakeTorrentHandle handle = handle("early", s -> s.setFlags(TorrentFlags.UPLOAD_MODE));

    new BTDownload(local.engine, new TorrentHandle(handle)).fileFailed(28);

    assertEquals(List.of(), handle.calls());
  }

  @Test
  void aPausedTorrentIsNotBlamedForAFullDisk() throws Exception {
    BTDownload paused =
        download(s -> s.setFlags(TorrentFlags.UPLOAD_MODE.or_(TorrentFlags.PAUSED)));
    BTDownload finished = download(s -> s.setIs_finished(true));
    paused.noteFileError(28);
    finished.noteFileError(28);

    assertEquals(TransferState.PAUSED, paused.getState());
    assertEquals(TransferState.SEEDING, finished.getState(), "libtorrent writes again");
    assertFalse(finished.isStoppedByError());
  }

  @Test
  void whileTheEngineIsPausedEveryTransferShowsAsPaused() throws Exception {
    BTDownload dl = download(s -> s.setState(state_t.downloading));
    local.engine.pause();
    try {
      assertEquals(TransferState.PAUSED, dl.getState());
      assertTrue(dl.isPaused());
    } finally {
      local.engine.resume();
    }
    assertEquals(TransferState.DOWNLOADING, dl.getState());
    assertFalse(dl.isPaused());
  }

  @Test
  void withoutARunningEngineEveryTransferShowsAsStopped() throws Exception {
    BTEngine stopped = LocalEngine.newEngine();
    FakeTorrentHandle handle = new FakeTorrentHandle(metadata("stopped"));
    handle.status.setSave_path(dir.toString());

    BTDownload dl = new BTDownload(stopped, new TorrentHandle(handle));

    assertEquals(TransferState.STOPPED, dl.getState());
    assertTrue(dl.isPaused());
  }

  @Test
  void aTransferWhoseTorrentIsGoneShowsAsAnErrorAndDoesNothing() throws Exception {
    FakeTorrentHandle handle = handle("gone", s -> s.setProgress(0.5f));
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));

    handle.valid = false;
    dl.refreshStatusCache();
    dl.pause();
    dl.resume();
    dl.forceRecheck();
    dl.setSequentialDownload(true);

    assertEquals(TransferState.ERROR, dl.getState());
    assertEquals(List.of(), handle.calls(), "nothing was asked of the gone torrent");
    assertEquals(0, dl.getProgress());
    assertFalse(dl.isComplete());
    assertFalse(dl.isFinished());
    assertFalse(dl.isFinished(true));
    assertFalse(dl.isPaused());
    assertFalse(dl.isSeeding());
    assertFalse(dl.isPartial());
    assertFalse(dl.isSequentialDownload());
    assertEquals(0, dl.getDownloadSpeed());
    assertEquals(0, dl.getUploadSpeed());
    assertEquals(0, dl.getETA());
    assertEquals(0, dl.getBytesReceived());
    assertEquals(0, dl.getTotalBytesReceived());
    assertEquals(0, dl.getBytesSent());
    assertEquals(0, dl.getTotalBytesSent());
    assertEquals(0, dl.getConnectedPeers());
    assertEquals(0, dl.getTotalPeers());
    assertEquals(0, dl.getConnectedSeeds());
    assertEquals(0, dl.getTotalSeeds());
    assertEquals(0, dl.getActiveDuration());
    assertEquals(0, dl.getSeedingDuration());
    assertFalse(dl.isAnnouncingToDht());
    assertFalse(dl.isAnnouncingToLsd());
    assertNull(dl.getContentSavePath());
    assertNull(dl.getV1InfoHash());
    assertTrue(dl.trackers().isEmpty());
    assertTrue(dl.getItems().isEmpty());
    assertTrue(dl.getIncompleteFiles().isEmpty());
  }

  @Test
  void progressIsZeroWhileCheckingAndNeverAbove100() throws Exception {
    assertEquals(50, progressOf(state_t.downloading, 0.5f));
    assertEquals(100, progressOf(state_t.downloading, 1f));
    assertEquals(0, progressOf(state_t.downloading, 0.004f));
    assertEquals(0, progressOf(state_t.checking_files, 0.5f));
    assertEquals(0, progressOf(state_t.checking_files, 1f));
    assertEquals(100, progressOf(state_t.seeding, 1.5f));
  }

  @Test
  void aDownloadingTransferShowsItsSpeeds() throws Exception {
    BTDownload dl =
        download(
            s -> {
              s.setDownload_payload_rate(1000);
              s.setUpload_payload_rate(200);
            });

    assertEquals(1000, dl.getDownloadSpeed());
    assertEquals(200, dl.getUploadSpeed());
    assertTrue(dl.isDownloading());
  }

  @Test
  void aSeedingTransferOnlyUploads() throws Exception {
    BTDownload dl =
        download(
            s -> {
              s.setIs_finished(true);
              s.setIs_seeding(true);
              s.setDownload_payload_rate(1000);
              s.setUpload_payload_rate(200);
            });

    assertEquals(0, dl.getDownloadSpeed());
    assertEquals(200, dl.getUploadSpeed());
    assertFalse(dl.isDownloading());
    assertTrue(dl.isSeeding());
  }

  @Test
  void aFinishedTransferThatIsNotSeedingMovesNothing() throws Exception {
    BTDownload dl =
        download(
            s -> {
              s.setIs_finished(true);
              s.setUpload_payload_rate(200);
            });

    assertEquals(0, dl.getUploadSpeed());
    assertTrue(dl.isFinished());
  }

  @Test
  void theEtaIsTheBytesLeftOverTheDownloadRate() throws Exception {
    TorrentInfo ti = metadata("eta");
    long total = ti.totalSize();

    assertEquals(10, etaOf(ti, total - 1000, 100));
    assertEquals(-1, etaOf(ti, total - 1000, 0), "unknown without a rate");
    assertEquals(0, etaOf(ti, total, 100), "nothing left");
    assertEquals(0, etaOf(ti, total / 2, total / 2, 100), "unwanted files are not left");
  }

  @Test
  void aMagnetWithoutMetadataHasNoSizeEtaOrFiles() throws Exception {
    FakeTorrentHandle handle = new FakeTorrentHandle(null);
    handle.status.setSave_path(dir.toString());
    handle.status.setDownload_payload_rate(100);

    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));

    assertEquals(0, dl.getSize());
    assertEquals(0, dl.getETA());
    assertNull(dl.partsFile());
    assertNull(dl.getContentSavePath());
    assertNull(dl.getV1InfoHash());
    assertNull(dl.getPredominantFileExtension());
    assertTrue(dl.getItems().isEmpty());
    assertTrue(dl.getIncompleteFiles().isEmpty());
  }

  @Test
  void peersSeedsTotalsAndDurationsComeFromTheStatus() throws Exception {
    BTDownload dl =
        download(
            s -> {
              s.setNum_peers(3);
              s.setList_peers(10);
              s.setNum_seeds(1);
              s.setList_seeds(4);
              s.activeSeconds = 120;
              s.seedingSeconds = 60;
              s.setAnnouncing_to_dht(true);
              s.setAnnouncing_to_lsd(false);
              s.setTotal_done(5000);
              s.setAll_time_download(7000);
              s.setTotal_upload(300);
              s.setAll_time_upload(900);
              s.setAdded_time(1_700_000_000L);
            });

    assertEquals(3, dl.getConnectedPeers());
    assertEquals(10, dl.getTotalPeers());
    assertEquals(1, dl.getConnectedSeeds());
    assertEquals(4, dl.getTotalSeeds());
    assertEquals(120, dl.getActiveDuration());
    assertEquals(60, dl.getSeedingDuration());
    assertTrue(dl.isAnnouncingToDht());
    assertFalse(dl.isAnnouncingToLsd());
    assertEquals(5000, dl.getBytesReceived());
    assertEquals(7000, dl.getTotalBytesReceived());
    assertEquals(300, dl.getBytesSent());
    assertEquals(900, dl.getTotalBytesSent());
    assertEquals(new java.util.Date(1_700_000_000_000L), dl.getCreated());
  }

  @Test
  void theContentIsTheFileOfASingleFileTorrentOrTheFolderOfAMultiFileOne() throws Exception {
    File single = content(dir.resolve("single/movie.mkv"), 16 * 1024, 3);
    FakeTorrentHandle singleHandle = new FakeTorrentHandle(torrent(single, null));
    singleHandle.status.setSave_path(dir.toString());
    FakeTorrentHandle multiHandle = handle("multi", s -> s.setName("multi"));

    BTDownload singleFile = new BTDownload(local.engine, new TorrentHandle(singleHandle));
    BTDownload multiFile = new BTDownload(local.engine, new TorrentHandle(multiHandle));

    assertEquals(dir.resolve("movie.mkv").toFile(), singleFile.getContentSavePath());
    assertEquals(dir.resolve("multi").toFile(), multiFile.getContentSavePath());
    assertEquals(dir.toFile(), multiFile.getSavePath());
    assertNull(multiFile.previewFile());
  }

  @Test
  void theNameShownIsTheOnlyPickedFileOrTheTorrentsName() throws Exception {
    FakeTorrentHandle handle = handle("picked", s -> s.setName("picked"));
    handle.priorities = new int[] {Priority.IGNORE.swig(), Priority.NORMAL.swig()};
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));

    assertEquals("two.flac", dl.getDisplayName());
    assertTrue(dl.isPartial());
    assertEquals("two.flac", dl.getPaymentOptions().getItemName());

    handle.priorities = new int[] {Priority.NORMAL.swig(), Priority.NORMAL.swig()};

    assertEquals("picked", dl.getDisplayName());
    assertEquals("picked", dl.getName());
    assertFalse(dl.isPartial());
  }

  /** One question for each file kept libtorrent busy at the start (frostwire/frostwire#1760). */
  @Test
  void theWantedFilesAreFoundWithoutAskingForEachFile() throws Exception {
    FakeTorrentHandle handle = handle("wanted", s -> s.setName("wanted"));
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    handle.priorityFailure = new IllegalStateException("asked for one file");

    assertEquals(List.of("one.mp3", "two.flac"), names(dl.getWantedItems()));

    handle.priorities = new int[] {Priority.IGNORE.swig(), Priority.NORMAL.swig()};
    assertEquals(List.of("two.flac"), names(dl.getWantedItems()));

    handle.valid = false;
    assertEquals(List.of(), dl.getWantedItems());
  }

  /**
   * libtorrent keeps no priorities for a torrent it restores as a seed. Asked about all files it
   * then calls the padding wanted too, which it never does when asked about one file.
   */
  @Test
  void paddingFilesAreNeverWanted() throws Exception {
    Path folder = dir.resolve("padded");
    content(folder.resolve("a.mp3"), 70_000, 1);
    content(folder.resolve("b.mp3"), 50_000, 2);
    FakeTorrentHandle handle = new FakeTorrentHandle(torrent(folder.toFile(), null));
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));

    assertTrue(dl.getItems().size() > 2, "the torrent has padding files");
    assertEquals(List.of("a.mp3", "b.mp3"), names(dl.getWantedItems()));
  }

  private static List<String> names(List<TransferItem> items) {
    return items.stream().map(TransferItem::getName).toList();
  }

  @Test
  void thePredominantExtensionIsTheOneWithTheMostBytes() throws Exception {
    Path folder = dir.resolve("mixed");
    content(folder.resolve("a.mp3"), 32 * 1024, 1);
    content(folder.resolve("b.mp3"), 32 * 1024, 2);
    content(folder.resolve("c.flac"), 96 * 1024, 3);
    content(folder.resolve("d.jpg"), 16 * 1024, 4);
    content(folder.resolve("README"), 160 * 1024, 5);
    FakeTorrentHandle handle = new FakeTorrentHandle(torrent(folder.toFile(), null));
    handle.status.setSave_path(dir.toString());

    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));

    assertEquals("flac", dl.getPredominantFileExtension(), "not the most files: the most bytes");
  }

  @Test
  void sequentialDownloadIsReadFromTheTorrentsFlags() throws Exception {
    assertTrue(download(s -> s.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)).isSequentialDownload());
    assertFalse(download(s -> s.setFlags(new torrent_flags_t())).isSequentialDownload());
  }

  @Test
  void sequentialDownloadSetsAndClearsTheTorrentsFlag() throws Exception {
    FakeTorrentHandle handle = handle("sequential", s -> {});
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    int flag = TorrentFlags.SEQUENTIAL_DOWNLOAD.to_int();

    dl.setSequentialDownload(true);
    dl.setSequentialDownload(false);

    assertEquals(List.of("set " + flag, "unset " + flag), handle.calls());
  }

  @Test
  void pausingAndResumingChangeTheTorrentAndSaveItsResumeData() throws Exception {
    FakeTorrentHandle handle = handle("pausing", s -> {});
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    int requests = handle.resumeDataRequests.get();
    int autoManaged = TorrentFlags.AUTO_MANAGED.to_int();
    int uploadMode = TorrentFlags.UPLOAD_MODE.to_int();

    dl.pause();

    assertTrue(dl.wasPaused());
    assertEquals(List.of("unset " + autoManaged, "pause"), handle.calls());
    await(() -> handle.resumeDataRequests.get() > requests, "the pause asked for resume data");

    dl.resume();

    assertFalse(dl.wasPaused());
    assertEquals(
        List.of(
            "unset " + autoManaged, "pause", "unset " + uploadMode, "set " + autoManaged, "resume"),
        handle.calls());
    await(() -> handle.resumeDataRequests.get() > requests + 1, "the resume asked for it too");
  }

  @Test
  void aRecheckIsAskedOfTheTorrent() throws Exception {
    FakeTorrentHandle handle = handle("recheck", s -> {});
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));

    dl.forceRecheck();

    assertEquals(List.of("recheck"), handle.calls());
  }

  @Test
  void aStaleStatusShowsWhileItIsRefreshedInTheBackground() throws Exception {
    FakeTorrentHandle handle = handle("stale", s -> s.setNum_peers(1));
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    FakeStatus fresh = new FakeStatus();
    fresh.setNum_peers(7);
    handle.status = fresh;
    CountDownLatch release = new CountDownLatch(1);
    handle.statusGate = release;

    dl.clock = () -> System.currentTimeMillis() + 11_000; // the refresh then waits for release

    assertEquals(1, dl.getConnectedPeers(), "the stale status shows while it refreshes");
    release.countDown();
    await(() -> dl.getConnectedPeers() == 7, "the refreshed status shows");
  }

  @Test
  void aTorrentIsAskedForItsStatusOnlyWhenItChanged() throws Exception {
    FakeTorrentHandle handle = handle("idle", s -> {});
    AtomicLong now = new AtomicLong(System.currentTimeMillis());
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    dl.clock = now::get;
    refresh(dl);
    int reads = handle.statusReads.get();

    for (int second = 0; second < 5; second++) {
      now.addAndGet(1000);
      dl.getDownloadSpeed();
      refreshesDone();
    }
    assertEquals(reads, handle.statusReads.get(), "nothing changed");

    changed(handle);
    dl.getDownloadSpeed();
    refreshesDone();
    assertEquals(reads + 1, handle.statusReads.get(), "it changed");

    now.addAndGet(5000);
    dl.getDownloadSpeed();
    refreshesDone();
    assertEquals(reads + 1, handle.statusReads.get(), "that change was read");

    now.addAndGet(5001);
    dl.getDownloadSpeed();
    refreshesDone();
    assertEquals(reads + 2, handle.statusReads.get(), "the peers it knows change unreported");
  }

  /** libtorrent may have reported a change just before the download began to listen. */
  @Test
  void aNewDownloadReadsTheStatusAgainAfterASecond() throws Exception {
    FakeTorrentHandle handle = handle("new", s -> {});
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    int reads = handle.statusReads.get();
    long created = System.currentTimeMillis();
    dl.clock = () -> created + 1500;

    dl.getDownloadSpeed();
    refreshesDone();

    assertEquals(reads + 1, handle.statusReads.get());
  }

  /**
   * Another refresh can end while a caller still looks at the old age of the status. That caller
   * read it a second time (frostwire/frostwire#1763).
   */
  @Test
  void aStatusReadWhileACallerLooksAtItsAgeIsNotReadAgain() throws Exception {
    FakeTorrentHandle handle = handle("looking", s -> {});
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    int reads = handle.statusReads.get();
    long later = System.currentTimeMillis() + 1500;
    AtomicBoolean refreshed = new AtomicBoolean();
    dl.clock =
        () -> {
          if (refreshed.compareAndSet(false, true)) {
            dl.refreshStatusCache();
          }
          return later;
        };

    dl.getConnectedPeers();
    refreshesDone();
    assertEquals(reads + 1, handle.statusReads.get());

    changed(handle);
    dl.clock = () -> later + 1500;
    dl.getConnectedPeers();
    refreshesDone();
    assertEquals(reads + 2, handle.statusReads.get(), "the next change is still read");
  }

  @Test
  void theTimesOfAnIdleTorrentKeepCounting() throws Exception {
    FakeTorrentHandle handle = handle("counting", s -> {});
    AtomicLong now = new AtomicLong(System.currentTimeMillis());
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    dl.clock = now::get;
    refresh(dl);
    int reads = handle.statusReads.get();

    now.addAndGet(1001);
    dl.getActiveDuration();
    refreshesDone();
    now.addAndGet(1001);
    dl.getSeedingDuration();
    refreshesDone();

    assertEquals(reads + 2, handle.statusReads.get());
  }

  @Test
  void aChangeDuringAStatusReadIsReadToo() throws Exception {
    FakeTorrentHandle handle = handle("during", s -> {});
    AtomicLong now = new AtomicLong(System.currentTimeMillis());
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    dl.clock = now::get;
    refresh(dl);
    CountDownLatch release = new CountDownLatch(1);
    handle.statusGate = release;
    int reads = handle.statusReads.get();
    Thread refresh = new Thread(dl::refreshStatusCache, "refresh");
    refresh.start();
    await(() -> handle.statusReads.get() > reads, "the read began");

    changed(handle);
    handle.statusGate = null;
    release.countDown();
    refresh.join();
    now.addAndGet(1001);
    dl.getDownloadSpeed();
    refreshesDone();

    assertEquals(reads + 2, handle.statusReads.get());
  }

  /** What the engine does for each torrent that libtorrent reports as changed. */
  private static void changed(FakeTorrentHandle handle) throws Exception {
    java.lang.reflect.Field field = BTEngine.class.getDeclaredField("downloadAlerts");
    field.setAccessible(true);
    @SuppressWarnings("unchecked")
    TorrentAlertRouter<torrent_handle> router =
        (TorrentAlertRouter<torrent_handle>) field.get(local.engine);
    router.dispatch(handle, stateUpdate());
  }

  private static Alert<alert> stateUpdate() {
    return new Alert<>() {
      @Override
      public alert swig() {
        return null;
      }

      @Override
      public AlertType type() {
        return AlertType.STATE_UPDATE;
      }

      @Override
      public String what() {
        return "state_update";
      }

      @Override
      public String message() {
        return "";
      }

      @Override
      public alert_category_t category() {
        return null;
      }

      @Override
      public long timestamp() {
        return 0;
      }
    };
  }

  private static void refresh(BTDownload dl) throws Exception {
    refreshesDone();
    dl.refreshStatusCache();
  }

  /** Waits for the refreshes asked for so far: a task on each of the two workers. */
  private static void refreshesDone() throws Exception {
    CyclicBarrier both = new CyclicBarrier(3);
    for (int i = 0; i < 2; i++) {
      BTDownload.STATUS_REFRESH_EXECUTOR.execute(
          () -> {
            try {
              both.await();
            } catch (Exception e) {
              throw new IllegalStateException(e);
            }
          });
    }
    both.await(LocalEngine.TIMEOUT_SECONDS, TimeUnit.SECONDS);
  }

  @Test
  void aStatusReadBeforeAResumeIsNotShownAfterIt() throws Exception {
    FakeTorrentHandle handle = handle("resumed", s -> s.setFlags(TorrentFlags.PAUSED));
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    CountDownLatch release = new CountDownLatch(1);
    handle.statusGate = release;
    int reads = handle.statusReads.get();
    Thread refresh = new Thread(dl::refreshStatusCache, "refresh");
    refresh.start();
    await(() -> handle.statusReads.get() > reads, "the refresh read the paused status");

    handle.status = new FakeStatus();
    handle.statusGate = null;
    dl.resume();
    release.countDown();
    refresh.join();

    assertFalse(dl.isPaused());
    assertEquals(TransferState.DOWNLOADING, dl.getState());
  }

  @Test
  void aRefreshReadsTheTorrentsStatusNowNotTheHandlesLastCopy() throws Exception {
    // A state change refreshes right away (Android does on each one), but TorrentHandle hands out
    // the status it read in the last half second.
    FakeTorrentHandle handle = handle("changed", s -> s.setNum_peers(1));
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    FakeStatus changed = new FakeStatus();
    changed.setNum_peers(7);
    handle.status = changed;

    dl.refreshStatusCache();

    assertEquals(7, dl.getConnectedPeers());
  }

  @Test
  void aStatusThatCannotBeReadIsNotShownAsTheLastOne() throws Exception {
    FakeTorrentHandle handle = handle("unreadable", s -> s.setNum_peers(1));
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    handle.statusFailure = new IllegalStateException("std::bad_alloc");

    dl.refreshStatusCache();

    // Also after the background refresh this schedules, which fails the same way.
    assertEquals(0, dl.getConnectedPeers(), "no status rather than a stale one");
    assertEquals(0, dl.getConnectedPeers());
  }

  @Test
  void theFilesLeftIncompleteAreTheOnesThisTransferWrote() throws Exception {
    TorrentInfo ti = metadata("incomplete");
    FakeTorrentHandle handle = new FakeTorrentHandle(ti);
    handle.status.setSave_path(dir.toString());
    long now = System.currentTimeMillis();
    handle.status.setAdded_time(now / 1000 - 10);
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    File one = content(dir.resolve("incomplete/one.mp3"), 64 * 1024, 1);
    File two = content(dir.resolve("incomplete/two.flac"), 128 * 1024, 2);

    handle.progress = new long[] {32 * 1024, 64 * 1024};
    assertTrue(one.setLastModified(now - 3_600_000), "written before this transfer started");

    assertEquals(java.util.Set.of(two), dl.getIncompleteFiles());

    handle.progress = new long[] {64 * 1024, 128 * 1024};
    assertTrue(dl.getIncompleteFiles().isEmpty(), "complete files aren't incomplete");

    assertTrue(two.delete());
    handle.progress = new long[] {64 * 1024, 0};
    assertTrue(dl.getIncompleteFiles().isEmpty(), "a file that isn't there needs no deleting");

    handle.progressFailure = new IllegalStateException("std::bad_alloc");
    assertTrue(dl.getIncompleteFiles().isEmpty());
  }

  @Test
  void theFilesCompletePiecesAreReadOnceForSequentialPlayback() throws Exception {
    TorrentInfo ti = metadata("pieces");
    FakeTorrentHandle handle = new FakeTorrentHandle(ti);
    handle.status.setSave_path(dir.toString());
    handle.status.pieces = ti.numPieces();
    handle.status.havePieces = 64 * 1024 / ti.pieceLength(); // the first 64 KiB: one.mp3
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));

    List<BTDownloadItem> items = dl.getItems().stream().map(BTDownloadItem.class::cast).toList();

    assertEquals(64 * 1024, items.get(0).getSequentialDownloaded());
    assertEquals(0, items.get(1).getSequentialDownloaded());
    assertEquals(dir.resolve("pieces/two.flac").toFile(), items.get(1).getFile());
  }

  @Test
  void aNewDownloadAsksForResumeDataAndKeepsASessionCopyOfItsTorrent() throws Exception {
    TorrentInfo ti = metadata("backfill");
    String hash = ti.infoHashV1().toHex();
    FakeTorrentHandle handle = new FakeTorrentHandle(ti);
    handle.status.setSave_path(dir.toString());

    new BTDownload(local.engine, new TorrentHandle(handle));

    assertEquals(1, handle.resumeDataRequests.get(), "resume data for the restore");
    File copy = local.engine.resumeTorrentFile(hash);
    assertTrue(copy.isFile());
    assertEquals(hash, new TorrentInfo(copy).infoHashV1().toHex());
  }

  @Test
  void extraDataSavedByAnEarlierRunIsReadBack() throws Exception {
    TorrentInfo ti = metadata("earlier");
    String hash = ti.infoHashV1().toHex();
    Entry resume =
        Entry.fromMap(
            Map.of(
                "save_path",
                new Entry(dir.toString()),
                "extra_data",
                Entry.fromMap(Map.of("was_paused", new Entry("true"), "count", new Entry(5)))));
    Files.write(local.engine.resumeDataFile(hash).toPath(), resume.bencode());
    FakeTorrentHandle handle = new FakeTorrentHandle(ti);
    handle.status.setSave_path(dir.toString());

    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));

    assertTrue(dl.wasPaused());
    assertEquals(Map.of("was_paused", "true"), dl.getExtra(), "only text values are kept");
    assertEquals(0, handle.resumeDataRequests.get(), "it already has resume data");
  }

  @Test
  void anUnreadableResumeFileLeavesNoExtraData() throws Exception {
    TorrentInfo ti = metadata("unreadable");
    Files.write(
        local.engine.resumeDataFile(ti.infoHashV1().toHex()).toPath(), new byte[] {'d', 'x'});
    FakeTorrentHandle handle = new FakeTorrentHandle(ti);
    handle.status.setSave_path(dir.toString());

    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));

    assertTrue(dl.getExtra().isEmpty());
    assertFalse(dl.wasPaused());
  }

  @Test
  void theFirstDistributedSourceIsKeptAndSaved() throws Exception {
    FakeTorrentHandle handle = handle("source", s -> {});
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    int requests = handle.resumeDataRequests.get();
    byte[] first = new byte[32];
    byte[] second = new byte[32];
    Arrays.fill(first, (byte) 1);
    Arrays.fill(second, (byte) 2);

    assertFalse(dl.setDistributedSourcePeerPub(new byte[31]), "not a peer key");
    assertTrue(dl.setDistributedSourcePeerPub(first));
    assertFalse(dl.setDistributedSourcePeerPub(second));

    assertArrayEquals(first, dl.getDistributedSourcePeerPub());
    assertEquals(requests + 1, handle.resumeDataRequests.get(), "saved once");
  }

  @Test
  void aNewerDownloadsSourceIsCopiedOnlyWhenThereIsNone() throws Exception {
    BTDownload withSource = new BTDownload(local.engine, new TorrentHandle(handle("a", s -> {})));
    BTDownload without = new BTDownload(local.engine, new TorrentHandle(handle("b", s -> {})));
    BTDownload other = new BTDownload(local.engine, new TorrentHandle(handle("c", s -> {})));
    byte[] source = new byte[32];
    Arrays.fill(source, (byte) 9);
    byte[] own = new byte[32];
    Arrays.fill(own, (byte) 3);
    withSource.setDistributedSourcePeerPub(own);
    other.setDistributedSourcePeerPub(source);

    without.copyDistributedSourcePeerFrom(other);
    withSource.copyDistributedSourcePeerFrom(other);
    other.copyDistributedSourcePeerFrom(null);

    assertArrayEquals(source, without.getDistributedSourcePeerPub());
    assertArrayEquals(own, withSource.getDistributedSourcePeerPub());
    assertArrayEquals(source, other.getDistributedSourcePeerPub());
  }

  @Test
  void anInfoHashThatCannotBeReadIsNull() throws Exception {
    FakeTorrentHandle handle = handle("nohash", s -> {});
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));

    handle.hashFailure = new IllegalStateException("invalid handle");

    assertNull(dl.getInfoHash());
  }

  @Test
  void aV2OnlyTorrentsPartsFileIsNamedByItsHandlesHash() throws Exception {
    File content = content(dir.resolve("v2/file.bin"), 16 * 1024, 1);
    FakeTorrentHandle handle =
        new FakeTorrentHandle(torrent(content.getParentFile(), TorrentBuilder.V2_ONLY));
    handle.status.setSave_path(dir.toString());

    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));

    assertEquals(new File(dir.toFile(), "." + handle.hash + ".parts"), dl.partsFile());
  }

  private TransferState stateOf(Consumer<FakeStatus> setup) throws Exception {
    return download(setup).getState();
  }

  private int progressOf(state_t state, float progress) throws Exception {
    return download(
            s -> {
              s.setState(state);
              s.setProgress(progress);
            })
        .getProgress();
  }

  private long etaOf(TorrentInfo ti, long done, int rate) {
    return etaOf(ti, ti.totalSize(), done, rate);
  }

  private long etaOf(TorrentInfo ti, long wanted, long wantedDone, int rate) {
    FakeTorrentHandle handle = new FakeTorrentHandle(ti);
    handle.status.setSave_path(dir.toString());
    handle.status.setTotal_done(wantedDone);
    handle.status.setTotal_wanted(wanted);
    handle.status.setTotal_wanted_done(wantedDone);
    handle.status.setDownload_payload_rate(rate);
    return new BTDownload(local.engine, new TorrentHandle(handle)).getETA();
  }

  private BTDownload download(Consumer<FakeStatus> setup) throws Exception {
    return new BTDownload(local.engine, new TorrentHandle(handle("t" + counter++, setup)));
  }

  private int counter;

  private FakeTorrentHandle handle(String name, Consumer<FakeStatus> setup) throws Exception {
    FakeTorrentHandle handle = new FakeTorrentHandle(metadata(name));
    handle.status.setSave_path(dir.toString());
    setup.accept(handle.status);
    return handle;
  }

  /** A two-file torrent of its own, so no two downloads here share resume files. */
  private TorrentInfo metadata(String name) throws Exception {
    Path folder = dir.resolve(name);
    content(folder.resolve("one.mp3"), 64 * 1024, name.hashCode());
    content(folder.resolve("two.flac"), 128 * 1024, name.hashCode() + 1);
    return torrent(folder.toFile(), null);
  }
}
