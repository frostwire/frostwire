/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import com.frostwire.jlibtorrent.PeerNetworks;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.swig.torrent_flags_t;

/**
 * How a {@link TorrentNetworkMode} is expressed to libtorrent: the per-torrent network flags
 * ({@code allow_i2p_peers} / {@code allow_clearnet_peers}, libtorrent#9259, jlibtorrent 2.1.3.2).
 *
 * <p>libtorrent only reads those flags when the torrent is added ({@code set_flags} /{@code
 * unset_flags} ignore them) and stores them in the torrent's resume data, where they replace the
 * choice of whoever restores it. Everything here is therefore about the add: {@link
 * #addFlags(TorrentNetworkMode)} for a new torrent, {@link #overrideIn} for a restored one, and
 * {@link #needsReAdd} to tell a running torrent whose flags no longer fit its mode.
 *
 * <p>Mapping, and why {@link TorrentNetworkMode#MIXED} is {@link PeerNetworks#AUTO} and not {@link
 * PeerNetworks#MIXED}: MIXED has always meant "as FrostWire was before the choice existed", which
 * is libtorrent's automatic policy. For an ordinary torrent that is both networks; for a torrent
 * libtorrent treats as an I2P torrent by itself (it has an {@code .i2p} tracker) that is I2P only
 * unless the user's global "allow mixed mode" setting is on, and that global setting keeps working
 * only through AUTO. {@code PeerNetworks.MIXED} would override it for those torrents, so it is for
 * a future explicit "both, whatever the setting" mode, which does not exist. {@code I2P_ONLY} and
 * {@code CLEARNET_ONLY} are enforced by libtorrent itself: no clearnet peers, trackers, DHT, web
 * seeds or local discovery for the first, no I2P peers for the second.
 */
final class TorrentNetworkFlags {

  private TorrentNetworkFlags() {}

  /** The libtorrent network choice that expresses {@code mode}. Never null. */
  static PeerNetworks networksFor(TorrentNetworkMode mode) {
    if (mode == null) {
      return PeerNetworks.AUTO;
    }
    return switch (mode) {
      case I2P_ONLY -> PeerNetworks.I2P_ONLY;
      case CLEARNET_ONLY -> PeerNetworks.CLEARNET_ONLY;
      case MIXED -> PeerNetworks.AUTO;
    };
  }

  /** The network bits to add a torrent of {@code mode} with. */
  static torrent_flags_t addFlags(TorrentNetworkMode mode) {
    return networksFor(mode).flags();
  }

  /**
   * {@code flags} with the network bits of {@code mode} and every other bit kept, whatever network
   * bits it had (a resumed torrent's own, which would otherwise win).
   */
  static torrent_flags_t overrideIn(torrent_flags_t flags, TorrentNetworkMode mode) {
    return networksFor(mode).applyTo(flags);
  }

  /** The mode a torrent running with {@code current} is in. */
  static TorrentNetworkMode modeOf(PeerNetworks current) {
    return switch (current == null ? PeerNetworks.AUTO : current) {
      case I2P_ONLY -> TorrentNetworkMode.I2P_ONLY;
      case CLEARNET_ONLY -> TorrentNetworkMode.CLEARNET_ONLY;
      case AUTO, MIXED -> TorrentNetworkMode.MIXED;
    };
  }

  /** The networks libtorrent has the torrent on right now. */
  static PeerNetworks currentOf(TorrentHandle th) {
    return th.peerNetworks();
  }

  /**
   * Whether a torrent may use the clearnet, as libtorrent decides it.
   *
   * @param current the networks the torrent was added with
   * @param i2pTorrent whether it is an I2P torrent by itself (it has an {@code .i2p} tracker)
   * @param mixedAllowed the user's global "allow mixed mode" setting
   */
  static boolean clearnetAllowed(PeerNetworks current, boolean i2pTorrent, boolean mixedAllowed) {
    return switch (current) {
      case I2P_ONLY -> false;
      case CLEARNET_ONLY, MIXED -> true;
      case AUTO -> !i2pTorrent || mixedAllowed;
    };
  }

  /**
   * Whether a torrent running with {@code current} must be removed and added again to honor {@code
   * mode}. Only the explicit modes are checked: the automatic policy is what libtorrent does with
   * no flags, and is as good as an explicit "both" for a torrent that is not I2P-flagged by itself.
   */
  static boolean needsReAdd(TorrentNetworkMode mode, PeerNetworks current) {
    return switch (mode == null ? TorrentNetworkMode.DEFAULT : mode) {
      case I2P_ONLY -> current != PeerNetworks.I2P_ONLY;
      case CLEARNET_ONLY -> current != PeerNetworks.CLEARNET_ONLY;
      case MIXED -> current == PeerNetworks.I2P_ONLY || current == PeerNetworks.CLEARNET_ONLY;
    };
  }
}
