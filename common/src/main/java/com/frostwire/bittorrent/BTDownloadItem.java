/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.bittorrent;

import com.frostwire.jlibtorrent.PiecesTracker;
import com.frostwire.jlibtorrent.Priority;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.transfers.TransferItem;
import java.io.File;

/**
 * One file of a torrent as shown in a transfer's file list: the {@link TransferItem} view over a
 * file index of a {@link TorrentHandle}. Progress and priority are read from libtorrent on every
 * call and degrade to 0 / skipped when the handle is invalid. To go through all the files of a
 * torrent use {@link TransferItemState#of}, which asks libtorrent once.
 *
 * @author gubatron
 * @author aldenml
 */
public class BTDownloadItem implements TransferItem {
  private final TorrentHandle th;
  private final int index;
  private final File file;
  private final String name;
  private final long size;
  private PiecesTracker piecesTracker;

  /**
   * Creates the view of one file of a torrent.
   *
   * @param th the torrent's handle
   * @param index 0-based index of the file inside the torrent's file storage
   * @param filePath the file's path relative to the torrent's save path, as stored in the torrent
   * @param fileSize the file's length in bytes
   * @param piecesTracker tracker used to compute sequential download progress, may be {@code null}
   * @param savePath the directory the torrent saves into; the file lives at {@code
   *     savePath/filePath}
   */
  public BTDownloadItem(
      TorrentHandle th,
      int index,
      String filePath,
      long fileSize,
      PiecesTracker piecesTracker,
      File savePath) {
    this.th = th;
    this.index = index;
    this.file = new File(savePath, filePath);
    this.name = file.getName();
    this.size = fileSize;
    this.piecesTracker = piecesTracker;
  }

  /** The torrent this file belongs to, may be null. */
  TorrentHandle handle() {
    return th;
  }

  /** The position of this file in its torrent. */
  int index() {
    return index;
  }

  @Override
  public String getName() {
    return name;
  }

  @Override
  public String getDisplayName() {
    return name;
  }

  @Override
  public boolean isSkipped() {
    if (th == null || !th.isValid()) {
      return true;
    }
    try {
      return th.filePriority(index) == Priority.IGNORE;
    } catch (Throwable e) {
      return true;
    }
  }

  @Override
  public File getFile() {
    return file;
  }

  @Override
  public long getSize() {
    return size;
  }

  @Override
  public long getDownloaded() {
    if (!th.isValid()) {
      return 0;
    }
    try {
      long[] progress = th.fileProgress(TorrentHandle.PIECE_GRANULARITY);
      return progress[index];
    } catch (Throwable e) {
      // Handle memory allocation errors (std::bad_alloc) or other exceptions
      // from native jlibtorrent code
      return 0;
    }
  }

  @Override
  public int getProgress() {
    return th.isValid() ? progress(getDownloaded(), size) : 0;
  }

  /** The percentage of a file that is downloaded; 0 for an empty one. */
  static int progress(long downloaded, long size) {
    if (size == 0) {
      return 0;
    }
    if (downloaded == size) {
      return 100;
    }
    return (int) ((float) (downloaded * 100) / (float) size);
  }

  @Override
  public boolean isComplete() {
    return getDownloaded() == size;
  }

  /**
   * Returns how many bytes of this file are available contiguously from its start, which is what a
   * media player can consume while the file is downloaded in sequential mode; 0 when no pieces
   * tracker is available.
   *
   * @return
   */
  public long getSequentialDownloaded() {
    return piecesTracker != null ? piecesTracker.getSequentialDownloadedBytes(index) : 0;
  }

  /**
   * Sets the libtorrent download priority of this file ({@code Priority.IGNORE} skips it). Does
   * nothing when the handle is invalid or libtorrent rejects the call.
   *
   * @param priority the new priority
   */
  public void setPriority(Priority priority) {
    try {
      if (th != null && th.isValid()) {
        th.filePriority(index, priority);
      }
    } catch (Throwable ignored) {
    }
  }

  @Override
  public int getPriority() {
    try {
      if (th != null && th.isValid()) {
        return th.filePriority(index).swig();
      }
    } catch (Throwable ignored) {
    }
    return Priority.IGNORE.swig();
  }
}
