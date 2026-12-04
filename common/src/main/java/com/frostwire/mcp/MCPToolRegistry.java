/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe store of the tools and resources of an MCP server, indexed by tool name and by
 * resource URI.
 */
public class MCPToolRegistry {

  private final Map<String, MCPTool> tools = new ConcurrentHashMap<>();
  private final Map<String, MCPResource> resources = new ConcurrentHashMap<>();

  /** Creates an empty registry. */
  public MCPToolRegistry() {}

  /**
   * Adds a tool, replacing any tool with the same name.
   *
   * @param tool the tool, not {@code null}
   * @throws IllegalArgumentException if {@code tool} is {@code null}
   */
  public void registerTool(MCPTool tool) {
    if (tool == null) {
      throw new IllegalArgumentException("tool must not be null");
    }
    tools.put(tool.name(), tool);
  }

  /**
   * Adds a resource, replacing any resource with the same URI.
   *
   * @param resource the resource, not {@code null}
   * @throws IllegalArgumentException if {@code resource} is {@code null}
   */
  public void registerResource(MCPResource resource) {
    if (resource == null) {
      throw new IllegalArgumentException("resource must not be null");
    }
    resources.put(resource.uri(), resource);
  }

  /**
   * Returns the tool registered under the name, or {@code null}.
   *
   * @param name the tool name
   */
  public MCPTool getTool(String name) {
    return tools.get(name);
  }

  /**
   * Returns the resource registered under the URI, or {@code null}.
   *
   * @param uri the resource URI
   */
  public MCPResource getResource(String uri) {
    return resources.get(uri);
  }

  /** Returns an unmodifiable live view of the registered tools. */
  public Collection<MCPTool> getTools() {
    return Collections.unmodifiableCollection(tools.values());
  }

  /** Returns an unmodifiable live view of the registered resources. */
  public Collection<MCPResource> getResources() {
    return Collections.unmodifiableCollection(resources.values());
  }

  /**
   * Returns whether a tool with this name is registered.
   *
   * @param name the tool name
   */
  public boolean hasTool(String name) {
    return tools.containsKey(name);
  }

  /**
   * Returns whether a resource with this URI is registered.
   *
   * @param uri the resource URI
   */
  public boolean hasResource(String uri) {
    return resources.containsKey(uri);
  }

  /**
   * Removes the tool with this name; nothing happens if there is none.
   *
   * @param name the tool name
   */
  public void unregisterTool(String name) {
    tools.remove(name);
  }

  /**
   * Removes the resource with this URI; nothing happens if there is none.
   *
   * @param uri the resource URI
   */
  public void unregisterResource(String uri) {
    resources.remove(uri);
  }
}
