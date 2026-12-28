/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.ipfilter;

import com.frostwire.mcp.MCPTool;
import com.frostwire.util.Logger;
import com.google.gson.JsonObject;
import com.limegroup.gnutella.gui.options.panes.IPFilterTableMediator;
import com.limegroup.gnutella.gui.options.panes.ipfilter.SavedIPFilter;
import java.io.IOException;

/**
 * MCP tool {@code frostwire_ipfilter_clear}: Clear all IP filter ranges from the block list. Takes
 * no arguments.
 */
public class IPFilterClearTool implements MCPTool {

  private static final Logger LOG = Logger.getLogger(IPFilterClearTool.class);

  @Override
  public String name() {
    return "frostwire_ipfilter_clear";
  }

  @Override
  public String description() {
    return "Clear all IP filter ranges from the block list.";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");
    schema.add("properties", new JsonObject());
    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    JsonObject result = new JsonObject();

    try {
      SavedIPFilter.clear();
    } catch (IOException | RuntimeException e) {
      LOG.error("IPFilterClearTool: Failed to clear the IP filter", e);
      result.addProperty("error", "Failed to clear the IP filter: " + e.getMessage());
      result.addProperty("cleared", false);
      return result;
    }
    IPFilterTableMediator.showSavedRanges();

    result.addProperty("cleared", true);
    return result;
  }
}
