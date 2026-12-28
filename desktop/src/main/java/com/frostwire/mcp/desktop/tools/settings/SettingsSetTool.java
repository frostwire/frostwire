/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.settings;

import com.frostwire.mcp.MCPTool;
import com.frostwire.mcp.desktop.adapters.SettingsAdapter;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * MCP tool {@code frostwire_settings_set}: Set a FrostWire setting to a new value. Only whitelisted
 * settings can be modified. Takes the setting {@code key} and its new {@code value}.
 */
public class SettingsSetTool implements MCPTool {

  @Override
  public String name() {
    return "frostwire_settings_set";
  }

  @Override
  public String description() {
    return "Set a FrostWire setting to a new value. Only whitelisted settings can be modified. The change applies at once, unless the answer has restartRequired=true: then it applies the next time FrostWire starts.";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");

    JsonObject properties = new JsonObject();

    JsonObject keyProp = new JsonObject();
    keyProp.addProperty("type", "string");
    keyProp.addProperty(
        "description", "The setting key name (e.g. VPN_DROP_PROTECTION, SEED_FINISHED_TORRENTS)");
    properties.add("key", keyProp);

    JsonObject valueProp = new JsonObject();
    valueProp.addProperty(
        "description", "The new value for the setting (boolean, integer, or string)");
    properties.add("value", valueProp);

    schema.add("properties", properties);

    JsonArray required = new JsonArray();
    required.add("key");
    required.add("value");
    schema.add("required", required);

    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    String key = arguments.get("key").getAsString();

    if (!SettingsAdapter.isKnownSetting(key)) {
      JsonObject error = new JsonObject();
      error.addProperty("error", "Unknown or restricted setting key: " + key);
      JsonArray allowed = new JsonArray();
      SettingsAdapter.knownSettings().forEach(allowed::add);
      error.add("allowedKeys", allowed);
      return error;
    }

    Object previousValue = SettingsAdapter.getSettingValue(key);
    // A JSON string's toString() keeps its quotes; the setting wants the text itself.
    JsonElement value = arguments.get("value");
    Object newValue = value != null && value.isJsonPrimitive() ? value.getAsString() : value;
    boolean success = SettingsAdapter.setSetting(key, newValue);

    JsonObject result = new JsonObject();
    result.addProperty("key", key);
    if (previousValue != null) {
      result.addProperty("previousValue", previousValue.toString());
    }
    if (success) {
      Object currentValue = SettingsAdapter.getSettingValue(key);
      if (currentValue != null) {
        result.addProperty("value", currentValue.toString());
      }
      result.addProperty("updated", true);
      result.addProperty("restartRequired", SettingsAdapter.needsRestart(key));
    } else {
      result.addProperty("updated", false);
      result.addProperty("error", "Failed to set value for key: " + key);
    }

    return result;
  }
}
