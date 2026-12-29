/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import com.frostwire.jlibtorrent.FileStorage;
import com.frostwire.jlibtorrent.Priority;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.transfers.TransferItem;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * How far a file of a transfer was at one moment. Each getter of a {@link BTDownloadItem} that
 * depends on progress makes libtorrent list the progress of the whole torrent, so going through the
 * files of a large torrent with them takes seconds; {@link #of(List)} asks once for all.
 *
 * <p>The values never change: read them for one operation and drop them, or progress looks frozen.
 *
 * @param item the file, whose own getters stay current
 * @param downloaded bytes downloaded
 * @param progress 0 to 100
 * @param complete whether all its bytes are downloaded
 * @param skipped whether the user chose not to download it
 * @param priority libtorrent's priority, 0 when skipped
 */
public record TransferItemState(
    TransferItem item,
    long downloaded,
    int progress,
    boolean complete,
    boolean skipped,
    int priority)
    implements TransferItem {

  /**
   * Reads the current state of files, in the same order. It waits for libtorrent's network thread:
   * call it off the UI thread.
   *
   * @param items files of one transfer
   */
  public static List<TransferItemState> of(List<? extends TransferItem> items) {
    List<TransferItemState> states = new ArrayList<>(items.size());
    TorrentHandle th = null;
    long[] progress = null;
    int[] priorities = null;
    for (TransferItem item : items) {
      if (!(item instanceof BTDownloadItem file) || file.handle() == null) {
        states.add(readOne(item));
        continue;
      }
      if (progress == null || file.handle() != th) {
        th = file.handle();
        progress = readProgress(th);
        priorities = readPriorities(th);
      }
      int index = file.index();
      long downloaded = index < progress.length ? progress[index] : 0;
      int priority = index < priorities.length ? priorities[index] : Priority.IGNORE.swig();
      states.add(
          new TransferItemState(
              file,
              downloaded,
              BTDownloadItem.progress(downloaded, file.getSize()),
              downloaded == file.getSize(),
              priority == Priority.IGNORE.swig(),
              priority));
    }
    return states;
  }

  private static TransferItemState readOne(TransferItem item) {
    return new TransferItemState(
        item,
        item.getDownloaded(),
        item.getProgress(),
        item.isComplete(),
        item.isSkipped(),
        item.getPriority());
  }

  private static long[] readProgress(TorrentHandle th) {
    try {
      return th.isValid() ? th.fileProgress(TorrentHandle.PIECE_GRANULARITY) : new long[0];
    } catch (Throwable e) {
      return new long[0]; // as BTDownloadItem.getDownloaded(): nothing downloaded
    }
  }

  private static int[] readPriorities(TorrentHandle th) {
    try {
      return th.isValid() ? filePriorities(th) : new int[0];
    } catch (Throwable e) {
      return new int[0]; // as BTDownloadItem.getPriority(): skipped
    }
  }

  /**
   * The priority of every file, with one question to libtorrent. Its list can call padding files
   * wanted, which it never does when asked about one file; here they are skipped too.
   */
  static int[] filePriorities(TorrentHandle th) {
    Priority[] listed = th.filePriorities();
    FileStorage files = th.torrentFile().files();
    int[] priorities = new int[files.numFiles()];
    Arrays.fill(priorities, Priority.FOUR.swig()); // libtorrent's default
    for (int i = 0; i < priorities.length; i++) {
      if (files.padFileAt(i)) {
        priorities[i] = Priority.IGNORE.swig();
      } else if (i < listed.length) {
        priorities[i] = listed[i].swig();
      }
    }
    return priorities;
  }

  @Override
  public String getName() {
    return item.getName();
  }

  @Override
  public String getDisplayName() {
    return item.getDisplayName();
  }

  @Override
  public File getFile() {
    return item.getFile();
  }

  @Override
  public long getSize() {
    return item.getSize();
  }

  @Override
  public boolean isSkipped() {
    return skipped;
  }

  @Override
  public long getDownloaded() {
    return downloaded;
  }

  @Override
  public int getProgress() {
    return progress;
  }

  @Override
  public boolean isComplete() {
    return complete;
  }

  @Override
  public int getPriority() {
    return priority;
  }
}
