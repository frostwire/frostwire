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

package com.frostwire.android.gui.fragments;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import com.frostwire.android.R;
import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.android.gui.util.OffMainQuery;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.AbstractTransferDetailFragment;
import com.frostwire.android.gui.views.EditTextDialog;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.jlibtorrent.AnnounceEntry;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.regex.Matcher;
import com.frostwire.regex.Pattern;
import com.frostwire.util.Logger;
import com.frostwire.util.Ref;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * "Trackers" tab of the transfer details screen: shows the DHT and local service discovery status
 * and the torrent's trackers, and lets the user add a tracker URL (only {@code http}, {@code https}
 * and {@code udp} URLs are accepted).
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public class TransferDetailTrackersFragment extends AbstractTransferDetailFragment {
  private static final Logger LOG = Logger.getLogger(TransferDetailTrackersFragment.class);

  /**
   * Creates the fragment with the {@code fragment_transfer_detail_trackers} layout; required by the
   * FragmentManager.
   */
  public TransferDetailTrackersFragment() {
    super(R.layout.fragment_transfer_detail_trackers);
  }

  private TextView dhtStatus;
  private TextView lsdStatus;
  private RecyclerView recyclerView;
  private Button addTrackerButton;

  private TrackerListAdapter adapter;
  private AddTrackerButtonClickListener addTrackerButtonClickListener;
  private static final Pattern validTrackerUrlPattern =
      Pattern.compile("^(https?|udp)://[-a-zA-Z0-9+&@#/%?=~_|!:,\\.;]*[-a-zA-Z0-9+&@#/%=~_|]");

  @Override
  public void onResume() {
    super.onResume();
    if (uiBittorrentDownload == null) {
      return;
    }
    if (adapter == null && isAdded()) {
      adapter =
          new TrackerListAdapter(
              uiBittorrentDownload,
              getParentFragmentManager(),
              OffMainQuery.on(SystemUtils.HandlerThreadName.DOWNLOADER),
              readTrackers(uiBittorrentDownload));
    }
    // ensureComponentsReferenced();
    if (recyclerView.getAdapter() == null) {
      recyclerView.setAdapter(adapter);
    }
    if (addTrackerButtonClickListener == null && adapter != null) {
      TorrentHandle torrentHandle = uiBittorrentDownload.getDl().getTorrentHandle();
      addTrackerButtonClickListener = new AddTrackerButtonClickListener(torrentHandle, adapter);
      addTrackerButton.setOnClickListener(addTrackerButtonClickListener);
    }
    onTime();
  }

  @Override
  protected int getTabTitleStringId() {
    return R.string.trackers;
  }

  @Override
  public void ensureComponentsReferenced(View rootView) {
    dhtStatus = findView(rootView, R.id.fragment_transfer_detail_trackers_dht_status);
    lsdStatus = findView(rootView, R.id.fragment_transfer_detail_trackers_lsd_status);
    recyclerView = findView(rootView, R.id.fragment_transfer_detail_trackers_address_recyclerview);
    recyclerView.setLayoutManager(new LinearLayoutManager(getActivity()));
    addTrackerButton =
        findView(rootView, R.id.fragment_transfer_detail_trackers_add_tracker_button);
  }

  @Override
  protected void updateComponents() {
    if (uiBittorrentDownload == null) {
      return;
    }
    if (adapter != null) {
      adapter.refreshFromTorrentHandle();
    }
    boolean announcingToDht = uiBittorrentDownload.getDl().isAnnouncingToDht();
    boolean announcingToLSD = uiBittorrentDownload.getDl().isAnnouncingToLsd();

    dhtStatus.setText(announcingToDht ? R.string.working : R.string.disabled);
    lsdStatus.setText(announcingToLSD ? R.string.working : R.string.disabled);
  }

  private static final class AddTrackerButtonClickListener
      implements View.OnClickListener, EditTextDialog.TextViewInputDialogCallback {
    private final TorrentHandle torrentHandle;
    private final WeakReference<TrackerListAdapter> adapterRef;
    private WeakReference<View> clickedViewRef;

    AddTrackerButtonClickListener(TorrentHandle torrentHandle, TrackerListAdapter adapter) {
      this.torrentHandle = torrentHandle;
      adapterRef = Ref.weak(adapter);
    }

    @Override
    public void onClick(View v) {
      clickedViewRef = Ref.weak(v);
      if (Ref.alive(adapterRef)) {
        TrackerListAdapter adapter = adapterRef.get();
        if (adapter != null && Ref.alive(adapter.fragmentManagerRef)) {
          FragmentManager fm = adapter.fragmentManagerRef.get();
          if (fm != null) {
            UIUtils.showEditTextDialog(
                fm,
                R.string.enter_valid_tracker_url_here,
                R.string.add_tracker,
                R.string.add,
                true,
                false,
                null,
                this);
          }
        }
      }
    }

    @Override
    public void onDialogSubmitted(String value, boolean cancelled) {
      if (!cancelled && torrentHandle != null && value != null) {
        value = value.trim();
        Matcher matcher = validTrackerUrlPattern.matcher(value);
        if (matcher.matches()) {
          final AnnounceEntry newTracker = new AnnounceEntry(value);
          changeTrackers(
              adapterRef.get(),
              () -> {
                torrentHandle.addTracker(newTracker);
                trackersChanged(torrentHandle);
              });
        } else if (Ref.alive(clickedViewRef)) {
          UIUtils.showShortMessage(clickedViewRef.get(), R.string.invalid_tracker_url);
          Ref.free(clickedViewRef);
        }
      }
    }
  }

  private static final class TrackerItemViewHolder extends RecyclerView.ViewHolder {
    private final WeakReference<TrackerListAdapter> adapterRef;
    private final TextView trackerTextView;
    private final ImageView editButton;
    private final ImageView removeButton;
    private final TorrentHandle torrentHandle;
    private int trackerOffset;
    private String trackerUrl;

    public TrackerItemViewHolder(
        final View itemView, final TrackerListAdapter adapter, final TorrentHandle torrentHandle) {
      super(itemView);
      adapterRef = Ref.weak(adapter);
      trackerTextView = itemView.findViewById(R.id.view_transfer_detail_tracker_address);
      editButton = itemView.findViewById(R.id.view_transfer_detail_tracker_edit_button);
      removeButton = itemView.findViewById(R.id.view_transfer_detail_tracker_remove_button);
      this.torrentHandle = torrentHandle;
      editButton.setOnClickListener(new OnEditTrackerClicked(this));
      removeButton.setOnClickListener(new OnRemoveTrackerClicked(this));
    }

    public void updateData(AnnounceEntry entry, int trackerOffset) {
      trackerTextView.setText(entry.url());
      this.trackerOffset = trackerOffset;
      this.trackerUrl = entry.url();
    }

    public FragmentManager getFragmentManager() {
      TrackerListAdapter adapter = Ref.get(adapterRef);
      return adapter != null ? Ref.get(adapter.fragmentManagerRef) : null;
    }

    private static final class OnEditTrackerClicked
        implements View.OnClickListener, EditTextDialog.TextViewInputDialogCallback {

      private final WeakReference<TrackerItemViewHolder> vhRef;

      OnEditTrackerClicked(TrackerItemViewHolder vh) {
        vhRef = Ref.weak(vh);
      }

      @Override
      public void onClick(View v) {
        String selectedTrackerURL = getSelectedTrackerURL();
        if (selectedTrackerURL == null) {
          return;
        }
        FragmentManager fm;
        if (Ref.alive(vhRef) && (fm = vhRef.get().getFragmentManager()) != null) {
          UIUtils.showEditTextDialog(
              fm,
              R.string.enter_valid_tracker_url_here,
              R.string.edit_tracker,
              R.string.edit,
              true,
              false,
              selectedTrackerURL,
              this);
        }
      }

      @Override
      public void onDialogSubmitted(String value, boolean cancelled) {
        if (!Ref.alive(vhRef)) {
          return;
        }
        TrackerItemViewHolder trackerViewHolder = vhRef.get();
        if (!cancelled && value != null) {
          value = value.trim();
          Matcher matcher = validTrackerUrlPattern.matcher(value);
          if (matcher.matches()) {
            final AnnounceEntry newTracker = new AnnounceEntry(value);
            final TorrentHandle th = trackerViewHolder.torrentHandle;
            final String url = trackerViewHolder.trackerUrl;
            final int offset = trackerViewHolder.trackerOffset;
            changeTrackers(
                trackerViewHolder.adapterRef.get(),
                () -> {
                  List<AnnounceEntry> trackers = th.trackers();
                  int trackerIndex = findTrackerIndex(trackers, url, offset);
                  if (trackerIndex < 0) {
                    return;
                  }
                  trackers.set(trackerIndex, newTracker);
                  th.replaceTrackers(trackers);
                  trackersChanged(th);
                });
          } else {
            UIUtils.showShortMessage(vhRef.get().itemView, R.string.invalid_tracker_url);
          }
        }
      }

      private String getSelectedTrackerURL() {
        if (!Ref.alive(vhRef)) {
          return null;
        }
        return vhRef.get().trackerUrl;
      }
    }

    private static final class OnRemoveTrackerClicked implements View.OnClickListener {
      private final WeakReference<TrackerItemViewHolder> vhRef;

      OnRemoveTrackerClicked(TrackerItemViewHolder vh) {
        vhRef = Ref.weak(vh);
      }

      @Override
      public void onClick(View v) {
        TrackerItemViewHolder viewHolder = Ref.get(vhRef);
        FragmentManager fm = viewHolder != null ? viewHolder.getFragmentManager() : null;
        if (fm == null) {
          return;
        }
        final String url = viewHolder.trackerUrl;
        final int offset = viewHolder.trackerOffset;
        if (url != null) {
          UIUtils.showYesNoDialog(
              fm,
              url,
              R.string.remove_tracker,
              (dialog, which) -> {
                if (Ref.alive(vhRef)) {
                  TrackerItemViewHolder latestViewHolder = vhRef.get();
                  final TorrentHandle th = latestViewHolder.torrentHandle;
                  changeTrackers(
                      latestViewHolder.adapterRef.get(),
                      () -> {
                        List<AnnounceEntry> trackers = th.trackers();
                        int trackerIndex = findTrackerIndex(trackers, url, offset);
                        if (trackerIndex < 0) {
                          return;
                        }
                        trackers.remove(trackerIndex);
                        th.replaceTrackers(trackers);
                        trackersChanged(th);
                      });
                }
              });
        }
      }
    }

    private static int findTrackerIndex(
        List<AnnounceEntry> trackers, String trackerUrl, int trackerOffset) {
      if (trackers == null || trackers.isEmpty()) {
        return -1;
      }
      if (trackerUrl != null) {
        for (int i = 0; i < trackers.size(); i++) {
          if (trackerUrl.equals(trackers.get(i).url())) {
            return i;
          }
        }
      }
      return trackerOffset >= 0 && trackerOffset < trackers.size() ? trackerOffset : -1;
    }
  }

  private static void trackersChanged(TorrentHandle handle) {
    BTEngine engine = BTEngine.getInstanceIfReady();
    if (engine != null) {
      engine.applyNetworkPolicy(handle);
    }
    handle.saveResumeData();
    handle.forceReannounce();
  }

  /** A copy of the torrent's trackers, read from its handle (a call that waits for libtorrent). */
  private static Supplier<List<AnnounceEntry>> readTrackers(UIBittorrentDownload download) {
    return () -> {
      TorrentHandle th = download.getDl().getTorrentHandle();
      List<AnnounceEntry> trackers = th != null ? th.trackers() : null;
      return trackers != null ? new ArrayList<>(trackers) : new ArrayList<>();
    };
  }

  /**
   * Runs a change to the torrent's trackers on the DOWNLOADER thread, then refreshes the list there
   * too (the same serial thread, so the refresh sees the change). jlibtorrent's tracker calls wait
   * for libtorrent's network thread and froze the app on the main thread
   * (frostwire/frostwire#1373).
   */
  private static void changeTrackers(TrackerListAdapter adapter, Runnable change) {
    SystemUtils.postToHandler(SystemUtils.HandlerThreadName.DOWNLOADER, change);
    if (adapter != null) {
      adapter.refreshFromTorrentHandle();
    }
  }

  static final class TrackerListAdapter extends ListAdapter<AnnounceEntry, TrackerItemViewHolder> {
    private final UIBittorrentDownload uiBittorrentDownload;
    private final WeakReference<FragmentManager> fragmentManagerRef;
    private final OffMainQuery<List<AnnounceEntry>> trackersQuery;
    private final Supplier<List<AnnounceEntry>> readTrackers;

    TrackerListAdapter(
        UIBittorrentDownload uiBittorrentDownload,
        FragmentManager fragmentManager,
        OffMainQuery<List<AnnounceEntry>> trackersQuery,
        Supplier<List<AnnounceEntry>> readTrackers) {
      super(new TrackerItemCallback());
      this.uiBittorrentDownload = uiBittorrentDownload;
      this.fragmentManagerRef = Ref.weak(fragmentManager);
      this.trackersQuery = trackersQuery;
      this.readTrackers = readTrackers;
    }

    /**
     * Reads the trackers off the main thread and shows them when they arrive: {@code trackers()}
     * waits for libtorrent's network thread (frostwire/frostwire#1373).
     */
    public void refreshFromTorrentHandle() {
      trackersQuery.run(readTrackers, this::submitList);
    }

    @Override
    public TrackerItemViewHolder onCreateViewHolder(ViewGroup parent, int i) {
      View inflatedView =
          LayoutInflater.from(parent.getContext())
              .inflate(R.layout.view_transfer_detail_tracker_item, parent, false);
      return new TrackerItemViewHolder(
          inflatedView, this, uiBittorrentDownload.getDl().getTorrentHandle());
    }

    @Override
    public void onBindViewHolder(TrackerItemViewHolder trackerItemViewHolder, int i) {
      AnnounceEntry entry = getItem(i);
      trackerItemViewHolder.updateData(entry, i);
    }
  }

  private static final class TrackerItemCallback extends DiffUtil.ItemCallback<AnnounceEntry> {
    @Override
    public boolean areItemsTheSame(AnnounceEntry oldItem, AnnounceEntry newItem) {
      return oldItem.url().equals(newItem.url());
    }

    @Override
    public boolean areContentsTheSame(AnnounceEntry oldItem, AnnounceEntry newItem) {
      return true;
    }
  }
}
