/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp;

import com.google.gson.JsonObject;

/** Answers the JSON-RPC requests that arrive at an MCP server. */
public interface MCPRequestHandler {
  /**
   * Handles one JSON-RPC message.
   *
   * @param request the decoded message, {@code null} if the received text could not be parsed
   * @return the response object to send back, or {@code null} when no response is due (for a
   *     notification)
   */
  JsonObject handleRequest(JsonObject request);
}
