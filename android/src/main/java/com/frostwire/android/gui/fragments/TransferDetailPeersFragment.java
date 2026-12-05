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

import android.content.res.Resources;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;
import com.frostwire.android.R;
import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.android.gui.util.OffMainQuery;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.AbstractTransferDetailFragment;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.I2pAwarePeerInfo;
import com.frostwire.jlibtorrent.PeerInfo;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * "Peers" tab of the transfer details screen: shows the number of connected peers and a
 * RecyclerView with each peer's details. The peer list is read from libtorrent on the DOWNLOADER
 * handler thread because that call waits on libtorrent's network thread, and applied on the main
 * thread.
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public class TransferDetailPeersFragment extends AbstractTransferDetailFragment {

  private TextView peerNumberTextView;
  private RecyclerView recyclerView;
  private PeersAdapter adapter;
  private final OffMainQuery<List<PeerInfo>> peersQuery =
      OffMainQuery.on(SystemUtils.HandlerThreadName.DOWNLOADER);

  /**
   * Creates the fragment with the {@code fragment_transfer_detail_peers} layout; required by the
   * FragmentManager.
   */
  public TransferDetailPeersFragment() {
    super(R.layout.fragment_transfer_detail_peers);
  }

  @Override
  public void onResume() {
    super.onResume();
    if (uiBittorrentDownload == null) {
      return;
    }
    if (adapter == null && isAdded()) {
      adapter = new PeersAdapter();
    }
    updateComponents();
  }

  @Override
  protected int getTabTitleStringId() {
    return R.string.peers;
  }

  @Override
  public void ensureComponentsReferenced(View rootView) {
    peerNumberTextView = findView(rootView, R.id.fragment_transfer_detail_peers_number);
    recyclerView = findView(rootView, R.id.fragment_transfer_detail_peers_recyclerview);
    recyclerView.setLayoutManager(new LinearLayoutManager(getActivity()));
    if (recyclerView.getItemAnimator() instanceof SimpleItemAnimator) {
      ((SimpleItemAnimator) recyclerView.getItemAnimator()).setSupportsChangeAnimations(false);
    }
  }

  @Override
  protected void updateComponents() {
    if (uiBittorrentDownload == null) {
      return;
    }
    if (recyclerView.getAdapter() == null) {
      recyclerView.setAdapter(adapter);
    }
    if (adapter != null) {
      // peerInfo() waits for libtorrent's network thread: read it off the main thread
      // (frostwire/frostwire#1373).
      final UIBittorrentDownload download = uiBittorrentDownload;
      peersQuery.run(
          () -> I2pAwarePeerInfo.peersOf(download.getDl().getTorrentHandle()),
          peerInfos -> {
            if (!isAdded() || adapter == null) {
              return;
            }
            adapter.updatePeers(peerInfos);
            peerNumberTextView.setText(getString(R.string.n_peers, peerInfos.size()));
          });
    }
  }

  private static final class PeerItemViewHolder extends RecyclerView.ViewHolder {
    @SuppressWarnings("unused")
    private int
        offset; // could be used for click listeners on peers, say to remove/throttle, copy ip:port

    private final TextView addressTextView;
    // private final TextView rttTextView;
    private final TextView clientTextView;
    private final TextView downSpeedTextView;
    private final TextView upSpeedTextView;
    private final TextView sourceTypeTextView;
    private TextView downloadedTextView;
    private TextView uploadedTextView;

    enum PeerSourceType {
      tracker(0x1, R.string.tracker),
      dht(0x2, R.string.dht),
      pex(0x4, R.string.pex),
      lsd(0x8, R.string.lsd);

      private final int bitFlag;
      private final int stringId;

      PeerSourceType(int bitFlag, int stringId) {
        this.bitFlag = bitFlag;
        this.stringId = stringId;
      }

      public static int getSourceStringId(int sourceFlags) {
        int peerSourceStringId = -1;
        for (PeerSourceType ps_enum : PeerSourceType.values()) {
          if ((sourceFlags & ps_enum.bitFlag) == ps_enum.bitFlag) {
            peerSourceStringId = ps_enum.stringId;
            break;
          }
        }
        return peerSourceStringId;
      }
    }

    public PeerItemViewHolder(View v) {
      super(v);
      addressTextView = v.findViewById(R.id.view_transfer_detail_peer_item_address);
      // rttTextView = v.findViewById(R.id.view_transfer_detail_peer_item_rtt);
      clientTextView = v.findViewById(R.id.view_transfer_detail_peer_item_client);
      downSpeedTextView = v.findViewById(R.id.view_transfer_detail_peer_item_down_speed);
      upSpeedTextView = v.findViewById(R.id.view_transfer_detail_peer_item_up_speed);
      sourceTypeTextView = v.findViewById(R.id.view_transfer_detail_peer_source_type);
      downloadedTextView = v.findViewById(R.id.view_transfer_detail_peer_downloaded);
      uploadedTextView = v.findViewById(R.id.view_transfer_detail_peer_uploaded);
      downloadedTextView = v.findViewById(R.id.view_transfer_detail_peer_downloaded);
      uploadedTextView = v.findViewById(R.id.view_transfer_detail_peer_uploaded);
    }

    public void updateData(PeerInfo peer, int offset) {
      this.offset = offset;
      Resources r = itemView.getResources();

      String i2pAddress =
          peer instanceof I2pAwarePeerInfo ? ((I2pAwarePeerInfo) peer).i2pAddress() : null;
      addressTextView.setText(
          I2pAwarePeerInfo.addressText(
              peer.flags(),
              connectionTypeAsString(peer.connectionType(), peer.flags()),
              peer.ip(),
              i2pAddress));

      // int rtt = peer.getRtt();
      // rttTextView.setText(r.getString(R.string.rtt_ms, rtt));

      String client = peer.client();

      if (client.isEmpty()) {
        client = r.getString(R.string.unknown);
      }
      clientTextView.setText(client);

      downSpeedTextView.setText(UIUtils.getBytesInHuman(peer.downSpeed()) + "/s");
      upSpeedTextView.setText(UIUtils.getBytesInHuman(peer.upSpeed()) + "/s");

      int source = peer.source();
      int peerSourceStringId = PeerSourceType.getSourceStringId(source);
      if (peerSourceStringId != -1) {
        sourceTypeTextView.setText(
            r.getString(R.string.source_type, r.getString(peerSourceStringId)));
      }

      String totalDownloadedInHumanBytes =
          r.getString(R.string.downloaded_n, UIUtils.getBytesInHuman(peer.totalDownload()));
      downloadedTextView.setText(totalDownloadedInHumanBytes);
      String totalUploadedInHumanBytes =
          r.getString(R.string.uploaded_n, UIUtils.getBytesInHuman(peer.totalUpload()));
      uploadedTextView.setText(totalUploadedInHumanBytes);
    }
  }

  private static final int utp_socket = 1 << 17;

  private static String connectionTypeAsString(PeerInfo.ConnectionType t, int flags) {
    switch (t) {
      case WEB_SEED:
        return "web_seed";
      case HTTP_SEED:
        return "http_seed";
      default:
        return (flags & utp_socket) == utp_socket ? "uTP" : "bt";
    }
  }

  private static final class PeersAdapter extends ListAdapter<PeerInfo, PeerItemViewHolder> {

    public PeersAdapter() {
      super(new PeerInfoItemCallback());
    }

    public void updatePeers(List<PeerInfo> peerInfos) {
      if (peerInfos == null) {
        peerInfos = Collections.emptyList();
      }
      List<PeerInfo> sorted = new ArrayList<>(peerInfos);
      Collections.sort(
          sorted,
          (o1, o2) ->
              -Long.compare(
                  o1.totalDownload() + o1.totalUpload(), o2.totalDownload() + o2.totalUpload()));
      submitList(sorted);
    }

    @Override
    public PeerItemViewHolder onCreateViewHolder(ViewGroup parent, int i) {
      View inflatedView =
          LayoutInflater.from(parent.getContext())
              .inflate(R.layout.view_transfer_detail_peer_item, parent, false);
      return new PeerItemViewHolder(inflatedView);
    }

    @Override
    public void onBindViewHolder(PeerItemViewHolder peerItemViewHolder, int i) {
      PeerInfo peer = getItem(i);
      if (peer != null) {
        peerItemViewHolder.updateData(peer, i);
      }
    }
  }

  /**
   * What tells one peer from another in the list: an I2P peer has no IP endpoint (they all read the
   * same), so its b32 address is its identity; any other peer is its endpoint.
   */
  static String identityOf(PeerInfo peer) {
    if (peer instanceof I2pAwarePeerInfo) {
      String i2pAddress = ((I2pAwarePeerInfo) peer).i2pAddress();
      if (i2pAddress != null) {
        return i2pAddress;
      }
    }
    return peer.ip();
  }

  private static final class PeerInfoItemCallback extends DiffUtil.ItemCallback<PeerInfo> {
    @Override
    public boolean areItemsTheSame(PeerInfo oldItem, PeerInfo newItem) {
      return identityOf(oldItem).equals(identityOf(newItem));
    }

    @Override
    public boolean areContentsTheSame(PeerInfo oldItem, PeerInfo newItem) {
      return oldItem.downSpeed() == newItem.downSpeed()
          && oldItem.upSpeed() == newItem.upSpeed()
          && oldItem.totalDownload() == newItem.totalDownload()
          && oldItem.totalUpload() == newItem.totalUpload()
          && oldItem.client().equals(newItem.client())
          && oldItem.source() == newItem.source();
    }
  }
}
