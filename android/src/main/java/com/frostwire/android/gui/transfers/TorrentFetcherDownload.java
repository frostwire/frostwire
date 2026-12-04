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

package com.frostwire.android.gui.transfers;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.jlibtorrent.FileStorage;
import com.frostwire.jlibtorrent.TcpEndpoint;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.swig.torrent_flags_t;
import com.frostwire.search.LibTorrentMagnetDownloader;
import com.frostwire.search.relay.MeshTorrentMetadataFetcher;
import com.frostwire.transfers.BittorrentDownload;
import com.frostwire.transfers.TransferItem;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.Logger;
import java.io.File;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Random;

/**
 * Placeholder transfer while torrent metadata is obtained.
 *
 * <p>For mesh magnets, try IceBridge TORRENT_FETCH first (cellular/NAT), then fall back to a direct
 * magnet add. IceBridge must already be up — search and {@code MainActivity} resume restart it if a
 * stale process killed the stack.
 *
 * @author gubatron
 * @author aldenml
 */
public class TorrentFetcherDownload implements BittorrentDownload {

  private static final Logger LOG = Logger.getLogger(TorrentFetcherDownload.class);

  private static final java.util.concurrent.ThreadPoolExecutor FETCHERS =
      new java.util.concurrent.ThreadPoolExecutor(
          1,
          1,
          0L,
          java.util.concurrent.TimeUnit.MILLISECONDS,
          new java.util.concurrent.ArrayBlockingQueue<>(64),
          runnable -> new Thread(runnable, "TorrentFetcher"));

  private final TransferManager manager;
  private final TorrentDownloadInfo info;
  private final String selectedHash;
  private final Date created;
  private final TorrentFetcherListener fetcherListener;

  /**
   * Random identifier of this fetch, passed to the {@code TorrentFetcherListener} so it can tell
   * which fetcher produced the metadata.
   */
  public final long tokenId;

  private volatile TransferState state;
  private final DownloadStartGate startGate = new DownloadStartGate();
  private final java.util.concurrent.FutureTask<Void> fetchTask;

  TorrentFetcherDownload(TransferManager manager, TorrentDownloadInfo info) {
    this(manager, info, null);
  }

  /**
   * Creates the placeholder and queues the metadata fetch on a shared single-thread executor
   * ({@code TorrentFetcher} thread, queue of 64). If the queue is full the placeholder goes
   * straight to the {@code ERROR} state. Does not block.
   *
   * @param manager the transfer manager that owns this placeholder
   * @param info describes the torrent (URL, hash, name) to fetch
   * @param listener if not null, receives the fetched metadata instead of this class starting the
   *     download itself
   */
  public TorrentFetcherDownload(
      TransferManager manager, TorrentDownloadInfo info, TorrentFetcherListener listener) {
    this(manager, info, listener, FETCHERS);
  }

  TorrentFetcherDownload(
      TransferManager manager,
      TorrentDownloadInfo info,
      TorrentFetcherListener listener,
      java.util.concurrent.Executor executor) {
    this.manager = manager;
    this.info = info;
    this.selectedHash = info.getHash();
    this.created = new Date();
    this.fetcherListener = listener;
    this.tokenId = new Random(System.currentTimeMillis()).nextLong();
    state = TransferState.DOWNLOADING_TORRENT;

    fetchTask = new java.util.concurrent.FutureTask<>(new FetcherRunnable(), null);
    try {
      executor.execute(fetchTask);
    } catch (java.util.concurrent.RejectedExecutionException full) {
      startGate.cancel();
      fetchTask.cancel(false);
      state = TransferState.ERROR;
      LOG.warn("Torrent metadata fetch queue is full", full);
    }
  }

  String getTorrentUri() {
    return info.getTorrentUrl();
  }

  /**
   * Returns the name from the torrent info; it may be derived from the URL or be null if the source
   * has none.
   */
  public String getDisplayName() {
    return info.getDisplayName();
  }

  /** Returns the description of the torrent being fetched, used for example to retry the fetch. */
  public TorrentDownloadInfo getTorrentDownloadInfo() {
    return info;
  }

  /**
   * Returns the listener given at construction, or null when this class starts the download itself.
   */
  public TorrentFetcherListener getTorrentFetcherListener() {
    return fetcherListener;
  }

  @Override
  public TransferState getState() {
    return state;
  }

  /** Returns 0: a metadata fetch has no measurable progress. */
  public int getProgress() {
    return 0;
  }

  /** Returns the size in bytes announced by the torrent info, or -1 when unknown. */
  public long getSize() {
    return info.getSize();
  }

  @Override
  public Date getCreated() {
    return created;
  }

  /** Returns an empty list: the files are unknown until the metadata arrives. */
  public List<TransferItem> getItems() {
    return Collections.emptyList();
  }

  /** Returns null: there is no save location until the real download starts. */
  public File getSavePath() {
    return null;
  }

  @Override
  public File getContentSavePath() {
    return null;
  }

  /** Returns 0, no payload data is transferred while fetching metadata. */
  public long getBytesReceived() {
    return 0;
  }

  /** Returns 0, no payload data is transferred while fetching metadata. */
  public long getBytesSent() {
    return 0;
  }

  /** Returns 0, no payload data is transferred while fetching metadata. */
  public long getDownloadSpeed() {
    return 0;
  }

  /** Returns 0, no payload data is transferred while fetching metadata. */
  public long getUploadSpeed() {
    return 0;
  }

  /** Returns 0: there is no estimate for a metadata fetch. */
  public long getETA() {
    return 0;
  }

  /**
   * Returns the info hash from the torrent info (40 hex characters) or null when it could not be
   * determined.
   */
  public String getInfoHash() {
    return info.getHash();
  }

  @Override
  public int getConnectedPeers() {
    return 0;
  }

  @Override
  public int getTotalPeers() {
    return 0;
  }

  @Override
  public int getConnectedSeeds() {
    return 0;
  }

  @Override
  public int getTotalSeeds() {
    return 0;
  }

  @Override
  public String magnetUri() {
    return info.makeMagnetUri();
  }

  /** Returns an empty string; peer counts are not tracked for a placeholder. */
  public String getPeers() {
    return "";
  }

  /** Returns an empty string; seed counts are not tracked for a placeholder. */
  public String getSeeds() {
    return "";
  }

  /**
   * Returns false: a placeholder is never complete; it is replaced by the real download or removed.
   */
  public boolean isComplete() {
    return false;
  }

  @Override
  public boolean isDownloading() {
    return true;
  }

  @Override
  public boolean isSeeding() {
    return false;
  }

  @Override
  public boolean isPaused() {
    return false;
  }

  @Override
  public boolean isFinished() {
    return false;
  }

  @Override
  public void remove(boolean deleteData) {
    if (startGate.cancel()) {
      fetchTask.cancel(true);
      FETCHERS.remove(fetchTask);
    }
    state = TransferState.CANCELED;
    manager.remove(this);
  }

  @Override
  public void remove(boolean deleteTorrent, boolean deleteData) {
    remove(deleteData);
  }

  @Override
  public String getPredominantFileExtension() {
    return "torrent";
  }

  /** Does nothing; a metadata fetch cannot be paused. */
  public void pause() {}

  /** Does nothing; a metadata fetch cannot be paused or resumed. */
  public void resume() {}

  @Override
  public String getName() {
    if (info.getDisplayName() == null || info.getDisplayName().isEmpty()) {
      return info.getDetailsUrl();
    }
    return info.getDisplayName();
  }

  @Override
  public boolean equals(Object o) {
    if (!(o instanceof TorrentFetcherDownload)) {
      return false;
    }

    String u1 = info.getTorrentUrl();
    String u2 = ((TorrentFetcherDownload) o).info.getTorrentUrl();

    return u1.equalsIgnoreCase(u2);
  }

  @Override
  public int hashCode() {
    // equals compares the URLs with equalsIgnoreCase: fold each char the same way.
    String url = info.getTorrentUrl();
    if (url == null) {
      return 0;
    }
    int h = 0;
    for (int i = 0; i < url.length(); i++) {
      h = 31 * h + Character.toLowerCase(Character.toUpperCase(url.charAt(i)));
    }
    return h;
  }

  @Override
  public File previewFile() {
    return null;
  }

  private boolean downloadTorrent(final byte[] data, final List<TcpEndpoint> peers) {
    try {
      if (!matchesSelectedHash(data)) {
        LOG.warn("Torrent metadata does not match the selected hash");
        return false;
      }
      TorrentInfo ti = TorrentInfo.bdecode(data);
      boolean[] selection = null;
      if (info.getRelativePath() != null) {
        selection = calculateSelection(ti, info.getRelativePath());
      }

      if (!startGate.tryStart()) {
        return false;
      }
      BTEngine.getInstance()
          .download(
              ti,
              null,
              selection,
              peers,
              TransferManager.instance().isDeleteStartedTorrentEnabled(),
              info.getDistributedSourcePeerPub());
      return true;
    } catch (Throwable e) {
      LOG.error("Error downloading torrent", e);
      return false;
    }
  }

  private boolean matchesSelectedHash(byte[] data) {
    return selectedHash == null
        || selectedHash.isEmpty()
        || MeshTorrentMetadataFetcher.matchesInfoHash(
            data, com.frostwire.util.Hex.decode(selectedHash));
  }

  private boolean[] calculateSelection(TorrentInfo ti, String path) {
    boolean[] selection = new boolean[ti.numFiles()];

    FileStorage fs = ti.files();
    for (int i = 0; i < selection.length; i++) {
      String filePath = fs.filePath(i);
      if (path.endsWith(filePath) || filePath.endsWith(path)) {
        selection[i] = true;
      }
    }

    return selection;
  }

  /**
   * TORRENT_FETCH (Protocol #3 METADATA) over the IceBridge mesh: ask the holder whose pub rides
   * the magnet as {@code x.hp} for the full .torrent bytes. Returns null (fast) when the magnet
   * carries no holder, the relay wiring is not up, or the holder cannot answer.
   */
  private byte[] fetchMeshTorrentMetadata(String magnetUri) {
    try {
      byte[] holderPub = LibTorrentMagnetDownloader.parseHolderPub(magnetUri);
      com.frostwire.search.relay.RelaySearchWiring wiring =
          com.frostwire.android.gui.AndroidSearchEngines.distributed();
      if (holderPub == null || wiring.searchTransport() == null || wiring.identity() == null) {
        return null;
      }
      String hash = selectedHash;
      if (hash == null || hash.length() != 40) {
        return null;
      }
      return MeshTorrentMetadataFetcher.fetch(
          wiring.searchTransport(),
          wiring.identity(),
          holderPub,
          com.frostwire.util.Hex.decode(hash),
          MeshTorrentMetadataFetcher.DEFAULT_TIMEOUT_SEC * 1000L);
    } catch (Throwable t) {
      LOG.warn("Mesh torrent metadata fetch failed", t);
      return null;
    }
  }

  private class FetcherRunnable implements Runnable {

    @Override
    public void run() {
      if (state == TransferState.CANCELED) {
        return;
      }

      try {
        byte[] data;
        String uri = info.getTorrentUrl();
        String referrer = info.getReferrerUrl();
        if (uri.startsWith("magnet:") && fetcherListener == null) {
          // NAT-proof metadata path first: fetch the full .torrent
          // (piece layers included) from the holder over IceBridge.
          // Falls back to the direct magnet add on timeout/miss.
          byte[] meshMetadata = fetchMeshTorrentMetadata(uri);
          if (state == TransferState.CANCELED) {
            return;
          }
          if (meshMetadata != null) {
            LOG.info("Torrent metadata fetched over IceBridge mesh, starting transfer");
            if (downloadTorrent(meshMetadata, LibTorrentMagnetDownloader.parsePeers(uri))) {
              remove(false);
            } else if (state != TransferState.CANCELED) {
              state = TransferState.ERROR;
            }
            return;
          }
          // A hybrid/v2 magnet cannot always be reconstructed as .torrent bytes:
          // BEP 9 metadata does not include the top-level piece-layer dictionary.
          // Add it directly so libtorrent keeps x.pe peers and fetches piece layers.
          LOG.info("Starting x.pe magnet directly in BTEngine");
          if (startGate.tryStart()) {
            BTEngine.getInstance()
                .download(uri, null, new torrent_flags_t(), info.getDistributedSourcePeerPub());
          }
          remove(false);
          return;
        }
        if (uri.startsWith("http")) {
          // use our http client, since we can handle referer
          data =
              HttpClientFactory.getInstance(HttpClientFactory.HttpContext.DOWNLOAD)
                  .getBytes(uri, 30000, referrer);
        } else {
          // use bittorrent engine, since it can handle dht and pex
          data = new LibTorrentMagnetDownloader().download(uri, 30);
        }

        if (state == TransferState.CANCELED) {
          return;
        }

        if (data != null) {
          // Don't download the torrent yourself, there's a listener waiting
          // for the .torrent, and it's up to this listener to start the transfer.
          if (fetcherListener != null) {
            if (matchesSelectedHash(data) && startGate.tryStart()) {
              fetcherListener.onTorrentInfoFetched(data, uri, tokenId);
            } else if (state != TransferState.CANCELED) {
              LOG.warn("Torrent metadata does not match the selected hash or cannot start");
              state = TransferState.ERROR;
            }
            return;
          }

          // Re-inject x.pe peers after the temporary metadata torrent is removed.
          // Keep failed placeholders visible rather than removing them as if start succeeded.
          if (downloadTorrent(data, LibTorrentMagnetDownloader.parsePeers(uri))) {
            remove(false);
          } else if (state != TransferState.CANCELED) {
            state = TransferState.ERROR;
          }
        } else {
          if (state != TransferState.CANCELED) state = TransferState.ERROR;
        }
      } catch (Throwable e) {
        if (state != TransferState.CANCELED) state = TransferState.ERROR;
        LOG.error("Error downloading torrent from uri", e);
      }
    }
  }
}
