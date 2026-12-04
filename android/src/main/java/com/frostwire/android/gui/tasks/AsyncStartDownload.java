/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa)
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

package com.frostwire.android.gui.tasks;

import static com.frostwire.android.util.SystemUtils.postToHandler;
import static com.frostwire.android.util.SystemUtils.postToUIThreadAtFront;

import android.app.Activity;
import android.content.Context;
import androidx.appcompat.app.AppCompatActivity;
import com.frostwire.android.BuildConfig;
import com.frostwire.android.R;
import com.frostwire.android.gui.dialogs.HandpickedTorrentDownloadDialogOnFetch;
import com.frostwire.android.gui.transfers.ExistingDownload;
import com.frostwire.android.gui.transfers.InvalidDownload;
import com.frostwire.android.gui.transfers.InvalidTransfer;
import com.frostwire.android.gui.transfers.TorrentFetcherListener;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.search.SearchResult;
import com.frostwire.search.torrent.TorrentCrawledSearchResult;
import com.frostwire.search.torrent.TorrentSearchResult;
import com.frostwire.transfers.BittorrentDownload;
import com.frostwire.transfers.Transfer;
import com.frostwire.util.Logger;
import com.frostwire.util.Ref;
import java.lang.ref.WeakReference;

/**
 * Starts the download of a search result without blocking the UI. The constructor posts the work to
 * the DOWNLOADER handler thread; torrents go through the torrent fetcher (showing the file picker
 * dialog when the metadata arrives, except for direct mesh magnets) and other results through the
 * transfer manager. Back on the UI thread it reports the outcome: mobile-data warnings, the
 * optional message, or the reason a transfer is invalid. The context is held weakly, and nothing
 * happens if it is gone.
 *
 * @author gubatron
 * @author aldenml
 */
public class AsyncStartDownload {

  private static final Logger LOG = Logger.getLogger(AsyncStartDownload.class);

  /**
   * Starts the download asynchronously.
   *
   * @param ctx the host context; for torrents it must be an {@code AppCompatActivity}
   * @param sr the result to download
   * @param message text to toast when the transfer was added, or null for none
   */
  public AsyncStartDownload(final Context ctx, final SearchResult sr, final String message) {
    // async(ctx, AsyncStartDownload::doInBackground, sr, message,
    // AsyncStartDownload::onPostExecute);
    WeakReference<Context> ctxRef = Ref.weak(ctx);
    postToHandler(SystemUtils.HandlerThreadName.DOWNLOADER, () -> run(ctxRef, sr, message));
  }

  private void run(WeakReference<Context> ctxRef, final SearchResult sr, final String message) {
    LOG.info("AsyncStartDownload:run posted and now running to handler", true);
    try {
      if (!Ref.alive(ctxRef)) {
        Ref.free(ctxRef);
        return;
      }
      final Transfer transfer = doInBackground(ctxRef.get(), sr, message);
      if (transfer == null) {
        Ref.free(ctxRef);
        return;
      }
      postToUIThreadAtFront(
          () -> {
            if (!Ref.alive(ctxRef)) {
              Ref.free(ctxRef);
              return;
            }
            try {
              onPostExecute(ctxRef.get(), sr, message, transfer);
            } catch (Throwable t) {
              LOG.error(t.getMessage(), t);
            } finally {
              Ref.free(ctxRef);
            }
          });
    } catch (Throwable t) {
      LOG.error(t.getMessage(), t);
    }
  }

  /**
   * Starts the download asynchronously with no confirmation message.
   *
   * @param ctx the host context
   * @param sr the result to download
   */
  public AsyncStartDownload(final Context ctx, final SearchResult sr) {
    this(ctx, sr, null);
  }

  private static Transfer doInBackground(
      final Context ctx, final SearchResult sr, final String message) {
    Transfer transfer = null;
    try {
      // Check both old TorrentSearchResult interface and new CompositeFileSearchResult with
      // isTorrent()
      boolean isTorrent = false;
      String torrentUrl = null;
      byte[] distributedSourcePeerPub = null;

      if (sr instanceof TorrentSearchResult && !(sr instanceof TorrentCrawledSearchResult)) {
        // Old architecture: TorrentSearchResult
        isTorrent = true;
        torrentUrl = ((TorrentSearchResult) sr).getTorrentUrl();
        distributedSourcePeerPub = ((TorrentSearchResult) sr).getDistributedSourcePeerPub();
      } else if (sr instanceof com.frostwire.search.CompositeFileSearchResult) {
        // New architecture: CompositeFileSearchResult with torrent metadata
        com.frostwire.search.CompositeFileSearchResult csr =
            (com.frostwire.search.CompositeFileSearchResult) sr;
        if (csr.isTorrent()) {
          isTorrent = true;
          torrentUrl = csr.getTorrentUrl().orElse(null);
          distributedSourcePeerPub = csr.getDistributedSourcePeerPub().orElse(null);
        }
      }

      if (isTorrent && torrentUrl != null) {
        boolean directMeshMagnet =
            torrentUrl.startsWith("magnet:") && torrentUrl.contains("&x.pe=");
        TorrentFetcherListener listener =
            directMeshMagnet
                ? null
                : new HandpickedTorrentDownloadDialogOnFetch((AppCompatActivity) ctx, false);
        transfer =
            TransferManager.instance()
                .downloadTorrent(
                    torrentUrl, listener, sr.getDisplayName(), distributedSourcePeerPub);
      } else {
        transfer = TransferManager.instance().download(sr);
        if (!(transfer instanceof InvalidDownload)) {
          if (ctx instanceof Activity) {
            ((Activity) ctx)
                .runOnUiThread(
                    () -> {
                      try {
                        UIUtils.showTransfersOnDownloadStart(ctx);
                      } catch (Throwable t) {
                        if (BuildConfig.DEBUG) {
                          throw t;
                        }
                        LOG.error("doInBackground() " + t.getMessage(), t);
                      }
                    });
          }
        }
      }
    } catch (Throwable e) {
      LOG.warn("Error adding new download from result: " + sr, e);
      e.printStackTrace();
    }
    return transfer;
  }

  private static void onPostExecute(
      final Context ctx, final SearchResult sr, final String message, final Transfer transfer) {
    if (transfer != null) {
      if (!(transfer instanceof InvalidTransfer)) {
        TransferManager tm = TransferManager.instance();
        if (tm.isBittorrentDownloadAndMobileDataSavingsOn(transfer)) {
          UIUtils.showLongMessage(ctx, R.string.torrent_transfer_enqueued_on_mobile_data);
          ((BittorrentDownload) transfer).pause();
        } else {
          if (tm.isBittorrentDownloadAndMobileDataSavingsOff(transfer)) {
            UIUtils.showLongMessage(ctx, R.string.torrent_transfer_consuming_mobile_data);
          }

          if (message != null) {
            UIUtils.showShortMessage(ctx, message);
          }
        }
        UIUtils.showTransfersOnDownloadStart(ctx);
      } else if (!(transfer instanceof ExistingDownload)) {
        UIUtils.showLongMessage(ctx, ((InvalidTransfer) transfer).getReasonResId());
      }
    }
  }
}
