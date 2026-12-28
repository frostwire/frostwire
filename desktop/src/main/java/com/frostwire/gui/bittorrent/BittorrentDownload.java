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

import com.frostwire.bittorrent.*;
import com.frostwire.bittorrent.BTDownload;
import com.frostwire.gui.components.transfers.TransferSpeedSampler;
import com.frostwire.gui.library.LibraryMediator;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.transfers.TransferItem;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.Logger;
import com.frostwire.util.PlaybackUtil;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.gui.util.WarmExecutors;
import com.limegroup.gnutella.settings.SharingSettings;
import java.io.File;
import java.io.IOException;
import java.util.Date;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * A {@link BTDownload} backed by a libtorrent torrent of the {@code common} module. It adds the
 * torrent to the Transfers table, restarts it on startup unless it was paused, and caches the size
 * and file list, which are computed on a background thread so that table updates never block the
 * EDT. Pause and resume are queued on a single worker thread.
 *
 * @author gubatron
 * @author aldenml
 */
public class BittorrentDownload implements com.frostwire.gui.bittorrent.BTDownload {
  private static final Logger LOG = Logger.getLogger(BittorrentDownload.class);

  /**
   * Pause and resume call into libtorrent and start the thread that saves resume data. Every
   * toolbar, menu, renderer and dialog action calls them on the EDT, so they run here instead
   * (frostwire/frostwire#1476). One worker keeps a pause followed by a resume in order.
   */
  private static final ExecutorService TORRENT_CONTROL =
      WarmExecutors.serialQueue("TorrentControl");

  private final com.frostwire.bittorrent.BTDownload dl;
  private String displayName;
  private long size;
  private List<TransferItem> items;
  private boolean partial;
  private boolean deleteTorrentWhenRemove;
  private boolean deleteDataWhenRemove;
  private final MetadataLoader metadata =
      new MetadataLoader(BackgroundQueuedExecutorService::schedule, this::readMetadata);

  /**
   * Wraps a libtorrent download and registers a listener that keeps it in sync with the table. A
   * finished torrent is paused instead of resumed when seeding finished torrents is switched off,
   * and a torrent that was not paused is resumed.
   *
   * @param dl the libtorrent download to show; must not be null
   */
  public BittorrentDownload(BTDownload dl) {
    this.dl = dl;
    this.dl.setListener(new StatusListener());
    // Speed history from the start, for the General card's graph (memory only).
    TransferSpeedSampler.instance().track(dl);
    this.displayName = dl.getDisplayName();
    // Initialize with default values to avoid EDT blocking on heavy I/O
    this.size = dl.getSize();
    this.items = new LinkedList<>();
    this.partial = dl.isPartial();
    // Calculate size and items in background to avoid EDT violations
    BackgroundQueuedExecutorService.schedule(
        () -> {
          this.size = calculateSize(dl);
          this.items = calculateItems(dl);
        });
    if (dl.isFinished(true) && !SharingSettings.SEED_FINISHED_TORRENTS.getValue()) {
      dl.pause();
      finalCleanup(dl.getIncompleteFiles());
    }
    if (!dl.wasPaused()) {
      dl.resume();
    }
  }

  private static boolean deleteEmptyDirectoryRecursive(File directory) {
    // make sure we only delete canonical children of the parent file we
    // wish to delete. I have a hunch this might be an issue on OSX and
    // Linux under certain circumstances.
    // If anyone can test whether this really happens (possibly related to
    // symlinks), I would much appreciate it.
    String canonicalParent;
    try {
      canonicalParent = directory.getCanonicalPath();
    } catch (IOException ioe) {
      return false;
    }
    if (!directory.isDirectory()) {
      return false;
    }
    boolean canDelete = true;
    File[] files = directory.listFiles();
    if (files != null) {
      for (File file : files) {
        try {
          if (!file.getCanonicalPath().startsWith(canonicalParent)) continue;
        } catch (IOException ioe) {
          canDelete = false;
        }
        if (!deleteEmptyDirectoryRecursive(file)) {
          canDelete = false;
        }
      }
    }
    return canDelete && directory.delete();
  }

  /** Returns the wrapped libtorrent download. */
  public BTDownload getDl() {
    return dl;
  }

  @Override
  public long getSize() {
    return size;
  }

  @Override
  public String getDisplayName() {
    return displayName;
  }

  /** Returns the torrent's name as libtorrent reports it. */
  public String getName() {
    return dl.getName();
  }

  @Override
  public boolean isResumable() {
    // Waiting for I2P resumes by itself: Resume would change nothing
    return dl.isPaused() && !dl.isWaitingForI2p();
  }

  @Override
  public boolean isPausable() {
    // Pause stops the wait for I2P, so the torrent stays paused when I2P comes back
    return !dl.isPaused() || dl.isWaitingForI2p();
  }

  @Override
  public boolean isCompleted() {
    return dl.isFinished();
  }

  @Override
  public TransferState getState() {
    return dl.getState();
  }

  @Override
  public void remove() {
    dl.remove(deleteTorrentWhenRemove, deleteDataWhenRemove);
  }

  @Override
  public void pause() {
    control(dl::pause);
  }

  @Override
  public File getSaveLocation() {
    // Returns the torrent folder.
    if (!partial) {
      return dl.getSavePath();
    }
    for (TransferItem item : items) {
      if (item.getDisplayName().equals(getDisplayName())) {
        return item.getFile();
      }
    }
    return dl.getSavePath();
  }

  @Override
  public void resume() {
    control(dl::resume);
  }

  /** Runs a pause or resume on the torrent control worker, after the ones queued before it. */
  static void control(Runnable libtorrentCall) {
    TORRENT_CONTROL.execute(libtorrentCall);
  }

  /** Runs {@code onEdt} on the EDT once every pause and resume queued so far has run. */
  static void afterQueuedControls(Runnable onEdt) {
    control(() -> GUIMediator.safeInvokeLater(onEdt));
  }

  @Override
  public int getProgress() {
    return dl.getProgress();
  }

  @Override
  public long getBytesReceived() {
    return dl.getBytesReceived();
  }

  @Override
  public long getBytesSent() {
    return dl.getTotalBytesSent();
  }

  @Override
  public double getDownloadSpeed() {
    return dl.getDownloadSpeed() / 1024;
  }

  @Override
  public double getUploadSpeed() {
    return dl.getUploadSpeed() / 1024;
  }

  @Override
  public long getETA() {
    return dl.getETA();
  }

  @Override
  public String getPeersString() {
    return dl.getConnectedPeers() + "/" + dl.getTotalPeers();
  }

  @Override
  public String getSeedsString() {
    return dl.getConnectedSeeds() + "/" + dl.getTotalSeeds();
  }

  @Override
  public void setDeleteTorrentWhenRemove(boolean deleteTorrentWhenRemove) {
    this.deleteTorrentWhenRemove = deleteTorrentWhenRemove;
  }

  @Override
  public void setDeleteDataWhenRemove(boolean deleteDataWhenRemove) {
    this.deleteDataWhenRemove = deleteDataWhenRemove;
  }

  @Override
  public String getHash() {
    return dl.getInfoHash();
  }

  @Override
  public String getSeedToPeerRatio() {
    return dl.getTotalSeeds() + "/" + dl.getTotalPeers();
  }

  @Override
  public String getShareRatio() {
    long sent = dl.getTotalBytesSent();
    long received = dl.getTotalBytesReceived();
    if (received < 0) {
      return "0";
    }
    return String.valueOf((double) sent / (double) received);
  }

  @Override
  public boolean isPartialDownload() {
    return partial;
  }

  @Override
  public Date getDateCreated() {
    return dl.getCreated();
  }

  @Override
  public PaymentOptions getPaymentOptions() {
    MetadataLoader.Loaded loaded = metadata.get();
    return loaded == null ? null : loaded.paymentOptions();
  }

  @Override
  public CopyrightLicenseBroker getCopyrightLicenseBroker() {
    MetadataLoader.Loaded loaded = metadata.get();
    return loaded == null ? null : loaded.licenseBroker();
  }

  @Override
  public boolean canPreview() {
    return getPreviewFile() != null;
  }

  @Override
  public File getPreviewFile() {
    return previewFile(PreviewItem.of(getFirstBiggestItem()));
  }

  /**
   * The step of the table's background refresh: downloads the start of a video or song in order
   * until there is enough to play it, unless the user chose for this torrent, and returns what
   * {@link #canPreview()} would.
   */
  boolean refreshPreview() {
    PreviewItem item = PreviewItem.of(getFirstBiggestItem());
    dl.applySequentialDefault(
        !dl.isFinished() && item != null && item.size() > 0 && !item.hasEnoughToPlay());
    return previewFile(item) != null;
  }

  private File previewFile(PreviewItem item) {
    if (item == null || item.size() <= 0) {
      return null;
    }
    String shareRatio = getShareRatio();
    return item.hasEnoughToPlay()
            || shareRatio.equalsIgnoreCase("Infinity")
            || shareRatio.equalsIgnoreCase("NaN")
        ? item.file()
        : null;
  }

  /** The playable file a preview is about, as read once from disk and from libtorrent. */
  record PreviewItem(File file, long size, long downloadedInOrder) {
    /** Returns null when there is no item, or its file can't be played or isn't there yet. */
    static PreviewItem of(BTDownloadItem item) {
      return item != null && PlaybackUtil.isPlayableFile(item.getFile())
          ? new PreviewItem(item.getFile(), item.getSize(), item.getSequentialDownloaded())
          : null;
    }

    boolean hasEnoughToPlay() {
      return (100 * downloadedInOrder) / size > 30 || downloadedInOrder > 10 * 1024 * 1024;
    }
  }

  void updateUI(BTDownload dl) {
    displayName = dl.getDisplayName();
    partial = dl.isPartial();
    // Calculate size and items in background to avoid EDT violations
    BackgroundQueuedExecutorService.schedule(
        () -> {
          size = calculateSize(dl);
          items = calculateItems(dl);
        });
  }

  private BTDownloadItem getFirstBiggestItem() {
    BTDownloadItem item = null;
    for (TransferItem it : items) {
      if (it instanceof BTDownloadItem) {
        BTDownloadItem bit = (BTDownloadItem) it;
        if (item == null) {
          item = bit;
        } else {
          if (item.getSize() < 2 * 1024 * 1024 && item.getSize() < bit.getSize()) {
            item = bit;
          }
        }
      }
    }
    return item;
  }

  /** Asks the libtorrent session for the torrent's metadata: not on the EDT. */
  @Override
  public String getMagnetUri() {
    return withMagnetPeers(dl.magnetUri(), () -> BTEngine.getInstance().magnetPeers());
  }

  static String withMagnetPeers(String uri, java.util.function.Supplier<String> peers) {
    return uri == null || uri.isBlank() ? null : uri + peers.get();
  }

  TorrentInfo getTorrentInfo() {
    return new TorrentInfo(dl.getTorrentFile());
  }

  /**
   * Gates the lookup of a transfer's .torrent while it can't be read yet (a magnet still fetching
   * its metadata, or a .torrent that was moved). Each lookup reads and bdecodes the transfer's
   * resume file, and the getters below are called several times per update tick, so look again at
   * most once per {@link #RETRY_NANOS}.
   */
  static final class MetadataLookupGate {
    static final long RETRY_NANOS = TimeUnit.SECONDS.toNanos(30);
    private boolean looked;
    private long lastLookup;

    /** Whether to look now, given the current {@link System#nanoTime()}; records the lookup. */
    synchronized boolean tryNow(long nowNanos) {
      if (looked && nowNanos - lastLookup < RETRY_NANOS) {
        return false;
      }
      looked = true;
      lastLookup = nowNanos;
      return true;
    }
  }

  /**
   * Loads a transfer's license and payment metadata from its .torrent in the background. The table
   * asks for it on the EDT when it adds or updates a row, and the lookup goes through jlibtorrent
   * (torrent_file_ptr), the resume file and a bdecode of the .torrent: on the EDT that stalled
   * adding a transfer (Icebase #477fa2478cf3). The getters return what has been loaded so far, and
   * the row shows it on its next update.
   */
  static final class MetadataLoader {
    record Loaded(CopyrightLicenseBroker licenseBroker, PaymentOptions paymentOptions) {}

    private final MetadataLookupGate gate = new MetadataLookupGate();
    private final Executor executor;
    private final Supplier<Loaded> lookup;
    private final AtomicBoolean loading = new AtomicBoolean();
    private volatile Loaded loaded;

    /**
     * @param lookup reads the metadata, or returns null while the .torrent can't be read yet
     */
    MetadataLoader(Executor executor, Supplier<Loaded> lookup) {
      this.executor = executor;
      this.lookup = lookup;
    }

    /** What has been loaded so far; starts a background lookup if none is due or running. */
    Loaded get() {
      Loaded current = loaded;
      if (current == null
          && !loading.get()
          && gate.tryNow(System.nanoTime())
          && loading.compareAndSet(false, true)) {
        executor.execute(
            () -> {
              try {
                loaded = lookup.get();
              } catch (Throwable e) {
                LOG.error("Unable to setup licence holder", e);
              } finally {
                loading.set(false);
              }
            });
      }
      return current;
    }
  }

  private MetadataLoader.Loaded readMetadata() {
    File torrent = dl.getTorrentFile();
    if (torrent == null || !torrent.exists() || !torrent.canRead()) {
      return null;
    }
    BTInfoAdditionalMetadataHolder holder =
        new BTInfoAdditionalMetadataHolder(torrent, getDisplayName());
    PaymentOptions paymentOptions = holder.getPaymentOptions();
    if (paymentOptions != null) {
      paymentOptions.setItemName(getDisplayName());
    }
    return new MetadataLoader.Loaded(holder.getLicenseBroker(), paymentOptions);
  }

  // Deletes incomplete files and empty directories
  private void finalCleanup(Set<File> incompleteFiles) {
    if (incompleteFiles != null) {
      for (File f : incompleteFiles) {
        try {
          if (f.exists() && !f.delete()) {
            LOG.warn("Can't delete file: " + f);
          }
        } catch (Throwable e) {
          LOG.warn("Can't delete file: " + f + ", ex: " + e.getMessage());
        }
      }
      File saveLocation = dl.getContentSavePath();
      if (saveLocation != null) {
        deleteEmptyDirectoryRecursive(saveLocation);
      }
    }
  }

  private long calculateSize(BTDownload dl) {
    long size = dl.getSize();
    boolean partial = dl.isPartial();
    if (partial) {
      List<TransferItem> items = dl.getItems();
      long totalSize = 0;
      for (TransferItem item : items) {
        if (!item.isSkipped()) {
          totalSize += item.getSize();
        }
      }
      if (totalSize > 0) {
        size = totalSize;
      }
    }
    return size;
  }

  private List<TransferItem> calculateItems(BTDownload dl) {
    List<TransferItem> l = new LinkedList<>();
    for (TransferItem item : dl.getItems()) {
      if (!item.isSkipped()) {
        l.add(item);
      }
    }
    return l;
  }

  static class RendererHelper {
    static boolean canShareNow(com.frostwire.gui.bittorrent.BTDownload dl) {
      return (dl instanceof BittorrentDownload && dl.isCompleted()) || dl.isCompleted();
    }

    static void onSeedTransfer(
        final com.frostwire.gui.bittorrent.BTDownload dl, final boolean showShareTorrentDialog) {
      boolean canShareNow = canShareNow(dl);
      if (!canShareNow) {
        return;
      }
      if (dl instanceof BittorrentDownload
          && dl.getState().equals(TransferState.SEEDING)
          && !showShareTorrentDialog) {
        dl.pause();
        return;
      }
      GUIMediator.safeInvokeLater(
          () -> {
            if (dl instanceof BittorrentDownload) {
              TorrentUtil.askForPermissionToSeedAndSeedDownloads(
                  new com.frostwire.gui.bittorrent.BTDownload[] {dl},
                  () -> {
                    if (showShareTorrentDialog) {
                      ShareTorrentOpener.open((BittorrentDownload) dl);
                    }
                  });
            } else if (dl instanceof SoundcloudDownload
                || dl instanceof HttpDownload
                || dl instanceof TellurideDownload) {
              TorrentUtil.askForPermissionToSeedAndSeedDownloads(
                  null,
                  () ->
                      BackgroundQueuedExecutorService.schedule(
                          () -> {
                            TorrentUtil.makeTorrentAndDownload(
                                dl.getSaveLocation(), null, showShareTorrentDialog);
                            dl.setDeleteDataWhenRemove(false);
                            GUIMediator.safeInvokeLater(
                                () -> {
                                  BTDownloadMediator.instance().remove(dl);
                                  BTDownloadMediator.instance().updateTableFilters();
                                });
                          }));
            }
          });
    }
  }

  private class StatusListener implements BTDownloadListener {
    @Override
    public void finished(BTDownload dl) {
      if (!SharingSettings.SEED_FINISHED_TORRENTS.getValue()) {
        dl.pause();
        finalCleanup(dl.getIncompleteFiles());
      }
      if (dl.getName() != null) {
        File saveLocation = new File(dl.getSavePath(), dl.getName());
        if (!LibraryMediator.instance().isScanned(dl.hashCode())) {
          LibraryMediator.instance().scan(dl.hashCode(), saveLocation);
        }
      }
      // if you have to hide seeds, do so.
      GUIMediator.safeInvokeLater(() -> BTDownloadMediator.instance().updateTableFilters());
    }

    @Override
    public void removed(BTDownload dl, Set<File> incompleteFiles) {
      TransferSpeedSampler.instance().untrack(dl);
      finalCleanup(incompleteFiles);
    }
  }
}
