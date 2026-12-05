/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import com.frostwire.jlibtorrent.PeerInfo;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.Vectors;
import com.frostwire.jlibtorrent.swig.peer_info;
import com.frostwire.jlibtorrent.swig.peer_info_vector;
import com.frostwire.util.I2pAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * A jlibtorrent {@link PeerInfo} that also knows the b32 address of an I2P peer, which jlibtorrent
 * 2.1.3.1's wrapper does not copy ({@code peer_info.get_i2p_destination()}). Built off the UI
 * thread, like the wrapper: both read the native peer data. Shared by the Android Peers tab (the
 * desktop has its own copy for now).
 */
public final class I2pAwarePeerInfo extends PeerInfo {

  /** libtorrent's {@code peer_info::i2p_socket} flag (16_bit) in {@link PeerInfo#flags()}. */
  public static final int I2P_SOCKET_FLAG = 1 << 16;

  /** What the address column shows for an I2P peer whose destination libtorrent did not give. */
  public static final String DESTINATION_NOT_AVAILABLE = "i2p://destination-not-available";

  // set in the constructor only; no initializer, PeerInfo's constructor runs first
  private final String i2pAddress;

  I2pAwarePeerInfo(peer_info p) {
    super(p);
    this.i2pAddress = isI2pPeer(flags()) ? addressOf(p) : null;
  }

  /**
   * The peers of a torrent, with the address of the ones that are on I2P. Waits for libtorrent's
   * network thread: never on a UI thread.
   *
   * @param handle the torrent
   * @return one entry per peer
   */
  public static List<PeerInfo> peersOf(TorrentHandle handle) {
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

  /** True when the peer flags say the connection is an I2P socket. */
  public static boolean isI2pPeer(int peerFlags) {
    return (peerFlags & I2P_SOCKET_FLAG) != 0;
  }

  /**
   * The address text of a peer for a peers list: an I2P peer has no IP endpoint, so it is {@code
   * i2p://} and its b32 address, or {@link #DESTINATION_NOT_AVAILABLE}; any other peer is {@code
   * scheme://ip}.
   *
   * @param peerFlags {@link PeerInfo#flags()}
   * @param scheme the connection type text of a clearnet peer ("bt", "uTP", "web_seed"...)
   * @param ip the peer's endpoint, used for a clearnet peer
   * @param i2pAddress the b32 address, or null when unknown
   */
  public static String addressText(int peerFlags, String scheme, String ip, String i2pAddress) {
    if (isI2pPeer(peerFlags)) {
      return i2pAddress != null ? "i2p://" + i2pAddress : DESTINATION_NOT_AVAILABLE;
    }
    return scheme + "://" + ip;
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
