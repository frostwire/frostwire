/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp;

import com.google.gson.JsonObject;

/**
 * A capability the MCP server offers to AI agents, listed by {@code tools/list} and run by {@code
 * tools/call}.
 */
public interface MCPTool {
  /** Returns the tool's unique name, the identifier clients pass to {@code tools/call}. */
  String name();

  /** Returns the text that tells the model what the tool does and when to use it. */
  String description();

  /**
   * Returns the JSON Schema of the tool's {@code arguments} object. The server validates incoming
   * arguments against it before calling {@link #execute(JsonObject)}; {@code null} is listed as an
   * empty schema.
   */
  JsonObject inputSchema();

  /**
   * Runs the tool.
   *
   * @param arguments the validated arguments, an empty object when the client sent none
   * @return the result, which the server serializes as JSON text content, or {@code null} for no
   *     content
   * @throws RuntimeException any exception thrown is reported to the client as an error result with
   *     the message {@code Tool execution failed: ...}
   */
  JsonObject execute(JsonObject arguments);
}
