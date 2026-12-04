/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.adapters;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.jlibtorrent.SessionStats;
import com.google.gson.JsonObject;
import com.limegroup.gnutella.settings.ConnectionSettings;
import com.limegroup.gnutella.settings.SharingSettings;

/** Converts the state of the BitTorrent engine to the JSON the MCP tools and resources return. */
public final class BTEngineAdapter {

  private BTEngineAdapter() {}

  /**
   * Returns the engine's status: whether it is started or paused, total downloaded and uploaded
   * bytes, DHT node count, the DHT, I2P and VPN drop protection settings and the current download
   * and upload rates (bytes per second, 0 when no session stats are available).
   */
  public static JsonObject toStatusJson() {
    BTEngine engine = BTEngine.getInstance();
    JsonObject json = new JsonObject();
    json.addProperty("started", engine.isRunning());
    json.addProperty("paused", engine.isPausedCached());
    json.addProperty("totalDownload", engine.totalDownload());
    json.addProperty("totalUpload", engine.totalUpload());
    json.addProperty("dhtNodes", engine.dhtNodes());
    json.addProperty("dhtEnabled", SharingSettings.ENABLE_DISTRIBUTED_HASH_TABLE.getValue());
    json.addProperty("i2pEnabled", ConnectionSettings.I2P_ENABLED.getValue());
    json.addProperty("vpnDropProtection", ConnectionSettings.VPN_DROP_PROTECTION.getValue());
    SessionStats stats = engine.stats();
    if (stats != null) {
      json.addProperty("downloadRate", stats.downloadRate());
      json.addProperty("uploadRate", stats.uploadRate());
    } else {
      json.addProperty("downloadRate", 0L);
      json.addProperty("uploadRate", 0L);
    }
    return json;
  }
}
