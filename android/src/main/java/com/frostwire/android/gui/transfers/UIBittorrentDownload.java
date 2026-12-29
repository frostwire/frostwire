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

package com.frostwire.android.gui.transfers;

import android.content.Context;
import androidx.annotation.Nullable;
import com.frostwire.android.gui.Librarian;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTDownload;
import com.frostwire.bittorrent.BTDownloadItem;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.PaymentOptions;
import com.frostwire.bittorrent.TorrentNetworkMode;
import com.frostwire.bittorrent.TransferItemState;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.transfers.BittorrentDownload;
import com.frostwire.transfers.Transfer;
import com.frostwire.transfers.TransferItem;
import com.frostwire.transfers.TransferState;
import com.frostwire.transfers.TransferStateListener;
import com.frostwire.util.Logger;
import com.frostwire.util.Ref;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Android UI wrapper around a {@code BTDownload}. Because reading libtorrent state from the main
 * thread can stall, it exposes a cache of the state (progress, speeds, peers, ETA, flags, magnet
 * URI) that {@link #updateCachedState()} refreshes from a background thread, and of the rate
 * limits, which only the details screen shows and refreshes with {@link #updateCachedRateLimits()};
 * getters and listeners read the volatile cached values. It also tracks whether the torrent is
 * paused by the user or by network policy (VPN-only or mobile data savings), and notifies {@code
 * TransferStateListener}s on state or progress changes.
 *
 * @author gubatron
 * @author aldenml
 */
public final class UIBittorrentDownload implements BittorrentDownload {

  private static final Logger LOG = Logger.getLogger(UIBittorrentDownload.class);

  /** What the cached rate limits say until {@link #updateCachedRateLimits()} read them. */
  public static final int RATE_LIMIT_NOT_READ = Integer.MIN_VALUE;

  /**
   * Global setting mirroring the "sequential download" preference, applied to a torrent by {@link
   * #checkSequentialDownload()}. Written when preferences are loaded or changed; not synchronized.
   */
  public static boolean SEQUENTIAL_DOWNLOADS = false;

  private final TransferManager manager;
  private final BTDownload dl;
  private final List<TransferStateListener> listeners = new CopyOnWriteArrayList<>();

  private String displayName;
  private long size;
  private volatile List<TransferItem> items;

  // Cached values to avoid blocking JNI calls on UI thread (ANR fix)
  // These are updated asynchronously via updateCachedState()
  private volatile TransferState cachedState;
  private volatile int cachedProgress;
  private volatile int cachedConnectedSeeds;
  private volatile int cachedTotalSeeds;
  private volatile int cachedConnectedPeers;
  private volatile int cachedTotalPeers;
  private volatile long cachedDownloadSpeed;
  private volatile long cachedUploadSpeed;
  private volatile long cachedEta;
  private volatile boolean cachedSeeding;
  private volatile boolean cachedPaused;
  private volatile boolean cachedStoppedByError;
  private volatile boolean removedFromSharing;
  private volatile boolean sharingPaused;
  private volatile boolean policyPaused;
  private volatile boolean dataLimitPaused;
  // makes each pause or resume decision and the libtorrent call it leads to one step, so a user
  // pause can't land between the daily data limit's check of the flags and its resume
  private final Object pauseLock = new Object();
  private volatile boolean cachedFinished;
  private volatile boolean cachedComplete;
  private volatile String cachedMagnetUri;
  private volatile String cachedPredominantFileExtension = "torrent";
  private volatile String cachedTorrentComment;
  private volatile int cachedFileCount = -1;
  private volatile boolean cachedSequentialDownload;
  private volatile int cachedDownloadRateLimit = RATE_LIMIT_NOT_READ;
  private volatile int cachedUploadRateLimit = RATE_LIMIT_NOT_READ;
  // guards the two cached rate limits' writes: a read that began before a limit was set must not
  // put the old limit back
  private final Object rateLimitLock = new Object();
  private int rateLimitChanges;
  private volatile TorrentNetworkMode cachedNetworkMode = TorrentNetworkMode.DEFAULT;
  private volatile BTEngine.NetworkHold cachedNetworkHold;

  /**
   * Wraps a torrent download. Installs a {@code UIBTDownloadListener} if the download has no
   * listener, applies the network policy (paused when VPN-only has no VPN or mobile data savings is
   * on, otherwise resumed unless it was paused before) and fills the cache. Calls into libtorrent,
   * so create it off the main thread.
   *
   * @param manager the transfer manager that owns this download
   * @param dl the underlying torrent download
   */
  public UIBittorrentDownload(TransferManager manager, BTDownload dl) {
    this.manager = manager;
    this.dl = dl;
    if (dl.getListener() == null) {
      this.dl.setListener(new UIBTDownloadListener());
    }

    this.displayName = readDisplayName(dl, "");
    this.size = calculateSize(dl);
    // Don't eagerly load items to prevent excessive memory retention.
    // Items will be lazily loaded when first accessed via getItems().
    // This prevents TransactionTooLargeException when fragments are destroyed.
    this.items = null;

    boolean networkPolicyBlocksTorrent =
        manager.isBittorrentOnVpnOnlyAndNoVpn() || manager.isMobileAndDataSavingsOn();
    if (networkPolicyBlocksTorrent) {
      pauseForPolicy();
    } else if (!dl.wasPaused() && !manager.isMobileAndDataSavingsOn()) {
      if (manager.isDailyDataLimitReached()) {
        pauseForDataLimit();
        if (!manager.isDailyDataLimitReached()) {
          // lifted meanwhile, maybe before this torrent was listed for the limit's resume
          resumeFromDataLimit(false);
        }
      } else {
        dl.resume();
      }
    }

    // Initialize cached state (may block briefly, but only during construction)
    updateCachedState();
    if (networkPolicyBlocksTorrent || dataLimitPaused) {
      cachedPaused = true;
      cachedState = TransferState.PAUSED;
    }
  }

  /**
   * Updates cached values by reading from BTDownload. MUST be called from background thread, never
   * UI thread.
   */
  public void updateCachedState() {
    try {
      TransferState oldState = cachedState;
      int oldProgress = cachedProgress;
      boolean explicitlyPaused = dl.wasPaused();
      boolean stoppedByError = dl.isStoppedByError();
      // True before the state is an error and until it no longer is: "clear finished" removes a
      // failed torrent that can't go on.
      cachedStoppedByError |= stoppedByError;
      cachedState = explicitlyPaused ? TransferState.PAUSED : dl.getState();
      cachedStoppedByError = stoppedByError;
      cachedProgress = dl.getProgress();
      cachedConnectedSeeds = dl.getConnectedSeeds();
      cachedTotalSeeds = dl.getTotalSeeds();
      cachedConnectedPeers = dl.getConnectedPeers();
      cachedTotalPeers = dl.getTotalPeers();
      cachedDownloadSpeed = dl.getDownloadSpeed();
      cachedUploadSpeed = dl.getUploadSpeed();
      cachedEta = dl.getETA();
      cachedSeeding = dl.isSeeding();
      cachedPaused = explicitlyPaused || dl.isPaused();
      cachedFinished = dl.isFinished();
      cachedComplete = dl.isComplete();
      cachedSequentialDownload = dl.isSequentialDownload();
      updateCachedNetworkPolicy();
      updateCachedStaticMetadata();
      if (oldState != cachedState) {
        notifyStateChanged(oldState, cachedState);
      }
      if (oldProgress != cachedProgress
          && (Math.abs(oldProgress - cachedProgress) >= 5
              || cachedProgress == 100
              || cachedProgress == 0)) {
        notifyProgressChanged(cachedProgress);
      }
    } catch (Throwable e) {
      LOG.error("Error updating cached state", e);
    }
  }

  /**
   * Reads the two rate limits. Each waits for libtorrent's network thread, so this is only for the
   * one torrent whose details are open, not for every torrent in the list, and never for the UI
   * thread.
   */
  public void updateCachedRateLimits() {
    try {
      int changesBefore;
      synchronized (rateLimitLock) {
        changesBefore = rateLimitChanges;
      }
      int download = dl.getDownloadRateLimit();
      int upload = dl.getUploadRateLimit();
      synchronized (rateLimitLock) {
        if (changesBefore == rateLimitChanges) {
          cachedDownloadRateLimit = download;
          cachedUploadRateLimit = upload;
        }
      }
    } catch (Throwable e) {
      LOG.error("Error reading the rate limits", e);
    }
  }

  /**
   * Limits the download speed of this torrent. The cached limit follows at once.
   *
   * @param limit bytes per second; 0 for no limit
   */
  public void setDownloadRateLimit(int limit) {
    synchronized (rateLimitLock) {
      dl.setDownloadRateLimit(limit);
      cachedDownloadRateLimit = limit;
      rateLimitChanges++;
    }
  }

  /**
   * Limits the upload speed of this torrent. The cached limit follows at once.
   *
   * @param limit bytes per second; 0 for no limit
   */
  public void setUploadRateLimit(int limit) {
    synchronized (rateLimitLock) {
      dl.setUploadRateLimit(limit);
      cachedUploadRateLimit = limit;
      rateLimitChanges++;
    }
  }

  private void updateCachedNetworkPolicy() {
    try {
      cachedNetworkMode = dl.getNetworkMode();
      cachedNetworkHold = dl.getNetworkHold();
    } catch (Throwable t) {
      LOG.warn("Could not cache the torrent network mode", t);
    }
  }

  private void updateCachedStaticMetadata() {
    if (cachedMagnetUri == null) {
      try {
        cachedMagnetUri = dl.magnetUri();
      } catch (Throwable t) {
        LOG.warn("Could not cache torrent magnet URI", t);
      }
    }
    if ("torrent".equals(cachedPredominantFileExtension)) {
      try {
        String ext = dl.getPredominantFileExtension();
        if (ext != null && !"".equals(ext)) {
          cachedPredominantFileExtension = ext;
        }
      } catch (Throwable t) {
        LOG.warn("Could not cache torrent file extension", t);
      }
    }
    if (cachedFileCount < 0 || cachedTorrentComment == null) {
      try {
        TorrentInfo torrentInfo = dl.getTorrentHandle().torrentFile();
        if (torrentInfo != null && torrentInfo.isValid()) {
          cachedFileCount = torrentInfo.numFiles();
          String comment = torrentInfo.comment();
          cachedTorrentComment = comment != null ? comment : "";
        }
      } catch (Throwable t) {
        LOG.warn("Could not cache torrent metadata", t);
      }
    }
  }

  /**
   * Returns the wrapped {@code BTDownload}; touching libtorrent state through it must not happen on
   * the main thread.
   */
  public BTDownload getDl() {
    return dl;
  }

  @Override
  public String magnetUri() {
    return cachedMagnetUri;
  }

  /** Returns the magnet URI cached from the torrent, or null until it was read successfully. */
  public String getCachedMagnetUri() {
    return cachedMagnetUri;
  }

  /**
   * Returns the number of files in the torrent from the cache, or -1 while the metadata is not
   * available yet.
   */
  public int getCachedFileCount() {
    return cachedFileCount;
  }

  /**
   * Returns whether the torrent was in sequential download mode when the cache was last refreshed.
   */
  public boolean isSequentialDownloadCached() {
    return cachedSequentialDownload;
  }

  /**
   * Returns the comment stored in the torrent metadata (empty string if it has none), or null while
   * the metadata was not read yet.
   */
  public String getCachedTorrentComment() {
    return cachedTorrentComment;
  }

  /**
   * Returns the download rate limit as last read by {@link #updateCachedRateLimits()} or set, in
   * bytes per second: 0 or -1 means no limit, {@link #RATE_LIMIT_NOT_READ} that it isn't known yet.
   */
  public int getCachedDownloadRateLimit() {
    return cachedDownloadRateLimit;
  }

  /**
   * Returns the upload rate limit as last read by {@link #updateCachedRateLimits()} or set, in
   * bytes per second: 0 or -1 means no limit, {@link #RATE_LIMIT_NOT_READ} that it isn't known yet.
   */
  public int getCachedUploadRateLimit() {
    return cachedUploadRateLimit;
  }

  /**
   * Returns the network mode (mixed, I2P only, clearnet only) cached at the last refresh; {@link
   * TorrentNetworkMode#DEFAULT} until the first refresh.
   */
  public TorrentNetworkMode getCachedNetworkMode() {
    return cachedNetworkMode;
  }

  /**
   * Returns why the engine holds this I2P only torrent back, as cached at the last refresh, or null
   * when it is not held.
   */
  public BTEngine.NetworkHold getCachedNetworkHold() {
    return cachedNetworkHold;
  }

  /**
   * Chooses the torrent's network mode, applies it in the engine and refreshes the cached mode and
   * hold right away. Calls into libtorrent: never on the main thread.
   *
   * @param mode the mode to use; null is the default (mixed)
   * @return false when the engine could not record the choice
   */
  public boolean setNetworkMode(TorrentNetworkMode mode) {
    TorrentNetworkMode chosen = mode == null ? TorrentNetworkMode.DEFAULT : mode;
    boolean recorded = dl.setNetworkMode(chosen);
    if (recorded) {
      updateCachedNetworkPolicy();
    }
    return recorded;
  }

  @Override
  public String getInfoHash() {
    return dl.getInfoHash();
  }

  @Override
  public int getConnectedPeers() {
    // Return cached value to avoid blocking JNI call on UI thread
    // NEVER fall back to dl.getConnectedPeers() - it calls blocking th.status()
    return cachedConnectedPeers;
  }

  @Override
  public int getTotalPeers() {
    // Return cached value to avoid blocking JNI call on UI thread
    // NEVER fall back to dl.getTotalPeers() - it calls blocking th.status()
    return cachedTotalPeers;
  }

  @Override
  public int getConnectedSeeds() {
    // Return cached value to avoid blocking JNI call on UI thread
    // NEVER fall back to dl.getConnectedSeeds() - it calls blocking th.status()
    return cachedConnectedSeeds;
  }

  @Override
  public int getTotalSeeds() {
    // Return cached value to avoid blocking JNI call on UI thread
    // NEVER fall back to dl.getTotalSeeds() - it calls blocking th.status()
    return cachedTotalSeeds;
  }

  @Override
  public boolean isSeeding() {
    return cachedSeeding;
  }

  @Override
  public boolean isPaused() {
    return cachedPaused;
  }

  @Override
  public boolean isFinished() {
    return cachedFinished;
  }

  /** Returns true if the torrent carries payment (tip) options that are not empty. */
  public boolean hasPaymentOptions() {
    return this.dl.getPaymentOptions() != null && !this.dl.getPaymentOptions().isEmpty();
  }

  /** Returns the payment options embedded in the torrent, or null when it has none. */
  public PaymentOptions getPaymentOptions() {
    return this.dl.getPaymentOptions();
  }

  @Override
  public void pause() {
    synchronized (pauseLock) {
      policyPaused = false;
      dataLimitPaused = false;
      sharingPaused = true;
      if (!dl.wasPaused()) {
        dl.pause();
      }
      cachedPaused = true;
      cachedState = TransferState.PAUSED;
    }
  }

  /**
   * Resumes the torrent. While the daily data limit is reached it stays paused instead and is
   * marked to run once the limit lifts (see {@link #resumeFromDataLimit(boolean)}); the user's
   * pause, if any, is over and no longer saved, so a restart before then holds it for the limit
   * too.
   */
  @Override
  public void resume() {
    synchronized (pauseLock) {
      policyPaused = false;
      sharingPaused = false;
      if (holdForDataLimitIfReached()) {
        return;
      }
      dataLimitPaused = false;
      dl.resume();
    }
  }

  /**
   * Pauses the torrent because of the network policy (VPN-only without VPN, or mobile data savings)
   * rather than a user choice, so that {@link #resumeFromPolicy()} may resume it later. Does
   * nothing if it is already paused.
   */
  public void pauseForPolicy() {
    synchronized (pauseLock) {
      if (dl.wasPaused()) {
        return;
      }
      policyPaused = true;
      dl.pauseForPolicy();
      cachedPaused = true;
      cachedState = TransferState.PAUSED;
    }
  }

  /**
   * Resumes the torrent if, and only if, it was paused by {@link #pauseForPolicy()}; user paused
   * torrents stay paused. While the daily data limit is reached the limit takes it over instead,
   * and resumes it when it lifts.
   */
  public void resumeFromPolicy() {
    synchronized (pauseLock) {
      if (!policyPaused) {
        return;
      }
      policyPaused = false;
      if (holdForDataLimitIfReached()) {
        return;
      }
      dl.resume();
    }
  }

  /**
   * Pauses the torrent because the daily data limit was reached, so that {@link
   * #resumeFromDataLimit(boolean)} resumes it once the limit lifts. Does nothing to a torrent the
   * user paused or the network policy holds: those stay theirs, and the limit never resumes them.
   * Like a network policy pause, it is not recorded as the user's pause.
   */
  public void pauseForDataLimit() {
    synchronized (pauseLock) {
      if (dataLimitPaused || policyPaused || dl.wasPaused()) {
        return;
      }
      dataLimitPaused = true;
      dl.pauseForPolicy();
      cachedPaused = true;
      cachedState = TransferState.PAUSED;
    }
  }

  /**
   * Resumes the torrent if, and only if, {@link #pauseForDataLimit()} (or a resume asked for while
   * the limit was reached) paused it.
   *
   * @param networkPolicyBlocks true when the network policy (Wi-Fi only on mobile data, VPN-only
   *     without a VPN) forbids torrents now: the torrent stays paused and the network policy
   *     resumes it later instead
   */
  public void resumeFromDataLimit(boolean networkPolicyBlocks) {
    synchronized (pauseLock) {
      if (!dataLimitPaused) {
        return;
      }
      dataLimitPaused = false;
      if (networkPolicyBlocks) {
        policyPaused = true;
        return;
      }
      if (!policyPaused) {
        dl.resume();
      }
    }
  }

  /**
   * While the daily data limit is reached, keeps the torrent paused for it, to run once it lifts,
   * and returns true. The limit is read again after pausing: had it lifted meanwhile, its resume
   * may already have passed this torrent, so the hold is undone and false is returned. Call with
   * {@link #pauseLock} held.
   */
  private boolean holdForDataLimitIfReached() {
    if (!manager.isDailyDataLimitReached()) {
      return false;
    }
    dataLimitPaused = true;
    if (dl.wasPaused()) {
      // only resume() forgets the saved user pause; the pause right after keeps it from running
      dl.resume();
      dl.pauseForPolicy();
    } else if (!dl.isPaused()) {
      dl.pauseForPolicy();
    }
    cachedPaused = true;
    cachedState = TransferState.PAUSED;
    if (manager.isDailyDataLimitReached()) {
      return true;
    }
    dataLimitPaused = false;
    return false;
  }

  /** Returns true while the daily data limit holds the torrent and will resume it. */
  public boolean isPausedForDataLimit() {
    return dataLimitPaused;
  }

  @Override
  public File getSavePath() {
    return dl.getSavePath();
  }

  @Override
  public File getContentSavePath() {
    return dl.getContentSavePath();
  }

  @Override
  public boolean isDownloading() {
    return cachedDownloadSpeed > 0;
  }

  @Override
  public void remove(boolean deleteData) {
    remove(null, false, deleteData);
  }

  @Override
  public void remove(boolean deleteTorrent, boolean deleteData) {
    remove(null, deleteTorrent, deleteData);
  }

  @Override
  public String getPredominantFileExtension() {
    return cachedPredominantFileExtension;
  }

  /**
   * Removes the torrent: it is marked as removed from sharing, dropped from the transfer manager
   * and withdrawn from the relay stack immediately, then the engine removal runs on the
   * CONFIG_MANAGER handler thread, which also deletes the completed files (media store entries too
   * on Android 10+) when {@code deleteData} is set and the context is still alive.
   *
   * @param contextRef context reference; if it is null or collected, downloaded files of a
   *     completed torrent are not deleted
   * @param deleteTorrent true to also delete the {@code .torrent} file
   * @param deleteData true to delete the downloaded data
   */
  public void remove(WeakReference<Context> contextRef, boolean deleteTorrent, boolean deleteData) {
    removedFromSharing = true;
    manager.remove(this);
    com.frostwire.android.search.AndroidRelayStack.withdrawTorrent(getInfoHash());

    // Post all cleanup operations asynchronously to avoid blocking the UI thread
    // This includes torrent removal, file deletion, and media store cleanup
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.CONFIG_MANAGER,
        () -> {
          // Remove from bittorrent engine (can take time)
          try {
            dl.remove(deleteTorrent, deleteData);
          } catch (Throwable t) {
            LOG.error("UIBittorrentDownload::remove failed to remove from bittorrent engine", t);
          }

          // Delete files if requested
          if (deleteData && isComplete()) {
            // This block runs on CONFIG_MANAGER thread (safe for I/O operations)
            if (Ref.alive(contextRef)) {
              TransferItemState.of(getItems()).stream()
                  .filter(TransferItem::isComplete)
                  .forEach(
                      item -> {
                        if (SystemUtils.hasAndroid10()) {
                          Librarian.mediaStoreDeleteFromDownloads(item.getFile());
                        }
                        // delete from the internal folder
                        try {
                          if (item.getFile().isFile()) {
                            item.getFile().delete();
                          }
                        } catch (Throwable t) {
                          LOG.error(
                              "UIBittorrentDownload::remove failed to delete the internal file -> "
                                  + item.getFile().getAbsolutePath());
                        }
                      });
            }
          }
        });
  }

  /** Returns true once {@code remove} was called on this download. */
  public boolean isRemovedFromSharing() {
    return removedFromSharing;
  }

  /**
   * Returns true if the user paused it with {@link #pause()}; false after {@link #resume()} or when
   * paused only by network policy.
   */
  public boolean isSharingPaused() {
    return sharingPaused;
  }

  /** Returns true for a failed transfer that can't go on from where it stopped. */
  public static boolean isOver(Transfer transfer) {
    return TransferState.isErrored(transfer.getState())
        && !(transfer instanceof UIBittorrentDownload ui && ui.isStoppedByError());
  }

  /**
   * Returns true if an error, such as full storage, stopped the torrent before it was finished. It
   * can go on from there. Reads the cache only.
   */
  public boolean isStoppedByError() {
    return cachedStoppedByError;
  }

  @Override
  public String getDisplayName() {
    return displayName;
  }

  @Override
  public TransferState getState() {
    // Return cached state to avoid blocking JNI call on UI thread (ANR fix)
    // NEVER fall back to dl.getState() - it calls blocking th.status()
    // Cached value is updated asynchronously via updateCachedState()
    return cachedState != null ? cachedState : TransferState.DOWNLOADING;
  }

  @Override
  public int getProgress() {
    try {
      // TODO: Bring back with a setting
      // checkSequentialDownload();
    } catch (Throwable e) {
      LOG.error("Error checking sequential download");
    }
    // Return cached progress to avoid blocking JNI call on UI thread
    // NEVER fall back to dl.getProgress() - it calls blocking th.status()
    return cachedProgress;
  }

  @Override
  public long getSize() {
    return size;
  }

  @Override
  public Date getCreated() {
    return dl.getCreated();
  }

  @Override
  public long getBytesReceived() {
    return dl.getBytesReceived();
  }

  @Override
  public long getBytesSent() {
    return dl.getBytesSent();
  }

  @Override
  public long getDownloadSpeed() {
    return cachedDownloadSpeed;
  }

  @Override
  public long getUploadSpeed() {
    return cachedUploadSpeed;
  }

  @Override
  public long getETA() {
    return cachedEta;
  }

  @Override
  public boolean isComplete() {
    return cachedComplete;
  }

  /**
   * Returns items without triggering lazy loading. Safe to call on UI thread - never does blocking
   * JNI. Returns null if items haven't been loaded yet.
   */
  public List<TransferItem> peekItems() {
    return items;
  }

  @Override
  public List<TransferItem> getItems() {
    // Lazy-load items to prevent excessive memory retention and Bundle serialization
    if (items == null) {
      items = dl.getWantedItems();
    }
    return items;
  }

  @Override
  public String getName() {
    return null;
  }

  @Override
  public File previewFile() {
    return null;
  }

  void updateUI(BTDownload dl) {
    displayName = readDisplayName(dl, displayName);
    size = calculateSize(dl);
    updateCachedState();
    // Recalculate items only if they're already loaded (avoid forcing large list into memory)
    if (items != null) {
      items = dl.getWantedItems();
    }
    checkSequentialDownload();
  }

  /**
   * Clears the cached items list to free memory. Items will be lazily reloaded when next accessed
   * via getItems(). This helps prevent TransactionTooLargeException during activity lifecycle
   * transitions.
   */
  public void clearCachedItems() {
    items = null;
  }

  /** The torrent may have left the session already, which makes libtorrent throw. */
  private static String readDisplayName(BTDownload dl, String fallback) {
    try {
      return dl.getDisplayName();
    } catch (Throwable t) {
      LOG.warn("Could not read the torrent display name", t);
      return fallback;
    }
  }

  private long calculateSize(BTDownload dl) {
    long size = 0;
    try {
      size = dl.getSize();
    } catch (Throwable t) {
      LOG.warn("Could not calculate torrent size", t);
      return 0;
    }

    boolean partial;
    try {
      partial = dl.isPartial();
    } catch (Throwable t) {
      LOG.warn("Could not determine partial torrent state", t);
      return size;
    }
    if (partial) {
      long totalSize = 0;
      for (TransferItem item : dl.getWantedItems()) {
        totalSize += item.getSize();
      }

      if (totalSize > 0) {
        size = totalSize;
      }
    }

    return size;
  }

  /** Makes sure download follows the value of the global sequential downloads setting */
  public void checkSequentialDownload() {
    dl.setSequentialDownload(SEQUENTIAL_DOWNLOADS);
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

  @Override
  public boolean equals(@Nullable Object other) {
    if (this == other) {
      return true;
    }
    if (!(other instanceof UIBittorrentDownload)) {
      return false;
    }
    // Read live: the best hash changes from v1 to v2 when a hybrid torrent's metadata arrives.
    // A transfer without a hash (an invalid handle) equals only itself; it used to throw.
    String infoHash = getInfoHash();
    return infoHash != null && infoHash.equals(((UIBittorrentDownload) other).getInfoHash());
  }

  @Override
  public int hashCode() {
    return Objects.hashCode(getInfoHash());
  }

  /**
   * Registers a listener for state and progress changes; duplicates and null are ignored.
   * Notifications come from whichever thread calls {@link #updateCachedState()}, so listeners must
   * hop to the main thread themselves.
   *
   * @param listener the listener to add
   */
  public void addListener(TransferStateListener listener) {
    if (listener != null && !listeners.contains(listener)) {
      listeners.add(listener);
    }
  }

  /**
   * Unregisters a listener; unknown listeners are ignored.
   *
   * @param listener the listener to remove
   */
  public void removeListener(TransferStateListener listener) {
    listeners.remove(listener);
  }

  private void notifyStateChanged(TransferState oldState, TransferState newState) {
    if (oldState == newState) {
      return;
    }
    for (TransferStateListener listener : listeners) {
      try {
        listener.onTransferStateChanged(this, oldState, newState);
      } catch (Throwable e) {
        LOG.error("Error notifying TransferStateListener", e);
      }
    }
  }

  private void notifyProgressChanged(int progress) {
    for (TransferStateListener listener : listeners) {
      try {
        listener.onTransferProgressChanged(this, progress);
      } catch (Throwable e) {
        LOG.error("Error notifying TransferStateListener", e);
      }
    }
  }
}
