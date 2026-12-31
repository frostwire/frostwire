/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.frostwire.desktop.DesktopPlatform;
import com.frostwire.mp3.SoundcloudTrack;
import com.frostwire.platform.Platforms;
import com.frostwire.search.soundcloud.SoundcloudFormat;
import com.frostwire.search.soundcloud.SoundcloudItem;
import com.frostwire.search.soundcloud.SoundcloudMedia;
import com.frostwire.search.soundcloud.SoundcloudSearchResult;
import com.frostwire.search.soundcloud.SoundcloudTranscodings;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.http.UnsteadyServer;
import com.limegroup.gnutella.settings.SharingSettings;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A SoundCloud download that fails shows an error. Its error handler called a listener field nobody
 * assigned, so the failure threw a NullPointerException on the download thread and the transfer
 * stayed WAITING forever (Icebase #55228c116f04, frostwire/frostwire#1510).
 */
class SoundcloudDownloadErrorTest {
  @TempDir Path directory;
  private File previousDirectory;

  @BeforeEach
  void setUp() throws Exception {
    Platforms.set(new DesktopPlatform());
    previousDirectory = SharingSettings.TORRENT_DATA_DIR_SETTING.getValue();
    SharingSettings.TORRENT_DATA_DIR_SETTING.setValue(
        Files.createDirectory(directory.resolve("complete")).toFile());
  }

  @AfterEach
  void tearDown() {
    SharingSettings.TORRENT_DATA_DIR_SETTING.setValue(previousDirectory);
  }

  @Test
  void aTrackWithoutArtworkStillGetsTags() throws Exception {
    SoundcloudDownload download = download(SoundcloudTrack.track(null));
    waitFor(download, TransferState.ERROR);
    download.holdFiles();
    SoundcloudTrack.writeAudio(download.incompleteFile);

    download.httpClient.getListener().onComplete(download.httpClient);

    SoundcloudTrack.assertTrackTags(download.getSaveLocation());
  }

  @Test
  void aTrackWithNoStreamUrlEndsInError() throws Exception {
    failingDownload();
  }

  /** The failed one used to delete any file with its name, such as the same track from before. */
  @Test
  void aFailedTrackDoesNotDeleteTheFileOfAnother() throws Exception {
    SoundcloudDownload failed = failingDownload();
    Path other = Files.writeString(failed.getSaveLocation().toPath(), "other");

    failed.onDownloadError(new java.io.IOException("broken"));

    assertEquals("other", Files.readString(other));
    SoundcloudDownload next = failingDownload();
    assertNotEquals(failed.getSaveLocation(), next.getSaveLocation());
  }

  @Test
  void aTrackCanceledWhileItGetsItsTagsLeavesNoFile() throws Exception {
    SoundcloudDownload download = failingDownload();
    download.holdFiles();
    Files.writeString(download.incompleteFile.toPath(), "audio");
    download.state = TransferState.CANCELING;
    download.httpClient.cancel();

    download.httpClient.getListener().onComplete(download.httpClient);

    assertEquals(TransferState.CANCELED, download.getState());
    assertFalse(download.incompleteFile.exists());
    assertFalse(download.completeFile.exists());
  }

  @Test
  void aTrackGoesOnAfterTheConnectionWasLost() throws Exception {
    UnsteadyServer server = new UnsteadyServer();
    UnsteadyServer resolver = new UnsteadyServer();
    try {
      server.drops.add(5);
      resolver.file = "{\"url\":\"" + server.url() + "\"}";

      SoundcloudDownload download = download(track(resolver.url()));
      waitFor(download, TransferState.FINISHED);

      assertEquals(UnsteadyServer.FILE, Files.readString(download.getSaveLocation().toPath()));
      assertEquals(UnsteadyServer.FILE.length(), download.getBytesReceived());
      assertEquals(List.of("null", "5"), server.requested);
    } finally {
      server.close();
      resolver.close();
    }
  }

  /** Pause goes to every selected transfer; a failed one stayed at "canceling" for ever. */
  @Test
  void pauseLeavesAFailedTrackReadyForResume() throws Exception {
    SoundcloudDownload failed = failingDownload();

    failed.pause();

    assertEquals(TransferState.ERROR, failed.getState());
  }

  @Test
  void aTrackCanceledJustBeforeItFailsIsCanceled() throws Exception {
    SoundcloudDownload download = failingDownload();
    download.state = TransferState.CANCELING;
    download.httpClient.cancel();

    download.onDownloadError(new java.io.IOException("broken"));

    assertEquals(TransferState.CANCELED, download.getState());
  }

  /** It showed 100% as soon as the reply with the rest of the file began. */
  @Test
  void theReplyWithTheRestTellsTheSizeOfTheWholeFile() throws Exception {
    SoundcloudDownload download = failingDownload();
    download.startFrom(50);
    Map<String, List<String>> rest =
        Map.of("Content-Range", List.of("bytes 50-99/100"), "Content-Length", List.of("50"));

    download.httpClient.getListener().onHeaders(download.httpClient, rest);

    assertEquals(100, download.getSize());
    assertEquals(50, download.getProgress());
    assertFalse(download.isCompleted());

    download.readSize(Map.of("Content-Range", List.of("50")));
    download.readSize(Map.of("Content-Range", List.of("bytes 50-99/*")));
    assertEquals(100, download.getSize(), "a reply without the total changes nothing");
  }

  /** Refusing a broken part cancels the client; that is still an error, not a wish of the user. */
  @Test
  void aRefusedReplyIsAnError() throws Exception {
    SoundcloudDownload download = failingDownload();
    download.state = TransferState.DOWNLOADING;
    download.httpClient.cancel();

    download.onDownloadError(new java.io.IOException("Oversized HLS response"));

    assertEquals(TransferState.ERROR, download.getState());
  }

  private static SoundcloudDownload failingDownload() throws Exception {
    SoundcloudSearchResult sr = track(null);
    assertNull(sr.getDownloadUrl());
    SoundcloudDownload download = download(sr);
    waitFor(download, TransferState.ERROR);
    return download;
  }

  private static SoundcloudDownload download(SoundcloudSearchResult sr) {
    return new SoundcloudDownload(sr) {
      @Override
      long firstWait() {
        return 1;
      }
    };
  }

  private static void waitFor(SoundcloudDownload download, TransferState state) throws Exception {
    long deadline = System.nanoTime() + 10_000_000_000L;
    while (download.getState() != state && System.nanoTime() < deadline) {
      Thread.sleep(20);
    }
    assertEquals(state, download.getState());
  }

  /** A track whose stream address this one tells; null is for none. Neither asks SoundCloud. */
  private static SoundcloudSearchResult track(String resolverUrl) {
    SoundcloudItem item = new SoundcloudItem();
    item.title = "No stream";
    item.permalink = "no-stream";
    item.permalink_url = "https://soundcloud.com/someone/no-stream";
    item.created_at = "2026/01/01 00:00:00 +0000";
    item.downloadable = resolverUrl != null; // else getDownloadUrl() returns null, no network
    if (resolverUrl != null) {
      SoundcloudTranscodings direct = new SoundcloudTranscodings();
      direct.url = resolverUrl;
      direct.format = new SoundcloudFormat();
      direct.format.protocol = "progressive";
      direct.format.mime_type = "audio/mpeg";
      item.media = new SoundcloudMedia();
      item.media.transcodings = new SoundcloudTranscodings[] {direct};
    }
    return new SoundcloudSearchResult(item, "client", "1");
  }
}
