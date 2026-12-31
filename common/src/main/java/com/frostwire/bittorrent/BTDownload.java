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

package com.frostwire.bittorrent;

import com.frostwire.concurrent.concurrent.ExecutorsHelper;
import com.frostwire.jlibtorrent.*;
import com.frostwire.jlibtorrent.alerts.*;
import com.frostwire.jlibtorrent.swig.entry;
import com.frostwire.jlibtorrent.swig.string_entry_map;
import com.frostwire.jlibtorrent.swig.string_vector;
import com.frostwire.platform.Platforms;
import com.frostwire.transfers.BittorrentDownload;
import com.frostwire.transfers.TransferItem;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.Logger;
import com.frostwire.util.UrlUtils;
import com.frostwire.util.WholeFiles;
import java.io.File;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;

/**
 * FrostWire's view of one torrent in the libtorrent session: wraps a jlibtorrent {@link
 * TorrentHandle} and exposes the {@link BittorrentDownload} transfer API used by the desktop and
 * Android UIs. Status getters read a snapshot that is refreshed on a shared background pool, so
 * they never block the caller on native calls (safe for UI threads). It is refreshed about a second
 * after libtorrent reports a change, otherwise about every ten seconds while someone asks. The
 * wrapper also persists the torrent's resume data and per-transfer extras (such as the pause flag)
 * through the engine's resume files.
 *
 * @author gubatron
 * @author aldenml
 */
public final class BTDownload implements BittorrentDownload {
  private static final Logger LOG = Logger.getLogger(BTDownload.class);
  private static final long SAVE_RESUME_RESOLUTION_MILLIS = 10000;

  /** How long a status is good for once libtorrent said that the torrent changed. */
  private static final long STATUS_CACHE_MILLIS = 1000;

  /**
   * How long a status is good for while libtorrent reports no change. Not all is reported: peers
   * that come and go without sending anything are not.
   */
  private static final long UNCHANGED_STATUS_CACHE_MILLIS = 10000;

  /**
   * Shared workers for status cache refreshes. Each transfer keeps at most one refresh in flight
   * (statusRefreshScheduled), so the queue is bounded by the number of transfers; a new thread per
   * refresh meant a native thread creation per transfer every second, started from UI callers of
   * the cached getters. The workers are kept warm: a pool whose idle threads timed out still
   * started one from the EDT after every pause (#1466).
   */
  static final ExecutorService STATUS_REFRESH_EXECUTOR =
      ExecutorsHelper.newWarmFixedThreadPool(2, "BTDownload-StatusRefresh");

  /** The alerts a download handles, routed to it by {@link BTEngine}. */
  static final int[] ALERT_TYPES = {
    AlertType.TORRENT_FINISHED.swig(),
    AlertType.TORRENT_REMOVED.swig(),
    AlertType.TORRENT_CHECKED.swig(),
    AlertType.STATE_CHANGED.swig(),
    AlertType.SAVE_RESUME_DATA.swig(),
    AlertType.PIECE_FINISHED.swig(),
    AlertType.STORAGE_MOVED.swig(),
    AlertType.FILE_ERROR.swig(),
    AlertType.STATE_UPDATE.swig()
  };

  /**
   * The system's codes for a full disk: ENOSPC, and Windows' ERROR_HANDLE_DISK_FULL and
   * ERROR_DISK_FULL. Codes and not messages, which Windows translates.
   */
  private static final Set<Integer> DISK_FULL_CODES = Set.of(28, 39, 112);

  private static final String EXTRA_DATA_KEY = "extra_data";
  static final String WAS_PAUSED_EXTRA_KEY = "was_paused";
  static final String SEQUENTIAL_CHOICE_EXTRA_KEY = "sequential_choice";
  private final BTEngine engine;

  /**
   * The libtorrent handle. Replaced by {@link #rebind} when the engine removes the torrent and adds
   * it again to change its network flags, which libtorrent only reads at add time.
   */
  private volatile TorrentHandle th;

  /** The torrent's canonical hash, read once: a removed torrent's handle cannot give it. */
  private final String canonicalHash;

  /**
   * Runs when the engine added the torrent again for its network mode, with its own web seeds and
   * not the ones {@link IpfsTransfers} gave it.
   */
  volatile Runnable afterReAdd = () -> {};

  private final File savePath;
  private final Date created;
  private final PiecesTracker piecesTracker;
  private volatile boolean piecesTrackerInitialized;
  private final File parts;
  private final Map<String, String> extra;
  private final PaymentOptions paymentOptions;
  private final InnerListener innerListener;
  private BTDownloadListener listener;
  private Set<File> incompleteFilesToRemove;
  private long lastSaveResumeTime;
  private String predominantFileExtension;
  private volatile boolean removing;

  /** Runs just before a resume-data save writes; tests interleave a removal here. */
  volatile Runnable beforeResumeDataWrite = () -> {};

  private volatile TorrentStatus cachedStatus;
  private volatile boolean finishedPublic;

  /** The system's code of the file error libtorrent reported since the last resume, or 0. */
  private volatile int fileErrorCode;

  /** The thread that is telling the listeners that this download finished, otherwise null. */
  private volatile Thread finishingThread;

  /** Whether it is paused only because it finished, and finished torrents are not seeded. */
  private volatile boolean pausedByFinishing;

  private volatile long lastStatusUpdateTime;

  /**
   * Whether libtorrent reported a change since the last status read began. True at first: a change
   * just before this download began to listen would be missed.
   */
  private volatile boolean statusChanged = true;

  /** The time in milliseconds; tests set their own. */
  volatile LongSupplier clock = System::currentTimeMillis;

  private final AtomicBoolean statusRefreshScheduled = new AtomicBoolean(false);
  private final Object statusRefreshLock = new Object();

  /** Guards the cached status and {@link #statusInvalidations}; never held during a native call. */
  private final Object statusCacheLock = new Object();

  private int statusInvalidations;

  /**
   * Wraps a torrent that is already in the session. Reads the torrent's current status and metadata
   * (natively, so build it off the UI thread), registers an internal alert listener with the engine
   * and writes a resume file if none exists yet for the torrent.
   *
   * @param engine the engine that owns the session and routes the alerts of {@code th}
   * @param th the libtorrent handle of the torrent, valid at construction time
   */
  public BTDownload(BTEngine engine, TorrentHandle th) {
    this.engine = engine;
    this.th = th;
    this.savePath = new File(th.savePath());
    // Cache the initial status to avoid blocking JNI call during initialization
    TorrentStatus initialStatus = th.status();
    this.created = new Date(initialStatus.addedTime());
    this.cachedStatus = initialStatus;
    this.lastStatusUpdateTime = clock.getAsLong();
    TorrentInfo ti = th.torrentFile();
    this.piecesTracker = ti != null ? new PiecesTracker(ti) : null;
    this.parts = ti != null ? createPartsFile(savePath.getAbsolutePath(), ti) : null;
    this.extra = createExtra();
    this.paymentOptions = loadPaymentOptions(ti);
    this.innerListener = new InnerListener();
    this.canonicalHash = engine.canonicalInfoHash(th);
    noteFinished(initialStatus.isFinished());
    engine.addDownloadListener(th, innerListener);
    engine.trackDownload(canonicalHash, this);
    try {
      // Backfill resume for torrents that never persist it otherwise
      // (zero-piece torrents never check, born-complete seeds may never
      // get dirty). Restoring without resume falls back to the default
      // data dir and strands such torrents at 0% forever.
      String infoHash = engine.canonicalInfoHash(th);
      if (infoHash != null && !engine.resumeDataFile(infoHash).exists()) {
        LOG.info("BTDownload::backfill missing resume for " + infoHash);
        doResumeData(true);
      }
      engine.ensureResumeTorrentFile(th);
    } catch (Throwable e) {
      LOG.warn("BTDownload::backfill resume failed", e);
    }
  }

  private static boolean isPaused(TorrentStatus s) {
    return s.flags().and_(TorrentFlags.PAUSED).nonZero();
  }

  /**
   * Returns the live, mutable key/value extras that are saved with this torrent's resume data (for
   * example the pause flag and the distributed-search source). Callers must treat it as shared
   * state, not as a copy.
   */
  public Map<String, String> getExtra() {
    return extra;
  }

  /** The engine whose session has this torrent. */
  BTEngine engine() {
    return engine;
  }

  /**
   * Sets {@link #getExtra() extras} together, so no resume data is saved with only some of them,
   * and saves them. Calls libtorrent: not on the UI thread.
   */
  void putExtras(Map<String, String> values) {
    synchronized (extra) {
      if (extra.entrySet().containsAll(values.entrySet())) {
        return;
      }
      extra.putAll(values);
    }
    doResumeData(true);
  }

  /**
   * Returns whether everything selected of this torrent is downloaded and the torrent is not a
   * private one, as last seen. Only memory is read, so the UI thread may ask.
   */
  public boolean isFinishedPublicTorrent() {
    return finishedPublic;
  }

  /** Not on the UI thread: it asks libtorrent for the metadata when the torrent just finished. */
  private void noteFinished(boolean finished) {
    if (!finished) {
      finishedPublic = false;
    } else if (!finishedPublic) {
      TorrentInfo ti = th.torrentFile();
      finishedPublic = ti != null && !ti.isPrivate();
    }
  }

  /** The signed-search source carried forward from the distributed result, if any. */
  public byte[] getDistributedSourcePeerPub() {
    return DistributedSourceAttribution.get(extra);
  }

  /**
   * Attach distributed-search provenance to this transfer and persist it in resume data. The first
   * source wins so reopening the same transfer from another result cannot rewrite history.
   */
  public synchronized boolean setDistributedSourcePeerPub(byte[] sourcePeerPub) {
    if (DistributedSourceAttribution.get(extra) != null) {
      return false;
    }
    if (!DistributedSourceAttribution.putIfAbsent(extra, sourcePeerPub)) {
      return false;
    }
    doResumeData(true);
    return true;
  }

  /** Merge provenance from a newer alert wrapper into the long-lived transfer wrapper. */
  public void copyDistributedSourcePeerFrom(BTDownload other) {
    byte[] source = other == null ? null : other.getDistributedSourcePeerPub();
    if (source != null) {
      // The newer alert wrapper already persisted the attribute to the shared resume file.
      // Copy only the in-memory view here; this can run on Swing's EDT.
      DistributedSourceAttribution.putIfAbsent(extra, source);
    }
  }

  /**
   * Returns the v1 info hash used by signed karma endorsements; v2-only torrents are unsupported.
   */
  public String getV1InfoHash() {
    try {
      if (th == null || !th.isValid()) {
        return null;
      }
      TorrentInfo info = th.torrentFile();
      if (info == null || !info.isValid()) {
        return null;
      }
      Sha1Hash hash = info.infoHashV1();
      return hash == null ? null : hash.toHex();
    } catch (Throwable unavailable) {
      return null;
    }
  }

  @Override
  public String getName() {
    if (th == null) {
      return null;
    }
    return th.name();
  }

  @Override
  public String getDisplayName() {
    Priority[] priorities = th.filePriorities();
    int count = 0;
    int index = 0;
    for (int i = 0; i < priorities.length; i++) {
      if (!Priority.IGNORE.equals(priorities[i])) {
        count++;
        index = i;
      }
    }
    return count != 1 ? th.name() : FilenameUtils.getName(th.torrentFile().files().filePath(index));
  }

  /**
   * Returns the total size of the torrent's files in bytes, or 0 while the metadata of a magnet
   * download has not arrived yet.
   */
  public long getSize() {
    TorrentInfo ti = th.torrentFile();
    return ti != null ? ti.totalSize() : 0;
  }

  /**
   * Returns the payment options (item name and donation addresses) embedded in the torrent's
   * additional metadata, or {@code null} when the torrent carries none or they could not be read.
   */
  public PaymentOptions getPaymentOptions() {
    return paymentOptions;
  }

  /**
   * Returns whether the torrent is paused: it carries libtorrent's paused flag, or the whole engine
   * is paused or not running. Uses the cached status.
   */
  public boolean isPaused() {
    TorrentStatus status = getCachedStatus();
    return status != null && (isPaused(status) || engine.isPausedCached() || !engine.isRunning());
  }

  /**
   * Returns whether libtorrent reports the torrent as seeding, that is all the wanted data is
   * complete and it is being uploaded.
   */
  public boolean isSeeding() {
    TorrentStatus status = getCachedStatus();
    return status != null && status.isSeeding();
  }

  /**
   * Returns whether all the data the user selected is downloaded, using the cached status.
   * Equivalent to {@code isFinished(false)}.
   */
  public boolean isFinished() {
    return isFinished(false);
  }

  /**
   * Returns whether all the data the user selected is downloaded.
   *
   * @param force {@code true} reads a fresh status from libtorrent (a native call, so keep it off
   *     the UI thread); {@code false} uses the cached snapshot
   * @return {@code false} when the handle is no longer valid, or when {@linkplain
   *     #isStoppedByError() the last pieces could not be written}
   */
  public boolean isFinished(boolean force) {
    if (!th.isValid()) {
      return false;
    }
    TorrentStatus status = force ? th.status(true) : getCachedStatus();
    return status != null && status.isFinished() && !isStoppedByError(status);
  }

  /**
   * Maps libtorrent's status to the app's {@link TransferState}. A stopped engine gives {@code
   * STOPPED} and a paused engine or torrent gives {@code PAUSED}; a torrent whose handle is invalid
   * gives {@code ERROR}; a completed torrent is reported as {@code SEEDING}. A torrent that
   * {@linkplain #isStoppedByError() an error stopped} gives {@code ERROR_DISK_FULL} when the disk
   * is full, otherwise {@code ERROR}. Uses the cached status.
   */
  public TransferState getState() {
    if (!engine.isRunning()) {
      return TransferState.STOPPED;
    }
    // Use cached paused state to avoid blocking EDT
    if (engine.isPausedCached()) {
      return TransferState.PAUSED;
    }
    if (!th.isValid()) {
      return TransferState.ERROR;
    }
    TorrentStatus status = getCachedStatus();
    if (status == null) {
      return TransferState.DOWNLOADING;
    }
    final boolean isPaused = isPaused(status);
    // memory only: the EDT may ask
    if (isPaused && engine.isWaitingForI2p(canonicalHash)) {
      return TransferState.WAITING_FOR_I2P;
    }
    if (isStoppedByError(status)) {
      return DISK_FULL_CODES.contains(fileErrorCode)
          ? TransferState.ERROR_DISK_FULL
          : TransferState.ERROR;
    }
    if (isPaused) {
      return TransferState.PAUSED;
    }
    if (isDone(status)) {
      return TransferState.SEEDING;
    }
    final TorrentStatus.State state = status.state();
    switch (state) {
      case CHECKING_FILES:
        return TransferState.CHECKING;
      case DOWNLOADING_METADATA:
        return TransferState.DOWNLOADING_METADATA;
      case DOWNLOADING:
        return TransferState.DOWNLOADING;
      case FINISHED:
        return TransferState.FINISHED;
      case SEEDING:
        return TransferState.SEEDING;
      case CHECKING_RESUME_DATA:
        return TransferState.CHECKING;
      case UNKNOWN:
        return TransferState.UNKNOWN;
      default:
        return TransferState.UNKNOWN;
    }
  }

  private static boolean isDone(TorrentStatus status) {
    return status.isFinished()
        || Float.compare(status.progress(), 1f) >= 0
        || (status.totalWanted() > 0 && status.totalWantedDone() >= status.totalWanted());
  }

  /**
   * Returns whether an error, such as a full disk, stopped the torrent before it was finished; the
   * user did not pause it. After a failed write libtorrent sets no error: it only turns on upload
   * mode, and tries again within about ten minutes. After other file errors, which can follow a
   * failed write, it pauses the torrent for good. {@link #resume()} tries at once in both cases.
   * That includes a torrent that libtorrent takes for finished although its last pieces were not
   * written. Uses the cached status.
   */
  public boolean isStoppedByError() {
    TorrentStatus status = getCachedStatus();
    return status != null && isStoppedByError(status);
  }

  private boolean isStoppedByError(TorrentStatus status) {
    if (!isPaused(status)) {
      return fileErrorCode != 0 && isUploadOnly(status);
    }
    return !isDone(status) && !wasPaused() && status.errorCode().isError();
  }

  private static boolean isUploadOnly(TorrentStatus status) {
    return status.flags().and_(TorrentFlags.UPLOAD_MODE).nonZero();
  }

  /**
   * Has libtorrent look again at what is on disk when it takes the torrent for finished although
   * its last pieces were not written: it counts a piece once its hash is right, and a write that
   * fails after the last one only turns on upload mode. Without this the torrent stays at 100%, and
   * nothing downloads what is missing.
   *
   * @return whether that was the case
   */
  private boolean recheckIfUnwritten(TorrentStatus status) {
    if (status == null || !isDone(status) || !isUploadOnly(status)) {
      return false;
    }
    LOG.warn("BTDownload::the last pieces were not written, checking torrent " + canonicalHash);
    th.forceRecheck();
    invalidateStatusCache();
    return true;
  }

  /** Not on the UI thread. Called when a file of this torrent could not be written or read. */
  void fileFailed(int code) {
    noteFileError(code);
    if (!th.isValid() || !recheckIfUnwritten(th.status(true))) {
      return;
    }
    // A paused torrent is not checked, and this one is not finished: a pause made only because
    // finished torrents are not seeded ends. Any other pause stays.
    if (pausedByFinishing) {
      pausedByFinishing = false;
      extra.put(WAS_PAUSED_EXTRA_KEY, Boolean.FALSE.toString());
      if (engine.isNetworkBlocked(th)) {
        engine.holdForI2p(canonicalHash);
      } else {
        th.setFlags(TorrentFlags.AUTO_MANAGED);
        th.resume();
      }
      invalidateStatusCache();
    }
    // What was saved when it finished says that it has everything.
    doResumeData(true);
  }

  /**
   * Keeps why a file failed; the torrent's status says whether that stopped it. A full disk stays
   * the reason until {@link #resume()}: what fails after it, like reading the piece that was not
   * written, is its consequence.
   */
  void noteFileError(int code) {
    if (code != fileErrorCode) {
      LOG.warn("BTDownload::file error " + code + " in torrent " + canonicalHash);
    }
    if (!DISK_FULL_CODES.contains(fileErrorCode)) {
      fileErrorCode = code;
    }
  }

  /**
   * If we have a torrent which is downloaded as a folder, this will return the parent of that
   * folder. (e.g. default save location for torrents)
   *
   * <p>If you want to have the folder where the torrent's data files are located you want to use
   * getContentSavePath().
   */
  @Override
  public File getSavePath() {
    return savePath;
  }

  @Override
  public File previewFile() {
    return null;
  }

  @Override
  public int getProgress() {
    if (th == null || !th.isValid()) {
      return 0;
    }
    TorrentStatus ts = getCachedStatus();
    if (ts == null) {
      return 0;
    }
    float fp = ts.progress();
    TorrentStatus.State state = ts.state();
    if (Float.compare(fp, 1f) == 0 && state != TorrentStatus.State.CHECKING_FILES) {
      return 100;
    }
    int p = (int) (fp * 100);
    if (p > 0 && state != TorrentStatus.State.CHECKING_FILES) {
      return Math.min(p, 100);
    }
    return 0;
  }

  @Override
  public boolean isComplete() {
    return getProgress() == 100;
  }

  /**
   * Returns the number of bytes of the torrent's data that are already downloaded and verified (the
   * {@code total_done} counter), or 0 when no status is available yet.
   */
  public long getBytesReceived() {
    TorrentStatus status = getCachedStatus();
    return status != null ? status.totalDone() : 0;
  }

  /**
   * Returns the payload bytes downloaded for this torrent over its whole life, across restarts (the
   * {@code all_time_download} counter), or 0 when no status is available yet.
   */
  public long getTotalBytesReceived() {
    TorrentStatus status = getCachedStatus();
    return status != null ? status.allTimeDownload() : 0;
  }

  /**
   * Returns the bytes uploaded to peers for this torrent in the current session (libtorrent's
   * {@code total_upload}), or 0 when no status is available yet.
   */
  public long getBytesSent() {
    TorrentStatus status = getCachedStatus();
    return status != null ? status.totalUpload() : 0;
  }

  /**
   * Returns the payload bytes uploaded for this torrent over its whole life, across restarts (the
   * {@code all_time_upload} counter), or 0 when no status is available yet.
   */
  public long getTotalBytesSent() {
    TorrentStatus status = getCachedStatus();
    return status != null ? status.allTimeUpload() : 0;
  }

  /**
   * Returns the current payload download rate in bytes per second, or 0 when the torrent is
   * invalid, finished, paused or seeding.
   */
  public long getDownloadSpeed() {
    if (!th.isValid() || isFinished() || isPaused() || isSeeding()) {
      return 0;
    }
    TorrentStatus status = getCachedStatus();
    return status != null ? status.downloadPayloadRate() : 0;
  }

  /**
   * Returns the current payload upload rate in bytes per second, or 0 when the torrent is invalid,
   * paused, or finished without seeding.
   */
  public long getUploadSpeed() {
    if (!th.isValid() || (isFinished() && !isSeeding()) || isPaused()) {
      return 0;
    }
    TorrentStatus status = getCachedStatus();
    return status != null ? status.uploadPayloadRate() : 0;
  }

  @Override
  public boolean isDownloading() {
    return getDownloadSpeed() > 0;
  }

  /**
   * Gets cached status without blocking on EDT. Returns stale cached data immediately if available,
   * scheduling async refresh if cache is stale. This prevents EDT blocking during rendering by
   * never synchronously calling expensive JNI methods.
   */
  private TorrentStatus getCachedStatus() {
    return getCachedStatus(UNCHANGED_STATUS_CACHE_MILLIS);
  }

  /** The cached status, refreshed after {@code unchangedMillis} when no change was reported. */
  private TorrentStatus getCachedStatus(long unchangedMillis) {
    if (!th.isValid()) {
      return null;
    }
    if (!isStatusFresh(unchangedMillis) && statusRefreshScheduled.compareAndSet(false, true)) {
      if (isStatusFresh(unchangedMillis)) {
        statusRefreshScheduled.set(false); // another refresh ended since the first look
      } else {
        scheduleStatusRefresh();
      }
    }
    return cachedStatus; // possibly stale, null if there is none yet
  }

  private boolean isStatusFresh(long unchangedMillis) {
    long maxAge = statusChanged ? STATUS_CACHE_MILLIS : unchangedMillis;
    long updated = lastStatusUpdateTime;
    return clock.getAsLong() - updated <= maxAge && cachedStatus != null;
  }

  /** Schedules asynchronous refresh of status cache to avoid blocking operations on EDT. */
  private void scheduleStatusRefresh() {
    STATUS_REFRESH_EXECUTOR.execute(
        () -> {
          try {
            refreshStatusCache();
          } catch (Exception e) {
            LOG.warn("Error refreshing torrent status cache: " + e.getMessage());
          } finally {
            statusRefreshScheduled.set(false);
          }
        });
  }

  /**
   * Refreshes the native status cache synchronously. Call only from a background worker; state
   * change alerts use this to publish fresh transfer status without waiting for the UI poll.
   */
  public void refreshStatusCache() {
    synchronized (statusRefreshLock) {
      if (!th.isValid()) {
        invalidateStatusCache();
        return;
      }
      try {
        // Forced: TorrentHandle hands out the status it read in the last half second, even
        // after that read failed, so a refresh showed the old status instead of the new one.
        int invalidations;
        TorrentStatus status;
        do {
          invalidations = statusInvalidations();
          statusChanged = false; // before the read: a change during it needs another one
          status = th.status(true);
        } while (!publishStatus(status, invalidations));
        noteFinished(status.isFinished());
      } catch (Throwable t) {
        invalidateStatusCache();
        LOG.warn("Error refreshing torrent status cache", t);
      }
    }
  }

  private int statusInvalidations() {
    synchronized (statusCacheLock) {
      return statusInvalidations;
    }
  }

  /**
   * Caches a status, unless the cache was invalidated since {@code invalidations} was read: the
   * status may then be from before the pause or resume that invalidated it.
   */
  private boolean publishStatus(TorrentStatus status, int invalidations) {
    synchronized (statusCacheLock) {
      if (invalidations != statusInvalidations) {
        return false;
      }
      cachedStatus = status;
      lastStatusUpdateTime = clock.getAsLong();
      return true;
    }
  }

  /** Invalidates the cached status to force a refresh on next access. */
  private void invalidateStatusCache() {
    synchronized (statusCacheLock) {
      statusInvalidations++;
      cachedStatus = null;
      lastStatusUpdateTime = 0;
    }
    statusRefreshScheduled.set(false); // Allow immediate refresh on next access
  }

  /**
   * Returns the number of peers currently connected, seeds included, or 0 when no status is
   * available.
   */
  public int getConnectedPeers() {
    TorrentStatus status = getCachedStatus();
    return status != null ? status.numPeers() : 0;
  }

  /**
   * Returns the underlying jlibtorrent handle. Calls on it go to native code and may block; the
   * handle can become invalid once the torrent is removed from the session.
   */
  public TorrentHandle getTorrentHandle() {
    return th;
  }

  /**
   * Returns the number of peers known to libtorrent for this torrent (its peer list, connected or
   * not), or 0 when no status is available.
   */
  public int getTotalPeers() {
    TorrentStatus status = getCachedStatus();
    return status != null ? status.listPeers() : 0;
  }

  /**
   * Returns the number of connected peers that have the complete torrent, or 0 when no status is
   * available.
   */
  public int getConnectedSeeds() {
    TorrentStatus status = getCachedStatus();
    return status != null ? status.numSeeds() : 0;
  }

  /**
   * Returns the number of seeds known to libtorrent for this torrent (connected or not, usually
   * learned from the trackers or the DHT), or 0 when no status is available.
   */
  public int getTotalSeeds() {
    TorrentStatus status = getCachedStatus();
    return status != null ? status.listSeeds() : 0;
  }

  /**
   * Returns how long the torrent has been active (not paused), in seconds, as counted by libtorrent
   * and kept across restarts; 0 when no status is available.
   */
  public long getActiveDuration() {
    TorrentStatus status = getCachedStatus(STATUS_CACHE_MILLIS); // it counts without a change
    return status != null ? status.activeDuration() : 0;
  }

  /**
   * Returns how long the torrent has been seeding, in seconds, as counted by libtorrent; 0 when no
   * status is available.
   */
  public long getSeedingDuration() {
    TorrentStatus status = getCachedStatus(STATUS_CACHE_MILLIS); // it counts without a change
    return status != null ? status.seedingDuration() : 0;
  }

  /** Returns whether the torrent is currently being announced to the DHT. */
  public boolean isAnnouncingToDht() {
    TorrentStatus status = getCachedStatus();
    return status != null && status.announcingToDht();
  }

  /**
   * Returns whether the torrent is currently being announced on the local network (Local Service
   * Discovery).
   */
  public boolean isAnnouncingToLsd() {
    TorrentStatus status = getCachedStatus();
    return status != null && status.announcingToLsd();
  }

  @Override
  public File getContentSavePath() {
    try {
      if (!th.isValid()) {
        return null;
      }
      TorrentInfo ti = th.torrentFile();
      if (ti != null && ti.swig() != null) {
        return new File(
            savePath.getAbsolutePath(), ti.numFiles() > 1 ? th.name() : ti.files().filePath(0));
      }
    } catch (Throwable e) {
      LOG.warn("Could not retrieve download content save path", e);
    }
    return null;
  }

  /**
   * This torrent's network mode (frostwire/frostwire#1304). Reads the torrent's hash through
   * libtorrent: not on the EDT.
   */
  public TorrentNetworkMode getNetworkMode() {
    return engine.getNetworkMode(engine.canonicalInfoHash(th));
  }

  /**
   * Chooses this torrent's network mode and applies it in the background. Reads the torrent's hash
   * through libtorrent: not on the EDT.
   *
   * @return false when the mode could not be recorded
   */
  public boolean setNetworkMode(TorrentNetworkMode mode) {
    return engine.setNetworkMode(engine.canonicalInfoHash(th), mode);
  }

  /**
   * Why the engine holds this I2P only torrent back, or null when it does not. Reads the torrent's
   * hash through libtorrent: not on the EDT.
   */
  public BTEngine.NetworkHold getNetworkHold() {
    return engine.getNetworkHold(engine.canonicalInfoHash(th));
  }

  /**
   * Whether this I2P only torrent is paused only until I2P is usable again: it was running when the
   * I2P router became unusable (or was resumed while it was), and it resumes by itself. Memory
   * only: the EDT may call it.
   */
  public boolean isWaitingForI2p() {
    return engine.isWaitingForI2p(canonicalHash);
  }

  /**
   * Returns the torrent's info hash as lowercase hex, as reported by libtorrent, or {@code null} if
   * it cannot be read.
   */
  public String getInfoHash() {
    try {
      return th.infoHash().toString().toLowerCase();
    } catch (Throwable t) {
      LOG.error(t.getMessage(), t);
      return null;
    }
  }

  @Override
  public Date getCreated() {
    return created;
  }

  @Override
  public long getETA() {
    if (!th.isValid()) {
      return 0;
    }
    TorrentInfo ti = th.torrentFile();
    if (ti == null) {
      return 0;
    }
    TorrentStatus status = getCachedStatus();
    if (status == null) {
      return 0;
    }
    // only what the user wants: unselected files and BEP-47 pad files are never downloaded
    long left = status.totalWanted() - status.totalWantedDone();
    long rate = status.downloadPayloadRate();
    if (left <= 0) {
      return 0;
    }
    if (rate <= 0) {
      return -1;
    }
    return left / rate;
  }

  /**
   * Pauses the torrent at the user's request: clears libtorrent's auto-managed flag, pauses it,
   * records the {@link #wasPaused()} extra as {@code true} and saves resume data in the background.
   */
  public void pause() {
    pause(true);
  }

  /**
   * Pauses the torrent on behalf of the engine (for example a network policy) without recording the
   * {@link #wasPaused()} extra, so a later automatic resume does not mistake it for a user pause.
   */
  public void pauseForPolicy() {
    pause(false);
  }

  private void pause(boolean explicitlyPaused) {
    if (!th.isValid()) {
      return;
    }
    // The user or a network rule may pause it again: then that is why it is paused.
    pausedByFinishing = Thread.currentThread() == finishingThread;
    if (explicitlyPaused) {
      extra.put(WAS_PAUSED_EXTRA_KEY, Boolean.TRUE.toString());
    }
    // Whoever pauses it now owns the pause: I2P coming back must not resume it.
    engine.releaseI2pHold(canonicalHash);
    boolean paused =
        withValidHandle(
            handle -> {
              handle.unsetFlags(TorrentFlags.AUTO_MANAGED);
              handle.pause();
            });
    if (!paused) {
      return;
    }
    invalidateStatusCache();
    com.frostwire.concurrent.concurrent.ThreadExecutor.startThread(
        () -> doResumeData(true), "BTDownload::pause() saveResumeData");
  }

  /**
   * Resumes a paused torrent: sets the auto-managed flag, resumes it, records the {@link
   * #wasPaused()} extra as {@code false} and saves resume data in the background. When the torrent
   * is restricted to I2P and no usable I2P router is available it stays paused and waits for I2P
   * instead ({@link #isWaitingForI2p()}): it runs by itself once I2P is usable. A torrent that
   * {@linkplain #isStoppedByError() an error stopped} tries again.
   */
  public void resume() {
    withValidHandle(this::resume);
  }

  private void resume(TorrentHandle handle) {
    // After a failed write libtorrent only uploads; a resume alone does not end that.
    pausedByFinishing = false;
    recheckIfUnwritten(getCachedStatus()); // the UI thread may ask
    fileErrorCode = 0;
    handle.unsetFlags(TorrentFlags.UPLOAD_MODE);
    if (engine.isNetworkBlocked(handle)) {
      // I2P only without a usable I2P: the resume must not open the clearnet door, it waits.
      extra.put(WAS_PAUSED_EXTRA_KEY, Boolean.FALSE.toString());
      engine.holdForI2p(canonicalHash);
      invalidateStatusCache();
      com.frostwire.concurrent.concurrent.ThreadExecutor.startThread(
          () -> doResumeData(true), "BTDownload::resume() saveResumeData");
      return;
    }
    engine.releaseI2pHold(canonicalHash);
    extra.put(WAS_PAUSED_EXTRA_KEY, Boolean.FALSE.toString());
    handle.setFlags(TorrentFlags.AUTO_MANAGED);
    handle.resume();
    invalidateStatusCache();
    com.frostwire.concurrent.concurrent.ThreadExecutor.startThread(
        () -> doResumeData(true), "BTDownload::resume() saveResumeData");
  }

  /**
   * Removes the torrent from the session keeping the downloaded data and the torrent file; same as
   * {@code remove(false, false)}.
   */
  public void remove() {
    remove(false, false);
  }

  @Override
  public void remove(boolean deleteData) {
    remove(false, deleteData);
  }

  /**
   * Removes the torrent from the session and deletes its resume and torrent sidecar files, under
   * the v1 and v2 info hash names.
   *
   * @param deleteTorrent also delete the saved {@code .torrent} file
   * @param deleteData also delete the downloaded files from disk
   */
  public void remove(boolean deleteTorrent, boolean deleteData) {
    String infoHash = engine.canonicalInfoHash(th);
    incompleteFilesToRemove = getIncompleteFiles();
    // Stops any further resume serialization by this or any other BTDownload of the torrent, after
    // waiting for one already writing, so the files deleted below stay deleted (frostwire#1496).
    synchronized (engine.resumeDataLock) {
      removing = true;
      engine.markRemoved(infoHash);
    }
    if (th.isValid() && engine.isRunning()) {
      // Keeps listening: torrentRemoved() stops on TORRENT_REMOVED, after telling the listener.
      if (deleteData) {
        engine.remove(th, SessionHandle.DELETE_FILES);
      } else {
        engine.remove(th);
      }
    } else {
      engine.removeDownloadListener(innerListener);
      engine.untrackDownload(canonicalHash, this);
    }
    if (deleteTorrent) {
      // Don't let another removal and save reuse this name between the check and deletion.
      synchronized (SavedTorrent.class) {
        File torrent = engine.readTorrentPath(infoHash);
        if (torrent != null) {
          Platforms.get().fileSystem().delete(torrent);
        }
      }
    }
    // remove any leftover resume/torrent sidecar files under both v1 and v2 hash names
    Set<String> hashesToDelete = new HashSet<>();
    if (infoHash != null) {
      hashesToDelete.add(infoHash);
    }
    try {
      TorrentInfo ti = th.torrentFile();
      if (ti != null) {
        String v1 = null;
        try {
          v1 = ti.infoHashV1() != null ? ti.infoHashV1().toString().toLowerCase() : null;
        } catch (Throwable ignore) {
        }
        if (v1 != null && !v1.isEmpty()) {
          hashesToDelete.add(v1);
        }
        Sha256Hash v2 = null;
        try {
          v2 = ti.infoHashV2();
        } catch (Throwable ignore) {
        }
        if (v2 != null && !v2.isAllZeros()) {
          hashesToDelete.add(v2.toString().toLowerCase());
        }
      }
    } catch (Throwable ignore) {
    }
    for (String h : hashesToDelete) {
      //noinspection ResultOfMethodCallIgnored
      engine.resumeDataFile(h).delete();
      //noinspection ResultOfMethodCallIgnored
      engine.resumeTorrentFile(h).delete();
    }
  }

  @Override
  public String getPredominantFileExtension() {
    if (predominantFileExtension == null && th != null) {
      TorrentInfo torrentInfo = th.torrentFile();
      if (torrentInfo != null) {
        FileStorage files = torrentInfo.files();
        Map<String, Long> extensionByteSums = new HashMap<>();
        int numFiles = files.numFiles();
        files.paths();
        for (int i = 0; i < numFiles; i++) {
          String path = files.filePath(i);
          String extension = FilenameUtils.getExtension(path);
          if ("".equals(extension)) {
            // skip folders
            continue;
          }
          if (extensionByteSums.containsKey(extension)) {
            Long bytes = extensionByteSums.get(extension);
            extensionByteSums.put(extension, bytes + files.fileSize(i));
          } else {
            extensionByteSums.put(extension, files.fileSize(i));
          }
        }
        String extensionCandidate = null;
        Set<String> exts = extensionByteSums.keySet();
        for (String ext : exts) {
          if (extensionCandidate == null) {
            extensionCandidate = ext;
          } else {
            Long extSum = extensionByteSums.get(ext);
            Long extSumCandidate = extensionByteSums.get(extensionCandidate);
            if (extSum != null && extSumCandidate != null && extSum > extSumCandidate) {
              extensionCandidate = ext;
            }
          }
        }
        predominantFileExtension = extensionCandidate;
      }
    }
    return predominantFileExtension;
  }

  /**
   * Returns the single listener notified when the torrent finishes or is removed, or {@code null}.
   */
  public BTDownloadListener getListener() {
    return listener;
  }

  /**
   * Sets the listener notified when the torrent finishes or is removed; replaces the previous one.
   *
   * @param listener the new listener, or {@code null} to clear it
   */
  public void setListener(BTDownloadListener listener) {
    this.listener = listener;
  }

  void torrentFinished() {
    if (listener != null) {
      try {
        LOG.info("BTDownload::torrentFinished", true);
        finishingThread = Thread.currentThread();
        listener.finished(this);
      } catch (Throwable e) {
        LOG.error("Error calling listener (finished)", e);
      } finally {
        finishingThread = null;
      }
    }
    // The UI owns the single per-download listener; engine listeners (karma endorsement) hear
    // completion through the engine.
    engine.fireDownloadFinished(this);
    doResumeData(true);
  }

  /**
   * Follows the torrent to its new libtorrent handle after the engine removed it and added it again
   * (its network mode changed). The download, its listener and its extras stay the same, so the
   * rows that show it keep working. Called by the engine, off the UI thread.
   */
  void rebind(TorrentHandle newHandle) {
    this.th = newHandle;
    invalidateStatusCache();
    engine.addDownloadListener(newHandle, innerListener);
  }

  private void torrentRemoved() {
    engine.removeDownloadListener(innerListener);
    if (!removing && engine.isReAdding(canonicalHash)) {
      // Not a removal: the engine adds the torrent again and rebinds this download to it. Nothing
      // is forgotten, deleted or announced to the listener.
      return;
    }
    engine.untrackDownload(canonicalHash, this);
    engine.forgetDownloadExtra(extra);
    if (parts != null) {
      //noinspection ResultOfMethodCallIgnored
      parts.delete();
    }
    if (listener != null) {
      try {
        listener.removed(this, incompleteFilesToRemove);
      } catch (Throwable e) {
        LOG.error("Error calling listener (removed)", e);
      }
    }
  }

  void torrentChecked() {
    try {
      if (th.isValid()) {
        // trigger items calculation
        getItems();
        // A check can also find that a piece is missing.
        syncPieces(true);
      }
    } catch (Throwable e) {
      LOG.warn("Error handling torrent checked logic", e);
    }
  }

  /**
   * Notes which pieces libtorrent has, all with one native call.
   *
   * @param alsoMissing also notes those it doesn't have; only on the alert thread, where no
   *     finished piece can be missed meanwhile
   */
  private void syncPieces(boolean alsoMissing) {
    if (piecesTracker == null) {
      return;
    }
    try {
      PieceIndexBitfield pieces = th.status(TorrentHandle.QUERY_PIECES).pieces();
      // getBit() doesn't check its index: past the end it reads any memory, or crashes.
      int known = Math.min(th.torrentFile().numPieces(), pieces.size());
      for (int i = 0; i < known; i++) {
        boolean has = pieces.getBit(i);
        if (has || alsoMissing) {
          piecesTracker.setComplete(i, has);
        }
      }
    } catch (Throwable e) {
      LOG.warn("Error fetching which pieces are complete", e);
    }
    piecesTrackerInitialized = true;
  }

  private void pieceFinished(PieceFinishedAlert alert) {
    try {
      if (piecesTracker != null) {
        piecesTracker.setComplete(alert.pieceIndex(), true);
      }
    } catch (Throwable e) {
      LOG.warn("Error handling piece finished logic", e);
    }
  }

  /**
   * Returns whether the user excluded at least one file of the torrent from the download (a file
   * with priority {@code IGNORE}), so that it can never reach 100% of its total size.
   */
  public boolean isPartial() {
    if (th.isValid()) {
      Priority[] priorities = th.filePriorities();
      for (Priority p : priorities) {
        if (Priority.IGNORE.equals(p)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns the torrent's magnet link as libtorrent makes it, with {@link BTEngine#ownWebSeeds}:
   * never the user's IPFS gateway. Reads from libtorrent.
   */
  @Override
  public String magnetUri() {
    String magnet = th.makeMagnetUri();
    if (magnet == null || magnet.isEmpty() || !engine.webSeedsWereChanged()) {
      return magnet;
    }
    List<String> webSeeds =
        magnet.contains("&ws=")
            ? Vectors.string_vector2list(
                AddTorrentParams.parseMagnetUri(magnet).swig().get_url_seeds())
            : List.of();
    List<String> own = engine.ownWebSeeds(engine.canonicalInfoHash(th), webSeeds);
    if (own.equals(webSeeds)) {
      return magnet;
    }
    StringBuilder uri = new StringBuilder(magnet.replaceAll("&ws=[^&]*", ""));
    for (String url : own) {
      uri.append("&ws=").append(UrlUtils.encode(url));
    }
    return uri.toString();
  }

  // Removal can invalidate the handle between the check and any native call. Both checks
  // must refer to the same handle, even if rebind replaces th in the meantime.
  private boolean withValidHandle(Consumer<TorrentHandle> operation) {
    TorrentHandle handle = th;
    if (!handle.isValid()) {
      return false;
    }
    try {
      operation.accept(handle);
      return true;
    } catch (RuntimeException e) {
      if (handle.isValid()) {
        throw e;
      }
      return false;
    }
  }

  /**
   * Returns this torrent's download rate limit in bytes per second; 0 or less means unlimited.
   * Reads from libtorrent.
   */
  public int getDownloadRateLimit() {
    int[] limit = {0};
    withValidHandle(handle -> limit[0] = handle.getDownloadLimit());
    return limit[0];
  }

  /**
   * Sets this torrent's download rate limit.
   *
   * @param limit bytes per second; 0 means unlimited (as the UI uses it)
   */
  public void setDownloadRateLimit(int limit) {
    withValidHandle(handle -> handle.setDownloadLimit(limit));
  }

  /**
   * Returns this torrent's upload rate limit in bytes per second; 0 or less means unlimited. Reads
   * from libtorrent.
   */
  public int getUploadRateLimit() {
    int[] limit = {0};
    withValidHandle(handle -> limit[0] = handle.getUploadLimit());
    return limit[0];
  }

  /**
   * Sets this torrent's upload rate limit.
   *
   * @param limit bytes per second; 0 means unlimited (as the UI uses it)
   */
  public void setUploadRateLimit(int limit) {
    withValidHandle(handle -> handle.setUploadLimit(limit));
  }

  /** Asks libtorrent to re-announce to all of the torrent's trackers right away. */
  public void requestTrackerAnnounce() {
    withValidHandle(TorrentHandle::forceReannounce);
  }

  /** Asks libtorrent to scrape the torrent's tracker for the seed and peer counts. */
  public void requestTrackerScrape() {
    withValidHandle(TorrentHandle::scrapeTracker);
  }

  /**
   * Makes libtorrent re-verify all the torrent's data on disk against the piece hashes; the torrent
   * goes through the checking state meanwhile. Does nothing for an invalid handle.
   */
  public void forceRecheck() {
    withValidHandle(TorrentHandle::forceRecheck);
  }

  /**
   * Returns the announce URLs of the torrent's trackers as a new set, empty when the handle is
   * invalid.
   */
  public Set<String> trackers() {
    if (!th.isValid()) {
      return new HashSet<>();
    }
    List<AnnounceEntry> trackers = th.trackers();
    Set<String> urls = new HashSet<>(trackers.size());
    for (AnnounceEntry e : trackers) {
      urls.add(e.url());
    }
    return urls;
  }

  /**
   * Replaces the torrent's tracker list with the given announce URLs and saves resume data.
   *
   * @param trackers the announce URLs that become the whole tracker list
   */
  public void trackers(Set<String> trackers) {
    boolean replaced =
        withValidHandle(
            handle -> {
              List<AnnounceEntry> list = new ArrayList<>(trackers.size());
              for (String url : trackers) {
                list.add(new AnnounceEntry(url));
              }
              handle.replaceTrackers(list);
            });
    if (replaced) {
      doResumeData(true);
    }
  }

  @Override
  public List<TransferItem> getItems() {
    ArrayList<TransferItem> items = new ArrayList<>();
    if (th != null && th.isValid()) {
      TorrentInfo ti = th.torrentFile();
      if (ti != null && ti.isValid()) {
        FileStorage fs = ti.files();
        int numFiles = ti.numFiles();
        for (int i = 0; i < numFiles; i++) {
          BTDownloadItem item =
              new BTDownloadItem(th, i, fs.filePath(i), fs.fileSize(i), piecesTracker, savePath);
          items.add(item);
        }
        if (!piecesTrackerInitialized) {
          // Once: after this, pieceFinished() alerts keep it up-to-date.
          syncPieces(false);
        }
      }
    }
    return items;
  }

  /**
   * Returns the files of {@link #getItems()} that the user did not exclude from the download, in
   * the same order and without padding files; empty when libtorrent can't say. It asks libtorrent
   * once for all of them, where {@link BTDownloadItem#isSkipped()} waits for its answer for each
   * file. Call it off the UI thread.
   */
  public List<TransferItem> getWantedItems() {
    List<TransferItem> wanted = new ArrayList<>();
    try {
      List<TransferItem> items = getItems();
      if (items.isEmpty()) {
        return wanted;
      }
      int[] priorities = TransferItemState.filePriorities(th);
      for (int i = 0; i < items.size(); i++) {
        if (priorities[i] != Priority.IGNORE.swig()) {
          wanted.add(items.get(i));
        }
      }
    } catch (Throwable e) {
      LOG.warn("Could not read which files are wanted", e);
      wanted.clear();
    }
    return wanted;
  }

  /**
   * Checks the saved file on disk and returns it only if it still belongs to this transfer. Returns
   * null otherwise. Call off the UI thread.
   */
  public File getTorrentFile() {
    return engine.readTorrentPath(engine.canonicalInfoHash(th));
  }

  /** Reads and verifies the saved torrent off the UI thread, returning null if unavailable. */
  public SavedTorrent getSavedTorrent() {
    return engine.readSavedTorrent(engine.canonicalInfoHash(th));
  }

  /**
   * Returns the files on disk that belong to this torrent, are not fully downloaded and were
   * modified since the torrent was added. Used to clean up partial data when a download is removed.
   * Reads file progress from libtorrent, so call it off the UI thread.
   */
  public Set<File> getIncompleteFiles() {
    Set<File> s = new HashSet<>();
    try {
      if (!th.isValid()) {
        return s;
      }
      long[] progress = th.fileProgress(TorrentHandle.PIECE_GRANULARITY);
      TorrentInfo ti = th.torrentFile();
      if (ti == null) {
        // still downloading the info (from magnet)
        return s;
      }
      FileStorage fs = ti.files();
      String prefix = savePath.getAbsolutePath();
      long createdTime = created.getTime();
      for (int i = 0; i < progress.length; i++) {
        String fePath = fs.filePath(i);
        long feSize = fs.fileSize(i);
        if (progress[i] < feSize) {
          // lets see if indeed the file is incomplete
          File f = new File(prefix, fePath);
          if (!f.exists()) {
            continue; // nothing to do here
          }
          if (f.lastModified() >= createdTime) {
            // we have a file modified (supposedly) by this transfer
            s.add(f);
          }
        }
      }
    } catch (Throwable e) {
      LOG.error("Error calculating the incomplete files set", e);
    }
    return s;
  }

  /**
   * Returns whether the torrent downloads pieces in order instead of rarest first, using the cached
   * status.
   */
  public boolean isSequentialDownload() {
    TorrentStatus status = getCachedStatus();
    return status != null
        && status
            .flags()
            .and_(TorrentFlags.SEQUENTIAL_DOWNLOAD)
            .eq(TorrentFlags.SEQUENTIAL_DOWNLOAD);
  }

  /**
   * Turns libtorrent's sequential download mode on or off for this torrent (useful to preview media
   * while downloading). Does nothing when the handle is invalid.
   *
   * @param sequential {@code true} to download pieces in order
   */
  public void setSequentialDownload(boolean sequential) {
    withValidHandle(
        handle -> {
          if (sequential) {
            handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD);
          } else {
            handle.unsetFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD);
          }
          invalidateStatusCache();
        });
  }

  /**
   * Turns sequential download on or off because the user, or an agent acting for them, asked for
   * it. The choice is saved with the torrent and {@link #applySequentialDefault} keeps to it from
   * then on, also after a restart. Does nothing when the handle is invalid. Calls libtorrent: not
   * on the UI thread.
   *
   * @param sequential {@code true} to download pieces in order
   */
  public void chooseSequentialDownload(boolean sequential) {
    if (!th.isValid()) {
      return;
    }
    synchronized (extra) {
      extra.put(SEQUENTIAL_CHOICE_EXTRA_KEY, Boolean.toString(sequential));
      setSequentialDownload(sequential);
    }
    doResumeData(true);
  }

  /**
   * Turns sequential download on or off as the app sees fit, unless {@link
   * #chooseSequentialDownload} was used on this torrent: then that choice is applied instead. Calls
   * libtorrent only when something changes: not on the UI thread. Does nothing while the torrent's
   * status isn't known, as just after a change, so call it again with each refresh.
   *
   * @param sequential what the app would do when nobody chose
   */
  public void applySequentialDefault(boolean sequential) {
    // Together with the choice, or a default decided just before it could undo it.
    synchronized (extra) {
      if (getCachedStatus() == null) {
        return;
      }
      String choice = extra.get(SEQUENTIAL_CHOICE_EXTRA_KEY);
      boolean wanted = choice != null ? Boolean.parseBoolean(choice) : sequential;
      if (isSequentialDownload() != wanted) {
        setSequentialDownload(wanted);
      }
    }
  }

  /**
   * Returns the path of the hidden {@code .<infohash>.parts} file in the save directory that
   * belongs to this torrent (deleted when the torrent is removed), or {@code null} while the
   * torrent's metadata is not available.
   */
  public File partsFile() {
    return parts;
  }

  private PaymentOptions loadPaymentOptions(TorrentInfo ti) {
    try {
      BTInfoAdditionalMetadataHolder holder =
          new BTInfoAdditionalMetadataHolder(ti, getDisplayName());
      return holder.getPaymentOptions();
    } catch (Throwable e) {
      return null;
    }
  }

  private void serializeResumeData(SaveResumeDataAlert alert) {
    try {
      synchronized (engine.resumeDataLock) {
        if (removing || !th.isValid()) {
          return;
        }
        // Same canonical hash BTEngine uses to name the session .torrent,
        // so restore's <torrent-name>.resume lookup always matches.
        String infoHash = engine.canonicalInfoHash(th);
        if (engine.isRemoved(infoHash)) {
          return;
        }
        File file = engine.resumeDataFile(infoHash);
        entry e = engine.resumeData(infoHash, alert.swig().getParams());
        Map<String, String> extraSnapshot;
        synchronized (extra) {
          extraSnapshot = new HashMap<>(extra);
        }
        e.dict().put(EXTRA_DATA_KEY, Entry.fromMap(extraSnapshot).swig());
        beforeResumeDataWrite.run();
        WholeFiles.write(file, Vectors.byte_vector2bytes(e.bencode()));
        LOG.info("BTDownload::serializeResumeData saved resume for " + infoHash);
        engine.ensureResumeTorrentFile(th);
      }
    } catch (Throwable e) {
      LOG.warn("Error saving resume data", e);
    }
  }

  private void doResumeData(boolean force) {
    long now = System.currentTimeMillis();
    if (force || (now - lastSaveResumeTime) >= SAVE_RESUME_RESOLUTION_MILLIS) {
      lastSaveResumeTime = now;
    } else {
      // skip, too fast, see SAVE_RESUME_RESOLUTION_MILLIS
      return;
    }
    try {
      if (th == null || !th.isValid()) {
        return;
      }
      if (force) {
        // Unconditional: torrents that never got dirty (born-complete seeds)
        // must still persist resume data, otherwise a restart restores
        // them under the default data dir and they sit at 0% forever.
        th.saveResumeData();
      } else if (th.needSaveResumeData()) {
        th.saveResumeData(TorrentHandle.ONLY_IF_MODIFIED);
      }
    } catch (Throwable e) {
      LOG.warn("Error triggering resume data", e);
    }
  }

  /**
   * Creates a parts file for the torrent, handling both v1 and v2 torrents. For v2-only torrents,
   * uses the torrent handle's info hash; for others, uses v1 hash.
   */
  private File createPartsFile(String savePath, TorrentInfo ti) {
    try {
      String hash;
      if (ti.infoHashV1() != null) {
        // Use v1 hash for v1-only and hybrid torrents
        hash = ti.infoHashV1().toString();
      } else {
        // For v2-only torrents, use the torrent handle's hash
        hash = th.infoHash().toString();
      }
      return new File(savePath, "." + hash + ".parts");
    } catch (Exception e) {
      LOG.warn("Error creating parts file path: " + e.getMessage());
      // Fallback to using the torrent handle's hash
      try {
        return new File(savePath, "." + th.infoHash().toString() + ".parts");
      } catch (Exception e2) {
        LOG.error("Failed to create parts file path", e2);
        return null;
      }
    }
  }

  /**
   * The torrent's extra data, shared with its other BTDownloads: the engine makes a new one on each
   * update, and each saves its extra data to the same resume file, so separate copies overwrote
   * each other's changes (a pause was lost after a restart).
   */
  private Map<String, String> createExtra() {
    String infoHash = engine.canonicalInfoHash(th);
    return engine.downloadExtra(infoHash, () -> loadExtra(infoHash));
  }

  private Map<String, String> loadExtra(String infoHash) {
    Map<String, String> map = Collections.synchronizedMap(new HashMap<>());
    try {
      File file = engine.resumeDataFile(infoHash);
      if (file.exists()) {
        byte[] arr = FileUtils.readFileToByteArray(file);
        entry e = entry.bdecode(Vectors.bytes2byte_vector(arr));
        string_entry_map d = e.dict();
        if (d.containsKey(EXTRA_DATA_KEY)) {
          readExtra(d.get(EXTRA_DATA_KEY).dict(), map);
        }
      }
    } catch (Throwable e) {
      LOG.error("Error reading extra data from resume file", e);
    }
    return map;
  }

  private void readExtra(string_entry_map dict, Map<String, String> map) {
    string_vector keys = new string_vector(dict.keySet());
    for (String k : keys) {
      entry e = dict.get(k);
      if (e.type() == entry.data_type.string_t) {
        map.put(k, e.string());
      }
    }
  }

  /**
   * Returns whether the user paused this torrent by hand ({@link #pause()}) as opposed to the
   * engine pausing it. The flag is persisted with the resume data so it survives restarts.
   */
  public boolean wasPaused() {
    boolean flag = false;
    if (extra.containsKey(WAS_PAUSED_EXTRA_KEY)) {
      try {
        flag = Boolean.parseBoolean(extra.get(WAS_PAUSED_EXTRA_KEY));
      } catch (Throwable e) {
        // ignore
      }
    }
    return flag;
  }

  private final class InnerListener implements AlertListener {
    @Override
    public int[] types() {
      return ALERT_TYPES;
    }

    /** Called by the engine only with this download's alerts. */
    @Override
    public void alert(Alert<?> alert) {
      AlertType type = alert.type();
      switch (type) {
        case STATE_UPDATE:
          statusChanged = true;
          break;
        case STATE_CHANGED:
          if (listener != null) {
            try {
              listener.stateChanged(BTDownload.this);
            } catch (Throwable t) {
              LOG.error("Error calling listener (state changed)", t);
            }
          }
          break;
        case TORRENT_FINISHED:
          try {
            if (th.isValid()) {
              cachedStatus = th.status();
              lastStatusUpdateTime = clock.getAsLong();
              noteFinished(true); // that status can be from just before
            }
          } catch (Throwable t) {
            invalidateStatusCache();
          }
          torrentFinished();
          break;
        case TORRENT_REMOVED:
          invalidateStatusCache();
          torrentRemoved();
          break;
        case TORRENT_CHECKED:
          invalidateStatusCache();
          torrentChecked();
          doResumeData(true);
          break;
        case SAVE_RESUME_DATA:
          serializeResumeData((SaveResumeDataAlert) alert);
          break;
        case PIECE_FINISHED:
          pieceFinished((PieceFinishedAlert) alert);
          doResumeData(false);
          break;
        case STORAGE_MOVED:
          doResumeData(true);
          break;
        case FILE_ERROR:
          fileFailed(((FileErrorAlert) alert).error().value());
          break;
      }
    }
  }
}
