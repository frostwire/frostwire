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

package com.frostwire.gui.bittorrent;

import com.frostwire.bittorrent.CopyrightLicenseBroker;
import com.frostwire.bittorrent.PaymentOptions;
import com.frostwire.transfers.ReservedFile;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.Logger;
import com.frostwire.util.http.HttpClient;
import com.frostwire.util.http.PersistentSave;
import com.limegroup.gnutella.settings.SharingSettings;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.apache.commons.io.FileUtils;

/**
 * Created on 12/8/16.
 *
 * @author gubatron
 * @author aldenml
 */
abstract class HttpBTDownload implements BTDownload {
  private static final Logger LOG = Logger.getLogger(HttpBTDownload.class);
  private static final int SPEED_AVERAGE_CALCULATION_INTERVAL_MILLISECONDS = 1000;

  /** The finished file. Changes if another file takes the name before the download is done. */
  volatile File completeFile;

  /** Where the download is written until it is done. */
  volatile File incompleteFile;

  private final String filename;
  private final String incompleteMark;
  private ReservedFile heldComplete;
  private ReservedFile heldIncomplete;
  private boolean fileIsOurs; // this download put the file at completeFile
  final HttpClient httpClient;
  private final Date dateCreated;
  // Volatile: written by download threads, read lock-free by the transfers table on the EDT.
  volatile long size;
  volatile TransferState state;
  volatile long bytesReceived;
  private final HttpClient.HttpClientListener httpClientListener;

  /** Held while the state changes: the user cancels while the download thread goes on. */
  final Object completionLock = new Object();

  private long averageSpeed; // in bytes
  private boolean deleteDataWhenRemoved;
  private long speedMarkTimestamp;
  private long totalReceivedSinceLastSpeedStamp;

  /**
   * Checks the disk for free names, so call it off the EDT.
   *
   * @param incompleteMark put before the extension in the name of the incomplete file
   */
  HttpBTDownload(String filename, long size, String incompleteMark) {
    this.filename = filename;
    this.incompleteMark = incompleteMark;
    holdFiles();
    this.size = size;
    dateCreated = new Date();
    bytesReceived = 0;
    httpClient = HttpClientFactory.newInstance(HttpClientFactory.HttpContext.DOWNLOAD);
    httpClientListener = createHttpClientListener();
    httpClient.setListener(httpClientListener);
  }

  /**
   * Reports a failure the download thread caught to this download's listener, which puts the
   * transfer in ERROR. The listener is the one created here: a field subclasses had to assign
   * themselves stayed null, so failures threw instead (frostwire/frostwire#1510).
   */
  final void onDownloadError(Throwable error) {
    httpClientListener.onError(httpClient, error);
  }

  static boolean copyPlayingTemp(File temp, File dest) {
    boolean r;
    try {
      FileUtils.copyFile(temp, dest);
      r = true;
    } catch (Throwable e) {
      e.printStackTrace();
      r = false;
    }
    return r;
  }

  static File getIncompleteFolder() {
    File incompleteFolder =
        new File(SharingSettings.TORRENT_DATA_DIR_SETTING.getValue().getParentFile(), "Incomplete");
    if (!incompleteFolder.exists()) {
      if (!incompleteFolder.mkdirs()) {
        LOG.warn(
            "BTDownloadUtils.getIncompleteFolder(): could not mkdirs for ["
                + incompleteFolder.getAbsolutePath()
                + "]");
      }
    }
    return incompleteFolder;
  }

  abstract HttpClient.HttpClientListener createHttpClientListener();

  /** The wait before the first retry; a test makes it short. */
  long firstWait() {
    return PersistentSave.FIRST_WAIT;
  }

  /** Counts bytes that arrived, unless the user is stopping the download. */
  final void countReceived(int length) {
    synchronized (completionLock) {
      if (state != TransferState.PAUSING && state != TransferState.CANCELING) {
        bytesReceived += length;
        updateAverageDownloadSpeed();
        state = TransferState.DOWNLOADING;
      }
    }
  }

  /** Reads the size of the whole file, also from the reply that sends only the rest of it. */
  final void readSize(Map<String, List<String>> headers) {
    List<String> range = headers.get("Content-Range");
    List<String> length = headers.get("Content-Length");
    try {
      if (range != null) { // "bytes 50-99/100"; split() so that a reply without the total fails
        size = Long.parseLong(range.get(0).split("/", 2)[1]);
      } else if (length != null) {
        size = Long.parseLong(length.get(0));
      }
    } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
      LOG.warn("The server does not tell the size of the file: " + e.getMessage());
    }
  }

  /** Counts on from this number of bytes, when the download continues or starts again. */
  final void startFrom(long bytes) {
    bytesReceived = bytes;
    totalReceivedSinceLastSpeedStamp = bytes;
    speedMarkTimestamp = System.currentTimeMillis();
  }

  void updateAverageDownloadSpeed() {
    long now = System.currentTimeMillis();
    if (isCompleted()) {
      averageSpeed = 0;
      speedMarkTimestamp = now;
      totalReceivedSinceLastSpeedStamp = 0;
    } else if (now - speedMarkTimestamp > SPEED_AVERAGE_CALCULATION_INTERVAL_MILLISECONDS) {
      averageSpeed =
          ((bytesReceived - totalReceivedSinceLastSpeedStamp) * 1000) / (now - speedMarkTimestamp);
      speedMarkTimestamp = now;
      totalReceivedSinceLastSpeedStamp = bytesReceived;
    }
  }

  /**
   * Holds a free name for the finished file, and one for the incomplete file made from it. Does
   * nothing while they are held; a transfer that ended and is started again gets new ones. Checks
   * the disk, so call it off the EDT.
   */
  final synchronized void holdFiles() {
    if (heldComplete != null && heldComplete.isHeld()) {
      return;
    }
    fileIsOurs = false;
    holdCompleteName();
    String name = completeFile.getName();
    int dot = name.lastIndexOf('.');
    String incompleteName =
        dot < 0
            ? name + incompleteMark
            : name.substring(0, dot) + incompleteMark + name.substring(dot);
    File folder = getIncompleteFolder();
    // A file with this name is a partial download that can be resumed, so it may exist.
    heldIncomplete =
        ReservedFile.reserve(
            n -> ReservedFile.numbered(folder, incompleteName, Integer.MAX_VALUE, n), f -> false);
    incompleteFile = heldIncomplete.file();
  }

  private void holdCompleteName() {
    // The name can have a folder in it.
    File wanted = new File(SharingSettings.TORRENT_DATA_DIR_SETTING.getValue(), filename);
    heldComplete =
        ReservedFile.reserve(
            n ->
                ReservedFile.numbered(
                    wanted.getParentFile(), wanted.getName(), Integer.MAX_VALUE, n),
            File::exists);
    completeFile = heldComplete.file();
  }

  final boolean incompleteIsHeld() {
    return heldIncomplete.isHeld();
  }

  /** Lets other downloads use the names. After this, {@link #cleanup()} leaves them alone. */
  final synchronized void releaseFiles() {
    heldComplete.release();
    heldIncomplete.release();
  }

  /**
   * Moves the downloaded file to its final name, or to the next free one if a file took that name
   * in the meantime. Never replaces a file.
   *
   * @return false if it could not be moved
   */
  final synchronized boolean moveIntoPlace(File downloaded) {
    // Held until the end, so that every try is with another name. File.exists() can't see all that
    // is in the way: it is false for a link to a disk that isn't there.
    List<ReservedFile> taken = new ArrayList<>();
    try {
      while (true) {
        try {
          // Copies the file if the folders are on different disks.
          Files.move(downloaded.toPath(), completeFile.toPath());
          fileIsOurs = true;
          return true;
        } catch (FileAlreadyExistsException e) {
          taken.add(heldComplete);
          holdCompleteName();
        }
      }
    } catch (InvalidPathException e) { // a name that only java.io.File accepts
      fileIsOurs = !completeFile.exists() && downloaded.renameTo(completeFile);
      return fileIsOurs;
    } catch (IOException e) {
      LOG.error("Could not move [" + downloaded + "] to [" + completeFile + "]", e);
      return false;
    } finally {
      taken.forEach(ReservedFile::release);
    }
  }

  /** Whether this download made the file at {@link #completeFile}, and did not find it there. */
  final synchronized boolean madeCompleteFile() {
    return fileIsOurs;
  }

  /**
   * Whether Resume may start the download. It is called for every selected transfer, also for those
   * that are running, whose file a second task would write to as well, and those that are done.
   */
  final boolean canStartAgain() {
    TransferState now = state;
    return now == TransferState.PAUSED
        || now == TransferState.CANCELED
        || TransferState.isErrored(now);
  }

  /** Deletes the files of this download, and never one that somebody else put there. */
  final synchronized void cleanup() {
    if (heldIncomplete.isHeld()) {
      cleanupIncomplete();
    }
    if (fileIsOurs && heldComplete.isLastHolder()) {
      cleanupFile(completeFile);
    }
  }

  void cleanupFile(File f) {
    if (f.exists()) {
      boolean delete = f.delete();
      if (!delete) {
        f.deleteOnExit();
      }
    }
  }

  void cleanupIncomplete() {
    cleanupFile(incompleteFile);
  }

  @Override
  public long getSize() {
    return size;
  }

  @Override
  public abstract String getName();

  @Override
  public abstract String getDisplayName();

  @Override
  public boolean isResumable() {
    return false;
  }

  @Override
  public boolean isPausable() {
    return false;
  }

  /**
   * Lock-free: the transfers table calls this while painting, and completionLock can be held across
   * the incomplete-file move and cleanup. FINISHED is the last volatile write of completion, after
   * onComplete() returns and bytesReceived is final, so a reader never sees it early.
   */
  @Override
  public boolean isCompleted() {
    // Receiving all HTTP bytes is not completion while a subclass is replacing the file.
    return state == TransferState.FINISHED && bytesReceived > 0;
  }

  @Override
  public TransferState getState() {
    return state;
  }

  @Override
  public void remove() {
    synchronized (completionLock) {
      if (state != TransferState.FINISHED) {
        state = TransferState.CANCELING;
        httpClient.cancel();
      }
    }
    if (deleteDataWhenRemoved) {
      cleanup();
    }
  }

  @Override
  public void pause() {
    synchronized (completionLock) {
      // One that can start again has no task left that would end the pause.
      if (state != TransferState.FINISHED && !canStartAgain()) {
        state = TransferState.CANCELING;
        httpClient.cancel();
      }
    }
  }

  @Override
  public File getSaveLocation() {
    return completeFile;
  }

  @Override
  public abstract void resume();

  @Override
  public int getProgress() {
    int progress = -1;
    if (size > 0) {
      if (isCompleted()) {
        progress = 100;
      } else {
        progress = (int) ((bytesReceived * 100) / size);
        progress = Math.min(100, progress);
      }
    }
    return progress;
  }

  @Override
  public long getBytesReceived() {
    if (isCompleted() && getSaveLocation().exists()) {
      bytesReceived = getSaveLocation().length();
    }
    return bytesReceived;
  }

  @Override
  public long getBytesSent() {
    return 0;
  }

  @Override
  public double getDownloadSpeed() {
    double result = 0;
    if (state == TransferState.DOWNLOADING) {
      result = averageSpeed / 1000;
    }
    return result;
  }

  @Override
  public double getUploadSpeed() {
    return 0;
  }

  @Override
  public long getETA() {
    if (size > 0) {
      long speed = averageSpeed;
      return speed > 0 ? (size - getBytesReceived()) / speed : -1;
    } else {
      return -1;
    }
  }

  @Override
  public String getPeersString() {
    return "";
  }

  @Override
  public String getSeedsString() {
    return "";
  }

  @Override
  public void setDeleteTorrentWhenRemove(boolean deleteTorrentWhenRemove) {}

  @Override
  public void setDeleteDataWhenRemove(boolean deleteDataWhenRemove) {
    this.deleteDataWhenRemoved = deleteDataWhenRemove;
  }

  @Override
  public abstract String getHash();

  @Override
  public String getSeedToPeerRatio() {
    return "";
  }

  @Override
  public String getShareRatio() {
    return "";
  }

  @Override
  public boolean isPartialDownload() {
    return false;
  }

  @Override
  public Date getDateCreated() {
    return dateCreated;
  }

  @Override
  public PaymentOptions getPaymentOptions() {
    return null;
  }

  @Override
  public CopyrightLicenseBroker getCopyrightLicenseBroker() {
    return null;
  }

  @Override
  public boolean canPreview() {
    return true;
  }

  @Override
  public abstract File getPreviewFile();
}
