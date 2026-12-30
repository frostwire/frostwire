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

import com.frostwire.transfers.TransferState;
import com.frostwire.util.http.HttpClient.ConnectionLostException;
import com.frostwire.util.http.UnsteadyServer;
import com.limegroup.gnutella.settings.SharingSettings;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A web download goes on after the connection was lost, and keeps what it has. */
class HttpDownloadLostConnectionTest {
  @TempDir Path directory;
  private final List<Runnable> tasks = new ArrayList<>();
  private File previousDirectory;
  private UnsteadyServer server;

  @BeforeEach
  void setUp() throws IOException {
    server = new UnsteadyServer();
    previousDirectory = SharingSettings.TORRENT_DATA_DIR_SETTING.getValue();
    SharingSettings.TORRENT_DATA_DIR_SETTING.setValue(
        Files.createDirectory(directory.resolve("complete")).toFile());
  }

  @AfterEach
  void tearDown() {
    server.close();
    SharingSettings.TORRENT_DATA_DIR_SETTING.setValue(previousDirectory);
  }

  private HttpDownload download() {
    return new HttpDownload(
        server.url(), "clip", "clip.mp4", -1, null, false, true, null, tasks::add, dl -> {}) {
      @Override
      long firstWait() {
        return 1;
      }
    };
  }

  private void runTask() {
    tasks.remove(0).run();
  }

  private static void assertWhole(HttpDownload download) throws IOException {
    assertEquals(TransferState.FINISHED, download.getState());
    assertEquals(UnsteadyServer.FILE, Files.readString(download.getSaveLocation().toPath()));
    assertEquals(UnsteadyServer.FILE.length(), download.getBytesReceived());
  }

  /** Opening a torrent compares hashes with every transfer: null made that fail. */
  @Test
  void aWebDownloadHasAnEmptyHashThatMatchesNoTorrent() {
    HttpDownload download = download();

    assertEquals("", download.getHash());
    assertNull(BTDownloadMediator.findByHash(List.of(download), "aa"));
    assertNull(BTDownloadMediator.findByHash(List.of(download), ""));
    assertNull(BTDownloadMediator.findByHash(List.of(download), null));
  }

  /**
   * The end that tells two long titles apart was cut off, and one went on with the other's part.
   */
  @Test
  void twoLongTitlesNeverShareAPartialFile() {
    String title = "動".repeat(78);
    List<String> names = new ArrayList<>();
    for (String end : List.of("A.mp4", "B.mp4")) {
      HttpDownload download =
          new HttpDownload(
              server.url(), end, title + end, -1, null, false, true, null, tasks::add, dl -> {});
      download.holdFiles();
      names.add(download.incompleteFile.getName());
      assertTrue(names.get(names.size() - 1).getBytes(StandardCharsets.UTF_8).length <= 255);
    }
    assertEquals(List.of(title + "A.incomplete.mp4", title + "B.incomplete.mp4"), names);
  }

  /** The reply that ends early is no SocketException, which was all it tried again after. */
  @Test
  void aReplyThatEndsEarlyIsContinued() throws IOException {
    server.drops.add(5);
    HttpDownload download = download();

    runTask();

    assertWhole(download);
    assertEquals(List.of("null", "5"), server.requested);
  }

  @Test
  void aServerThatCannotContinueSendsTheFileAgain() throws IOException {
    server.ranges = false;
    server.drops.add(5);
    HttpDownload download = download();

    runTask();

    assertWhole(download);
  }

  @Test
  void aServerThatIsGoneLeavesThePartialFileForResume() throws IOException {
    HttpDownload download = lost();
    assertEquals("01234", Files.readString(download.incompleteFile.toPath()));
    assertTrue(download.isResumable());

    download.resume();
    runTask();

    assertWhole(download);
    assertFalse(download.isResumable());
    assertEquals("5", server.requested.get(server.requested.size() - 1));
  }

  @Test
  void removingItDeletesThePartialFileAndFreesTheName() {
    HttpDownload download = lost();
    File partial = download.incompleteFile;

    download.remove();

    assertFalse(partial.exists());
    assertEquals("clip.mp4", download().getName());
  }

  /** Pause goes to every selected transfer; it stayed at "canceling" for ever. */
  @Test
  void pauseLeavesItReadyForResume() {
    HttpDownload download = lost();

    download.pause();

    assertEquals(TransferState.ERROR, download.getState());
    assertTrue(download.isResumable());
  }

  @Test
  void oneThatIsRemovedJustBeforeItFailsLeavesNothing() throws IOException {
    HttpDownload download = download();
    Files.writeString(download.incompleteFile.toPath(), "01234");

    download.remove();
    download.onDownloadError(new ConnectionLostException(new IOException("gone")));

    assertEquals(TransferState.CANCELED, download.getState());
    assertFalse(download.incompleteFile.exists());
    assertEquals("clip.mp4", download().getName());
  }

  @Test
  void theSpeedIsNotNegativeAfterStartingAgain() throws Exception {
    HttpDownload download = download();
    download.startFrom(1000);
    download.startFrom(0);
    Thread.sleep(1100); // the speed is measured once a second
    byte[] some = new byte[10];

    download.httpClient.getListener().onData(download.httpClient, some, 0, some.length);

    assertTrue(download.getDownloadSpeed() >= 0);
  }

  @Test
  void aDownloadThatGotNothingLeavesNothing() {
    server.alwaysDrop = 0;
    HttpDownload download = download();

    runTask();

    assertEquals(TransferState.ERROR, download.getState());
    assertFalse(download.isResumable());
    assertFalse(download.incompleteFile.exists());
  }

  private HttpDownload lost() {
    server.drops.addAll(List.of(5, 0, 0, 0));
    HttpDownload download = download();
    runTask();
    assertEquals(TransferState.ERROR, download.getState());
    return download;
  }
}
