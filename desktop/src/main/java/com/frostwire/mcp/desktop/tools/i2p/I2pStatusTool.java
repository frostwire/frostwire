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
import java.util.Map;

/**
 * MCP tool {@code frostwire_i2p_status}: State of FrostWire's I2P: which router carries the
 * torrents (built-in, external or off), the built-in router state and last error, the external
 * router address, mixed mode, default network for new torrents, tunnel settings and the last SAM
 * bridge check. Pass probe=true to check the SAM bridge now.
 */
public class I2pStatusTool implements MCPTool {

  @Override
  public String name() {
    return "frostwire_i2p_status";
  }

  @Override
  public String description() {
    return "State of FrostWire's I2P: which router carries the torrents (built-in, external or off), the built-in router state and last error, the external router address, mixed mode, default network for new torrents, tunnel settings and the last SAM bridge check. Pass probe=true to check the SAM bridge now.";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");
    JsonObject properties = new JsonObject();
    JsonObject probe = new JsonObject();
    probe.addProperty("type", "boolean");
    probe.addProperty(
        "description",
        "Check the SAM bridge of the router in use now before answering (takes up to a few seconds).");
    properties.add("probe", probe);
    schema.add("properties", properties);
    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    com.frostwire.i2p.I2pDiagnostics.instance().watchForRestOfRun();
    JsonObject result = new JsonObject();
    I2pDiagnostics diagnostics = I2pDiagnostics.instance();
    if (arguments != null && arguments.has("probe") && arguments.get("probe").getAsBoolean()) {
      diagnostics.probeNow();
    }
    for (Map.Entry<String, Object> e : diagnostics.snapshot().entrySet()) {
      Object v = e.getValue();
      if (v == null) {
        result.add(e.getKey(), com.google.gson.JsonNull.INSTANCE);
      } else if (v instanceof Boolean) {
        result.addProperty(e.getKey(), (Boolean) v);
      } else if (v instanceof Number) {
        result.addProperty(e.getKey(), (Number) v);
      } else {
        result.addProperty(e.getKey(), v.toString());
      }
    }
    return result;
  }
}
