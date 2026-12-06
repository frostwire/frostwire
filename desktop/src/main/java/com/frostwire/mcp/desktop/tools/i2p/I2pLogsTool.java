/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.i2p;

import com.frostwire.i2p.I2pEventLog;
import com.frostwire.mcp.MCPTool;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * MCP tool {@code frostwire_i2p_logs}: Recent lines of the I2P console: the built-in router's
 * start, stop and own log, whether the external router answers, and the engine's SAM bridge errors.
 * Pass afterId from a previous answer's lastId to get only newer lines.
 */
public class I2pLogsTool implements MCPTool {

  @Override
  public String name() {
    return "frostwire_i2p_logs";
  }

  @Override
  public String description() {
    return "Recent lines of the I2P console: the built-in router's start, stop and own log, whether the external router answers, and the engine's SAM bridge errors. Pass afterId from a previous answer's lastId to get only newer lines.";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");
    JsonObject properties = new JsonObject();
    JsonObject afterId = new JsonObject();
    afterId.addProperty("type", "integer");
    afterId.addProperty("description", "Only lines newer than this id (default 0: all kept).");
    properties.add("afterId", afterId);
    JsonObject limit = new JsonObject();
    limit.addProperty("type", "integer");
    limit.addProperty("description", "Most lines to return, newest kept (default 200).");
    properties.add("limit", limit);
    JsonObject source = new JsonObject();
    source.addProperty("type", "string");
    source.addProperty("description", "Only BUILT_IN, EXTERNAL or ENGINE lines.");
    properties.add("source", source);
    schema.add("properties", properties);
    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    com.frostwire.i2p.I2pDiagnostics.instance().watchForRestOfRun();
    long afterId =
        arguments != null && arguments.has("afterId") ? arguments.get("afterId").getAsLong() : 0;
    int limit =
        arguments != null && arguments.has("limit") ? arguments.get("limit").getAsInt() : 200;
    String source =
        arguments != null && arguments.has("source") ? arguments.get("source").getAsString() : "";
    JsonObject result = new JsonObject();
    JsonArray lines = new JsonArray();
    long lastId = afterId;
    for (I2pEventLog.Entry e : I2pEventLog.instance().since(afterId, Math.max(1, limit))) {
      lastId = Math.max(lastId, e.id());
      if (!source.isEmpty() && !e.source().name().equalsIgnoreCase(source)) {
        continue;
      }
      JsonObject line = new JsonObject();
      line.addProperty("id", e.id());
      line.addProperty("time", java.time.Instant.ofEpochMilli(e.timeMillis()).toString());
      line.addProperty("source", e.source().name());
      line.addProperty("level", e.level().name());
      line.addProperty("text", e.text());
      lines.add(line);
    }
    result.add("lines", lines);
    result.addProperty("lastId", lastId);
    return result;
  }
}
