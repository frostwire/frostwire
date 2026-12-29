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
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.gui.components.slides.Slide;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.http.HttpClient;
import com.limegroup.gnutella.settings.SharingSettings;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** Downloads with the same file name never write to, replace or delete each other's files. */
class HttpDownloadOwnFilesTest {
  @TempDir Path directory;
  private File previousDirectory;

  @BeforeEach
  void setUp() throws IOException {
    previousDirectory = SharingSettings.TORRENT_DATA_DIR_SETTING.getValue();
    SharingSettings.TORRENT_DATA_DIR_SETTING.setValue(
        Files.createDirectory(directory.resolve("complete")).toFile());
  }

  @AfterEach
  void tearDown() {
    SharingSettings.TORRENT_DATA_DIR_SETTING.setValue(previousDirectory);
  }

  @Test
  void bothDownloadsOfOneNameAreKept() throws IOException {
    HttpDownload first = download("song.mp3");
    HttpDownload second = download("song.mp3");
    receive(first, "one");
    receive(second, "two");

    listener(second).onComplete(second.httpClient);
    listener(first).onComplete(first.httpClient);

    assertEquals("song.mp3", first.getName());
    assertEquals("one", content(first));
    assertEquals("song (1).mp3", second.getName());
    assertEquals("two", content(second));
  }

  @Test
  void anErrorDoesNotDeleteTheFinishedFileOfAnother() throws IOException {
    HttpDownload finished = download("song.mp3");
    HttpDownload failing = download("song.mp3");
    receive(finished, "one");
    listener(finished).onComplete(finished.httpClient);

    listener(failing).onError(failing.httpClient, new IOException("broken"));

    assertEquals(TransferState.ERROR, failing.getState());
    assertEquals("one", content(finished));
  }

  @Test
  void cancelingAndRemovingDoesNotDeleteTheFileOfAnother() throws IOException {
    HttpDownload download = download("song.mp3");
    receive(download, "half");
    Path other = Files.writeString(download.getSaveLocation().toPath(), "a torrent's file");
    File incomplete = download.incompleteFile;

    download.setDeleteDataWhenRemove(true);
    download.remove();
    listener(download).onCancel(download.httpClient);

    assertEquals(TransferState.CANCELED, download.getState());
    assertEquals("a torrent's file", Files.readString(other));
    assertFalse(incomplete.exists());
  }

  @Test
  void aFileThatAppearsUnderTheNameIsNotReplaced() throws IOException {
    HttpDownload download = download("song.mp3");
    Path other = Files.writeString(download.getSaveLocation().toPath(), "other");
    receive(download, "mine");

    listener(download).onComplete(download.httpClient);

    assertEquals("other", Files.readString(other));
    assertEquals("song (1).mp3", download.getName());
    assertEquals("mine", content(download));
  }

  @Test
  void aFailedDownloadThatIsRemovedLateLeavesTheOneThatTookItsName() throws IOException {
    HttpDownload failed = download("song.mp3");
    listener(failed).onError(failed.httpClient, new IOException("broken"));
    HttpDownload retry = download("song.mp3");
    assertEquals("song.mp3", retry.getName());
    receive(retry, "half");

    failed.setDeleteDataWhenRemove(true);
    failed.remove();
    assertTrue(retry.incompleteFile.exists());

    listener(retry).onComplete(retry.httpClient);
    failed.remove();
    assertEquals("half", content(retry));
  }

  @Test
  void aPausedDownloadGoesOnWithItsFiles() throws IOException {
    HttpDownload download = download("song.mp3");
    receive(download, "half");
    File incomplete = download.incompleteFile;
    download.state = TransferState.PAUSING;
    listener(download).onCancel(download.httpClient);
    assertEquals(TransferState.PAUSED, download.getState());
    assertNotEquals("song.mp3", download("song.mp3").getName());

    download.resume();

    assertEquals(incomplete, download.incompleteFile);
    assertEquals("song.mp3", download.getName());
    assertEquals("half", Files.readString(incomplete.toPath()));
  }

  @Test
  void removingAnOldFinishedDownloadLeavesTheNewerFileWithItsName() throws IOException {
    HttpDownload old = download("song.mp3");
    receive(old, "one");
    listener(old).onComplete(old.httpClient);
    Files.delete(old.getSaveLocation().toPath()); // by the user, outside of the app
    HttpDownload newer = download("song.mp3");
    assertEquals("song.mp3", newer.getName());
    receive(newer, "two");
    listener(newer).onComplete(newer.httpClient);

    old.setDeleteDataWhenRemove(true);
    old.remove();

    assertEquals("two", content(newer));
  }

  @Test
  void aFileThatWasThereAlreadyIsNotDeletedWithTheDownloadThatFoundIt() throws IOException {
    Path existing = directory.resolve("complete").resolve("song.mp3");
    Files.writeString(existing, "abc");
    HttpDownload download =
        new HttpDownload(
            "http://127.0.0.1:1/unused",
            "song.mp3",
            "song.mp3",
            3,
            "900150983cd24fb0d6963f7d28e17f72",
            false,
            true,
            null,
            Runnable::run,
            dl -> {});
    assertEquals(TransferState.FINISHED, download.getState());
    assertEquals(existing.toFile(), download.getSaveLocation());

    download.setDeleteDataWhenRemove(true);
    download.remove();

    assertEquals("abc", Files.readString(existing));
  }

  @Test
  void resumingAFinishedDownloadDoesNotDownloadItAgain() throws IOException {
    List<Runnable> tasks = new ArrayList<>();
    HttpDownload download = download("song.mp3", tasks);
    receive(download, "one");
    listener(download).onComplete(download.httpClient);
    tasks.clear();

    download.resume();

    assertEquals(List.of(), tasks);
    assertEquals("one", content(download));
  }

  @Test
  void resumingARunningDownloadDoesNotStartItTwice() throws IOException {
    List<Runnable> tasks = new ArrayList<>();
    HttpDownload download = download("song.mp3", tasks);
    receive(download, "half");
    assertEquals(TransferState.DOWNLOADING, download.getState());

    download.resume();

    assertEquals(1, tasks.size());
  }

  /** File.exists() says that such a link isn't there, but nothing can be moved over it. */
  @Test
  @DisabledOnOs(OS.WINDOWS) // links need extra rights
  void linksToADiskThatIsNotThereAreSkipped() throws IOException {
    HttpDownload download = download("song.mp3");
    receive(download, "mine");
    Path complete = directory.resolve("complete");
    Files.createSymbolicLink(complete.resolve("song.mp3"), directory.resolve("gone"));
    Files.createSymbolicLink(complete.resolve("song (1).mp3"), directory.resolve("gone"));

    assertTimeoutPreemptively(
        Duration.ofSeconds(20), () -> listener(download).onComplete(download.httpClient));

    assertEquals("song (2).mp3", download.getName());
    assertEquals("mine", content(download));
  }

  @Test
  void aZipThatWasThereAlreadyIsNotDeletedByTheSlideThatFoundIt() throws Exception {
    Path zip = directory.resolve("complete").resolve("album.zip");
    try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
      out.putNextEntry(new ZipEntry("track.txt"));
      out.write(1);
    }
    byte[] bytes = Files.readAllBytes(zip);
    String md5 = HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(bytes));
    Slide slide =
        new Slide(
            "",
            "",
            0,
            null,
            "http://127.0.0.1:1/unused",
            null,
            null,
            "Album",
            "",
            bytes.length,
            0,
            md5,
            "album.zip",
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            0);

    SlideDownload download = new SlideDownload(slide);
    for (int i = 0; i < 500 && download.getState() != TransferState.FINISHED; i++) {
      Thread.sleep(20);
    }

    assertEquals(TransferState.FINISHED, download.getState());
    assertTrue(Files.exists(directory.resolve("complete").resolve("track.txt")));
    assertTrue(Files.exists(zip));
  }

  @Test
  void aDownloadThatIsCanceledWhileItWaitsFreesItsName() {
    List<Runnable> tasks = new ArrayList<>();
    HttpDownload waiting = download("song.mp3", tasks);
    waiting.remove();

    tasks.get(0).run();

    assertEquals(TransferState.CANCELED, waiting.getState());
    assertEquals("song.mp3", download("song.mp3").getName());
  }

  @Test
  void aPausedDownloadThatIsRemovedFreesItsName() throws IOException {
    HttpDownload paused = download("song.mp3");
    receive(paused, "half");
    paused.state = TransferState.PAUSING;
    listener(paused).onCancel(paused.httpClient);

    paused.remove();

    assertFalse(paused.incompleteFile.exists());
    assertEquals("song.mp3", download("song.mp3").getName());
  }

  /** Resume runs on the EDT, and a slow disk must not hold it up. */
  @Test
  void resumeLeavesTheDiskToTheDownloadThread() throws IOException {
    List<Runnable> tasks = new ArrayList<>();
    HttpDownload failed = download("song.mp3", tasks);
    listener(failed).onError(failed.httpClient, new IOException("broken"));
    Files.writeString(failed.getSaveLocation().toPath(), "other");
    tasks.clear();

    failed.resume();

    assertEquals("song.mp3", failed.getName(), "it looked for a free name already");
    assertEquals(1, tasks.size());
  }

  @Test
  void removingAFinishedDownloadWithItsDataDeletesOnlyItsFile() throws IOException {
    HttpDownload first = download("song.mp3");
    HttpDownload second = download("song.mp3");
    receive(first, "one");
    receive(second, "two");
    listener(first).onComplete(first.httpClient);
    listener(second).onComplete(second.httpClient);

    first.setDeleteDataWhenRemove(true);
    first.remove();

    assertFalse(first.getSaveLocation().exists());
    assertEquals("two", content(second));
    try (Stream<Path> left = Files.list(HttpBTDownload.getIncompleteFolder().toPath())) {
      assertEquals(0, left.count());
    }
  }

  private static HttpDownload download(String name) {
    return download(name, new ArrayList<>());
  }

  private static HttpDownload download(String name, List<Runnable> tasks) {
    return new HttpDownload(
        "http://127.0.0.1:1/unused", name, name, 3, null, false, true, null, tasks::add, dl -> {});
  }

  private static void receive(HttpDownload download, String content) throws IOException {
    Files.writeString(download.incompleteFile.toPath(), content);
    byte[] bytes = content.getBytes();
    listener(download).onData(download.httpClient, bytes, 0, bytes.length);
  }

  private static HttpClient.HttpClientListener listener(HttpDownload download) {
    return download.httpClient.getListener();
  }

  private static String content(HttpDownload download) throws IOException {
    assertEquals(TransferState.FINISHED, download.getState());
    return Files.readString(download.getSaveLocation().toPath());
  }
}
