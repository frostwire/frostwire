/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp;

/**
 * Constants of FrostWire's Model Context Protocol server: the protocol revision it speaks, the
 * server name it reports, and the JSON-RPC 2.0 error codes it returns.
 */
public final class MCPConstants {

  /**
   * MCP protocol revision (a date) that the server announces in its {@code initialize} response.
   */
  public static final String PROTOCOL_VERSION = "2025-03-26";

  /**
   * Name reported in {@code serverInfo.name} of the {@code initialize} response; also the key under
   * which agent config files register FrostWire.
   */
  public static final String SERVER_NAME = "frostwire";

  /** JSON-RPC error code: the received text is not valid JSON. */
  public static final int ERROR_PARSE = -32700;

  /**
   * JSON-RPC error code: the message is not a valid request (here also used when a method is called
   * before {@code initialize}).
   */
  public static final int ERROR_INVALID_REQUEST = -32600;

  /** JSON-RPC error code: the requested method does not exist. */
  public static final int ERROR_METHOD_NOT_FOUND = -32601;

  /**
   * JSON-RPC error code: the parameters are missing or invalid (for example a missing tool name or
   * an unknown resource URI).
   */
  public static final int ERROR_INVALID_PARAMS = -32602;

  /** JSON-RPC error code: an internal error while serving the request. */
  public static final int ERROR_INTERNAL = -32603;

  private MCPConstants() {}
}
