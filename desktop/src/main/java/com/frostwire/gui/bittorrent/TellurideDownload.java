/*
 *     Created by Angel Leon (@gubatron)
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
import com.frostwire.search.telluride.TellurideAbstractListener;
import com.frostwire.search.telluride.TellurideLauncher;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.Logger;
import com.limegroup.gnutella.settings.SharingSettings;
import java.io.File;
import java.util.Date;
import java.util.function.Consumer;

/**
 * A page that Telluride downloads itself: the transfer is a {@code telluride <page>} process whose
 * progress lines drive the row in the Transfers tab. Used when the page's video is HLS only, which
 * an HTTP client cannot save as one file.
 */
public class TellurideDownload implements BTDownload {
  private static final Logger LOG = Logger.getLogger(TellurideDownload.class);

  private final String pageUrl;
  private final boolean audioOnly;
  private final String title;
  private final File saveDirectory;
  private final Date dateCreated = new Date();
  private final Consumer<String> errorSink;
  private final Consumer<TellurideDownload> seedTransfer;

  private volatile TransferState state = TransferState.WAITING;
  private volatile File saveFile;
  // false while saveFile is only the expected name: a file called that is not this download's
  private volatile boolean fileNamedByTelluride;
  // the file was there when Telluride named it: from an earlier download, until this one finishes
  private volatile boolean fileWasThereBefore;
  private volatile long size;
  private volatile long bytesReceived;
  private volatile float percentage = -1;
  private volatile double speedKBps;
  private volatile long etaSeconds = -1;
  private volatile boolean cancelRequested;
  private volatile TellurideLauncher.Handle process;
  private volatile boolean deleteDataWhenRemoved;
  private volatile String errorMessage;

  /**
   * Starts {@code executable} (Telluride) on {@code pageUrl} at once.
   *
   * @param audioOnly run Telluride with {@code -a}: it saves the page's audio as it is (mp3, m4a,
   *     webm...)
   * @param saveAs the file name expected until Telluride reports the real one (its {@code
   *     Destination:} line decides the name and extension of the audio)
   * @param errorSink told the reason when the transfer fails, Telluride's own error line
   */
  public TellurideDownload(
      File executable,
      String pageUrl,
      boolean audioOnly,
      String title,
      String saveAs,
      File saveDirectory,
      Consumer<String> errorSink) {
    this(
        executable,
        pageUrl,
        audioOnly,
        title,
        saveAs,
        saveDirectory,
        errorSink,
        dl -> BittorrentDownload.RendererHelper.onSeedTransfer(dl, false));
  }

  /**
   * @param seedTransfer told when the file is finished and the user wants finished downloads
   *     seeded, like {@link HttpDownload}'s
   */
  TellurideDownload(
      File executable,
      String pageUrl,
      boolean audioOnly,
      String title,
      String saveAs,
      File saveDirectory,
      Consumer<String> errorSink,
      Consumer<TellurideDownload> seedTransfer) {
    this.seedTransfer = seedTransfer;
    this.pageUrl = pageUrl;
    this.audioOnly = audioOnly;
    this.title = title;
    this.saveDirectory = saveDirectory;
    this.errorSink = errorSink;
    this.saveFile = new File(saveDirectory, saveAs);
    try {
      process =
          TellurideLauncher.launch(
              executable, pageUrl, saveDirectory, audioOnly, false, false, false, new Listener());
      if (cancelRequested) {
        process.destroy(); // cancelled before the handle was here
      }
    } catch (IllegalArgumentException e) {
      LOG.error("TellurideDownload: cannot run telluride: " + e.getMessage());
      fail("Telluride is not available: " + e.getMessage());
    }
  }

  /** The reason the transfer failed, or null. */
  public String getErrorMessage() {
    return errorMessage;
  }

  private void fail(String message) {
    errorMessage = message;
    state = TransferState.ERROR;
    errorSink.accept(message);
  }

  private final class Listener extends TellurideAbstractListener {
    @Override
    public void onDestination(String outputFilename) {
      File file = new File(outputFilename);
      saveFile = file.isAbsolute() ? file : new File(saveDirectory, outputFilename);
      fileWasThereBefore = saveFile.isFile();
      fileNamedByTelluride = true;
    }

    @Override
    public void onProgress(
        float completionPercentage,
        float fileSize,
        String fileSizeUnits,
        float downloadSpeed,
        String downloadSpeedUnits,
        String eta) {
      if (cancelRequested) {
        return;
      }
      state = TransferState.DOWNLOADING;
      percentage = completionPercentage;
      long bytes = (long) (fileSize * unitBytes(fileSizeUnits));
      boolean totalKnown = completionPercentage >= 0;
      size = totalKnown ? bytes : -1;
      bytesReceived = totalKnown ? (long) (bytes * (completionPercentage / 100f)) : bytes;
      speedKBps = downloadSpeed * unitBytes(downloadSpeedUnits.replace("/s", "")) / 1000d;
      etaSeconds = parseEta(eta);
    }

    @Override
    public void onError(String errorMessage) {
      // Telluride words it "ERROR: ..."; the last one is the reason the process exits non-zero.
      TellurideDownload.this.errorMessage = errorMessage.replaceFirst("^.*?ERROR:\\s*", "");
    }

    @Override
    public void onFinished(int exitCode) {
      boolean finishedFile = exitCode == 0 && fileNamedByTelluride && saveFile.isFile();
      if (cancelRequested && !(finishedFile && !deleteDataWhenRemoved)) {
        // CANCELED means the partial file is gone: clean up before announcing it. (A cancel that
        // arrived just after a clean exit keeps the finished file, unless it is being removed.)
        cleanupPartialFiles();
        state = TransferState.CANCELED;
        return;
      }
      if (finishedFile) {
        size = saveFile.length();
        bytesReceived = size;
        percentage = 100;
        speedKBps = 0;
        state = TransferState.FINISHED;
        if (SharingSettings.SEED_FINISHED_TORRENTS.getValue()) {
          seedTransfer.accept(TellurideDownload.this);
        }
        return;
      }
      String reason =
          errorMessage != null ? errorMessage : "Telluride exited with code " + exitCode;
      LOG.error("TellurideDownload: " + pageUrl + ": " + reason);
      fail(reason);
    }

    @Override
    public boolean aborted() {
      return cancelRequested;
    }
  }

  private void cleanupPartialFiles() {
    if (!fileNamedByTelluride) {
      return;
    }
    File file = saveFile;
    new File(file.getPath() + ".part").delete();
    if (deleteDataWhenRemoved && !fileWasThereBefore) {
      file.delete();
    }
  }

  static double unitBytes(String unit) {
    switch (unit.charAt(0)) {
      case 'K':
        return 1024d;
      case 'M':
        return 1024d * 1024;
      case 'G':
        return 1024d * 1024 * 1024;
      case 'T':
        return 1024d * 1024 * 1024 * 1024;
      case 'P':
        return 1024d * 1024 * 1024 * 1024 * 1024;
      default:
        return 1d;
    }
  }

  /** "06:29" is 389 seconds; unparseable text is unknown (-1). */
  static long parseEta(String eta) {
    if (eta == null) {
      return -1;
    }
    String[] parts = eta.split(":");
    try {
      long seconds = 0;
      for (String part : parts) {
        seconds = seconds * 60 + Long.parseLong(part.trim());
      }
      return seconds;
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  @Override
  public long getSize() {
    return size;
  }

  @Override
  public String getName() {
    return saveFile.getName();
  }

  @Override
  public String getDisplayName() {
    return title;
  }

  @Override
  public boolean isResumable() {
    return false;
  }

  @Override
  public boolean isPausable() {
    return false;
  }

  @Override
  public boolean isCompleted() {
    return state == TransferState.FINISHED;
  }

  @Override
  public TransferState getState() {
    return state;
  }

  @Override
  public void remove() {
    boolean running = state == TransferState.WAITING || state == TransferState.DOWNLOADING;
    boolean stopping = state == TransferState.CANCELING;
    if (running) {
      cancel();
    }
    boolean ownFile = fileNamedByTelluride && (isCompleted() || !fileWasThereBefore);
    if (deleteDataWhenRemoved && ownFile && !running && !stopping) {
      // Nothing writes the file any more. While the process is still stopping, onFinished() deletes
      // it once the process is dead: deleting now fails on Windows (the file is open) and on Unix
      // the dying process may write or rename it again.
      saveFile.delete();
    }
  }

  /** A process can't be paused: pausing cancels, like any non resumable transfer. */
  @Override
  public void pause() {
    cancel();
  }

  /**
   * Stops the process, at once and for good. Only a transfer that is still running can be
   * cancelled: a finished, failed or cancelled row stays what it is, there is no process left to
   * move it out of CANCELING.
   */
  private void cancel() {
    if (state != TransferState.WAITING && state != TransferState.DOWNLOADING) {
      return;
    }
    cancelRequested = true;
    state = TransferState.CANCELING;
    TellurideLauncher.Handle running = process;
    if (running != null) {
      running.destroy();
    }
  }

  @Override
  public File getSaveLocation() {
    return saveFile;
  }

  @Override
  public void resume() {}

  @Override
  public int getProgress() {
    if (state == TransferState.FINISHED) {
      return 100;
    }
    return percentage < 0 ? -1 : Math.min(100, (int) percentage);
  }

  @Override
  public long getBytesReceived() {
    return bytesReceived;
  }

  @Override
  public long getBytesSent() {
    return 0;
  }

  @Override
  public double getDownloadSpeed() {
    return state == TransferState.DOWNLOADING ? speedKBps : 0;
  }

  @Override
  public double getUploadSpeed() {
    return 0;
  }

  @Override
  public long getETA() {
    return etaSeconds;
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
    deleteDataWhenRemoved = deleteDataWhenRemove;
  }

  @Override
  public String getHash() {
    return null;
  }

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
    return false;
  }

  @Override
  public File getPreviewFile() {
    return null;
  }
}
