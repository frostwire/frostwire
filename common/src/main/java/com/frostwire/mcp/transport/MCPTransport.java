/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.transport;

import com.google.gson.JsonObject;

/**
 * The channel an {@link com.frostwire.mcp.MCPServer} talks to MCP clients over (for example HTTP or
 * stdio). The transport decodes incoming messages and hands them to an {@link MCPTransportHandler}.
 */
public interface MCPTransport {
  /**
   * Starts listening and delivers every incoming JSON-RPC message to the handler.
   *
   * @param handler receives the requests; its response, if any, is sent back to the client
   */
  void start(MCPTransportHandler handler);

  /** Stops listening and releases the transport's resources. */
  void stop();

  /**
   * Sends a server-initiated JSON-RPC notification to the connected client(s).
   *
   * @param notification the complete notification message
   */
  void sendNotification(JsonObject notification);

  /** Returns whether the transport has been started and not stopped. */
  boolean isRunning();
}
