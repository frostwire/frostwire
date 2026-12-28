/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.adapters;

import com.frostwire.BuildConfig;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.mcp.desktop.tools.vpn.VPNDropProtectionTool;
import com.google.gson.JsonObject;
import com.limegroup.gnutella.gui.options.panes.LiveSettings;
import com.limegroup.gnutella.settings.ConnectionSettings;
import com.limegroup.gnutella.settings.SearchEnginesSettings;
import com.limegroup.gnutella.settings.SharingSettings;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.limewire.setting.BooleanSetting;
import org.limewire.setting.IntSetting;
import org.limewire.setting.Setting;
import org.limewire.setting.StringSetting;

/**
 * Reads and writes the small whitelist of FrostWire settings exposed through MCP, by name; settings
 * outside the whitelist can be neither read nor changed.
 */
public class SettingsAdapter {

  private SettingsAdapter() {}

  /**
   * Returns the current values of a settings category: {@code connection}, {@code library}, {@code
   * sharing}, {@code search}, {@code vpn} or {@code icebridge}. For an unknown category the object
   * has only an {@code error} member. The IceBridge auth token is never included, only whether one
   * is set.
   *
   * @param category the category name
   */
  public static JsonObject getCategorySettings(String category) {
    JsonObject settings = new JsonObject();
    switch (category) {
      case "connection":
        settings.addProperty(
            "vpnDropProtection", ConnectionSettings.VPN_DROP_PROTECTION.getValue());
        settings.addProperty(
            "dhtEnabled", SharingSettings.ENABLE_DISTRIBUTED_HASH_TABLE.getValue());
        settings.addProperty("i2pEnabled", ConnectionSettings.I2P_ENABLED.getValue());
        settings.addProperty("i2pHostname", ConnectionSettings.I2P_HOSTNAME.getValue());
        settings.addProperty("i2pPort", ConnectionSettings.I2P_PORT.getValue());
        settings.addProperty("i2pAllowMixed", ConnectionSettings.I2P_ALLOW_MIXED.getValue());
        settings.addProperty("portRangeStart", ConnectionSettings.PORT_RANGE_0.getValue());
        settings.addProperty("portRangeEnd", ConnectionSettings.PORT_RANGE_1.getValue());
        BTEngine engine = BTEngine.getInstance();
        if (engine != null && engine.swig() != null) {
          settings.addProperty("maxActiveDownloads", engine.maxActiveDownloads());
          settings.addProperty("maxActiveSeeds", engine.maxActiveSeeds());
          settings.addProperty("maxConnections", engine.maxConnections());
          settings.addProperty("maxPeers", engine.maxPeers());
        }
        break;
      case "library":
        settings.addProperty(
            "torrentDataDir",
            SharingSettings.TORRENT_DATA_DIR_SETTING.getValue().getAbsolutePath());
        settings.addProperty(
            "torrentsDir", SharingSettings.TORRENTS_DIR_SETTING.getValue().getAbsolutePath());
        break;
      case "sharing":
        settings.addProperty(
            "seedFinishedTorrents", SharingSettings.SEED_FINISHED_TORRENTS.getValue());
        break;
      case "search":
        JsonObject engines = new JsonObject();
        engines.addProperty("tpb", SearchEnginesSettings.TPB_SEARCH_ENABLED.getValue());
        engines.addProperty(
            "soundcloud", SearchEnginesSettings.SOUNDCLOUD_SEARCH_ENABLED.getValue());
        engines.addProperty(
            "archiveOrg", SearchEnginesSettings.INTERNET_ARCHIVE_SEARCH_ENABLED.getValue());
        engines.addProperty(
            "frostclick", SearchEnginesSettings.FROSTCLICK_SEARCH_ENABLED.getValue());
        engines.addProperty("nyaa", SearchEnginesSettings.NYAA_SEARCH_ENABLED.getValue());
        engines.addProperty("1337x", SearchEnginesSettings.ONE337X_SEARCH_ENABLED.getValue());
        engines.addProperty("torrentz2", SearchEnginesSettings.TORRENTZ2_SEARCH_ENABLED.getValue());
        engines.addProperty("apibay", SearchEnginesSettings.APIBAY_ENABLED.getValue());
        engines.addProperty("yt", SearchEnginesSettings.YT_SEARCH_ENABLED.getValue());
        engines.addProperty(
            "torrentscsv", SearchEnginesSettings.TORRENTSCSV_SEARCH_ENABLED.getValue());
        engines.addProperty("knaben", SearchEnginesSettings.KNABEN_SEARCH_ENABLED.getValue());
        engines.addProperty("bitsearch", SearchEnginesSettings.BITSEARCH_SEARCH_ENABLED.getValue());
        engines.addProperty("therarbg", SearchEnginesSettings.THERARBG_SEARCH_ENABLED.getValue());
        engines.addProperty(
            "torrentdownload", SearchEnginesSettings.TORRENTDOWNLOAD_SEARCH_ENABLED.getValue());
        engines.addProperty("yts", SearchEnginesSettings.YTS_SEARCH_ENABLED.getValue());
        engines.addProperty(
            "linuxtracker", SearchEnginesSettings.LINUXTRACKER_SEARCH_ENABLED.getValue());
        if (BuildConfig.DEBUG) {
          engines.addProperty("local", SearchEnginesSettings.LOCAL_SEARCH_ENABLED.getValue());
        }
        settings.add("engines", engines);
        break;
      case "vpn":
        settings.addProperty(
            "dropProtectionEnabled", ConnectionSettings.VPN_DROP_PROTECTION.getValue());
        break;
      case "icebridge":
        settings.addProperty(
            "ICEBRIDGE_ENABLED", SearchEnginesSettings.ICEBRIDGE_ENABLED.getValue());
        settings.addProperty(
            "ICEBRIDGE_USE_REMOTE", SearchEnginesSettings.ICEBRIDGE_USE_REMOTE.getValue());
        settings.addProperty(
            "ICEBRIDGE_REMOTE_URL", SearchEnginesSettings.ICEBRIDGE_REMOTE_URL.getValue());
        settings.addProperty(
            "ICEBRIDGE_REMOTE_AUTH_TOKEN_SET",
            !SearchEnginesSettings.ICEBRIDGE_REMOTE_AUTH_TOKEN.getValue().isEmpty());
        settings.addProperty(
            "ICEBRIDGE_BIND_HOST", SearchEnginesSettings.ICEBRIDGE_BIND_HOST.getValue());
        settings.addProperty("ICEBRIDGE_ROLE", SearchEnginesSettings.ICEBRIDGE_ROLE.getValue());
        settings.addProperty(
            "ICEBRIDGE_RUDP_PORT", SearchEnginesSettings.ICEBRIDGE_RUDP_PORT.getValue());
        settings.addProperty(
            "ICEBRIDGE_CONTROL_HTTP_PORT",
            SearchEnginesSettings.ICEBRIDGE_CONTROL_HTTP_PORT.getValue());
        break;
      default:
        settings.addProperty("error", "Unknown category: " + category);
        break;
    }
    return settings;
  }

  /**
   * Sets a whitelisted setting, converting {@code value} through its string form to the type of the
   * setting: boolean ("true" or "false"), int or string. DHT, I2P, seeding and VPN-Drop changes
   * also reach the running engine, as they do from Options; never call it on the EDT. One change at
   * a time: the I2P router's host, port and switch are saved together.
   *
   * @param key the whitelist key, for example {@code VPN_DROP_PROTECTION}
   * @param value the new value; must not be null
   * @return true if the setting was changed; false for an unknown key, a setting of another type or
   *     a value that cannot be parsed or used
   */
  public static synchronized boolean setSetting(String key, Object value) {
    Map<String, Setting> settingMap = getSettingMap();
    Setting setting = settingMap.get(key);
    if (setting == null) {
      return false;
    }
    try {
      if (setting instanceof BooleanSetting) {
        return setBoolean(key, (BooleanSetting) setting, value.toString());
      } else if (setting instanceof IntSetting) {
        return setInt(key, (IntSetting) setting, Integer.parseInt(value.toString()));
      } else if (setting instanceof StringSetting) {
        return setText(key, (StringSetting) setting, value.toString());
      } else {
        return false;
      }
    } catch (Exception e) {
      return false;
    }
  }

  private static boolean setBoolean(String key, BooleanSetting setting, String text) {
    // A "yes" taken for false would turn a protection off while the answer says it was set.
    if (!text.equalsIgnoreCase("true") && !text.equalsIgnoreCase("false")) {
      return false;
    }
    boolean value = Boolean.parseBoolean(text);
    switch (key) {
      case "VPN_DROP_PROTECTION" -> VPNDropProtectionTool.apply(value);
      case "ENABLE_DHT" -> LiveSettings.setDht(value);
      case "SEED_FINISHED_TORRENTS" -> LiveSettings.setSeedFinishedTorrents(value);
      case "I2P_ENABLED" ->
          LiveSettings.setI2pRouter(
              value,
              ConnectionSettings.I2P_HOSTNAME.getValue(),
              ConnectionSettings.I2P_PORT.getValue());
      case "I2P_ALLOW_MIXED" -> LiveSettings.setI2pMixedMode(value);
      default -> setting.setValue(value);
    }
    return true;
  }

  private static boolean setInt(String key, IntSetting setting, int value) {
    if (!key.equals("I2P_PORT")) {
      setting.setValue(value);
      return true;
    }
    if (value < 1 || value > 65535) {
      return false;
    }
    LiveSettings.setI2pRouter(
        ConnectionSettings.I2P_ENABLED.getValue(),
        ConnectionSettings.I2P_HOSTNAME.getValue(),
        value);
    return true;
  }

  private static boolean setText(String key, StringSetting setting, String value) {
    if (!key.equals("I2P_HOSTNAME")) {
      setting.setValue(value);
      return true;
    }
    if (value.isBlank()) {
      // libtorrent takes an empty host as "no I2P" while the setting still says it is on.
      return false;
    }
    LiveSettings.setI2pRouter(
        ConnectionSettings.I2P_ENABLED.getValue(),
        value.trim(),
        ConnectionSettings.I2P_PORT.getValue());
    return true;
  }

  /**
   * Returns whether a change of {@code key} waits for the next start of FrostWire, as it does from
   * Options &gt; IceBridge. The other settings are used from the moment they change.
   *
   * @param key the setting key
   */
  public static boolean needsRestart(String key) {
    return key.startsWith("ICEBRIDGE_");
  }

  /**
   * Returns the current value of a whitelisted setting as a Boolean, Integer or String, or null
   * when the key is not in the whitelist.
   *
   * @param key the whitelist key
   */
  public static Object getSettingValue(String key) {
    Map<String, Setting> settingMap = getSettingMap();
    Setting setting = settingMap.get(key);
    if (setting == null) {
      return null;
    }
    if (setting instanceof BooleanSetting) {
      return ((BooleanSetting) setting).getValue();
    } else if (setting instanceof IntSetting) {
      return ((IntSetting) setting).getValue();
    } else if (setting instanceof StringSetting) {
      return ((StringSetting) setting).getValue();
    }
    return setting.getValueAsString();
  }

  /**
   * Returns whether {@code key} is in the whitelist of settings MCP clients may read and write.
   *
   * @param key the setting key
   */
  public static boolean isKnownSetting(String key) {
    return getSettingMap().containsKey(key);
  }

  /** Returns the keys of the whitelist, in listing order. */
  public static Set<String> knownSettings() {
    return getSettingMap().keySet();
  }

  private static Map<String, Setting> getSettingMap() {
    Map<String, Setting> map = new LinkedHashMap<>();
    map.put("VPN_DROP_PROTECTION", ConnectionSettings.VPN_DROP_PROTECTION);
    map.put("ENABLE_DHT", SharingSettings.ENABLE_DISTRIBUTED_HASH_TABLE);
    map.put("I2P_ENABLED", ConnectionSettings.I2P_ENABLED);
    map.put("I2P_HOSTNAME", ConnectionSettings.I2P_HOSTNAME);
    map.put("I2P_PORT", ConnectionSettings.I2P_PORT);
    map.put("I2P_ALLOW_MIXED", ConnectionSettings.I2P_ALLOW_MIXED);
    map.put("SEED_FINISHED_TORRENTS", SharingSettings.SEED_FINISHED_TORRENTS);
    map.put("TPB_SEARCH_ENABLED", SearchEnginesSettings.TPB_SEARCH_ENABLED);
    map.put("SOUNDCLOUD_SEARCH_ENABLED", SearchEnginesSettings.SOUNDCLOUD_SEARCH_ENABLED);
    map.put(
        "INTERNET_ARCHIVE_SEARCH_ENABLED", SearchEnginesSettings.INTERNET_ARCHIVE_SEARCH_ENABLED);
    map.put("FROSTCLICK_SEARCH_ENABLED", SearchEnginesSettings.FROSTCLICK_SEARCH_ENABLED);
    map.put("NYAA_SEARCH_ENABLED", SearchEnginesSettings.NYAA_SEARCH_ENABLED);
    map.put("ONE337X_SEARCH_ENABLED", SearchEnginesSettings.ONE337X_SEARCH_ENABLED);
    map.put("TORRENTZ2_SEARCH_ENABLED", SearchEnginesSettings.TORRENTZ2_SEARCH_ENABLED);
    map.put("APIBAY_ENABLED", SearchEnginesSettings.APIBAY_ENABLED);
    map.put("YT_SEARCH_ENABLED", SearchEnginesSettings.YT_SEARCH_ENABLED);
    map.put("TORRENTSCSV_SEARCH_ENABLED", SearchEnginesSettings.TORRENTSCSV_SEARCH_ENABLED);
    map.put("KNABEN_SEARCH_ENABLED", SearchEnginesSettings.KNABEN_SEARCH_ENABLED);
    map.put("BITSEARCH_SEARCH_ENABLED", SearchEnginesSettings.BITSEARCH_SEARCH_ENABLED);
    map.put("THERARBG_SEARCH_ENABLED", SearchEnginesSettings.THERARBG_SEARCH_ENABLED);
    map.put("TORRENTDOWNLOAD_SEARCH_ENABLED", SearchEnginesSettings.TORRENTDOWNLOAD_SEARCH_ENABLED);
    map.put("YTS_SEARCH_ENABLED", SearchEnginesSettings.YTS_SEARCH_ENABLED);
    map.put("LINUXTRACKER_SEARCH_ENABLED", SearchEnginesSettings.LINUXTRACKER_SEARCH_ENABLED);
    if (BuildConfig.DEBUG) {
      map.put("LOCAL_SEARCH_ENABLED", SearchEnginesSettings.LOCAL_SEARCH_ENABLED);
    }
    map.put("ICEBRIDGE_ENABLED", SearchEnginesSettings.ICEBRIDGE_ENABLED);
    map.put("ICEBRIDGE_USE_REMOTE", SearchEnginesSettings.ICEBRIDGE_USE_REMOTE);
    map.put("ICEBRIDGE_REMOTE_URL", SearchEnginesSettings.ICEBRIDGE_REMOTE_URL);
    map.put("ICEBRIDGE_BIND_HOST", SearchEnginesSettings.ICEBRIDGE_BIND_HOST);
    map.put("ICEBRIDGE_ROLE", SearchEnginesSettings.ICEBRIDGE_ROLE);
    map.put("ICEBRIDGE_RUDP_PORT", SearchEnginesSettings.ICEBRIDGE_RUDP_PORT);
    map.put("ICEBRIDGE_CONTROL_HTTP_PORT", SearchEnginesSettings.ICEBRIDGE_CONTROL_HTTP_PORT);
    // ICEBRIDGE_REMOTE_AUTH_TOKEN is intentionally omitted: it must never be
    // readable or writable through MCP.
    return map;
  }
}
