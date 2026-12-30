/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.cloud;

import com.frostwire.mcp.MCPTool;
import com.frostwire.mcp.desktop.adapters.LibraryAdapter;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * MCP tool {@code frostwire_cloud_download}: Download media from a cloud URL (YouTube, SoundCloud,
 * etc.) using Telluride. Takes the cloud {@code url} and optionally {@code audioOnly} and {@code
 * saveDir}. Telluride has no option to choose a format.
 */
public final class CloudDownloadTool implements MCPTool {

  private final TellurideRunner telluride;

  /**
   * Creates the tool using the installed Telluride downloader ({@code TellurideRunner.INSTALLED}).
   */
  public CloudDownloadTool() {
    this(TellurideRunner.INSTALLED);
  }

  /** Test seam: runs {@code telluride} instead of the installed executable. */
  CloudDownloadTool(TellurideRunner telluride) {
    this.telluride = telluride;
  }

  @Override
  public String name() {
    return "frostwire_cloud_download";
  }

  @Override
  public String description() {
    return "Download media from a cloud URL (YouTube, SoundCloud, etc.) using Telluride, which chooses the format.";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");
    JsonObject props = new JsonObject();
    JsonObject urlProp = new JsonObject();
    urlProp.addProperty("type", "string");
    urlProp.addProperty("description", "The cloud URL to download from");
    props.add("url", urlProp);
    JsonObject audioOnlyProp = new JsonObject();
    audioOnlyProp.addProperty("type", "boolean");
    audioOnlyProp.addProperty("description", "Download audio only");
    props.add("audioOnly", audioOnlyProp);
    JsonObject saveDirProp = new JsonObject();
    saveDirProp.addProperty("type", "string");
    saveDirProp.addProperty(
        "description",
        "Save directory: a library folder or one inside it (defaults to torrent data directory)");
    props.add("saveDir", saveDirProp);
    schema.add("properties", props);
    JsonArray required = new JsonArray();
    required.add("url");
    schema.add("required", required);
    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    if (arguments == null || !arguments.has("url")) {
      return errorResult("Missing required parameter: url");
    }
    String url = arguments.get("url").getAsString();
    if (url == null || url.isEmpty()) {
      return errorResult("url parameter must not be empty");
    }
    boolean audioOnly = arguments.has("audioOnly") && arguments.get("audioOnly").getAsBoolean();
    return MediaDownload.run(telluride, url, LibraryAdapter.saveFolder(arguments), audioOnly);
  }

  private JsonObject errorResult(String message) {
    JsonObject result = new JsonObject();
    result.addProperty("error", message);
    return result;
  }
}
