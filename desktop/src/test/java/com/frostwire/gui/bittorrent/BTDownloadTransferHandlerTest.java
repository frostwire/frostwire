/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.limegroup.gnutella.gui.dnd.FileTransferable;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BTDownloadTransferHandlerTest {

  @TempDir Path dir;

  private static BTDownload savedAt(
      File saveLocation, AtomicInteger diskTouches, Set<Thread> callers) {
    return savedAt(saveLocation, diskTouches, callers, new AtomicBoolean(true));
  }

  private static BTDownload savedAt(
      File saveLocation, AtomicInteger diskTouches, Set<Thread> callers, AtomicBoolean complete) {
    return (BTDownload)
        Proxy.newProxyInstance(
            BTDownload.class.getClassLoader(),
            new Class<?>[] {BTDownload.class},
            (proxy, method, args) -> {
              if ("getSaveLocation".equals(method.getName())) {
                diskTouches.incrementAndGet();
                callers.add(Thread.currentThread());
                return saveLocation;
              }
              if ("isCompleted".equals(method.getName())) {
                return complete.get();
              }
              return null;
            });
  }

  @Test
  void pendingDropLeavesTheEdtFreeWhileAnotherReaderWaits() throws Exception {
    Path album = Files.createDirectory(dir.resolve("album"));
    File track = Files.createFile(album.resolve("01.mp3")).toFile();
    File partial = Files.createFile(album.resolve("02.mp3")).toFile();
    File single = Files.createFile(dir.resolve("movie.mp4")).toFile();
    AtomicInteger walks = new AtomicInteger();
    AtomicBoolean complete = new AtomicBoolean(true);
    Set<Thread> callers = ConcurrentHashMap.newKeySet();
    BTDownload[] selected = {
      savedAt(album.toFile(), walks, callers, complete), savedAt(single, walks, callers)
    };
    Thread dragThread = Thread.currentThread();
    BTDownloadTransferHandler handler = new BTDownloadTransferHandler();
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    CountDownLatch sentinel = new CountDownLatch(1);
    FileTransferable drag =
        handler.transferableFor(
            selected,
            () -> {
              assertFalse(Thread.currentThread() == dragThread);
              assertFalse(SwingUtilities.isEventDispatchThread());
              started.countDown();
              try {
                release.await();
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
              }
              return Set.of(partial);
            });
    FutureTask<Object> reader =
        new FutureTask<>(() -> drag.getTransferData(DataFlavor.javaFileListFlavor));
    try {
      assertTrue(started.await(10, TimeUnit.SECONDS));
      Thread worker = Thread.ofPlatform().start(reader);
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (worker.getState() != Thread.State.TIMED_WAITING && System.nanoTime() < deadline) {
        Thread.sleep(1);
      }
      assertEquals(Thread.State.TIMED_WAITING, worker.getState());
      FutureTask<IOException> request =
          new FutureTask<>(
              () ->
                  assertThrows(
                      IOException.class,
                      () -> drag.getTransferData(DataFlavor.javaFileListFlavor)));
      SwingUtilities.invokeLater(request);
      SwingUtilities.invokeLater(sentinel::countDown);
      assertTrue(sentinel.await(500, TimeUnit.MILLISECONDS));
      request.get();
      assertFalse(handler.canImport(null, drag.getTransferDataFlavors()));
      assertFalse(handler.importData(null, drag));
    } finally {
      release.countDown();
    }

    List<?> files = (List<?>) reader.get(5, TimeUnit.SECONDS);
    assertEquals(List.of(track, single), files);
    assertFalse(callers.contains(dragThread));
    assertThrows(UnsupportedOperationException.class, files::clear);
    FutureTask<Object> ready =
        new FutureTask<>(() -> drag.getTransferData(DataFlavor.javaFileListFlavor));
    SwingUtilities.invokeAndWait(ready);
    assertSame(files, ready.get());
    assertEquals(2, walks.get());

    complete.set(false);
    assertThrows(IOException.class, () -> drag.getTransferData(DataFlavor.javaFileListFlavor));
  }

  @Test
  void sameSelectionRefreshesExclusionsAndUnobservedCompletionChanges() throws Exception {
    File folder = Files.createDirectory(dir.resolve("album")).toFile();
    File track = Files.createFile(folder.toPath().resolve("track")).toFile();
    File partial = Files.createFile(folder.toPath().resolve("partial")).toFile();
    AtomicBoolean complete = new AtomicBoolean(true);
    BTDownload[] selected = {
      savedAt(folder, new AtomicInteger(), ConcurrentHashMap.newKeySet(), complete)
    };
    BTDownloadTransferHandler handler = new BTDownloadTransferHandler();
    Set<File> ignored = new HashSet<>();
    assertEquals(
        List.of(folder),
        handler
            .transferableFor(selected, () -> ignored)
            .getTransferData(DataFlavor.javaFileListFlavor));

    // Another transfer starts writing inside the same folder.
    ignored.add(partial);
    assertEquals(
        List.of(track),
        handler
            .transferableFor(selected, () -> ignored)
            .getTransferData(DataFlavor.javaFileListFlavor));

    complete.set(false);
    File extra = Files.createFile(folder.toPath().resolve("extra")).toFile();
    complete.set(true);
    FileTransferable refreshed = handler.transferableFor(selected, () -> ignored);
    assertEquals(
        Set.of(track, extra),
        new HashSet<>((List<?>) refreshed.getTransferData(DataFlavor.javaFileListFlavor)));
  }

  @Test
  void clipboardCanBeReadAfterRemovingTheTransferAndKeepingItsFiles() throws Exception {
    File file = Files.createFile(dir.resolve("track")).toFile();
    AtomicBoolean complete = new AtomicBoolean(true);
    BTDownload[] selected = {
      savedAt(file, new AtomicInteger(), ConcurrentHashMap.newKeySet(), complete)
    };
    BTDownloadTransferHandler handler = new BTDownloadTransferHandler();
    Clipboard clipboard = new Clipboard("test");
    clipboard.setContents(handler.clipboardFor(selected, Set::of), null);
    complete.set(false);
    DataFlavor uriList = new DataFlavor("text/uri-list;class=java.lang.String");
    assertEquals(file.toURI().toString(), clipboard.getData(uriList));
    assertEquals(List.of(file), clipboard.getData(DataFlavor.javaFileListFlavor));
  }

  @Test
  void aNewSelectionGetsItsOwnListing() throws Exception {
    AtomicInteger walks = new AtomicInteger();
    Set<Thread> callers = ConcurrentHashMap.newKeySet();
    File first = Files.createFile(dir.resolve("first")).toFile();
    File second = Files.createFile(dir.resolve("second")).toFile();
    BTDownload[] selected = {savedAt(first, walks, callers)};
    BTDownloadTransferHandler handler = new BTDownloadTransferHandler();
    FileTransferable original = handler.transferableFor(selected, Set::of);
    selected[0] = savedAt(second, walks, callers);
    FileTransferable next = handler.transferableFor(selected, Set::of);
    assertEquals(List.of(second), next.getTransferData(DataFlavor.javaFileListFlavor));
    assertEquals(List.of(first), original.getTransferData(DataFlavor.javaFileListFlavor));
    FileTransferable reselected = handler.transferableFor(selected, () -> Set.of(second));
    assertEquals(List.of(), reselected.getTransferData(DataFlavor.javaFileListFlavor));
    assertEquals(3, walks.get());
    assertFalse(callers.contains(Thread.currentThread()));
  }

  @Test
  void aFolderWithNothingToLeaveOutIsOneEntry() throws Exception {
    // Icebase 78ce4714a9f8 / f3d6175e4d44 (#1717): Windows resolves every exported path on the EDT
    // when another program reads a copy or a drop, 2.4 s for a torrent of many files. A folder
    // that holds no file to leave out is exported as itself, which Explorer copies whole.
    Path season = Files.createDirectories(dir.resolve("season"));
    Path complete = Files.createDirectories(season.resolve("complete"));
    Path partial = Files.createDirectories(season.resolve("partial"));
    for (int i = 0; i < 50; i++) {
      Files.createFile(complete.resolve("episode " + i + ".mkv"));
    }
    File done = Files.createFile(partial.resolve("done.mkv")).toFile();
    File unfinished = Files.createFile(partial.resolve("unfinished.mkv")).toFile();
    File extras = Files.createFile(season.resolve("extras.nfo")).toFile();
    AtomicInteger diskTouches = new AtomicInteger();
    Set<Thread> walkers = ConcurrentHashMap.newKeySet();

    FileTransferable transferable =
        new BTDownloadTransferHandler()
            .transferableFor(
                new BTDownload[] {savedAt(season.toFile(), diskTouches, walkers)},
                () -> new HashSet<>(Set.of(unfinished)));

    @SuppressWarnings("unchecked")
    List<File> dropped = (List<File>) transferable.getTransferData(DataFlavor.javaFileListFlavor);
    assertEquals(
        Set.of(complete.toFile(), done, extras),
        new HashSet<>(dropped),
        "the complete folder whole, the partial one file by file");
    assertEquals(3, dropped.size());
  }

  @Test
  void aTransferWithNothingToLeaveOutIsItsOwnFolder() throws Exception {
    Path album = Files.createDirectories(dir.resolve("album/disc 1"));
    Files.createFile(album.resolve("01.mp3"));
    Files.createFile(album.resolve("02.mp3"));
    AtomicInteger diskTouches = new AtomicInteger();
    Set<Thread> walkers = ConcurrentHashMap.newKeySet();

    FileTransferable transferable =
        new BTDownloadTransferHandler()
            .transferableFor(
                new BTDownload[] {savedAt(dir.resolve("album").toFile(), diskTouches, walkers)},
                HashSet::new);

    assertEquals(
        List.of(dir.resolve("album").toFile()),
        transferable.getTransferData(DataFlavor.javaFileListFlavor));
  }

  /** Files dragged from other applications still drop on the transfers list. */
  @Test
  void theTransfersListStillAcceptsFilesFromOtherApplications() throws Exception {
    File torrent = Files.createFile(dir.resolve("ubuntu.torrent")).toFile();
    FileTransferable transferable = new FileTransferable(List.of(torrent));
    assertFalse(
        List.of(transferable.getTransferDataFlavors())
            .contains(FileTransferable.LISTED_ON_DROP_FLAVOR));
    assertTrue(
        new BTDownloadTransferHandler().canImport(null, transferable.getTransferDataFlavors()));
  }
}
