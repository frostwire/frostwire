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

  public static final int C_SOCKS4_PROXY = 4;
  public static final int C_SOCKS5_PROXY = 5;
  public static final int C_HTTP_PROXY = 1;
  public static final IntSetting PORT_RANGE_0 = FACTORY.createIntSetting("PORT_RANGE_0", 37000);
  public static final IntSetting PORT_RANGE_1 = FACTORY.createIntSetting("PORT_RANGE_1", 57000);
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

  public static final StringSetting I2P_HOSTNAME =
      FACTORY.createStringSetting("I2P_HOSTNAME", "127.0.0.1");
  public static final IntSetting I2P_PORT = FACTORY.createIntSetting("I2P_PORT", 7656);
  public static final BooleanSetting I2P_ALLOW_MIXED =
      FACTORY.createBooleanSetting("I2P_ALLOW_MIXED", false);
  public static final IntSetting I2P_INBOUND_QUANTITY =
      FACTORY.createIntSetting("I2P_INBOUND_QUANTITY", 3);
  public static final IntSetting I2P_OUTBOUND_QUANTITY =
      FACTORY.createIntSetting("I2P_OUTBOUND_QUANTITY", 3);
  public static final IntSetting I2P_INBOUND_LENGTH =
      FACTORY.createIntSetting("I2P_INBOUND_LENGTH", 3);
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

  public static final StringSetting NATPMP_GATEWAY =
      FACTORY.createStringSetting("NATPMP_GATEWAY", "");
  public static final IntSetting NATPMP_LEASE_DURATION =
      FACTORY.createIntSetting("NATPMP_LEASE_DURATION", 3600);
  public static final BooleanSetting ALLOW_MULTIPLE_CONNECTIONS_PER_PID =
      FACTORY.createBooleanSetting("ALLOW_MULTIPLE_CONNECTIONS_PER_PID", false);

  private ConnectionSettings() {}
}
