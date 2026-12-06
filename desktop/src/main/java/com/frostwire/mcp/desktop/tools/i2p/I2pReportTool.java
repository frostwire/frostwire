/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.i2p;

import com.frostwire.i2p.I2pDiagnostics;
import com.frostwire.mcp.MCPTool;
import com.google.gson.JsonObject;

/**
 * MCP tool {@code frostwire_i2p_report}: A plain text report of FrostWire's I2P (versions, state,
 * settings and the newest console lines), the same as the I2P console's Copy report for support,
 * ready to paste for help.
 */
public class I2pReportTool implements MCPTool {

  @Override
  public String name() {
    return "frostwire_i2p_report";
  }

  @Override
  public String description() {
    return "A plain text report of FrostWire's I2P (versions, state, settings and the newest console lines), the same as the I2P console's Copy report for support, ready to paste for help.";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");
    JsonObject properties = new JsonObject();
    JsonObject lines = new JsonObject();
    lines.addProperty("type", "integer");
    lines.addProperty(
        "description", "How many of the newest console lines to include (default 300).");
    properties.add("lines", lines);
    schema.add("properties", properties);
    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    int lines =
        arguments != null && arguments.has("lines") ? arguments.get("lines").getAsInt() : 300;
    JsonObject result = new JsonObject();
    result.addProperty("report", I2pDiagnostics.instance().supportReport(lines));
    return result;
  }
}
