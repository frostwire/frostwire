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

package com.frostwire.android.gui.views;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.SparseArray;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import com.frostwire.android.R;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.android.gui.util.TransferStateStrings;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTDownload;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.jlibtorrent.Sha1Hash;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.transfers.BittorrentDownload;
import com.frostwire.util.Logger;
import com.frostwire.util.TaskThrottle;
import java.text.MessageFormat;
import java.util.List;

/**
 * Base class of the tabs of the transfer detail screen. Shows the common header (name, progress,
 * state, download and upload speed) of one torrent download and leaves the tab specific content to
 * subclasses. {@link #onTime()} is forwarded to the current tab by the transfer detail activity's
 * timer, on the main thread. Values that need libtorrent (progress, speeds) are read on the
 * DOWNLOADER handler thread and cached in volatile fields, so the main thread never blocks on JNI
 * calls.
 *
 * @author aldenml
 * @author gubatron
 * @author marcelinkaaa Created on 10/10/17.
 */
public abstract class AbstractTransferDetailFragment extends AbstractFragment {
  private static final Logger LOG = Logger.getLogger(AbstractTransferDetailFragment.class);
  private String infinity;
  private TransferStateStrings transferStateStrings;

  private String tabTitle;

  /**
   * The transfer this tab shows, or null until it has been bound or recovered from the info hash.
   */
  protected UIBittorrentDownload uiBittorrentDownload;

  /**
   * libtorrent handle of the shown transfer, or null while it has not been found yet. Reset when
   * the bound transfer changes and filled in by {@link #ensureTorrentHandleAsync()}.
   */
  protected TorrentHandle torrentHandle;

  private TextView detailProgressTitleTextView;
  private ProgressBar detailProgressProgressBar;
  private TextView detailProgressStatusTextView;
  private TextView detailProgressDownSpeedTextView;
  private TextView detailProgressUpSpeedTextView;
  // Cached transfer data to avoid blocking JNI calls on main thread
  private volatile int cachedProgress;
  private volatile long cachedDownloadSpeed;
  private volatile long cachedUploadSpeed;

  /**
   * Creates the tab fragment.
   *
   * @param layoutId layout resource of the tab, which includes the common progress header views
   */
  public AbstractTransferDetailFragment(int layoutId) {
    super(layoutId);
  }

  /**
   * Returns the string resource id that identifies this tab's title in the titles passed to {@link
   * #init}.
   */
  protected abstract int getTabTitleStringId();

  /**
   * Called at the end of {@code initComponents} so the subclass can look up its own views in the
   * tab layout.
   *
   * @param rootView the inflated root view of the tab
   */
  protected abstract void ensureComponentsReferenced(View rootView);

  /**
   * Refreshes the tab specific views. Called from {@link #onTime()} on the main thread, only when a
   * transfer is bound, after the common header was refreshed.
   */
  protected abstract void updateComponents();

  /**
   * Returns the title of this tab, taken from the titles given to {@link #init}; null before that.
   */
  public String getTabTitle() {
    return tabTitle;
  }

  /**
   * Prepares the fragment before it is shown: resolves its tab title, binds the transfer and, if an
   * activity is given, attaches the fragment to it by calling {@code onAttach}.
   *
   * @param activity the hosting activity, may be null
   * @param tabTitles titles by string resource id; the entry for {@link #getTabTitleStringId()}
   *     becomes the tab title
   * @param uiBittorrentDownload the transfer to show, may be null
   * @return this fragment
   */
  public AbstractTransferDetailFragment init(
      final Activity activity,
      final SparseArray<String> tabTitles,
      final UIBittorrentDownload uiBittorrentDownload) {
    this.tabTitle = tabTitles.get(getTabTitleStringId());
    bindToTransfer(uiBittorrentDownload);
    if (activity != null) {
      onAttach((Context) activity);
    }
    return this;
  }

  @Override
  protected void initComponents(View rootView, Bundle savedInstanceState) {
    super.initComponents(rootView, savedInstanceState);

    infinity = rootView.getContext().getString(R.string.infinity);

    if (uiBittorrentDownload == null && savedInstanceState != null) {
      String infoHash = savedInstanceState.getString("infohash");
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.DOWNLOADER, () -> recoverUIBittorrentDownload(infoHash));
    }
    ensureCommonComponentsReferenced(rootView);
    updateCommonComponents();
    ensureComponentsReferenced(rootView);
  }

  @Override
  public void onResume() {
    super.onResume();
    syncTransferFromIntent();
    // BTEngine.find waits for libtorrent's network thread, which froze the app here on the main
    // thread (frostwire/frostwire#1373); the tabs already handle a handle that isn't found yet.
    ensureTorrentHandleAsync();
    // Populate cache off the UI thread (updateCachedState performs
    // blocking JNI); the timer paints the header from cache right after.
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.DOWNLOADER, this::updateTransferDataCache);
    updateCommonComponents();
  }

  @Override
  public void onDestroyView() {
    super.onDestroyView();
    // Clear cached items to free memory and prevent TransactionTooLargeException
    // during activity lifecycle transitions (especially on pause/stop)
    if (uiBittorrentDownload != null) {
      uiBittorrentDownload.clearCachedItems();
    }
  }

  /**
   * Periodic refresh, called on the main thread. Re-reads the transfer from the activity's intent
   * (extra {@code infoHash}) if none is bound, schedules a refresh of the cached progress and
   * speeds on the DOWNLOADER thread (at most once every 500 ms) and repaints the header from that
   * cache, then calls {@link #updateComponents()}. Does nothing else while no transfer is bound.
   */
  public void onTime() {
    syncTransferFromIntent();
    if (uiBittorrentDownload == null) {
      Intent intent = getActivity().getIntent();
      if (intent != null) {
        String infoHash = intent.getStringExtra("infoHash");
        if (infoHash != null && !infoHash.isEmpty()) {
          if (TaskThrottle.isReadyToSubmitTask(
              "AbstractTransferDetailFragment::recoverUIBittorrentDownload", 1000)) {
            SystemUtils.postToHandler(
                SystemUtils.HandlerThreadName.DOWNLOADER,
                () -> recoverUIBittorrentDownload(infoHash));
          } else {
            System.err.println(
                "AbstractTransferDetailFragment.onTime() Did not submit async task AbstractTransferDetailFragment::recoverUIBittorrentDownload, 1000 ms haven't passed");
          }
        }
      }
      if (uiBittorrentDownload == null) {
        return;
      }
    }
    // Update transfer data cache on background thread to avoid blocking JNI calls
    if (TaskThrottle.isReadyToSubmitTask(
        "AbstractTransferDetailFragment::updateTransferCache", 500)) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.DOWNLOADER, this::updateTransferDataCache);
    }
    updateCommonComponentsFromCache();
    updateComponents();
  }

  /**
   * Binds this tab to a transfer. When it is a different transfer (compared by info hash) the old
   * torrent handle is dropped and {@link #onTransferChanged()} is called. Then the torrent handle
   * is searched asynchronously, see {@link #ensureTorrentHandleAsync()}.
   *
   * @param uiBittorrentDownload the transfer to show; a null value is ignored
   */
  public final void bindToTransfer(UIBittorrentDownload uiBittorrentDownload) {
    if (uiBittorrentDownload == null) {
      return;
    }
    boolean transferChanged =
        this.uiBittorrentDownload == null
            || !uiBittorrentDownload.getInfoHash().equals(this.uiBittorrentDownload.getInfoHash());
    this.uiBittorrentDownload = uiBittorrentDownload;
    if (transferChanged) {
      torrentHandle = null;
      onTransferChanged();
    }
    ensureTorrentHandleAsync();
  }

  /**
   * Called from {@link #bindToTransfer} when the shown transfer is replaced by a different one, so
   * subclasses can clear data they cached for the previous transfer. Does nothing by default.
   */
  protected void onTransferChanged() {}

  // Fragment State serialization = onSaveInstanceState
  // Fragment State deserialization = onActivityCreated

  @Override
  public void onSaveInstanceState(Bundle outState) {
    super.onSaveInstanceState(outState);
    if (uiBittorrentDownload != null) {
      outState.putString("infohash", uiBittorrentDownload.getInfoHash());
    }
  }

  /**
   * Updates transfer data cache on background thread to avoid blocking JNI calls. Must be called
   * from background thread.
   */
  private void updateTransferDataCache() {
    try {
      if (uiBittorrentDownload != null) {
        // Refresh the wrapper cache first: while this detail screen is
        // foreground the transfers list is paused, so nothing else
        // refreshes it and the header would freeze otherwise.
        // Runs on the DOWNLOADER thread (see callers), never the UI thread.
        uiBittorrentDownload.updateCachedState();
        uiBittorrentDownload.updateCachedRateLimits();
        cachedProgress = uiBittorrentDownload.getProgress();
        cachedDownloadSpeed = uiBittorrentDownload.getDownloadSpeed();
        cachedUploadSpeed = uiBittorrentDownload.getUploadSpeed();
      }
    } catch (Throwable e) {
      LOG.error("Failed to update transfer data cache", e);
    }
  }

  /**
   * Updates UI components using cached transfer data. Safe to call on main thread since it uses
   * cached values.
   */
  private void updateCommonComponentsFromCache() {
    if (uiBittorrentDownload == null) {
      return;
    }
    if (detailProgressTitleTextView != null) {
      detailProgressTitleTextView.setText(uiBittorrentDownload.getDisplayName());
    }
    if (detailProgressProgressBar != null) {
      detailProgressProgressBar.setProgress(cachedProgress);
    }
    if (detailProgressStatusTextView != null) {
      if (transferStateStrings == null) {
        transferStateStrings =
            TransferStateStrings.getInstance(detailProgressStatusTextView.getContext());
      }
      detailProgressStatusTextView.setText(
          transferStateStrings.get(uiBittorrentDownload.getState()));
    }
    if (detailProgressDownSpeedTextView != null) {
      detailProgressDownSpeedTextView.setText(
          MessageFormat.format("{0}/s", UIUtils.getBytesInHuman(cachedDownloadSpeed)));
    }
    if (detailProgressUpSpeedTextView != null) {
      detailProgressUpSpeedTextView.setText(
          MessageFormat.format("{0}/s", UIUtils.getBytesInHuman(cachedUploadSpeed)));
    }
  }

  private void updateCommonComponents() {
    updateCommonComponentsFromCache();
  }

  /**
   * This is a common section at the top of all the detail fragments which contains the title of the
   * transfer and the current progress
   */
  private void ensureCommonComponentsReferenced(View rootView) {
    detailProgressTitleTextView = findView(rootView, R.id.view_transfer_detail_progress_title);
    detailProgressProgressBar = findView(rootView, R.id.view_transfer_detail_progress_progress);
    detailProgressStatusTextView = findView(rootView, R.id.view_transfer_detail_progress_status);
    detailProgressDownSpeedTextView =
        findView(rootView, R.id.view_transfer_detail_progress_down_speed);
    detailProgressUpSpeedTextView = findView(rootView, R.id.view_transfer_detail_progress_up_speed);
  }

  private void recoverUIBittorrentDownload(String infoHash) {
    if (infoHash != null) {
      BittorrentDownload bittorrentDownload =
          TransferManager.instance().getBittorrentDownload(infoHash);
      if (bittorrentDownload instanceof UIBittorrentDownload) {
        bindToTransfer((UIBittorrentDownload) bittorrentDownload);
      } else if (bittorrentDownload instanceof BTDownload) {
        bindToTransfer(
            new UIBittorrentDownload(TransferManager.instance(), (BTDownload) bittorrentDownload));
      }
    }
  }

  private void syncTransferFromIntent() {
    Activity activity = getActivity();
    if (activity == null) {
      return;
    }
    Intent intent = activity.getIntent();
    if (intent == null) {
      return;
    }
    String infoHash = intent.getStringExtra("infoHash");
    if (infoHash == null || infoHash.isEmpty()) {
      return;
    }
    if (uiBittorrentDownload != null && infoHash.equals(uiBittorrentDownload.getInfoHash())) {
      return;
    }
    recoverUIBittorrentDownload(infoHash);
  }

  /**
   * Makes sure {@link #torrentHandle} is set. {@code BTEngine.find} can block on libtorrent's
   * network thread, so when called on the UI thread the lookup is posted to the DOWNLOADER handler
   * thread; on any other thread it runs inline. Leaves the handle null if the torrent is not found
   * yet.
   */
  protected void ensureTorrentHandleAsync() {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.DOWNLOADER, this::ensureTorrentHandle);
    } else {
      ensureTorrentHandle();
    }
  }

  private void ensureTorrentHandle() {
    if (uiBittorrentDownload != null) {
      TorrentHandle currentTorrentHandle =
          BTEngine.getInstance().find(new Sha1Hash(uiBittorrentDownload.getInfoHash()));
      // If the user restarts an existing partial transfer from a torrent in My Files
      // this makes sure we refresh the UI torrent
      if (currentTorrentHandle != null && torrentHandle != currentTorrentHandle) {
        torrentHandle = currentTorrentHandle;
        BittorrentDownload bittorrentDownload =
            TransferManager.instance().getBittorrentDownload(uiBittorrentDownload.getInfoHash());
        if (bittorrentDownload instanceof UIBittorrentDownload) {
          uiBittorrentDownload = (UIBittorrentDownload) bittorrentDownload;
        } else if (bittorrentDownload instanceof BTDownload) {
          uiBittorrentDownload =
              new UIBittorrentDownload(TransferManager.instance(), (BTDownload) bittorrentDownload);
        }
        // If bittorrentDownload is a TorrentFetcherDownload, uiBittorrentDownload stays unchanged
        // until the fetch completes and the manager updates the map.
      }
    }
  }

  // All utility functions will be here for now

  /**
   * Converts a value in seconds to: "d:hh:mm:ss" where d=days, hh=hours, mm=minutes, ss=seconds, or
   * "h:mm:ss" where h=hours<24, mm=minutes, ss=seconds, or "m:ss" where m=minutes<60, ss=seconds
   */
  protected final String seconds2time(long seconds) {
    if (seconds == -1) {
      return infinity;
    }
    long minutes = seconds / 60;
    seconds = seconds - minutes * 60;
    long hours = minutes / 60;
    minutes = minutes - hours * 60;
    long days = hours / 24;
    hours = hours - days * 24;
    // build the numbers into a string
    StringBuilder time = new StringBuilder();
    if (days != 0) {
      time.append(days);
      time.append(":");
      if (hours < 10) time.append("0");
    }
    if (days != 0 || hours != 0) {
      time.append(hours);
      time.append(":");
      if (minutes < 10) time.append("0");
    }
    time.append(minutes);
    time.append(":");
    if (seconds < 10) time.append("0");
    time.append(seconds);
    return time.toString();
  }

  /**
   * Returns the share ratio of a download as a percentage string: bytes sent divided by bytes
   * received, times 100, followed by {@code %} (for example {@code 50.0%}). Returns {@code 0%} when
   * the received byte count is negative. If nothing has been received the result is a division by
   * zero ({@code Infinity%} or {@code NaN%}).
   *
   * @param dl the download to measure
   */
  public static String getShareRatio(UIBittorrentDownload dl) {
    long sent = dl.getBytesSent();
    long received = dl.getBytesReceived();
    if (received < 0) {
      return "0%";
    }
    return 100 * ((float) sent / (float) received) + "%";
  }

  /**
   * Synchronizes {@code items}, the list backing a RecyclerView adapter, with {@code freshItems},
   * notifying the adapter item by item: changed for each overlapping position, inserted for extra
   * fresh items, removed (from the end) when the fresh list is shorter. An empty or null fresh list
   * clears {@code items} and notifies a full data set change, which is deferred to the UI thread if
   * the RecyclerView is computing a layout. Call on the main thread.
   *
   * @param adapter adapter to notify
   * @param items list backing the adapter, modified in place
   * @param freshItems the new content; may be null or empty
   */
  public static <T, TH extends RecyclerView.ViewHolder> void updateAdapterItems(
      RecyclerView.Adapter<TH> adapter, List<T> items, List<T> freshItems) {
    if (freshItems != null && !freshItems.isEmpty()) {
      if (items.isEmpty()) {
        items.addAll(freshItems);
        safeNotifyDataSetChanged(adapter);
      } else {
        // Update existing items
        int maxSize = Math.min(items.size(), freshItems.size());
        for (int i = 0; i < maxSize; i++) {
          try {
            items.set(i, freshItems.get(i));
            adapter.notifyItemChanged(i);
          } catch (Throwable ignored) {
          }
        }
        if (items.size() < freshItems.size()) {
          // New list is bigger, add new elements
          int sizeDifference = freshItems.size() - items.size();
          int start = items.size();
          int end = freshItems.size();
          for (int i = start; i < end; i++) {
            items.add(freshItems.get(i));
            adapter.notifyItemInserted(i);
          }
        } else if (freshItems.size() < items.size()) {
          // New list is smaller, shorten our list to match new list size
          while ((items.size() - freshItems.size()) > 0) {
            // notify the position the item had, not the one before it (that is a kept item)
            final int removedPosition = items.size() - 1;
            items.remove(removedPosition);
            adapter.notifyItemRemoved(removedPosition);
          }
        }
      }
    } else {
      items.clear();
      safeNotifyDataSetChanged(adapter);
    }
  }

  private static void safeNotifyDataSetChanged(RecyclerView.Adapter<?> adapter) {
    try {
      adapter.notifyDataSetChanged();
    } catch (IllegalStateException e) {
      LOG.warn(
          "RecyclerView computing layout during updateAdapterItems, deferring notifyDataSetChanged");
      SystemUtils.postToUIThread(adapter::notifyDataSetChanged);
    }
  }
}
