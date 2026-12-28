/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.transfer;

import com.frostwire.bittorrent.BTDownload;
import com.frostwire.mcp.MCPTool;
import com.frostwire.mcp.desktop.adapters.TransferAdapter;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.concurrent.CompletableFuture;

/**
 * MCP tool {@code frostwire_transfer_set_speed_limit}: Set download and/or upload speed limits for
 * a torrent transfer (KB/s, 0 = unlimited). Takes the {@code downloadId} and optional {@code
 * downloadLimit} and {@code uploadLimit}, in KB/s, and answers with both in KB/s. 1 KB is 1024
 * bytes, as in the transfer's details.
 */
public class TransferSpeedLimitTool implements MCPTool {
  private static final int BYTES_PER_KB = 1024;

  /** Libtorrent takes the limit as an int of bytes per second. */
  private static final int MAX_KB = Integer.MAX_VALUE / BYTES_PER_KB;

  @Override
  public String name() {
    return "frostwire_transfer_set_speed_limit";
  }

  @Override
  public String description() {
    return "Set download and/or upload speed limits for a torrent transfer (KB/s, 0 = unlimited)";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");
    JsonObject properties = new JsonObject();
    JsonObject downloadId = new JsonObject();
    downloadId.addProperty("type", "string");
    downloadId.addProperty("description", "The info hash of the download");
    properties.add("downloadId", downloadId);
    JsonObject downloadLimit = new JsonObject();
    downloadLimit.addProperty("type", "integer");
    downloadLimit.addProperty(
        "description", "Download speed limit in KB/s, 1 KB = 1024 bytes (0 = unlimited)");
    properties.add("downloadLimit", downloadLimit);
    JsonObject uploadLimit = new JsonObject();
    uploadLimit.addProperty("type", "integer");
    uploadLimit.addProperty(
        "description", "Upload speed limit in KB/s, 1 KB = 1024 bytes (0 = unlimited)");
    properties.add("uploadLimit", uploadLimit);
    schema.add("properties", properties);
    JsonArray required = new JsonArray();
    required.add("downloadId");
    schema.add("required", required);
    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    String downloadId =
        arguments.has("downloadId") ? arguments.get("downloadId").getAsString() : "";

    if (downloadId.isEmpty()) {
      return TransferAdapter.errorJson("downloadId is required");
    }

    if (!isGiven(arguments, "downloadLimit") && !isGiven(arguments, "uploadLimit")) {
      return TransferAdapter.errorJson("At least one of downloadLimit or uploadLimit is required");
    }

    try {
      return CompletableFuture.supplyAsync(
              () -> {
                try {
                  BTDownload dl = TransferAdapter.findDownload(downloadId);
                  if (dl == null) {
                    return TransferAdapter.errorJson("Download not found: " + downloadId);
                  }
                  boolean setDownload = isGiven(arguments, "downloadLimit");
                  boolean setUpload = isGiven(arguments, "uploadLimit");
                  // Both are read before either is set, so a wrong one changes nothing.
                  int dlLimit =
                      setDownload
                          ? kilobytes(arguments, "downloadLimit")
                          : toKilobytes(dl.getDownloadRateLimit());
                  int ulLimit =
                      setUpload
                          ? kilobytes(arguments, "uploadLimit")
                          : toKilobytes(dl.getUploadRateLimit());
                  if (setDownload) {
                    dl.setDownloadRateLimit(dlLimit * BYTES_PER_KB);
                  }
                  if (setUpload) {
                    dl.setUploadRateLimit(ulLimit * BYTES_PER_KB);
                  }
                  JsonObject result = new JsonObject();
                  result.addProperty("downloadId", downloadId);
                  result.addProperty("downloadLimit", dlLimit);
                  result.addProperty("uploadLimit", ulLimit);
                  return result;
                } catch (Exception e) {
                  return TransferAdapter.errorJson("Failed to set speed limit: " + e.getMessage());
                }
              })
          .join();
    } catch (Exception e) {
      return TransferAdapter.errorJson("Failed to set speed limit: " + e.getMessage());
    }
  }

  /** The server lets null through for an argument that is not required. */
  private static boolean isGiven(JsonObject arguments, String name) {
    return arguments.has(name) && !arguments.get(name).isJsonNull();
  }

  private static int kilobytes(JsonObject arguments, String name) {
    double value = arguments.get(name).getAsDouble();
    // A fraction is refused too: 0.5 cut to 0 would mean unlimited.
    if (!(value >= 0 && value <= MAX_KB) || value != Math.rint(value)) {
      throw new IllegalArgumentException(
          name + " must be a whole number of KB/s from 0 (unlimited) to " + MAX_KB);
    }
    return (int) value;
  }

  /** A limit under 1 KB/s is answered as 1, since 0 means unlimited. */
  private static int toKilobytes(int bytesPerSecond) {
    return bytesPerSecond <= 0 ? 0 : Math.max(1, bytesPerSecond / BYTES_PER_KB);
  }
}
