/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.cloud;

import com.frostwire.mcp.MCPTool;
import com.frostwire.mcp.desktop.adapters.LibraryAdapter;
import com.frostwire.mcp.desktop.adapters.TransferAdapter;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * MCP tool {@code frostwire_download_http}: Download audio or video from an HTTP/HTTPS URL using
 * Telluride (supports YouTube, SoundCloud, etc.) and tell how it ended. Takes the {@code url} and
 * optionally {@code saveDir} and {@code extractAudio}.
 */
public final class DownloadHttpTool implements MCPTool {

  private final TellurideRunner telluride;

  /**
   * Creates the tool using the installed Telluride downloader ({@code TellurideRunner.INSTALLED}).
   */
  public DownloadHttpTool() {
    this(TellurideRunner.INSTALLED);
  }

  /** Test seam: runs {@code telluride} instead of the installed executable. */
  DownloadHttpTool(TellurideRunner telluride) {
    this.telluride = telluride;
  }

  @Override
  public String name() {
    return "frostwire_download_http";
  }

  @Override
  public String description() {
    return "Download audio or video from a link to a media file or to a page that Telluride supports"
        + " (YouTube, SoundCloud, etc.), not any other kind of file. Waits up to 5 minutes and"
        + " answers with the state completed (with the destination when known), failed (with the"
        + " error or exitCode) or in_progress.";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");
    JsonObject properties = new JsonObject();
    JsonObject url = new JsonObject();
    url.addProperty("type", "string");
    url.addProperty("description", "The HTTP/HTTPS URL to download");
    properties.add("url", url);
    JsonObject saveDir = new JsonObject();
    saveDir.addProperty("type", "string");
    saveDir.addProperty(
        "description", "Optional save directory: a library folder or one inside it");
    properties.add("saveDir", saveDir);
    JsonObject extractAudio = new JsonObject();
    extractAudio.addProperty("type", "boolean");
    extractAudio.addProperty("description", "Extract audio only if true");
    properties.add("extractAudio", extractAudio);
    schema.add("properties", properties);
    JsonArray required = new JsonArray();
    required.add("url");
    schema.add("required", required);
    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    String url = arguments.has("url") ? arguments.get("url").getAsString() : "";
    if (url.isEmpty()) {
      return TransferAdapter.errorJson("url is required");
    }
    boolean audioOnly =
        arguments.has("extractAudio") && arguments.get("extractAudio").getAsBoolean();
    return MediaDownload.run(telluride, url, LibraryAdapter.saveFolder(arguments), audioOnly);
  }
}
