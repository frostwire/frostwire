/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.notifications;

import com.frostwire.mcp.MCPNotification;
import com.google.gson.JsonObject;

/**
 * MCP notification {@code notifications/vpn_status_changed}: a VPN connection appeared or went
 * away.
 */
public class VPNStatusNotification implements MCPNotification {

  private final boolean vpnActive;
  private final boolean dropProtectionEnabled;

  /**
   * Creates the notification.
   *
   * @param vpnActive whether a VPN is now active
   * @param dropProtectionEnabled the current VPN drop protection setting
   */
  public VPNStatusNotification(boolean vpnActive, boolean dropProtectionEnabled) {
    this.vpnActive = vpnActive;
    this.dropProtectionEnabled = dropProtectionEnabled;
  }

  @Override
  public String method() {
    return "notifications/vpn_status_changed";
  }

  @Override
  public JsonObject payload() {
    JsonObject p = new JsonObject();
    p.addProperty("vpnActive", vpnActive);
    p.addProperty("dropProtectionEnabled", dropProtectionEnabled);
    return p;
  }
}
