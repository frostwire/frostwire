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

import static com.frostwire.android.util.SystemUtils.postToHandler;

import android.net.Uri;
import android.os.StatFs;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.ConfigurationRepository;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.MainApplication;
import com.frostwire.android.gui.NetworkManager;
import com.frostwire.android.gui.services.Engine;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTDownload;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.BTEngineAdapter;
import com.frostwire.bittorrent.BTEngineListener;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.search.HttpSearchResult;
import com.frostwire.search.SearchResult;
import com.frostwire.search.relay.BTEngineListenerChain;
import com.frostwire.search.soundcloud.SoundcloudSearchResult;
import com.frostwire.search.torrent.TorrentCrawledSearchResult;
import com.frostwire.search.torrent.TorrentSearchResult;
import com.frostwire.transfers.BittorrentDownload;
import com.frostwire.transfers.HttpDownload;
import com.frostwire.transfers.SoundcloudDownload;
import com.frostwire.transfers.Transfer;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.Logger;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.commons.io.FileUtils;

/**
 * Process-wide registry of the app's transfers: HTTP downloads (cloud, SoundCloud, slides) and
 * BitTorrent downloads (including placeholders that are still fetching metadata). It creates
 * downloads from search results or URIs, applies the network policy (mobile data savings and
 * VPN-only BitTorrent), restores the previous session's torrents once the engine is up, mirrors
 * torrent engine events into {@code UIBittorrentDownload} wrappers, and offers bulk pause, resume,
 * seed and clear operations. Transfer lists are copy-on-write, and the monitors guarding the
 * BitTorrent list and map are never held across libtorrent calls.
 *
 * @author gubatron
 * @author aldenml
 */
public final class TransferManager {

  private static final Logger LOG = Logger.getLogger(TransferManager.class);
  private static final int LOAD_TORRENTS_MAX_RETRIES = 120;
  private static final long LOAD_TORRENTS_RETRY_DELAY_MS = 500L;

  private final List<Transfer> httpDownloads;
  private final List<BittorrentDownload> bittorrentDownloadsList;
  private final Map<String, BittorrentDownload> bittorrentDownloadsMap;
  private int downloadsToReview;
  private int startedTransfers = 0;
  private final Object alreadyDownloadingMonitor = new Object();
  private final Object downloadsListMonitor = new Object();
  private final Object downloadsMapMonitor = new Object();
  private static final Object instanceLock = new Object();
  private final ConfigurationRepository.OnPreferenceChangeListener onPreferenceChangeListener;
  private static volatile TransferManager instance;
  private final AtomicBoolean sessionTorrentsRestored = new AtomicBoolean(false);

  /**
   * Stable BTEngine listener instance so {@link BTEngineListenerChain#install} can chain
   * SharedTorrentIndexer without {@code setListener} wiping it on every {@link #reset()} /
   * loadTorrents cycle.
   */
  private final BTEngineListener engineListener =
      new BTEngineAdapter() {
        @Override
        public void downloadAdded(BTEngine engine, BTDownload dl) {
          if (dl.getInfoHash() == null) {
            LOG.error(
                "BTEngineAdapter.downloadAdded()@TransferManager: BTDownload infoHash is null");
            return;
          }
          addOrUpdateUiDownload(dl);
        }

        @Override
        public void downloadUpdate(BTEngine engine, BTDownload dl) {
          try {
            if (dl.getInfoHash() == null) {
              LOG.error("BTEngineAdapter.downloadUpdate()@TransferManager: null infoHash");
              return;
            }
            if (dl.getListener() == null) {
              dl.setListener(new UIBTDownloadListener());
            }

            BittorrentDownload bittorrentDownload = bittorrentDownloadsMap.get(dl.getInfoHash());
            if (bittorrentDownload instanceof UIBittorrentDownload) {
              UIBittorrentDownload bt = (UIBittorrentDownload) bittorrentDownload;
              bt.updateUI(dl);
            } else {
              addOrUpdateUiDownload(dl);
            }
          } catch (Throwable e) {
            LOG.error("Error updating bittorrent download", e);
          }
        }
      };

  private void addOrUpdateUiDownload(BTDownload dl) {
    if (dl.getListener() == null) {
      dl.setListener(new UIBTDownloadListener());
    }
    String hash = dl.getInfoHash();
    BittorrentDownload existing;
    synchronized (downloadsMapMonitor) {
      existing = bittorrentDownloadsMap.get(hash);
    }
    // libtorrent calls (updateUI, getDisplayName) stay outside the locks: remove() takes them on
    // the main thread (frostwire/frostwire#1386).
    if (existing instanceof UIBittorrentDownload) {
      ((UIBittorrentDownload) existing).updateUI(dl);
      return;
    }
    UIBittorrentDownload ui = new UIBittorrentDownload(this, dl);
    // The list may already hold this transfer: added by another thread, or under its v1 hash
    // before a hybrid torrent's metadata switched it to v2. Map whichever row is in the list.
    BittorrentDownload row;
    synchronized (downloadsListMonitor) {
      int index = bittorrentDownloadsList.indexOf(ui);
      row = index >= 0 ? bittorrentDownloadsList.get(index) : ui;
      if (index < 0) {
        bittorrentDownloadsList.add(ui);
      }
    }
    synchronized (downloadsMapMonitor) {
      bittorrentDownloadsMap.put(hash, row);
    }
    if (row != ui) {
      return;
    }
    LOG.info("downloadAdded: " + ui.getDisplayName() + " hash=" + hash);
  }

  /**
   * Returns the singleton, creating it on first use. Creating it posts the restore of
   * previous-session torrents to the DOWNLOADER handler thread.
   */
  public static TransferManager instance() {
    if (instance == null) {
      synchronized (instanceLock) {
        // again: another thread may have created it while this one waited for the lock
        if (instance == null) {
          instance = new TransferManager();
        }
      }
    }
    return instance;
  }

  private TransferManager() {
    onPreferenceChangeListener = key -> onPreferenceChanged(key);
    registerPreferencesChangeListener();
    this.httpDownloads = new CopyOnWriteArrayList<>();
    this.bittorrentDownloadsList = new CopyOnWriteArrayList<>();
    this.bittorrentDownloadsMap = new HashMap<>(0);
    this.downloadsToReview = 0;
    SystemUtils.postToHandler(SystemUtils.HandlerThreadName.DOWNLOADER, () -> loadTorrentsTask(0));
  }

  /**
   * Re-registers the preference listener and schedules another restore of the previous session's
   * torrents on the DOWNLOADER handler thread; used when the engine is started again.
   */
  public void reset() {
    registerPreferencesChangeListener();
    sessionTorrentsRestored.set(false);
    SystemUtils.postToHandler(SystemUtils.HandlerThreadName.DOWNLOADER, () -> loadTorrentsTask(0));
  }

  /**
   * Schedules, on the DOWNLOADER handler thread, the restore of previous-session torrents; it
   * retries every 500 ms for up to 120 attempts while the engine is not started, and the restore
   * itself runs only once per session until {@link #reset()}.
   */
  public void ensureTorrentsRestored() {
    SystemUtils.postToHandler(SystemUtils.HandlerThreadName.DOWNLOADER, () -> loadTorrentsTask(0));
  }

  /**
   * Called when the engine shuts down.
   *
   * @param disconnected false clears every transfer from memory; true keeps the lists (the
   *     transfers stay shown while BitTorrent is disconnected). In both cases the preference
   *     listener is unregistered.
   */
  public void onShutdown(boolean disconnected) {
    if (!disconnected) {
      clearTransfers();
    }
    unregisterPreferencesChangeListener();
  }

  // bittorrentDownloadsList is copy-on-write: loops over it read a snapshot and need no lock. The
  // monitor only keeps check-then-add and find-then-replace atomic, and must never be held across
  // calls that wait on libtorrent's network thread (status, pause, resume, name, reannounce): they
  // can block for seconds while remove() waits for the monitor on the main thread
  // (frostwire/frostwire#1386).
  /**
   * Asks libtorrent to re-announce every valid torrent to its trackers right away, ignoring the
   * minimum announce interval. Failures on one torrent are logged and do not stop the others. Talks
   * to libtorrent, so do not call it on the main thread.
   */
  public void forceReannounceTorrents() {
    for (BittorrentDownload d : bittorrentDownloadsList) {
      // the list holds the app's wrappers, never the engine's BTDownload itself
      if (d instanceof UIBittorrentDownload) {
        try {
          TorrentHandle th = ((UIBittorrentDownload) d).getDl().getTorrentHandle();
          if (th != null && th.isValid()) {
            th.forceReannounce(0, -1, TorrentHandle.IGNORE_MIN_INTERVAL);
          }
        } catch (Throwable t) {
          LOG.warn("forceReannounceTorrents() could not reannounce a torrent", t);
        }
      }
    }
  }

  private void clearTransfers() {
    this.httpDownloads.clear();
    synchronized (downloadsListMonitor) {
      this.bittorrentDownloadsList.clear();
    }
    synchronized (downloadsMapMonitor) {
      this.bittorrentDownloadsMap.clear();
    }
    this.downloadsToReview = 0;
  }

  //    /**
  //     * Is it using the SD Card's private (non-persistent after uninstall) app folder to save
  //     * downloaded files?
  //     */
  //    public static boolean isUsingSDCardPrivateStorage() {
  //        String primaryPath = Environment.getExternalStorageDirectory().getAbsolutePath();
  //        String currentPath = ConfigurationManager.instance().getStoragePath();
  //
  //        return !primaryPath.equals(currentPath);
  //    }

  /**
   * Returns a new list with all HTTP downloads followed by all BitTorrent downloads, a snapshot
   * that later changes do not affect.
   */
  public List<Transfer> getTransfers() {
    List<Transfer> transfers = new ArrayList<>();

    if (httpDownloads != null) {
      transfers.addAll(httpDownloads);
    }

    if (bittorrentDownloadsList != null) {
      transfers.addAll(bittorrentDownloadsList);
    }

    return transfers;
  }

  /**
   * Looks up a BitTorrent transfer by info hash.
   *
   * @param infoHash info hash as lowercase hex, as reported by the transfer
   * @return the transfer, or null if none is registered under that hash
   */
  public BittorrentDownload getBittorrentDownload(String infoHash) {
    synchronized (downloadsMapMonitor) {
      return bittorrentDownloadsMap.get(infoHash);
    }
  }

  private boolean alreadyDownloading(String detailsUrl) {
    synchronized (alreadyDownloadingMonitor) {
      for (Transfer dt : httpDownloads) {
        if (dt.isDownloading()) {
          if (dt.getName() != null && dt.getName().equals(detailsUrl)) {
            return true;
          }
        }
      }
    }
    return false;
  }

  private boolean isAlreadyDownloadingTorrentByUri(String uri) {
    if (uri == null || uri.isEmpty()) {
      return false;
    }
    String uriLower = uri.toLowerCase();
    for (BittorrentDownload d : bittorrentDownloadsList) {
      if (d instanceof TorrentFetcherDownload) {
        String torrentUri = ((TorrentFetcherDownload) d).getTorrentUri();
        if (uri.equals(torrentUri)) {
          return true;
        }
      }
      String hash = d.getInfoHash();
      if (hash != null && !hash.isEmpty() && uriLower.contains(hash.toLowerCase())) {
        return true;
      }
    }
    synchronized (alreadyDownloadingMonitor) {
      for (Transfer dt : httpDownloads) {
        if (dt instanceof TorrentFetcherDownload) {
          String torrentUri = ((TorrentFetcherDownload) dt).getTorrentUri();
          if (torrentUri != null && torrentUri.equals(uri)) {
            return true;
          }
        }
      }
    }
    return false;
  }

  /**
   * Starts the download of a search result chosen by the user. Depending on the result and the
   * network policy it returns a real transfer (HTTP, SoundCloud or BitTorrent, which is also
   * registered in the lists), an {@code InvalidDownload}/{@code InvalidBittorrentDownload}
   * placeholder explaining why nothing started (mobile data savings, VPN required), an {@code
   * ExistingDownload} marker when an HTTP download of the same details URL is already running, or
   * null for unsupported result types.
   *
   * @param sr the result to download
   * @return the transfer or placeholder, possibly null
   */
  public Transfer download(SearchResult sr) {
    Transfer transfer = null;

    if (isBittorrentSearchResultAndMobileDataSavingsOn(sr)) {
      return new InvalidBittorrentDownload(R.string.torrent_transfer_aborted_on_mobile_data, sr);
    }

    if (isBittorrentSearchResultAndVpnRequired(sr)) {
      return new InvalidBittorrentDownload(R.string.cannot_start_engine_without_vpn, sr);
    }

    if (isMobileAndDataSavingsOn()) {
      return new InvalidDownload(R.string.cloud_download_aborted_on_mobile_data, sr);
    }

    // a torrent can wait for midnight paused; an HTTP download can't, so it does not start
    if (!(sr instanceof TorrentSearchResult) && isDailyDataLimitReached()) {
      return new InvalidDownload(R.string.daily_data_limit_download_not_started, sr);
    }

    if (alreadyDownloading(sr.getDetailsUrl())) {
      transfer = new ExistingDownload();
    } else {
      incrementStartedTransfers();
    }

    if (sr instanceof TorrentSearchResult) {
      transfer = newBittorrentDownload((TorrentSearchResult) sr);
    } else if (sr instanceof HttpSlideSearchResult) {
      transfer = newHttpDownload((HttpSlideSearchResult) sr);
    } else if (sr instanceof SoundcloudSearchResult) {
      transfer = newSoundcloudDownload((SoundcloudSearchResult) sr);
    } else if (sr instanceof HttpSearchResult) {
      transfer = newHttpDownload((HttpSearchResult) sr);
    } else if (sr instanceof com.frostwire.search.CompositeFileSearchResult) {
      com.frostwire.search.CompositeFileSearchResult csr =
          (com.frostwire.search.CompositeFileSearchResult) sr;
      if (csr.isHttpDownloadable()) {
        transfer = newHttpDownload(csr);
      }
    }

    return transfer;
  }

  /**
   * Removes finished transfers: completed HTTP downloads, and torrents that are complete and paused
   * or in an error state. Data on disk is kept.
   */
  public void clearComplete() {
    List<Transfer> transfers = getTransfers();
    for (Transfer transfer : transfers) {
      if (transfer == null) {
        continue;
      }

      if (!(transfer instanceof BittorrentDownload) && transfer.isComplete()) {
        transfer.remove(false);
      } else if (transfer instanceof BittorrentDownload) {
        BittorrentDownload bd = (BittorrentDownload) transfer;
        boolean isFinished = bd.isComplete() && bd.isPaused();
        boolean isErrored = TransferState.isErrored(bd.getState());
        if (isFinished || isErrored) {
          bd.remove(false);
        }
      }
    }
  }

  /**
   * Returns how many transfers are currently downloading: not errored, not complete and reporting
   * download activity, counting both BitTorrent and HTTP ones.
   */
  public int getActiveDownloads() {
    int count = 0;
    for (BittorrentDownload d : bittorrentDownloadsList) {
      if (!TransferState.isErrored(d.getState()) && !d.isComplete() && d.isDownloading()) {
        count++;
      }
    }
    for (Transfer d : httpDownloads) {
      if (!TransferState.isErrored(d.getState()) && !d.isComplete() && d.isDownloading()) {
        count++;
      }
    }
    return count;
  }

  /** Returns how many torrents are currently seeding: not errored, finished and not paused. */
  public int getActiveUploads() {
    int count = 0;
    for (BittorrentDownload d : bittorrentDownloadsList) {
      if (!TransferState.isErrored(d.getState()) && d.isFinished() && !d.isPaused()) {
        count++;
      }
    }
    return count;
  }

  /**
   * Returns the current aggregate download speed in bytes per second: the HTTP downloads plus the
   * BitTorrent engine's rate. Falls back to the HTTP part alone if the engine is unavailable.
   */
  public long getDownloadsBandwidth() {
    long peerDownloadsBandwidth = 0;
    for (Transfer d : httpDownloads) {
      peerDownloadsBandwidth += d.getDownloadSpeed();
    }
    if (MainApplication.hasBTEngineInitializationFailure()) {
      return peerDownloadsBandwidth;
    }
    try {
      if (BTEngine.ctx == null) {
        return peerDownloadsBandwidth;
      }
      long torrentDownloadsBandwidth = BTEngine.getInstance().downloadRate();
      return torrentDownloadsBandwidth + peerDownloadsBandwidth;
    } catch (Throwable t) {
      MainApplication.recordBTEngineInitializationFailure(t);
      return peerDownloadsBandwidth;
    }
  }

  /**
   * Returns the BitTorrent engine's current upload rate in bytes per second, or 0 when the engine
   * is unavailable.
   */
  public double getUploadsBandwidth() {
    if (MainApplication.hasBTEngineInitializationFailure()) {
      return 0;
    }
    try {
      if (BTEngine.ctx == null) {
        return 0;
      }
      return BTEngine.getInstance().uploadRate();
    } catch (Throwable t) {
      MainApplication.recordBTEngineInitializationFailure(t);
      return 0;
    }
  }

  /**
   * Returns the number of downloads finished since the counter was last cleared, used for the
   * unseen-downloads indicator.
   */
  public int getDownloadsToReview() {
    return downloadsToReview;
  }

  /** Records that one more download finished and has not been looked at yet. */
  public void incrementDownloadsToReview() {
    downloadsToReview++;
  }

  /** Resets the unseen finished downloads counter to 0. */
  public void clearDownloadsToReview() {
    downloadsToReview = 0;
  }

  /**
   * Returns true while the optional daily data limit is reached and holds transfers back. A
   * volatile read, false whenever the limit is off.
   */
  public boolean isDailyDataLimitReached() {
    return DailyDataLimit.isLimitReached();
  }

  /**
   * Pauses, for the daily data limit, every torrent that the user did not pause and the network
   * policy does not hold (running, queued or waiting alike); the limit resumes exactly those. See
   * {@link UIBittorrentDownload#pauseForDataLimit()}.
   */
  public void holdTorrentsForDataLimit() {
    for (BittorrentDownload d : bittorrentDownloadsList) {
      if (d instanceof UIBittorrentDownload) {
        ((UIBittorrentDownload) d).pauseForDataLimit();
      }
    }
  }

  /**
   * Resumes the torrents the daily data limit paused, and only those. When the network policy
   * forbids torrents now they are handed over to it instead, and it resumes them later.
   */
  public void resumeTorrentsHeldForDataLimit() {
    boolean networkPolicyBlocks = isMobileAndDataSavingsOn() || isBittorrentOnVpnOnlyAndNoVpn();
    for (BittorrentDownload d : bittorrentDownloadsList) {
      if (d instanceof UIBittorrentDownload) {
        ((UIBittorrentDownload) d).resumeFromDataLimit(networkPolicyBlocks);
      }
    }
  }

  /** Returns a read-only live view of the HTTP downloads (cloud, SoundCloud, slides). */
  public List<Transfer> getHttpTransfers() {
    return Collections.unmodifiableList(httpDownloads);
  }

  /** Pauses (as a user pause) every torrent that is seeding or complete. */
  public void stopSeedingTorrents() {
    for (BittorrentDownload d : bittorrentDownloadsList) {
      if (d.isSeeding() || d.isComplete()) {
        d.pause();
      }
    }
  }

  /**
   * Pauses every seeding or complete torrent because of the network policy, so that {@link
   * #resumePolicySuspendedSeeding()} can resume them later.
   */
  public void suspendSeedingTorrents() {
    for (BittorrentDownload d : bittorrentDownloadsList) {
      if ((d.isSeeding() || d.isComplete()) && d instanceof UIBittorrentDownload) {
        ((UIBittorrentDownload) d).pauseForPolicy();
      }
    }
  }

  /**
   * Pauses every torrent because of the network policy (VPN-only without VPN or mobile data
   * savings); only policy-paused ones are resumed by the {@code resumePolicySuspended*} methods.
   */
  public void suspendTorrentsForPolicy() {
    for (BittorrentDownload d : bittorrentDownloadsList) {
      if (d instanceof UIBittorrentDownload) {
        ((UIBittorrentDownload) d).pauseForPolicy();
      }
    }
  }

  /**
   * Resumes the incomplete torrents that were paused by the network policy; torrents the user
   * paused stay paused.
   */
  public void resumePolicySuspendedDownloads() {
    for (BittorrentDownload d : bittorrentDownloadsList) {
      if (!d.isComplete() && d instanceof UIBittorrentDownload) {
        ((UIBittorrentDownload) d).resumeFromPolicy();
      }
    }
  }

  /**
   * Resumes the complete torrents that were paused by the network policy, unless mobile data
   * savings or the VPN-only rule still forbids it, in which case nothing is resumed.
   */
  public void resumePolicySuspendedSeeding() {
    if (isMobileAndDataSavingsOn() || isBittorrentOnVpnOnlyAndNoVpn()) {
      return;
    }
    for (BittorrentDownload d : bittorrentDownloadsList) {
      if (d.isComplete() && d instanceof UIBittorrentDownload) {
        ((UIBittorrentDownload) d).resumeFromPolicy();
      }
    }
  }

  /**
   * Unregisters a transfer from the manager. It only forgets it; stopping the transfer and deleting
   * data is up to the caller.
   *
   * @param transfer the transfer to forget; null is ignored
   * @return true if it was found and removed
   */
  public boolean remove(Transfer transfer) {
    if (transfer instanceof BittorrentDownload) {
      synchronized (downloadsMapMonitor) {
        String infoHash = ((BittorrentDownload) transfer).getInfoHash();
        if (bittorrentDownloadsMap.get(infoHash) == transfer) {
          bittorrentDownloadsMap.remove(infoHash);
        }
      }
      boolean removed;
      synchronized (downloadsListMonitor) {
        removed = bittorrentDownloadsList.remove(transfer);
      }
      return removed;
    } else if (transfer != null) {
      return httpDownloads.remove(transfer);
    }
    return false;
  }

  /** Pauses every BitTorrent transfer. */
  public void pauseTorrents() {
    for (BittorrentDownload d : bittorrentDownloadsList) {
      d.pause();
    }
  }

  /**
   * Starts a torrent download from a URI without a custom title; see the four-argument overload.
   *
   * @param uri {@code file:}, {@code http(s):} or {@code magnet:} URI
   * @param fetcherListener if not null, receives the metadata instead of the download starting
   *     automatically
   * @return the transfer, or null/placeholder as described by the full overload
   */
  @SuppressWarnings("UnusedReturnValue")
  public BittorrentDownload downloadTorrent(String uri, TorrentFetcherListener fetcherListener) {
    return downloadTorrent(uri, fetcherListener, null);
  }

  /**
   * String uri, TorrentFetcherListener fetcherListener, String tempDownloadTitle) { Starts a
   * torrent download from a URI with a title to show while its metadata is fetched; see the
   * four-argument overload.
   *
   * @param uri {@code file:}, {@code http(s):} or {@code magnet:} URI
   * @param fetcherListener if not null, receives the metadata instead of the download starting
   *     automatically
   * @param tempDownloadTitle name shown until the real name is known; may be null
   * @return the transfer, or null/placeholder as described by the full overload
   */
  public BittorrentDownload downloadTorrent(
      String uri, TorrentFetcherListener fetcherListener, String tempDownloadTitle) {
    return downloadTorrent(uri, fetcherListener, tempDownloadTitle, null);
  }

  /**
   * String uri, TorrentFetcherListener fetcherListener, String tempDownloadTitle, byte[]
   * distributedSourcePeerPub) { Starts a torrent download from a URI. A {@code file:} URI without a
   * listener is handed straight to the engine; with a listener the file is read on the MISC handler
   * thread and passed to the listener. {@code http(s):} and {@code magnet:} URIs create a {@code
   * TorrentFetcherDownload} placeholder that fetches the metadata.
   *
   * @param uri {@code file:}, {@code http(s):} or {@code magnet:} URI; an over-encoded {@code
   *     urn%3Abtih%3A} is repaired
   * @param fetcherListener if not null, receives the fetched metadata instead of the download
   *     starting automatically
   * @param tempDownloadTitle name shown until the real name is known; may be null
   * @param distributedSourcePeerPub 32-byte public key of the distributed-search peer that provided
   *     the result, copied; may be null
   * @return the new transfer; an {@code InvalidBittorrentDownload} when VPN-only has no VPN, the
   *     URI is blank or its scheme is unsupported; null when the torrent is already being
   *     downloaded or, for the {@code file:} cases, no transfer object is created
   */
  public BittorrentDownload downloadTorrent(
      String uri,
      TorrentFetcherListener fetcherListener,
      String tempDownloadTitle,
      byte[] distributedSourcePeerPub) {
    if (isBittorrentOnVpnOnlyAndNoVpn()) {
      return new InvalidBittorrentDownload(R.string.cannot_start_engine_without_vpn, null);
    }

    if (uri == null || uri.trim().isEmpty()) {
      LOG.warn("downloadTorrent: no uri");
      return new InvalidBittorrentDownload(R.string.torrent_scheme_download_not_supported, null);
    }

    String url = uri.trim();
    try {
      if (url.contains("urn%3Abtih%3A")) {
        // fixes issue #129: over-encoded url coming from intent
        url = url.replace("urn%3Abtih%3A", "urn:btih:");
      }

      if (isAlreadyDownloadingTorrentByUri(url)) {
        return null;
      }

      Uri u = Uri.parse(url);
      String scheme = u.getScheme();
      if (scheme == null
          || (!scheme.equalsIgnoreCase("file")
              && !scheme.equalsIgnoreCase("http")
              && !scheme.equalsIgnoreCase("https")
              && !scheme.equalsIgnoreCase("magnet"))) {
        LOG.warn("Invalid URI scheme: " + u);
        return new InvalidBittorrentDownload(R.string.torrent_scheme_download_not_supported, null);
      }

      BittorrentDownload download = null;

      if (fetcherListener == null) {
        if (scheme.equalsIgnoreCase("file")) {
          BTEngine.getInstance()
              .download(new File(Objects.requireNonNull(u.getPath())), null, null);
        } else {
          download =
              new TorrentFetcherDownload(
                  this,
                  new TorrentUrlInfo(u.toString(), tempDownloadTitle, distributedSourcePeerPub));
          registerBittorrentDownload(download);
        }
      } else {
        if (scheme != null && scheme.equalsIgnoreCase("file")) {
          // download an existing transfer from a .torrent in My Files (partial download)
          // See com.frostwire.android.gui.adapters.menu.OpenMenuAction::onClick()
          SystemUtils.postToHandler(
              SystemUtils.HandlerThreadName.MISC,
              () -> {
                try {
                  byte[] data =
                      FileUtils.readFileToByteArray(new File(Objects.requireNonNull(u.getPath())));
                  fetcherListener.onTorrentInfoFetched(
                      data, null, new Random(System.currentTimeMillis()).nextLong());
                } catch (Throwable e) {
                  LOG.warn("Error reading torrent file", e);
                }
              });
        } else if (scheme != null
            && (scheme.equalsIgnoreCase("http")
                || scheme.equalsIgnoreCase("https")
                || scheme.equalsIgnoreCase("magnet"))) {
          // this executes the listener method when it fetches the bytes.
          download =
              new TorrentFetcherDownload(
                  this,
                  new TorrentUrlInfo(u.toString(), tempDownloadTitle, distributedSourcePeerPub),
                  fetcherListener);
          registerBittorrentDownload(download);
          incrementStartedTransfers();
          return download;
        }
        return null;
      }

      incrementStartedTransfers();
      return download;
    } catch (Throwable e) {
      LOG.warn("Error creating download from uri: " + url, e);
      return new InvalidBittorrentDownload(R.string.torrent_scheme_download_not_supported, null);
    }
  }

  /** Adds the transfer to the list the UI shows and indexes it by its info hash. */
  void registerBittorrentDownload(BittorrentDownload download) {
    synchronized (downloadsListMonitor) {
      bittorrentDownloadsList.add(download);
    }
    synchronized (downloadsMapMonitor) {
      bittorrentDownloadsMap.put(download.getInfoHash(), download);
    }
  }

  private static BittorrentDownload createBittorrentDownload(
      TransferManager manager, TorrentSearchResult sr) {
    if (sr instanceof TorrentCrawledSearchResult) {
      TorrentCrawledSearchResult torrentCrawledSearchResult = (TorrentCrawledSearchResult) sr;
      BTEngine.getInstance()
          .download(torrentCrawledSearchResult, null, manager.isDeleteStartedTorrentEnabled());
    } else if (sr.getTorrentUrl() != null) {
      return new TorrentFetcherDownload(manager, new TorrentSearchResultInfo(sr));
    }

    return null;
  }

  private BittorrentDownload newBittorrentDownload(TorrentSearchResult sr) {
    try {
      String existingHash = sr.getHash();
      if (existingHash != null && !existingHash.isEmpty()) {
        BittorrentDownload existing = getBittorrentDownload(existingHash.toLowerCase());
        if (existing == null) {
          existing = getBittorrentDownload(existingHash);
        }
        if (existing != null) {
          return existing;
        }
      }
      if (sr.getTorrentUrl() != null && isAlreadyDownloadingTorrentByUri(sr.getTorrentUrl())) {
        for (BittorrentDownload d : bittorrentDownloadsList) {
          if (d instanceof TorrentFetcherDownload
              && sr.getTorrentUrl().equals(((TorrentFetcherDownload) d).getTorrentUri())) {
            return d;
          }
        }
        return null;
      }
      BittorrentDownload bittorrentDownload = createBittorrentDownload(this, sr);
      if (bittorrentDownload != null) {
        registerBittorrentDownload(bittorrentDownload);
      }
      return bittorrentDownload;
    } catch (Throwable e) {
      LOG.warn("Error creating download from search result: " + sr);
      return new InvalidBittorrentDownload(R.string.empty_string, sr);
    }
  }

  private HttpDownload newHttpDownload(HttpSlideSearchResult sr) {
    HttpDownload download = new UIHttpDownload(this, sr.slide());

    httpDownloads.add(download);
    download.start();

    return download;
  }

  private Transfer newSoundcloudDownload(SoundcloudSearchResult sr) {
    SoundcloudDownload download = new UISoundcloudDownload(this, sr);

    httpDownloads.add(download);
    download.start();

    return download;
  }

  private Transfer newHttpDownload(HttpSearchResult sr) {
    HttpDownload download = new UIHttpDownload(this, sr);

    httpDownloads.add(download);
    download.start();

    return download;
  }

  private Transfer newHttpDownload(com.frostwire.search.CompositeFileSearchResult sr) {
    HttpDownload download = new UIHttpDownload(this, sr);

    httpDownloads.add(download);
    download.start();

    return download;
  }

  /**
   * Returns true if the transfer is a BitTorrent one: a {@code UIBittorrentDownload} or a
   * metadata-fetching {@code TorrentFetcherDownload}.
   *
   * @param transfer the transfer to test
   */
  public boolean isBittorrentDownload(Transfer transfer) {
    return transfer instanceof UIBittorrentDownload || transfer instanceof TorrentFetcherDownload;
  }

  /**
   * Returns true when the device is on mobile data and the "use Wi-Fi only" preference is enabled,
   * which blocks downloads.
   */
  public boolean isMobileAndDataSavingsOn() {
    return NetworkManager.instance().isDataMobileUp()
        && ConfigurationManager.instance().getBoolean(Constants.PREF_KEY_NETWORK_USE_WIFI_ONLY);
  }

  /**
   * Returns true if the result is a torrent result and mobile data savings blocks it.
   *
   * @param sr the result to test
   */
  public boolean isBittorrentSearchResultAndMobileDataSavingsOn(SearchResult sr) {
    return sr instanceof TorrentSearchResult && isMobileAndDataSavingsOn();
  }

  /**
   * Returns true if the result is a torrent result and the BitTorrent-on-VPN-only preference is on
   * without a VPN.
   *
   * @param sr the result to test
   */
  public boolean isBittorrentSearchResultAndVpnRequired(SearchResult sr) {
    return sr instanceof TorrentSearchResult && isBittorrentOnVpnOnlyAndNoVpn();
  }

  /**
   * Returns true if the "BitTorrent only on VPN" preference is enabled while neither a tunnel nor a
   * VPN connection is up, so BitTorrent must not run.
   */
  public boolean isBittorrentOnVpnOnlyAndNoVpn() {
    NetworkManager networkManager = NetworkManager.instance();
    return ConfigurationManager.instance()
            .getBoolean(Constants.PREF_KEY_NETWORK_BITTORRENT_ON_VPN_ONLY)
        && !networkManager.isTunnelUp()
        && !networkManager.isVpnConnected();
  }

  /**
   * Returns true if the transfer is a BitTorrent one and mobile data savings is on.
   *
   * @param transfer the transfer to test
   */
  public boolean isBittorrentDownloadAndMobileDataSavingsOn(Transfer transfer) {
    return isBittorrentDownload(transfer) && isMobileAndDataSavingsOn();
  }

  /**
   * Despite its name, returns exactly what {@link #isBittorrentDownloadAndMobileDataSavingsOn}
   * returns: true if the transfer is a BitTorrent one and mobile data savings is on.
   *
   * @param transfer the transfer to test
   */
  public boolean isBittorrentDownloadAndMobileDataSavingsOff(Transfer transfer) {
    return isBittorrentDownload(transfer) && isMobileAndDataSavingsOn();
  }

  /**
   * Returns true if the engine is stopped, stopping or disconnected, so BitTorrent is not usable.
   */
  public boolean isBittorrentDisconnected() {
    return Engine.instance().isStopped()
        || Engine.instance().isStopping()
        || Engine.instance().isDisconnected();
  }

  /**
   * Returns the "delete started torrent files" preference: whether the {@code .torrent} files
   * should be deleted once their download has started.
   */
  public boolean isDeleteStartedTorrentEnabled() {
    return ConfigurationManager.instance()
        .getBoolean(Constants.PREF_KEY_TORRENT_DELETE_STARTED_TORRENT_FILES);
  }

  /**
   * Tells whether a paused torrent may be resumed now. A finished (seeding) torrent is resumable
   * only if seeding of finished torrents is enabled and, when seeding is Wi-Fi only, Wi-Fi is up;
   * any other torrent is resumable when it is paused.
   *
   * @param bt the torrent to test
   * @return true if resuming it is allowed and it is currently paused
   */
  @SuppressWarnings("BooleanMethodIsAlwaysInverted")
  public static boolean isResumable(BittorrentDownload bt) {
    // torrents that are finished because seeding is
    // not enabled, are actually paused
    if (bt.isFinished()) {
      ConfigurationManager CM = ConfigurationManager.instance();
      if (!CM.isSeedFinishedTorrents()) {
        // this implies !isSeedingEnabledOnlyForWifi
        return false;
      }
      boolean isSeedingEnabledOnlyForWifi = CM.isSeedingEnabledOnlyForWifi();
      // TODO: find a better way to express relationship with isSeedingEnabled
      if (isSeedingEnabledOnlyForWifi && !NetworkManager.instance().isDataWIFIUp()) {
        return false;
      }
    }

    return bt.isPaused();
  }

  /**
   * Resumes the paused, unfinished torrents that {@link #isResumable} allows, unless mobile data
   * savings or the VPN-only rule blocks BitTorrent.
   */
  public void resumeResumableTransfers() {
    List<Transfer> transfers = getTransfers();

    if (!isMobileAndDataSavingsOn() && !isBittorrentOnVpnOnlyAndNoVpn()) {
      for (Transfer t : transfers) {
        if (t instanceof BittorrentDownload) {
          BittorrentDownload bt = (BittorrentDownload) t;

          if (!isResumable(bt)) {
            continue;
          }

          if (bt.isPaused() && !bt.isFinished()) {
            bt.resume();
          }
        }
      }
    }
  }

  /**
   * Resumes finished torrents so they seed again when {@link #isResumable} allows it, unless mobile
   * data savings or the VPN-only rule blocks BitTorrent.
   */
  public void seedFinishedTransfers() {
    List<Transfer> transfers = getTransfers();

    if (!isMobileAndDataSavingsOn() && !isBittorrentOnVpnOnlyAndNoVpn()) {
      for (Transfer t : transfers) {
        if (t instanceof BittorrentDownload) {
          BittorrentDownload bt = (BittorrentDownload) t;

          if (!isResumable(bt)) {
            continue;
          }

          if (bt.isFinished()) {
            bt.resume();
          }
        }
      }
    }
  }

  /** Returns true if any HTTP download is actively downloading. */
  public boolean isHttpDownloadInProgress() {
    for (Transfer httpDownload : httpDownloads) {
      if (httpDownload.isDownloading()) {
        return true;
      }
    }
    return false;
  }

  /** Stops all HttpDownloads (Cloud and Wi-Fi) */
  public void stopHttpTransfers() {
    List<Transfer> transfers = new ArrayList<>(httpDownloads);
    for (Transfer t : transfers) {
      if (t != null && !t.isComplete() && t.isDownloading()) {
        t.remove(false);
      }
    }
  }

  /** Counts one more transfer started in this session. */
  public void incrementStartedTransfers() {
    ++startedTransfers;
  }

  /** Resets the started transfers counter to 0. */
  public void resetStartedTransfers() {
    startedTransfers = 0;
  }

  /** Returns the number of transfers started since the counter was last reset. */
  public int startedTransfers() {
    return startedTransfers;
  }

  /**
   * Returns the UI wrapper for an engine torrent, creating and registering it if it does not exist
   * yet. Calls into libtorrent, so not for the main thread.
   *
   * @param torrentHandle the torrent's handle; null or invalid yields null
   * @return the existing or new transfer, or null for a null or invalid handle
   */
  public BittorrentDownload ensureUiDownload(TorrentHandle torrentHandle) {
    if (torrentHandle == null || !torrentHandle.isValid()) {
      return null;
    }
    String hash = torrentHandle.infoHash().toHex();
    BittorrentDownload existing = getBittorrentDownload(hash);
    if (existing != null) {
      return existing;
    }
    UIBittorrentDownload ui =
        new UIBittorrentDownload(this, new BTDownload(BTEngine.getInstance(), torrentHandle));
    synchronized (downloadsListMonitor) {
      if (!bittorrentDownloadsList.contains(ui)) {
        bittorrentDownloadsList.add(ui);
      }
    }
    synchronized (downloadsMapMonitor) {
      bittorrentDownloadsMap.put(hash, ui);
    }
    LOG.info("ensureUiDownload: " + ui.getDisplayName() + " hash=" + hash);
    return ui;
  }

  /**
   * Replaces the registered wrapper of a torrent (found by info hash) with a freshly built one, or
   * adds it if none exists. Builds the wrapper outside the locks because its constructor calls
   * libtorrent; do not call it on the main thread.
   *
   * @param torrentHandle the handle of the torrent whose wrapper is rebuilt
   */
  public void updateUIBittorrentDownload(TorrentHandle torrentHandle) {
    String infoHashString = torrentHandle.infoHash().toHex();
    // Built outside the lock: the constructor calls into libtorrent.
    UIBittorrentDownload uiBtDownload =
        new UIBittorrentDownload(this, new BTDownload(BTEngine.getInstance(), torrentHandle));
    // Find and replace under one lock, so a removal in between can't shift the index.
    synchronized (downloadsListMonitor) {
      int index = 0;
      for (BittorrentDownload bittorrentDownload : bittorrentDownloadsList) {
        if (infoHashString.equals(bittorrentDownload.getInfoHash())) {
          break;
        }
        index++;
      }
      if (index >= bittorrentDownloadsList.size()) {
        bittorrentDownloadsList.add(uiBtDownload);
      } else {
        bittorrentDownloadsList.set(index, uiBtDownload);
      }
    }
    synchronized (downloadsMapMonitor) {
      bittorrentDownloadsMap.remove(infoHashString);
      bittorrentDownloadsMap.put(infoHashString, uiBtDownload);
    }
  }

  static long getCurrentMountAvailableBytes() {
    StatFs stat = new StatFs(ConfigurationManager.instance().getStoragePath());
    return (stat.getBlockSizeLong() * stat.getAvailableBlocksLong());
  }

  private void registerPreferencesChangeListener() {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.CONFIG_MANAGER,
          () ->
              ConfigurationManager.instance()
                  .registerOnPreferenceChange(onPreferenceChangeListener));
    } else {
      ConfigurationManager.instance().registerOnPreferenceChange(onPreferenceChangeListener);
    }
  }

  private void unregisterPreferencesChangeListener() {
    if (SystemUtils.isUIThread()) {
      postToHandler(
          SystemUtils.HandlerThreadName.CONFIG_MANAGER,
          () ->
              ConfigurationManager.instance()
                  .unregisterOnPreferenceChange(onPreferenceChangeListener));

    } else {
      ConfigurationManager.instance().unregisterOnPreferenceChange(onPreferenceChangeListener);
    }
  }

  private void onPreferenceChanged(String key) {
    // LOG.info("onPreferenceChanged(key="+key+")");
    if (DailyDataLimit.isSettingKey(key)) {
      // its next check applies the change: starts counting, lifts or reaches the limit
      DailyDataLimit.instance().start();
      return;
    }
    if (Constants.PREF_KEY_NETWORK_DAILY_DATA_USED_BYTES.equals(key)
        || Constants.PREF_KEY_NETWORK_DAILY_DATA_USED_DAY.equals(key)) {
      return; // the limit's own count, saved every half minute: nothing for the engine
    }
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.CONFIG_MANAGER,
        () -> {
          if (MainApplication.hasBTEngineInitializationFailure()) {
            LOG.warn(
                "Skipping torrent preference change because BTEngine initialization already failed");
            return;
          }

          final BTEngine e;
          try {
            e = BTEngine.getInstance();
          } catch (Throwable t) {
            MainApplication.recordBTEngineInitializationFailure(t);
            LOG.warn("Skipping torrent preference change because BTEngine is unavailable", t);
            return;
          }

          ConfigurationManager CM = ConfigurationManager.instance();
          switch (key) {
            case Constants.PREF_KEY_TORRENT_MAX_DOWNLOAD_SPEED:
              e.downloadRateLimit((int) CM.getLong(key));
              break;
            case Constants.PREF_KEY_TORRENT_MAX_UPLOAD_SPEED:
              e.uploadRateLimit((int) CM.getLong(key));
              break;
            case Constants.PREF_KEY_TORRENT_MAX_DOWNLOADS:
              e.maxActiveDownloads((int) CM.getLong(key));
              break;
            case Constants.PREF_KEY_TORRENT_MAX_UPLOADS:
              e.maxActiveSeeds((int) CM.getLong(key));
              break;
            case Constants.PREF_KEY_TORRENT_MAX_TOTAL_CONNECTIONS:
              e.maxConnections((int) CM.getLong(key));
              break;
            case Constants.PREF_KEY_TORRENT_MAX_PEERS:
              e.maxPeers((int) CM.getLong(key));
              break;
          }
        });
  }

  private void loadTorrentsTask(int retryCount) {
    if (retryCount == 0
        && ConfigurationManager.instance()
            .getBoolean(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_ENABLED)) {
      // before the restore, so restored torrents see a limit that today's count already reached;
      // it counts HTTP downloads too, so it starts even if BitTorrent can't
      DailyDataLimit.instance().start();
    }
    if (MainApplication.hasBTEngineInitializationFailure()) {
      LOG.warn("Skipping torrent restore because BTEngine initialization already failed");
      return;
    }
    final BTEngine btEngine;
    try {
      btEngine = BTEngine.getInstance();
      if (!Engine.instance().isStarted() || btEngine.swig() == null) {
        if (retryCount >= LOAD_TORRENTS_MAX_RETRIES) {
          LOG.warn(
              "Timed out waiting for engine startup/session before restoring previous-session torrents (retries="
                  + retryCount
                  + ")");
          return;
        }
        SystemUtils.postToHandlerDelayed(
            SystemUtils.HandlerThreadName.DOWNLOADER,
            () -> loadTorrentsTask(retryCount + 1),
            LOAD_TORRENTS_RETRY_DELAY_MS);
        return;
      }
    } catch (Throwable t) {
      MainApplication.recordBTEngineInitializationFailure(t);
      LOG.warn("Skipping torrent restore because BTEngine is unavailable", t);
      return;
    }
    if (!sessionTorrentsRestored.compareAndSet(false, true)) {
      LOG.info("Previous-session torrents already restored");
      return;
    }
    LOG.info("Restoring previous-session torrents");
    dropTorrentsNotInSession();

    UIBittorrentDownload.SEQUENTIAL_DOWNLOADS =
        ConfigurationManager.instance()
            .getBoolean(Constants.PREF_KEY_TORRENT_SEQUENTIAL_TRANSFERS_ENABLED);

    try {
      // Chain, do not setListener — preserves SharedTorrentIndexer and other
      // relay listeners installed by AndroidRelayStack.
      BTEngineListenerChain.install(btEngine, engineListener);
      btEngine.restoreDownloads();
      listTorrentsInSession(btEngine);
      if (isBittorrentOnVpnOnlyAndNoVpn()) {
        suspendTorrentsForPolicy();
        LOG.info("VPN guard enabled without VPN. Paused restored torrents.");
      }
    } catch (Throwable t) {
      sessionTorrentsRestored.set(false);
      MainApplication.recordBTEngineInitializationFailure(t);
      LOG.warn("Could not restore previous-session torrents", t);
    }
  }

  /**
   * Forgets the rows of torrents that are gone with an earlier session. Disconnecting only pauses
   * the session, so after it the torrents are still there and their rows stay, as do the rows that
   * are no torrent of the session yet (fetching a magnet link or a .torrent, or failed).
   */
  private void dropTorrentsNotInSession() {
    Set<BittorrentDownload> gone = Collections.newSetFromMap(new IdentityHashMap<>());
    for (BittorrentDownload d : bittorrentDownloadsList) {
      if (d instanceof UIBittorrentDownload && !isInSession((UIBittorrentDownload) d)) {
        gone.add(d);
      }
    }
    synchronized (downloadsListMonitor) {
      bittorrentDownloadsList.removeIf(gone::contains);
    }
    synchronized (downloadsMapMonitor) {
      bittorrentDownloadsMap.values().removeIf(gone::contains);
    }
  }

  private static boolean isInSession(UIBittorrentDownload d) {
    try {
      TorrentHandle th = d.getDl().getTorrentHandle();
      return th != null && th.isValid() && th.inSession();
    } catch (Throwable t) {
      return false;
    }
  }

  /**
   * Lists the torrents the session already has. libtorrent announces a torrent only when it is
   * added, so those that stayed in a paused session are never announced again.
   */
  private void listTorrentsInSession(BTEngine btEngine) {
    for (TorrentHandle th : btEngine.getTorrentHandles()) {
      try {
        BTDownload dl = btEngine.downloadOf(th);
        if (dl.getInfoHash() != null) {
          addOrUpdateUiDownload(dl);
        }
      } catch (Throwable t) {
        LOG.warn("Could not list a torrent that is in the session", t);
      }
    }
  }
}
