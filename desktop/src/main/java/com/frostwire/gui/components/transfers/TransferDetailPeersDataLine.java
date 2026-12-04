/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa), Jose Molina (@votaguz)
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

package com.frostwire.gui.components.transfers;

import com.frostwire.jlibtorrent.PeerInfo;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.tables.AbstractDataLine;
import com.limegroup.gnutella.gui.tables.LimeTableColumn;
import com.limegroup.gnutella.gui.tables.SizeHolder;
import com.limegroup.gnutella.gui.tables.SpeedRenderer;

/** One row of the Peers table, filled from a {@link TransferDetailPeers.PeerItemHolder}. */
public final class TransferDetailPeersDataLine
    extends AbstractDataLine<TransferDetailPeers.PeerItemHolder> {
  private static final int IP_COLUMN_ID = 0;
  private static final int CLIENT_COLUMN_ID = 1;
  private static final int FLAGS_COLUMN_ID = 2;
  private static final int SOURCE_COLUMN_ID = 3;
  private static final int PROGRESS_COLUMN_ID = 4;
  private static final int DOWNLOADED_COLUMN_ID = 5;
  private static final int UPLOADED_COLUMN_ID = 6;
  private static final int DOWN_SPEED_COLUMN_ID = 7;
  private static final int UP_SPEED_COLUMN_ID = 8;
  // PEER SOURCE FLAGS
  private static final byte tracker = 1;
  private static final byte dht = 1 << 1;
  private static final byte pex = 1 << 2;
  private static final byte lsd = 1 << 3;
  private static final byte resume_data = 1 << 4;
  private static final byte incoming = 1 << 5;
  // PEER INFO FLAGS
  private static final int interesting = 1;
  private static final int choked = 1 << 1;
  private static final int remote_interested = 1 << 2;
  private static final int remote_choked = 1 << 3;
  // private static final int supports_extensions = 1 << 4;
  private static final int local_connection = 1 << 5;
  private static final int handshake = 1 << 6;
  // private static final int connecting = 1 << 7;
  // private static final int queued = 1 << 8;
  // private static final int on_parole = 1 << 9;
  // private static final int seed = 1 << 10;
  private static final int optimistic_unchoke = 1 << 11;
  private static final int snubbed = 1 << 12;
  // private static final int upload_only = 1 << 13;
  // private static final int endgame_mode = 1 << 14;
  // private static final int holepunched = 1 << 15;
  static final int I2P_SOCKET_FLAG = 1 << 16;
  private static final int i2p_socket = I2P_SOCKET_FLAG;
  private static final int utp_socket = 1 << 17;
  private static final int ssl_socket = 1 << 18;
  private static final int rc4_encrypted = 1 << 19;
  private static final int plaintext_encrypted = 1 << 20;
  private static final LimeTableColumn[] columns =
      new LimeTableColumn[] {
        new LimeTableColumn(IP_COLUMN_ID, "IP", I18n.tr("IP"), 180, true, true, true, String.class),
        new LimeTableColumn(
            CLIENT_COLUMN_ID, "CLIENT", I18n.tr("Client"), 120, true, true, true, String.class),
        new LimeTableColumn(
            FLAGS_COLUMN_ID, "FLAGS", I18n.tr("Flags"), 70, true, true, true, String.class),
        new LimeTableColumn(
            SOURCE_COLUMN_ID, "SOURCE", I18n.tr("Source"), 100, true, true, true, String.class),
        new LimeTableColumn(
            PROGRESS_COLUMN_ID,
            "PROGRESS",
            I18n.tr("Progress"),
            100,
            true,
            true,
            false,
            String.class),
        new LimeTableColumn(
            DOWNLOADED_COLUMN_ID,
            "DOWNLOADED",
            I18n.tr("Downloaded"),
            80,
            true,
            true,
            false,
            SizeHolder.class),
        new LimeTableColumn(
            UPLOADED_COLUMN_ID,
            "UPLOADED",
            I18n.tr("Uploaded"),
            80,
            true,
            true,
            false,
            SizeHolder.class),
        new LimeTableColumn(
            DOWN_SPEED_COLUMN_ID,
            "DOWN_SPEED",
            I18n.tr("Down Speed"),
            130,
            true,
            true,
            false,
            SpeedRenderer.class),
        new LimeTableColumn(
            UP_SPEED_COLUMN_ID,
            "UP_SPEED",
            I18n.tr("Up Speed"),
            130,
            true,
            true,
            true,
            SpeedRenderer.class),
      };

  /** Creates an empty row; the holder is attached afterwards through the data line API. */
  public TransferDetailPeersDataLine() {}

  @Override
  public int getColumnCount() {
    return columns.length;
  }

  @Override
  public LimeTableColumn getColumn(int col) {
    return columns[col];
  }

  @Override
  public boolean isDynamic(int col) {
    return false;
  }

  @Override
  public boolean isClippable(int col) {
    return false;
  }

  @Override
  public Object getValueAt(int col) {
    final TransferDetailPeers.PeerItemHolder holder = getInitializeObject();
    if (holder == null) {
      return null;
    }
    PeerInfo peer = holder.peerItem;
    switch (col) {
      case IP_COLUMN_ID:
        return holder.address;
      case CLIENT_COLUMN_ID:
        return holder.client;
      case FLAGS_COLUMN_ID:
        return holder.flags;
      case SOURCE_COLUMN_ID:
        return holder.source;
      case DOWNLOADED_COLUMN_ID:
        return new SizeHolder(holder.peerItem.totalDownload());
      case PROGRESS_COLUMN_ID:
        return holder.progress;
      case UPLOADED_COLUMN_ID:
        return new SizeHolder(holder.peerItem.totalUpload());
      case DOWN_SPEED_COLUMN_ID:
        return (double) peer.downSpeed() / 1024;
      case UP_SPEED_COLUMN_ID:
        return (double) peer.upSpeed() / 1024;
    }
    return null;
  }

  /** tracker = 0_bit dht = 1_bit pex = 2_bit lsd = 3_bit resume_data = 4_bit incoming = 5_bit */
  static String getSourceAsString(byte source) {
    StringBuilder sb = new StringBuilder();
    if ((source & tracker) == tracker) {
      sb.append("Tracker "); // purposefully not-translatable
    }
    if ((source & dht) == dht) {
      sb.append("DHT ");
    }
    if ((source & pex) == pex) {
      sb.append("PEX ");
    }
    if ((source & lsd) == lsd) {
      sb.append("LSD ");
    }
    if ((source & resume_data) == resume_data) {
      sb.append(I18n.tr("Resumed")).append(" ");
    }
    if ((source & incoming) == incoming) {
      sb.append(I18n.tr("Incoming")).append(" ");
    }
    return sb.toString();
  }

  /**
   * According to uTorrent's FAQ this is what their flag column means D = Currently downloading
   * (interested and not choked) d = Your client wants to download, but peer doesn't want to send
   * (interested and choked) U = Currently uploading (interested and not choked) u = Peer wants your
   * client to upload, but your client doesn't want to (interested and choked) O = Optimistic
   * unchoke S = Peer is snubbed I = Peer is an incoming connection K = Peer is unchoking your
   * client, but your client is not interested ? = Your client unchoked the peer but the peer is not
   * interested X = Peer was included in peerlists obtained through Peer Exchange (PEX) or an IPv6
   * peer told you its IPv4 address. H = Peer was obtained through DHT. E = Peer is using Protocol
   * Encryption (all traffic) e = Peer is using Protocol Encryption (handshake) P = Peer is using
   * uTorrent uTP L = Peer is local (discovered through network broadcast, or in reserved local IP
   * ranges)
   *
   * <p>And these are the flags we have in libtorrent (peer_info.hpp)
   * https://github.com/arvidn/libtorrent/blob/master/include/libtorrent/peer_info.hpp#L94
   *
   * <p>interesting = 0_bit (we are interested) choked = 1_bit (we choke them) remote_interested =
   * 2_bit (they are interested) remote_choked = 3_bit (they choked us) supports_extensions = 4_bit
   * local_connection = 5_bit handshake = 6_bit connecting = 7_bit queued = 8_bit on_parole = 9_bit
   * seed = 10_bit optimistic_unchoke = 11_bit snubbed = 12_bit upload_only = 13_bit endgame_mode =
   * 14_bit holepunched = 15_bit i2p_socket = 16_bit utp_socket = 17_bit ssl_socket = 18_bit
   * rc4_encrypted = 19_bit plaintext_encrypted = 20_bit
   */
  static String getFlagsAsString(int flags, int sourceFlags) {
    StringBuilder sb = new StringBuilder();
    // D = Currently downloading (interested and not choked)
    if ((flags & interesting) == interesting && (flags & remote_choked) == 0) {
      sb.append("D");
    }
    // d = Your client wants to download, but peer doesn't want to send (interested and choked)
    if ((flags & interesting) == interesting && (flags & remote_choked) == remote_choked) {
      sb.append("d");
    }
    // U = Currently uploading (interested and not choked)
    if ((flags & remote_interested) == remote_interested && (flags & choked) == 0) {
      sb.append("U");
    }
    // u = Peer wants your client to upload, but your client doesn't want to (interested and choked)
    if ((flags & remote_interested) == remote_interested && (flags & choked) == choked) {
      sb.append("u");
    }
    // O = Optimistic unchoke
    if ((flags & optimistic_unchoke) == optimistic_unchoke) {
      sb.append("O");
    }
    // S = Peer is snubbed
    if ((flags & snubbed) == snubbed) {
      sb.append("S");
    }
    // I = Peer is an incoming connection
    // local_connection = If this flag is not set, this peer connection was opened by this peer
    // connecting to us.
    if ((flags & local_connection) == 0) {
      sb.append("I");
    }
    // K = Peer is unchoking your client, but your client is not interested
    if ((flags & interesting) == 0 && (flags & remote_choked) == 0) {
      sb.append("K");
    }
    // ? = Your client unchoked the peer but the peer is not interested
    if ((flags & remote_interested) == 0 && (flags & choked) == 0) {
      sb.append("?");
    }
    // X = Peer was included in peerlists obtained through Peer Exchange (PEX) or an IPv6 peer told
    // you its IPv4 address.
    if ((sourceFlags & pex) == pex) {
      sb.append("X");
    }
    // H = Peer was obtained through DHT.
    if ((sourceFlags & dht) == dht) {
      sb.append("H");
    }
    // E = Peer is using Protocol Encryption (all traffic)
    if ((flags & plaintext_encrypted) == plaintext_encrypted
        || (flags & rc4_encrypted) == rc4_encrypted
        || (flags & ssl_socket) == ssl_socket) {
      sb.append("E");
    }
    // e = Peer is using Protocol Encryption (handshake)
    if ((flags & handshake) == handshake
        && ((flags & plaintext_encrypted) == plaintext_encrypted
            || (flags & rc4_encrypted) == rc4_encrypted
            || (flags & ssl_socket) == ssl_socket)) {
      sb.append("e");
    }
    // P = Peer is using uTorrent uTP
    if ((flags & utp_socket) == utp_socket) {
      sb.append("P");
    }
    // i = Peer is on the I2P network (the address column shows its b32 address)
    if ((flags & i2p_socket) == i2p_socket) {
      sb.append("i");
    }
    // L = Peer is local (discovered through network broadcast, or in reserved local IP ranges)
    // BUGGY FLAG: if ((flags & local_connection) == local_connection) {
    if ((sourceFlags & lsd) == lsd) {
      sb.append("L");
    }
    return sb.toString();
  }

  private static String connectionTypeAsString(PeerInfo.ConnectionType t, int flags) {
    if ((flags & i2p_socket) == i2p_socket) {
      return "i2p";
    }
    switch (t) {
      case WEB_SEED:
        return "web_seed";
      case HTTP_SEED:
        return "http_seed";
      default:
        return (flags & utp_socket) == utp_socket ? "uTP" : "bt";
    }
  }

  @Override
  public int getTypeAheadColumn() {
    return 0;
  }

  /**
   * Returns the address text of a peer: its scheme and endpoint, or for an I2P peer its {@code
   * i2p://} b32 address, or {@code i2p://destination-not-available} when libtorrent did not provide
   * it.
   *
   * @param peer the peer to describe
   */
  public static String getBittorrentAddress(PeerInfo peer) {
    String i2pAddress =
        peer instanceof I2pAwarePeerInfo ? ((I2pAwarePeerInfo) peer).i2pAddress() : null;
    return addressOf(peer.connectionType(), peer.flags(), peer.ip(), i2pAddress);
  }

  /**
   * The address column text: scheme and endpoint. An I2P peer has no IP endpoint: it shows its b32
   * address when libtorrent gave it, "i2p://destination-not-available" otherwise.
   */
  static String addressOf(PeerInfo.ConnectionType type, int flags, String ip, String i2pAddress) {
    if ((flags & i2p_socket) == i2p_socket) {
      return i2pAddress != null ? "i2p://" + i2pAddress : "i2p://destination-not-available";
    }
    return connectionTypeAsString(type, flags) + "://" + ip;
  }
}
