/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp;

import com.google.gson.JsonObject;

/** A notification the server pushes to the MCP client, as a method name and its parameters. */
public interface MCPNotification {
  /** Returns the JSON-RPC method name of the notification. */
  String method();

  /** Returns the {@code params} object sent with the notification. */
  JsonObject payload();
}
