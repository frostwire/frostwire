/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.i2p;

import com.frostwire.i2p.I2pRouterProbe;
import com.frostwire.i2p.I2pSamProbe;
import com.frostwire.mcp.MCPTool;
import com.google.gson.JsonObject;
import com.limegroup.gnutella.settings.ConnectionSettings;

/**
 * MCP tool {@code frostwire_i2p_test}: Test an I2P router's SAM bridge (the door FrostWire uses):
 * connects, says SAM HELLO and reports whether it answers and what to do if not. With no arguments
 * it tests the external router saved in Options > I2P.
 */
public class I2pTestTool implements MCPTool {

  @Override
  public String name() {
    return "frostwire_i2p_test";
  }

  @Override
  public String description() {
    return "Test an I2P router's SAM bridge (the door FrostWire uses): connects, says SAM HELLO and reports whether it answers and what to do if not. With no arguments it tests the external router saved in Options > I2P.";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");
    JsonObject properties = new JsonObject();
    JsonObject host = new JsonObject();
    host.addProperty("type", "string");
    host.addProperty(
        "description", "Address of the router (default: the saved external router address).");
    properties.add("host", host);
    JsonObject port = new JsonObject();
    port.addProperty("type", "integer");
    port.addProperty(
        "description",
        "SAM port (default: the saved external router port, 7656 on a stock router).");
    properties.add("port", port);
    schema.add("properties", properties);
    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    String host =
        arguments != null && arguments.has("host")
            ? arguments.get("host").getAsString()
            : ConnectionSettings.I2P_HOSTNAME.getValue();
    int port =
        arguments != null && arguments.has("port")
            ? arguments.get("port").getAsInt()
            : ConnectionSettings.I2P_PORT.getValue();
    I2pSamProbe.Result r = I2pSamProbe.probe(host, port, 4000);
    JsonObject result = new JsonObject();
    result.addProperty("host", host);
    result.addProperty("port", port);
    result.addProperty("ok", r.ok());
    result.addProperty("outcome", r.outcome().name());
    result.addProperty("samVersion", r.samVersion());
    result.addProperty("message", I2pRouterProbe.describe(r, host, port));
    return result;
  }
}
