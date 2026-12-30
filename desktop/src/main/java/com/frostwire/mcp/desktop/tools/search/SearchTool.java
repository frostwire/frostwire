/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.search;

import com.frostwire.mcp.MCPTool;
import com.frostwire.mcp.desktop.state.EngineChoice;
import com.frostwire.mcp.desktop.state.SearchSession;
import com.frostwire.mcp.desktop.state.SearchSessionManager;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * MCP tool {@code frostwire_search}: Search for torrents and cloud content on FrostWire. Returns a
 * search token for polling results. Takes {@code keywords} and optionally {@code engines} (engine
 * ids; all enabled engines when omitted). It returns at once with a {@code token} that identifies
 * the session started in {@code SearchSessionManager}; poll with {@code frostwire_search_status}
 * and {@code frostwire_search_results}.
 */
public class SearchTool implements MCPTool {
  @Override
  public String name() {
    return "frostwire_search";
  }

  @Override
  public String description() {
    return "Search for torrents and cloud content on FrostWire. Returns a search token for polling"
        + " results, the engines being searched, and in notSearched those left out with the reason:"
        + " unknown (no such id), off (the user switched it off) or not_ready (try again later)."
        + " An error means that no engine is searched.";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");

    JsonObject properties = new JsonObject();

    JsonObject keywordsProp = new JsonObject();
    keywordsProp.addProperty("type", "string");
    keywordsProp.addProperty("description", "Search keywords");
    properties.add("keywords", keywordsProp);

    JsonObject enginesProp = new JsonObject();
    enginesProp.addProperty("type", "array");
    enginesProp.addProperty(
        "description",
        "Optional list of engine IDs to search (e.g. TPB_ID, SOUNDCLOUD_ID). Searches all enabled engines if omitted. A named engine must be enabled.");
    JsonObject enginesItems = new JsonObject();
    enginesItems.addProperty("type", "string");
    enginesProp.add("items", enginesItems);
    properties.add("engines", enginesProp);

    schema.add("properties", properties);

    JsonArray required = new JsonArray();
    required.add("keywords");
    schema.add("required", required);

    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    String keywords = arguments.get("keywords").getAsString();
    List<String> engines = Collections.emptyList();
    if (arguments.has("engines") && arguments.get("engines").isJsonArray()) {
      engines =
          arguments.getAsJsonArray("engines").asList().stream()
              .map(e -> e.getAsString())
              .collect(Collectors.toList());
    }

    final List<String> finalEngines = engines;
    SearchSession session =
        CompletableFuture.supplyAsync(
                () -> SearchSessionManager.instance().createSearch(keywords, finalEngines))
            .join();

    JsonObject result = new JsonObject();
    result.addProperty("token", String.valueOf(session.getToken()));
    result.addProperty("status", "started");
    result.addProperty("keywords", keywords);
    EngineChoice choice = session.getChoice();
    JsonArray searched = new JsonArray();
    choice.engines().forEach(searched::add);
    result.add("engines", searched);
    result.add("notSearched", notSearched(choice));
    if (choice.error() != null) {
      result.addProperty("error", choice.error());
    }
    return result;
  }

  private static JsonArray notSearched(EngineChoice choice) {
    JsonArray array = new JsonArray();
    for (EngineChoice.NotSearched engine : choice.notSearched()) {
      JsonObject json = new JsonObject();
      json.addProperty("id", engine.id());
      json.addProperty("reason", engine.reason().id());
      array.add(json);
    }
    return array;
  }
}
