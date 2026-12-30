/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.search;

import com.frostwire.mcp.MCPTool;
import com.frostwire.mcp.desktop.state.SearchSession;
import com.frostwire.mcp.desktop.state.SearchSessionManager;
import com.google.gson.JsonObject;

/**
 * MCP tool {@code frostwire_search_status}: whether a search is still running, how many results it
 * has and the last error of an engine, if any. Takes the {@code token} returned by {@code
 * frostwire_search}.
 */
public class SearchStatusTool implements MCPTool {
  @Override
  public String name() {
    return "frostwire_search_status";
  }

  @Override
  public String description() {
    return "Check a search: running, complete (finished or cancelled) or not_found. An error next to"
        + " running or complete means that an engine failed (the others go on), or that no engine"
        + " was searched. A finished search is"
        + " forgotten when a new one starts 10 minutes or more after it ended.";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");

    JsonObject properties = new JsonObject();

    JsonObject tokenProp = new JsonObject();
    tokenProp.addProperty("type", "string");
    tokenProp.addProperty("description", "The search token returned by frostwire_search");
    properties.add("token", tokenProp);

    schema.add("properties", properties);

    com.google.gson.JsonArray required = new com.google.gson.JsonArray();
    required.add("token");
    schema.add("required", required);

    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    String tokenStr = arguments.get("token").getAsString();
    long token = Long.parseLong(tokenStr);

    SearchSession session = SearchSessionManager.instance().getSession(token);
    JsonObject result = new JsonObject();

    if (session == null) {
      result.addProperty("status", "not_found");
      result.addProperty("error", "No search session found for token " + tokenStr);
      return result;
    }

    // One engine failing doesn't end the search: the others may still find something.
    result.addProperty("status", session.isComplete() ? "complete" : "running");
    if (session.getError() != null) {
      result.addProperty("error", session.getError());
    }

    result.addProperty("resultCount", session.getResults().size());
    result.addProperty("keywords", session.getKeywords());

    return result;
  }
}
