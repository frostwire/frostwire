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

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.CopyrightLicenseBroker;
import com.frostwire.bittorrent.PaymentOptions;
import com.frostwire.bittorrent.TorrentNetworkMode;
import com.frostwire.gui.tabs.TransfersTab;
import com.frostwire.jlibtorrent.FileStorage;
import com.frostwire.jlibtorrent.TcpEndpoint;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.search.LibTorrentMagnetDownloader;
import com.frostwire.search.PerformersHelper;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.Logger;
import com.frostwire.util.UrlUtils;
import com.frostwire.util.UserAgentGenerator;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.VPNDropGuard;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.io.File;
import java.util.Date;
import java.util.List;

/**
 * A placeholder row for a {@code .torrent} URL or magnet link whose metadata is still being
 * fetched. Creating it starts a daemon thread that downloads the {@code .torrent} bytes (over HTTP,
 * the IceBridge mesh or the magnet's DHT metadata) and then hands the torrent to the libtorrent
 * engine, asking the user to pick files first when the download is partial. It never reports
 * progress and cannot be paused; removing it only marks it canceled.
 *
 * @author gubatron
 * @author aldenml
 */
public class TorrentFetcherDownload implements BTDownload {
  private static final Logger LOG = Logger.getLogger(TorrentFetcherDownload.class);
  private final String uri;
  private final String referer;
  private final String cookie;
  private final String displayName;
  private final boolean partial;
  private final String relativePath;
  private final String hash;
  private final byte[] distributedSourcePeerPub;
  private final Date dateCreated;
  private TransferState state;

  private TorrentFetcherDownload(
      String uri,
      String referrer,
      String cookie,
      String displayName,
      boolean partial,
      String relativePath,
      byte[] distributedSourcePeerPub) {
    this.uri = uri;
    if (uri.startsWith("magnet")) {
      hash = PerformersHelper.parseInfoHash(uri);
    } else {
      hash = "";
    }
    this.referer = referrer;
    this.cookie = cookie;
    this.displayName = displayName;
    this.partial = partial;
    this.distributedSourcePeerPub =
        distributedSourcePeerPub == null ? null : distributedSourcePeerPub.clone();
    if (!partial) {
      this.relativePath = relativePath;
    } else {
      this.relativePath = null;
    }
    this.dateCreated = new Date();
    state = TransferState.DOWNLOADING_TORRENT;
    Thread t = new Thread(new FetcherRunnable(), "Torrent-Fetcher - " + uri);
    t.setDaemon(true);
    t.start();
  }

  /**
   * Starts fetching a torrent or magnet and, when {@code relativePath} is given, downloads only the
   * file that path selects.
   *
   * @param uri an {@code http(s)} URL of a {@code .torrent} file, or a {@code magnet:} link
   * @param referrer value for the HTTP Referer header, may be null
   * @param displayName name shown in the Transfers table while fetching
   * @param partial true to show the file picker before adding the torrent
   * @param relativePath path of the single file to download, matched as a suffix of the torrent's
   *     file paths; ignored when {@code partial} is true; null for all files
   */
  public TorrentFetcherDownload(
      String uri, String referrer, String displayName, boolean partial, String relativePath) {
    this(uri, referrer, displayName, partial, relativePath, null);
  }

  /**
   * Like the five-argument constructor, additionally passing the public key of the IceBridge peer
   * that holds the distributed source of this torrent to the engine when it adds the torrent.
   *
   * @param uri an {@code http(s)} URL of a {@code .torrent} file, or a {@code magnet:} link
   * @param referrer value for the HTTP Referer header, may be null
   * @param displayName name shown in the Transfers table while fetching
   * @param partial true to show the file picker before adding the torrent
   * @param relativePath path of the single file to download, or null for all files
   * @param distributedSourcePeerPub public key of the distributed source peer, copied defensively;
   *     may be null
   */
  public TorrentFetcherDownload(
      String uri,
      String referrer,
      String displayName,
      boolean partial,
      String relativePath,
      byte[] distributedSourcePeerPub) {
    this(uri, referrer, null, displayName, partial, relativePath, distributedSourcePeerPub);
  }

  /**
   * Starts fetching a torrent or magnet and downloads all of its files.
   *
   * @param uri an {@code http(s)} URL of a {@code .torrent} file, or a {@code magnet:} link
   * @param referrer value for the HTTP Referer header, may be null
   * @param displayName name shown in the Transfers table while fetching
   * @param partial true to show the file picker before adding the torrent
   */
  public TorrentFetcherDownload(String uri, String referrer, String displayName, boolean partial) {
    this(uri, referrer, displayName, partial, null);
  }

  /**
   * Starts fetching a torrent or magnet, named after the magnet's {@code dn} parameter when it has
   * one (otherwise after the URI itself).
   *
   * @param uri an {@code http(s)} URL of a {@code .torrent} file, or a {@code magnet:} link
   * @param partial true to show the file picker before adding the torrent
   */
  public TorrentFetcherDownload(String uri, boolean partial) {
    this(uri, null, getDownloadNameFromMagnetURI(uri), partial);
  }

  private static String getDownloadNameFromMagnetURI(String uri) {
    if (!uri.startsWith("magnet:")) {
      return uri;
    }
    if (uri.contains("dn=")) {
      String[] split = uri.split("&");
      for (String s : split) {
        if (s.toLowerCase().startsWith("dn=") && s.length() > 3) {
          return UrlUtils.decode(s.split("=")[1]);
        }
      }
    }
    return uri;
  }

  /** Returns the URL or magnet link this fetcher was created with. */
  public String getUri() {
    return uri;
  }

  @Override
  public String getMagnetUri() {
    return uri != null && uri.startsWith("magnet") ? uri : null;
  }

  /** Returns -1: the size is unknown until the torrent has been added to the engine. */
  public long getSize() {
    return -1;
  }

  @Override
  public String getName() {
    return null;
  }

  /**
   * Returns the name given at construction, shown in the Transfers table while the metadata
   * downloads.
   */
  public String getDisplayName() {
    return displayName;
  }

  /** Returns false: a fetcher cannot be paused or resumed. */
  public boolean isResumable() {
    return false;
  }

  /** Returns false: a fetcher cannot be paused or resumed. */
  public boolean isPausable() {
    return false;
  }

  /** Returns false: when the fetch ends the row is replaced by the real torrent download. */
  public boolean isCompleted() {
    return false;
  }

  /**
   * Returns {@code DOWNLOADING_TORRENT} while fetching, or {@code CANCELED} after {@link #remove()}
   * or a failed or aborted fetch.
   */
  public TransferState getState() {
    return state;
  }

  /** Marks the fetcher canceled so the background thread drops the torrent instead of adding it. */
  public void remove() {
    state = TransferState.CANCELED;
  }

  /** Does nothing: a fetcher cannot be paused. */
  public void pause() {}

  /** Does nothing: a fetcher cannot be resumed. */
  public void resume() {}

  /** Returns null: nothing is saved until the torrent is added to the engine. */
  public File getSaveLocation() {
    return null;
  }

  /** Returns 0: the fetch reports no progress. */
  public int getProgress() {
    return 0;
  }

  /** Returns 0: the fetch reports no byte counts. */
  public long getBytesReceived() {
    return 0;
  }

  /** Returns 0: a fetcher uploads nothing. */
  public long getBytesSent() {
    return 0;
  }

  /** Returns 0: the fetch reports no speed. */
  public double getDownloadSpeed() {
    return 0;
  }

  /** Returns 0: a fetcher uploads nothing. */
  public double getUploadSpeed() {
    return 0;
  }

  /** Returns 0: no estimate is available while fetching. */
  public long getETA() {
    return 0;
  }

  /** Returns an empty string: a fetcher has no peers. */
  public String getPeersString() {
    return "";
  }

  /** Returns an empty string: a fetcher has no seeds. */
  public String getSeedsString() {
    return "";
  }

  /**
   * Does nothing: there is no .torrent on disk to delete yet.
   *
   * @param deleteTorrentWhenRemove ignored
   */
  public void setDeleteTorrentWhenRemove(boolean deleteTorrentWhenRemove) {}

  /**
   * Does nothing: there is no downloaded data to delete yet.
   *
   * @param deleteDataWhenRemove ignored
   */
  public void setDeleteDataWhenRemove(boolean deleteDataWhenRemove) {}

  /**
   * Returns the info-hash parsed from a {@code magnet:} link, or an empty string for a {@code
   * .torrent} URL.
   */
  public String getHash() {
    return hash;
  }

  /** Returns an empty string: it does not apply to a fetcher. */
  public String getSeedToPeerRatio() {
    return "";
  }

  /** Returns an empty string: it does not apply to a fetcher. */
  public String getShareRatio() {
    return "";
  }

  /** Returns when this fetcher was created. */
  public Date getDateCreated() {
    return dateCreated;
  }

  /**
   * Returns false: the row only stands for the metadata fetch, even when the user will handpick
   * files afterwards.
   */
  public boolean isPartialDownload() {
    return false;
  }

  /**
   * Returns -1, like {@link #getSize()}.
   *
   * @param update ignored
   */
  public long getSize(boolean update) {
    return -1;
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

  private void cancel() {
    state = TransferState.CANCELED;
    GUIMediator.safeInvokeLater(
        () -> BTDownloadMediator.instance().remove(TorrentFetcherDownload.this));
  }

  /** Called on the fetcher's thread, which decodes the torrent: never on the EDT (#1468). */
  private void downloadTorrent(final byte[] data, final List<TcpEndpoint> peers) {
    if (VPNDropGuard.canUseBitTorrent()) {
      final TorrentInfo ti;
      try {
        ti = TorrentInfo.bdecode(data);
      } catch (Throwable e) {
        LOG.error("Error downloading torrent", e);
        return;
      }
      if (relativePath != null) {
        try {
          boolean[] selection = calculateSelection(ti, relativePath);
          BTEngine.getInstance()
              .download(ti, null, selection, peers, true, distributedSourcePeerPub);
        } catch (Throwable e) {
          LOG.error("Error downloading torrent", e);
        }
      } else {
        // The dialog's title and file list, read here too: a JNI call per file (#1473).
        final PartialFilesDialog.Contents contents =
            partial ? PartialFilesDialog.contentsOf(ti) : null;
        GUIMediator.safeInvokeLater(
            () -> {
              try {
                boolean[] selection = null;
                File saveFolder = null;
                // null: not asked, the engine applies the default for new torrents
                TorrentNetworkMode networkMode = null;
                if (partial) {
                  PartialFilesDialog dlg =
                      new PartialFilesDialog(GUIMediator.getAppFrame(), contents, displayName);
                  dlg.setVisible(true);
                  selection = dlg.getFilesSelection();
                  if (selection == null) {
                    return;
                  }
                  saveFolder = dlg.getSaveFolder();
                  networkMode = dlg.getNetworkMode();
                }
                // download() is libtorrent work: back to the background queue.
                boolean[] finalSelection = selection;
                File finalSaveFolder = saveFolder;
                final TorrentNetworkMode finalNetworkMode = networkMode;
                BackgroundQueuedExecutorService.schedule(
                    () -> {
                      try {
                        BTEngine engine = BTEngine.getInstance();
                        // Before the torrent is added, so it is added with the mode
                        TorrentNetworkChoice.recordBeforeAdd(
                            engine.canonicalInfoHash(ti),
                            finalNetworkMode,
                            engine::setNetworkModeBeforeAdd);
                        engine.download(
                            ti,
                            finalSaveFolder,
                            finalSelection,
                            peers,
                            true,
                            distributedSourcePeerPub);
                      } catch (Throwable e) {
                        LOG.error("Error downloading torrent", e);
                      }
                      // Switch back to EDT to show transfers tab
                      GUIMediator.safeInvokeLater(
                          () -> GUIMediator.instance().showTransfers(TransfersTab.FilterMode.ALL));
                    });
              } catch (Throwable e) {
                LOG.error("Error downloading torrent", e);
              }
            });
      }
    }
  }

  /** Returns a boolean array with true for the files that match the given path */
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
   * the magnet as {@code x.hp} for the full .torrent bytes — e.g. a phone-seeded YouTube download
   * whose BT ports are unreachable behind CGNAT. Returns null fast when the magnet carries no
   * holder or the relay stack is not up.
   */
  private byte[] fetchMeshTorrentMetadata() {
    try {
      byte[] holderPub = LibTorrentMagnetDownloader.parseHolderPub(uri);
      if (holderPub == null
          || hash == null
          || hash.length() != 40
          || !com.frostwire.search.relay.MeshRequestContext.isReady()) {
        return null;
      }
      return com.frostwire.search.relay.MeshTorrentMetadataFetcher.fetch(
          com.frostwire.search.relay.MeshRequestContext.transport(),
          com.frostwire.search.relay.MeshRequestContext.identity(),
          holderPub,
          com.frostwire.util.Hex.decode(hash),
          com.frostwire.search.relay.MeshTorrentMetadataFetcher.DEFAULT_TIMEOUT_SEC * 1000L);
    } catch (Throwable t) {
      LOG.warn("Mesh torrent metadata fetch failed for " + uri, t);
      return null;
    }
  }

  /**
   * True when the default for new torrents is I2P only: the magnet's metadata is then fetched by
   * the engine over I2P, and no other (clearnet) way of getting it may be tried first.
   */
  private static boolean metadataMustStayInI2p() {
    return TorrentNetworkChoice.newTorrentDefault() == TorrentNetworkMode.I2P_ONLY;
  }

  private class FetcherRunnable implements Runnable {
    @Override
    public void run() {
      if (state == TransferState.CANCELED) {
        return;
      }
      try {
        byte[] data;
        if (uri.startsWith("http")) {
          data =
              HttpClientFactory.getInstance(HttpClientFactory.HttpContext.DOWNLOAD)
                  .getBytes(uri, 15000, UserAgentGenerator.getUserAgent(), referer, cookie);
        } else {
          // NAT-proof metadata path first: TORRENT_FETCH the full .torrent
          // (piece layers included) from the holder over IceBridge; fall back
          // to direct magnet metadata when the mesh can't answer.
          // Not with the I2P only default: the mesh relays are clearnet connections
          data = metadataMustStayInI2p() ? null : fetchMeshTorrentMetadata();
          if (data == null) {
            LibTorrentMagnetDownloader magnetDownloader = new LibTorrentMagnetDownloader();
            data = magnetDownloader.download(uri, 90);
          }
        }
        if (state == TransferState.CANCELED) {
          return;
        }
        if (data != null) {
          try {
            downloadTorrent(data, LibTorrentMagnetDownloader.parsePeers(uri));
          } finally {
            cancel();
          }
        } else {
          state = TransferState.ERROR_NOT_ENOUGH_PEERS;
        }
      } catch (Throwable e) {
        state = TransferState.ERROR;
        LOG.error("Error downloading torrent from uri", e);
      }
    }
  }
}
