/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.i2p;

import com.frostwire.i2p.BuiltinI2pRouter;
import com.frostwire.mcp.MCPTool;
import com.google.gson.JsonObject;

/**
 * MCP tool {@code frostwire_i2p_router}: Start or stop FrostWire's built-in I2P router. Starting it
 * turns off the external router choice (it is either one or the other); stopping it goes back to
 * the saved settings. The router starts and stops in the background: read frostwire_i2p_status
 * afterwards.
 */
public class I2pRouterTool implements MCPTool {

  @Override
  public String name() {
    return "frostwire_i2p_router";
  }

  @Override
  public String description() {
    return "Start or stop FrostWire's built-in I2P router. Starting it turns off the external router choice (it is either one or the other); stopping it goes back to the saved settings. The router starts and stops in the background: read frostwire_i2p_status afterwards.";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");
    JsonObject properties = new JsonObject();
    JsonObject action = new JsonObject();
    action.addProperty("type", "string");
    action.addProperty("description", "start or stop.");
    properties.add("action", action);
    schema.add("properties", properties);
    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    String action =
        arguments != null && arguments.has("action") ? arguments.get("action").getAsString() : "";
    JsonObject result = new JsonObject();
    boolean accepted;
    if ("start".equalsIgnoreCase(action)) {
      accepted = BuiltinI2pRouter.instance().turnOn();
    } else if ("stop".equalsIgnoreCase(action)) {
      accepted = BuiltinI2pRouter.instance().turnOff();
    } else {
      result.addProperty("error", "action must be start or stop");
      return result;
    }
    result.addProperty("accepted", accepted);
    result.addProperty("state", BuiltinI2pRouter.instance().lifecycle().getState().name());
    return result;
  }
}
