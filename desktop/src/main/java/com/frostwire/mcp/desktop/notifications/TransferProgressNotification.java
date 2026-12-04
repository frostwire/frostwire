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
 * MCP notification {@code notifications/transfer_progress}: periodic progress of a downloading
 * transfer.
 */
public class TransferProgressNotification implements MCPNotification {

  private final String downloadId;
  private final int progress;
  private final long downloadSpeed;
  private final long uploadSpeed;
  private final long eta;
  private final long downloaded;
  private final long uploaded;

  /**
   * Creates the notification.
   *
   * @param downloadId the transfer's info hash
   * @param progress percentage, 0 to 100
   * @param downloadSpeed bytes per second
   * @param uploadSpeed bytes per second
   * @param eta estimated seconds to completion, -1 when it cannot be estimated
   * @param downloaded bytes received
   * @param uploaded bytes sent
   */
  public TransferProgressNotification(
      String downloadId,
      int progress,
      long downloadSpeed,
      long uploadSpeed,
      long eta,
      long downloaded,
      long uploaded) {
    this.downloadId = downloadId;
    this.progress = progress;
    this.downloadSpeed = downloadSpeed;
    this.uploadSpeed = uploadSpeed;
    this.eta = eta;
    this.downloaded = downloaded;
    this.uploaded = uploaded;
  }

  @Override
  public String method() {
    return "notifications/transfer_progress";
  }

  @Override
  public JsonObject payload() {
    JsonObject p = new JsonObject();
    p.addProperty("downloadId", downloadId);
    p.addProperty("progress", progress);
    p.addProperty("downloadSpeed", downloadSpeed);
    p.addProperty("uploadSpeed", uploadSpeed);
    p.addProperty("eta", eta);
    p.addProperty("downloaded", downloaded);
    p.addProperty("uploaded", uploaded);
    return p;
  }
}
