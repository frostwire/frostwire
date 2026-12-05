/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import com.frostwire.jlibtorrent.SettingsPack;
import com.frostwire.jlibtorrent.swig.settings_pack;

/**
 * The libtorrent settings that point the engine at an I2P router's SAM bridge, shared by desktop
 * and Android.
 */
public final class I2pEngineSettings {

  private I2pEngineSettings() {}

  /**
   * Puts the I2P part of a settings pack: the SAM bridge's address and the tunnel options when
   * {@code enabled}, an empty host (which turns I2P off) otherwise.
   *
   * @param settings the pack to fill
   * @param enabled whether libtorrent should use I2P at all
   * @param host SAM bridge host
   * @param port SAM bridge port
   * @param allowMixed whether I2P peers may be mixed with clearnet peers
   * @param inboundQuantity number of inbound tunnels
   * @param outboundQuantity number of outbound tunnels
   * @param inboundLength hops of each inbound tunnel
   * @param outboundLength hops of each outbound tunnel
   */
  public static void fill(
      SettingsPack settings,
      boolean enabled,
      String host,
      int port,
      boolean allowMixed,
      int inboundQuantity,
      int outboundQuantity,
      int inboundLength,
      int outboundLength) {
    if (enabled && host != null && !host.isEmpty()) {
      settings.setString(settings_pack.string_types.i2p_hostname.swigValue(), host);
      settings.setInteger(settings_pack.int_types.i2p_port.swigValue(), port);
      settings.setBoolean(settings_pack.bool_types.allow_i2p_mixed.swigValue(), allowMixed);
      settings.setInteger(
          settings_pack.int_types.i2p_inbound_quantity.swigValue(), inboundQuantity);
      settings.setInteger(
          settings_pack.int_types.i2p_outbound_quantity.swigValue(), outboundQuantity);
      settings.setInteger(settings_pack.int_types.i2p_inbound_length.swigValue(), inboundLength);
      settings.setInteger(settings_pack.int_types.i2p_outbound_length.swigValue(), outboundLength);
    } else {
      settings.setString(settings_pack.string_types.i2p_hostname.swigValue(), "");
    }
  }
}
