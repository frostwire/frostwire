/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import com.frostwire.jlibtorrent.PeerInfo;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.Vectors;
import com.frostwire.jlibtorrent.swig.peer_info;
import com.frostwire.jlibtorrent.swig.peer_info_vector;
import com.frostwire.util.I2pAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * A jlibtorrent {@link PeerInfo} that also knows the b32 address of an I2P peer, which
 * jlibtorrent's wrapper does not copy ({@code peer_info.get_i2p_destination()}, jlibtorrent
 * 2.1.3.1). Built off the EDT, like the wrapper: both read the native peer data.
 */
final class I2pAwarePeerInfo extends PeerInfo {

  // set in the constructor only; no initializer, PeerInfo's constructor runs first
  private final String i2pAddress;

  I2pAwarePeerInfo(peer_info p) {
    super(p);
    this.i2pAddress = isI2pPeer(flags()) ? addressOf(p) : null;
  }

  /** The peers of a torrent, with the address of the ones that are on I2P. */
  static List<PeerInfo> peersOf(TorrentHandle handle) {
    peer_info_vector v = new peer_info_vector();
    handle.swig().get_peer_info(v);
    int size = v.size();
    List<PeerInfo> peers = new ArrayList<>(size);
    for (int i = 0; i < size; i++) {
      peers.add(new I2pAwarePeerInfo(v.get(i)));
    }
    return peers;
  }

  /** {@code <base32>.b32.i2p} when this peer is on I2P and libtorrent gave its destination. */
  @Override
  public String i2pAddress() {
    return i2pAddress;
  }

  static boolean isI2pPeer(int peerFlags) {
    return (peerFlags & TransferDetailPeersDataLine.I2P_SOCKET_FLAG) != 0;
  }

  private static String addressOf(peer_info p) {
    try {
      // only valid for an I2P peer: libtorrent answers zeros (or throws) for any other
      return I2pAddress.fromDestinationHash(
          Vectors.byte_vector2bytes(p.get_i2p_destination().to_bytes()));
    } catch (RuntimeException unreadable) {
      return null;
    }
  }
}
