/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.btengine;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.mcp.MCPTool;
import com.frostwire.mcp.desktop.adapters.TransferAdapter;
import com.google.gson.JsonObject;
import com.limegroup.gnutella.gui.VPNDropGuard;
import java.util.function.BooleanSupplier;

/**
 * MCP tool {@code frostwire_btengine_resume}: Resume the BitTorrent engine, unless VPN-Drop
 * protection holds it. Takes no arguments.
 */
public final class BTEngineResumeTool implements MCPTool {

  @Override
  public String name() {
    return "frostwire_btengine_resume";
  }

  @Override
  public String description() {
    return "Resume the BitTorrent engine, and with it all its torrents."
        + TransferAdapter.VPN_NOTICE;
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
    return resume(VPNDropGuard::isBitTorrentAllowed);
  }

  static JsonObject resume(BooleanSupplier allowed) {
    BTEngine engine = BTEngine.getInstance();
    JsonObject result = new JsonObject();
    if (allowed.getAsBoolean()) {
      engine.resume();
    } else {
      result.addProperty("error", TransferAdapter.VPN_REFUSED);
    }
    result.addProperty("paused", engine.isPausedCached());
    return result;
  }
}
