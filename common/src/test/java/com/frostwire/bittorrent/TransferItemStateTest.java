/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import static com.frostwire.bittorrent.LocalEngine.content;
import static com.frostwire.bittorrent.LocalEngine.torrent;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.jlibtorrent.FileStorage;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.transfers.TransferItem;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The state of all files of a torrent, read with one question to libtorrent. */
class TransferItemStateTest {

  private static final int FILES = 40;
  private static final int SIZE = 20_000;

  @TempDir Path dir;
  private FakeTorrentHandle handle;
  private List<TransferItem> items;

  /** Hybrid, so it has a padding file after each file but the last. */
  @BeforeEach
  void aTorrentOfManyFiles() throws Exception {
    Path folder = dir.resolve("album");
    for (int i = 0; i < FILES; i++) {
      content(folder.resolve("%02d.mp3".formatted(i)), SIZE, i);
    }
    TorrentInfo ti = torrent(folder.toFile(), null);
    handle = new FakeTorrentHandle(ti);
    items = itemsOf(handle, ti);
    assertTrue(items.size() > FILES, "the torrent has padding files");
  }

  @Test
  void theStatesAreWhatEachFileSaysAskingOnlyOnce() {
    handle.progress[0] = SIZE;
    handle.progress[2] = SIZE / 4;
    handle.priorities[4] = 0;
    handle.priorities[6] = 7;
    handle.priorityFailure = new IllegalStateException("asked for one file");

    List<TransferItemState> states = TransferItemState.of(items);

    assertEquals(1, handle.progressReads.get());
    handle.priorityFailure = null;
    for (int i = 0; i < items.size(); i++) {
      TransferItem item = items.get(i);
      TransferItemState state = states.get(i);
      assertSame(item, state.item());
      assertEquals(item.getName(), state.getName());
      assertEquals(item.getDisplayName(), state.getDisplayName());
      assertEquals(item.getFile(), state.getFile());
      assertEquals(item.getSize(), state.getSize());
      assertEquals(item.getDownloaded(), state.getDownloaded());
      assertEquals(item.getProgress(), state.getProgress());
      assertEquals(item.isComplete(), state.isComplete());
      boolean padding = handle.metadata.files().padFileAt(i);
      assertEquals(padding || item.isSkipped(), state.isSkipped());
      assertEquals(padding ? 0 : item.getPriority(), state.getPriority());
    }
    assertEquals(25, states.get(2).getProgress());
    assertTrue(states.get(4).isSkipped());
    assertEquals(7, states.get(6).getPriority());
  }

  /** Progress kept inside the files once froze the progress bars. */
  @Test
  void aSecondReadSeesTheNewProgress() {
    assertEquals(0, TransferItemState.of(items).get(0).getProgress());

    handle.progress[0] = SIZE;

    assertEquals(100, TransferItemState.of(items).get(0).getProgress());
  }

  @Test
  void whatCannotBeReadIsNotDownloadedOrSkipped() {
    handle.progress[0] = SIZE;
    handle.progressFailure = new IllegalStateException("std::bad_alloc");
    TransferItemState unread = TransferItemState.of(items).get(0);
    assertEquals(0, unread.getDownloaded());
    assertFalse(unread.isComplete());
    assertFalse(unread.isSkipped());

    handle.progressFailure = null;
    handle.valid = false;
    TransferItemState gone = TransferItemState.of(items).get(0);
    assertEquals(0, gone.getDownloaded());
    assertTrue(gone.isSkipped());
    assertEquals(0, gone.getPriority());
  }

  @Test
  void anEmptyFileIsCompleteWithoutProgress() {
    TransferItem empty =
        new BTDownloadItem(new TorrentHandle(handle), 0, "empty.txt", 0, null, dir.toFile());

    TransferItemState state = TransferItemState.of(List.of(empty)).get(0);

    assertEquals(0, state.getProgress());
    assertTrue(state.isComplete());
  }

  @Test
  void filesOfSeveralTorrentsKeepTheirOwnState() throws Exception {
    content(dir.resolve("other/one.mp3"), SIZE, 1);
    content(dir.resolve("other/two.mp3"), SIZE, 2);
    TorrentInfo ti = torrent(dir.resolve("other").toFile(), null);
    FakeTorrentHandle other = new FakeTorrentHandle(ti);
    Arrays.fill(other.progress, SIZE);
    List<TransferItem> mixed = new ArrayList<>(items.subList(0, 1));
    mixed.addAll(itemsOf(other, ti).subList(0, 1));

    List<TransferItemState> states = TransferItemState.of(mixed);

    assertEquals(List.of(0, 100), states.stream().map(TransferItemState::progress).toList());
  }

  @Test
  void noFilesHaveNoStates() {
    assertEquals(List.of(), TransferItemState.of(List.of()));
    assertEquals(0, handle.progressReads.get());
  }

  private List<TransferItem> itemsOf(FakeTorrentHandle fake, TorrentInfo ti) {
    TorrentHandle th = new TorrentHandle(fake);
    FileStorage files = ti.files();
    List<TransferItem> list = new ArrayList<>();
    for (int i = 0; i < ti.numFiles(); i++) {
      list.add(new BTDownloadItem(th, i, files.filePath(i), files.fileSize(i), null, dir.toFile()));
    }
    return list;
  }
}
