/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.search;

import com.frostwire.mcp.MCPTool;
import com.frostwire.search.engines.SearchEngine;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.limegroup.gnutella.gui.search.DesktopSearchEngines;
import java.util.List;

/**
 * MCP tool {@code frostwire_search_engines}: List all available search engines and their current
 * status. Takes no arguments.
 */
public class SearchEnginesTool implements MCPTool {
  @Override
  public String name() {
    return "frostwire_search_engines";
  }

  @Override
  public String description() {
    return "List all available search engines: whether each is enabled, and ready to search now.";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");
    schema.add("properties", new JsonObject());
    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    List<SearchEngine> engines = DesktopSearchEngines.all();
    JsonArray enginesArray = new JsonArray();

    for (SearchEngine engine : engines) {
      JsonObject engineObj = new JsonObject();
      engineObj.addProperty("id", engine.getId().name());
      engineObj.addProperty("name", engine.getName());
      engineObj.addProperty("enabled", engine.isEnabled());
      engineObj.addProperty("ready", engine.isReady());
      engineObj.addProperty("type", getEngineType(engine));
      enginesArray.add(engineObj);
    }

    JsonObject result = new JsonObject();
    result.add("engines", enginesArray);
    return result;
  }

  private static String getEngineType(SearchEngine engine) {
    switch (engine.getId()) {
      case SOUNDCLOUD_ID:
      case INTERNET_ARCHIVE_ID:
      case YT_ID:
        return "cloud";
      case FROSTCLICK_ID:
        return "direct";
      case TELLURIDE_ID:
        return "cloud";
      default:
        return "torrent";
    }
  }
}
