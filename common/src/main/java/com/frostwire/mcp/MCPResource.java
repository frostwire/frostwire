/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp;

/**
 * A read-only piece of context (a document, a status view) that the MCP server exposes to clients
 * through {@code resources/list} and {@code resources/read}.
 */
public interface MCPResource {
  /**
   * Returns the URI that identifies this resource; it is the key clients use to read it, so it must
   * be unique in a server.
   */
  String uri();

  /** Returns the short human readable name listed to clients. */
  String name();

  /** Returns the text that tells clients what the resource contains. */
  String description();

  /**
   * Returns the MIME type of the text returned by {@link #read()}, for example {@code
   * application/json}.
   */
  String mimeType();

  /**
   * Returns the current content of the resource as text; {@code null} is served as an empty string.
   * Called for every {@code resources/read} request; an exception is reported to the client as an
   * internal error.
   */
  String read();
}
