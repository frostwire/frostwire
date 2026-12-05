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

package com.limegroup.gnutella.settings;

import org.limewire.setting.BooleanSetting;
import org.limewire.setting.IntSetting;
import org.limewire.setting.StringSetting;

/** Settings for connections. */
public final class ConnectionSettings extends LimeProps {
  /** Constants for proxy settings */
  public static final int C_NO_PROXY = 0;

  /** Proxy type value for a SOCKS4 proxy. */
  public static final int C_SOCKS4_PROXY = 4;

  /** Proxy type value for a SOCKS5 proxy. */
  public static final int C_SOCKS5_PROXY = 5;

  /** Proxy type value for an HTTP proxy. */
  public static final int C_HTTP_PROXY = 1;

  /**
   * First port, inclusive, of the range the BitTorrent engine may listen on when {@link
   * #MANUAL_PORT_RANGE} is enabled. The default is 37000.
   */
  public static final IntSetting PORT_RANGE_0 = FACTORY.createIntSetting("PORT_RANGE_0", 37000);

  /**
   * Last port, inclusive, of the range the BitTorrent engine may listen on when {@link
   * #MANUAL_PORT_RANGE} is enabled. The default is 57000.
   */
  public static final IntSetting PORT_RANGE_1 = FACTORY.createIntSetting("PORT_RANGE_1", 57000);

  /**
   * Whether the listen port is picked from the user's {@link #PORT_RANGE_0} to {@link
   * #PORT_RANGE_1} instead of a random port inside the default range.
   */
  public static final BooleanSetting MANUAL_PORT_RANGE =
      FACTORY.createBooleanSetting("MANUAL_PORT_RANGE", false);

  /** Whether or not to bind to a specific address for outgoing connections. */
  public static final BooleanSetting USE_CUSTOM_NETWORK_INTERFACE =
      FACTORY.createBooleanSetting("CUSTOM_NETWORK_INTERFACE", false);

  /** The inetaddress to use if we're using a custom interface for binding. */
  public static final StringSetting CUSTOM_INETADRESS_NO_PORT =
      FACTORY.createStringSetting("CUSTOM_INETADRESS_TO_BIND", "0.0.0.0");

  /** Setting for the address of the proxy */
  public static final StringSetting PROXY_HOST = FACTORY.createStringSetting("PROXY_HOST", "");

  /** Setting for the port of the proxy */
  public static final IntSetting PROXY_PORT = FACTORY.createIntSetting("PROXY_PORT", 0);

  /** Setting for which proxy type to use or if any at all */
  public static final IntSetting CONNECTION_METHOD =
      FACTORY.createIntSetting("CONNECTION_TYPE", C_NO_PROXY);

  /** Setting for whether or not to authenticate at the remote proxy */
  public static final BooleanSetting PROXY_AUTHENTICATE =
      FACTORY.createBooleanSetting("PROXY_AUTHENTICATE", false);

  /** Setting for the username to use for the proxy */
  public static final StringSetting PROXY_USERNAME =
      FACTORY.createStringSetting("PROXY_USERNAME", "");

  /** Setting for the password to use for the proxy */
  public static final StringSetting PROXY_PASS = FACTORY.createStringSetting("PROXY_PASS", "");

  /**
   * setting that governs if BitTorrent engine can start if there is no VPN (if true it can only
   * start with VPN active)
   */
  public static final BooleanSetting VPN_DROP_PROTECTION =
      FACTORY.createBooleanSetting("VPN_DROP_PROTECTION", false);

  /** I2P Configuration Settings */
  public static final BooleanSetting I2P_ENABLED =
      FACTORY.createBooleanSetting("I2P_ENABLED", false);

  /**
   * Host of the external I2P router's SAM bridge used when {@link #I2P_ENABLED} is on; the built-in
   * router always uses 127.0.0.1.
   */
  public static final StringSetting I2P_HOSTNAME =
      FACTORY.createStringSetting("I2P_HOSTNAME", "127.0.0.1");

  /** TCP port of the external I2P router's SAM bridge. The default is 7656, the usual SAM port. */
  public static final IntSetting I2P_PORT = FACTORY.createIntSetting("I2P_PORT", 7656);

  /**
   * Whether the engine may mix I2P peers with clearnet peers in the same torrent (libtorrent's
   * {@code allow_i2p_mixed}).
   */
  public static final BooleanSetting I2P_ALLOW_MIXED =
      FACTORY.createBooleanSetting("I2P_ALLOW_MIXED", false);

  /**
   * The network a torrent or magnet is added with when the user has not chosen one for it: the name
   * of a {@code TorrentNetworkMode} ({@code MIXED}, {@code I2P_ONLY} or {@code CLEARNET_ONLY}).
   * Read it with {@code TorrentNetworkChoice.newTorrentDefault()}, which turns an unknown value
   * into Mixed.
   */
  public static final StringSetting I2P_DEFAULT_NETWORK_MODE =
      FACTORY.createStringSetting("I2P_DEFAULT_NETWORK_MODE", "MIXED");

  /**
   * Number of inbound I2P tunnels per session, passed to libtorrent as {@code
   * i2p_inbound_quantity}.
   */
  public static final IntSetting I2P_INBOUND_QUANTITY =
      FACTORY.createIntSetting("I2P_INBOUND_QUANTITY", 3);

  /**
   * Number of outbound I2P tunnels per session, passed to libtorrent as {@code
   * i2p_outbound_quantity}.
   */
  public static final IntSetting I2P_OUTBOUND_QUANTITY =
      FACTORY.createIntSetting("I2P_OUTBOUND_QUANTITY", 3);

  /**
   * Number of hops of each inbound I2P tunnel, passed to libtorrent as {@code i2p_inbound_length}.
   */
  public static final IntSetting I2P_INBOUND_LENGTH =
      FACTORY.createIntSetting("I2P_INBOUND_LENGTH", 3);

  /**
   * Number of hops of each outbound I2P tunnel, passed to libtorrent as {@code
   * i2p_outbound_length}.
   */
  public static final IntSetting I2P_OUTBOUND_LENGTH =
      FACTORY.createIntSetting("I2P_OUTBOUND_LENGTH", 3);

  /**
   * The port FrostWire's own I2P router offers its SAM bridge on (not 7656, which other routers
   * use).
   */
  public static final IntSetting I2P_BUILTIN_SAM_PORT =
      FACTORY.createIntSetting("I2P_BUILTIN_SAM_PORT", 17656);

  /** The loopback port the built-in router's I2CP interface listens on. */
  public static final IntSetting I2P_BUILTIN_I2CP_PORT =
      FACTORY.createIntSetting("I2P_BUILTIN_I2CP_PORT", 17654);

  /** Gateway address to use for NAT-PMP instead of the detected one; empty means no override. */
  public static final StringSetting NATPMP_GATEWAY =
      FACTORY.createStringSetting("NATPMP_GATEWAY", "");

  /**
   * Lease duration, in seconds, requested for NAT-PMP port mappings. The Options pane rejects
   * values of 0 or less.
   */
  public static final IntSetting NATPMP_LEASE_DURATION =
      FACTORY.createIntSetting("NATPMP_LEASE_DURATION", 3600);

  /**
   * Whether the engine accepts more than one connection from the same peer ID, the "Allow multiple
   * connections from the same peer ID" checkbox of the BitTorrent options. Off by default.
   */
  public static final BooleanSetting ALLOW_MULTIPLE_CONNECTIONS_PER_PID =
      FACTORY.createBooleanSetting("ALLOW_MULTIPLE_CONNECTIONS_PER_PID", false);

  private ConnectionSettings() {}
}
