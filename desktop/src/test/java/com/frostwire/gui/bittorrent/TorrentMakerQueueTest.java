/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2026, FrostWire(R). All rights reserved.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.concurrent.concurrent.ThreadExecutor;
import com.frostwire.jlibtorrent.swig.error_code;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Making a torrent hashes all of its content: nothing else may wait for that. */
class TorrentMakerQueueTest {
  private static final Path SOURCES = Path.of("src/main/java/com/frostwire/gui/bittorrent");

  private static void assertSharedWorkersAreFree() throws InterruptedException {
    CountDownLatch rows = new CountDownLatch(1);
    CountDownLatch tables = new CountDownLatch(1);
    BackgroundQueuedExecutorService.schedule(rows::countDown);
    ThreadExecutor.startThread(tables::countDown, "TorrentMakerQueueTest");
    assertTrue(rows.await(10, TimeUnit.SECONDS), "the transfer rows wait for the torrent");
    assertTrue(tables.await(10, TimeUnit.SECONDS), "sorting tables waits for the torrent");
  }

  @Test
  void aTorrentAskedForOnTheEdtKeepsNoSharedWorkerBusy(@TempDir File dir) throws Exception {
    CountDownLatch making = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    TorrentUtil.UITorrentMakerListener slow =
        new TorrentUtil.UITorrentMakerListener() {
          @Override
          public void onCreateTorrentError(error_code ec) {}

          @Override
          public void beforeOpenForSeedInUIThread() {}

          @Override
          public void onException() { // the file is missing: called by the thread that makes it
            making.countDown();
            try {
              release.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          }

          @Override
          public void onPieceProgress(int nPiece, int totalPieces) {}
        };
    try {
      SwingUtilities.invokeAndWait(
          () -> TorrentUtil.makeTorrentAndDownload(new File(dir, "missing"), slow, false));
      assertTrue(making.await(10, TimeUnit.SECONDS));

      assertSharedWorkersAreFree();
    } finally {
      release.countDown();
    }
  }

  @Test
  void torrentsAreMadeOneAtATimeInTheOrderAskedFor() throws Exception {
    List<Integer> made = Collections.synchronizedList(new ArrayList<>());
    AtomicInteger running = new AtomicInteger();
    AtomicInteger mostAtOnce = new AtomicInteger();
    CountDownLatch done = new CountDownLatch(5);
    for (int i = 0; i < 5; i++) {
      int number = i;
      TorrentMakerQueue.schedule(
          () -> {
            mostAtOnce.accumulateAndGet(running.incrementAndGet(), Math::max);
            made.add(number);
            Thread.yield();
            running.decrementAndGet();
            done.countDown();
          });
    }
    assertTrue(done.await(10, TimeUnit.SECONDS));
    assertEquals(List.of(0, 1, 2, 3, 4), made);
    assertEquals(1, mostAtOnce.get());
  }

  /** Every place that makes a torrent, by what it runs; the queue is the last one named before. */
  @Test
  void everyTorrentIsMadeOnTheQueue() throws IOException {
    List<String> elsewhere = new ArrayList<>();
    Pattern queues =
        Pattern.compile(
            "(TorrentMakerQueue|BackgroundQueuedExecutorService|BackgroundExecutorService"
                + "|ThreadExecutor)\\.(schedule|submit|startThread)\\(");
    for (String[] caller :
        new String[][] {
          {"CreateTorrentDialog", "if(makeTorrent()){"},
          {"SendFileProgressDialog", "onApprovedFileSelectionToSend(_preselectedFile"},
          {"SendFileProgressDialog", "onApprovedFileSelectionToSend(selectedFile"},
          {
            "TorrentUtil",
            "makeTorrentAndDownload(file,uiTorrentMakerListener,"
                + "showShareTorrentDialog,dhtTrackedOnly,torrentType)"
          },
          {"BittorrentDownload", "TorrentUtil.makeTorrentAndDownload("},
          {"TransferDetailFilesActionsRenderer", "TorrentUtil.makeTorrentAndDownload("}
        }) {
      String source = Files.readString(SOURCES.resolve(caller[0] + ".java")).replaceAll("\\s+", "");
      int call = source.indexOf(caller[1]);
      assertTrue(call > 0, caller[0] + " no longer has " + caller[1]);
      String queue = null;
      Matcher matcher = queues.matcher(source.substring(0, call));
      while (matcher.find()) {
        queue = matcher.group(1);
      }
      if (!"TorrentMakerQueue".equals(queue)) {
        elsewhere.add(caller[0] + ": " + caller[1] + " on " + queue);
      }
    }
    assertEquals(List.of(), elsewhere);
  }

  /** The torrent may wait for another one: a second click must not ask for it twice. */
  @Test
  void theCreateDialogDisablesItsButtonsBeforeTheTorrentWaitsItsTurn() throws IOException {
    String source =
        Files.readString(SOURCES.resolve("CreateTorrentDialog.java")).replaceAll("\\s+", "");
    int disabled = source.indexOf("disableSaveCloseButtons();");
    int queued = source.indexOf("TorrentMakerQueue.schedule(");
    assertTrue(disabled > 0 && disabled < queued);
    assertTrue(
        source.substring(disabled, queued).contains("contentChoices.incrementAndGet();"),
        "content that is still being read must not replace what is saved");
    assertTrue(
        source.contains("onContentSelectionButton){if(!buttonSaveAs.isEnabled()){return;"),
        "the content can't change while the torrent waits");
  }

  /** The transfers can be removed while the torrent is made: a file that is gone isn't seeded. */
  @Test
  void aFileRemovedWhileItIsHashedIsNotSeeded() throws IOException {
    String source = Files.readString(SOURCES.resolve("TorrentUtil.java"));
    int hashed = source.indexOf("libtorrent.set_piece_hashes_posix_disk_io(");
    int check = source.indexOf("if (!file.exists())", hashed);
    assertTrue(hashed > 0 && check > hashed);
    assertTrue(check < source.indexOf("openTorrentForSeed(torrentFile", hashed));
  }
}
