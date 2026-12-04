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
 * MCP notification {@code notifications/transfer_state_changed}: a transfer went from one state to
 * another.
 */
public class TransferStateNotification implements MCPNotification {

  private final String downloadId;
  private final String oldState;
  private final String newState;
  private final int progress;

  /**
   * Creates the notification.
   *
   * @param downloadId the transfer's info hash
   * @param oldState previous state name, "UNKNOWN" when it was not known
   * @param newState new state name
   * @param progress percentage, 0 to 100
   */
  public TransferStateNotification(
      String downloadId, String oldState, String newState, int progress) {
    this.downloadId = downloadId;
    this.oldState = oldState;
    this.newState = newState;
    this.progress = progress;
  }

  @Override
  public String method() {
    return "notifications/transfer_state_changed";
  }

  @Override
  public JsonObject payload() {
    JsonObject p = new JsonObject();
    p.addProperty("downloadId", downloadId);
    p.addProperty("oldState", oldState);
    p.addProperty("newState", newState);
    p.addProperty("progress", progress);
    return p;
  }
}
