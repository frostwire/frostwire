/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.transport;

import com.google.gson.JsonObject;

/** Receives the messages a {@link MCPTransport} decodes from MCP clients. */
public interface MCPTransportHandler {
  /**
   * Handles one decoded message.
   *
   * @param request the JSON-RPC message
   * @return the response to send back, or {@code null} when none is due (notifications)
   */
  JsonObject handleRequest(JsonObject request);
}
