/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.bittorrent.BTDownload;
import com.frostwire.gui.bittorrent.BittorrentDownload.PreviewItem;
import com.frostwire.jlibtorrent.TorrentFlags;
import com.frostwire.jlibtorrent.swig.torrent_flags_t;
import com.frostwire.mcp.desktop.adapters.TestTransfers;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The transfers table asks every torrent each second whether it can be previewed. That question
 * used to switch the torrent between sequential and normal download, over the user's choice.
 */
class BittorrentDownloadSequentialTest {
  @TempDir Path dir;

  private TestTransfers.FakeHandle handle;
  private BTDownload dl;
  private int statusReads;

  @Test
  void askingForAPreviewChangesNothing() throws Exception {
    BittorrentDownload document = shown("bin", true);
    assertFalse(document.canPreview());
    assertEquals(List.of(), handle.calls, "not turned off for a file that can't be played");

    BittorrentDownload video = shown("mp4", false);
    video.canPreview();
    assertEquals(List.of(), handle.calls, "not turned on for the start of a video");
  }

  @Test
  void theRefreshDownloadsOnlyTheStartOfPlayableFilesInOrder() throws Exception {
    shown("mp4", false).refreshPreview();
    assertEquals(List.of("set_flags"), handle.calls);

    shown("bin", true).refreshPreview();
    assertEquals(List.of("unset_flags"), handle.calls);
  }

  @Test
  void theRefreshKeepsTheUsersChoice() throws Exception {
    BittorrentDownload video = shown("mp4", true);
    dl.chooseSequentialDownload(false);
    sequential(false);
    handle.calls.clear();
    video.refreshPreview();
    video.refreshPreview();
    assertEquals(List.of(), handle.calls, "off stays off");

    BittorrentDownload document = shown("bin", false);
    dl.chooseSequentialDownload(true);
    sequential(true);
    handle.calls.clear();
    document.refreshPreview();
    document.refreshPreview();
    assertEquals(List.of(), handle.calls, "on stays on");
  }

  @Test
  void aTorrentThatFinishedInOrderNoLongerSaysSo() throws Exception {
    BittorrentDownload video = shown("mp4", true);
    handle.status().setIs_finished(true);
    sequential(true);
    handle.calls.clear();
    video.refreshPreview();
    assertEquals(List.of("unset_flags"), handle.calls);
  }

  @Test
  void thereIsEnoughToPlayPast30PercentOr10Megabytes() {
    File file = new File("a.mp4");
    assertFalse(new PreviewItem(file, 100, 30).hasEnoughToPlay());
    assertTrue(new PreviewItem(file, 100, 31).hasEnoughToPlay());
    long megabyte = 1024 * 1024;
    assertFalse(new PreviewItem(file, 1000 * megabyte, 10 * megabyte).hasEnoughToPlay());
    assertTrue(new PreviewItem(file, 1000 * megabyte, 10 * megabyte + 1).hasEnoughToPlay());
  }

  /** A torrent with one file of this kind, as the table shows it once its files are known. */
  private BittorrentDownload shown(String extension, boolean sequential) throws Exception {
    TestTransfers.Download download =
        TestTransfers.download(
            TestTransfers.torrentOf(dir, "a-" + extension, extension, 40_000), dir);
    dl = download.download();
    handle = download.handle();
    BittorrentDownload shown = new BittorrentDownload(dl);
    sequential(sequential); // showing it resumes it, which drops the status again
    // It reads its files on this queue, which has one worker.
    BackgroundQueuedExecutorService.submit(() -> null).get(10, TimeUnit.SECONDS);
    handle.calls.clear();
    return shown;
  }

  /** Makes the torrent answer that it is in this mode, and waits until the download knows. */
  private void sequential(boolean on) throws Exception {
    int peers = ++statusReads;
    handle.status().setList_peers(peers);
    handle.status().setFlags(on ? TorrentFlags.SEQUENTIAL_DOWNLOAD : new torrent_flags_t());
    dl.setSequentialDownload(on); // drops the cached status
    long deadline = System.nanoTime() + 10_000_000_000L;
    while (dl.getTotalPeers() != peers) {
      assertTrue(System.nanoTime() < deadline, "the torrent's status was never read");
      Thread.sleep(5);
    }
  }
}
