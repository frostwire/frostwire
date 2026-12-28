/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.BuildConfig;
import com.frostwire.mcp.desktop.EngineContext;
import com.frostwire.mcp.desktop.adapters.SettingsAdapter;
import com.frostwire.search.engines.SearchEngine;
import com.frostwire.search.engines.SearchEngineID;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.limegroup.gnutella.gui.options.panes.RecordingEngine;
import com.limegroup.gnutella.gui.search.DesktopSearchEngineAdapter;
import com.limegroup.gnutella.gui.search.DesktopSearchEngines;
import com.limegroup.gnutella.settings.ConnectionSettings;
import com.limegroup.gnutella.settings.SearchEnginesSettings;
import com.limegroup.gnutella.settings.SharingSettings;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.limewire.setting.BooleanSetting;
import org.limewire.setting.Setting;

/**
 * Reading settings by category and changing whitelisted settings through MCP. Every setting a test
 * changes is put back afterwards.
 */
class SettingsToolsTest {

  private static final Setting[] TOUCHED = {
    ConnectionSettings.I2P_ENABLED,
    ConnectionSettings.I2P_HOSTNAME,
    ConnectionSettings.I2P_PORT,
    ConnectionSettings.I2P_ALLOW_MIXED,
    ConnectionSettings.VPN_DROP_PROTECTION,
    SharingSettings.ENABLE_DISTRIBUTED_HASH_TABLE,
    SharingSettings.SEED_FINISHED_TORRENTS,
    SearchEnginesSettings.ICEBRIDGE_ROLE,
  };

  @TempDir Path engineHome;

  private RecordingEngine engine;

  @BeforeEach
  void recordTheEngine() {
    revert();
    engine = new RecordingEngine();
  }

  @AfterEach
  void restore() {
    engine.close();
    revert();
  }

  private static void revert() {
    for (Setting setting : TOUCHED) {
      setting.revertToDefault();
    }
  }

  @Test
  void connectionCategoryReportsI2pAndPortSettings() {
    // Reading the connection category asks the engine for its limits; with no session it has none.
    EngineContext context = EngineContext.install(engineHome.toFile());
    try {
      JsonObject connection = get("connection");

      assertEquals(
          ConnectionSettings.VPN_DROP_PROTECTION.getValue(),
          connection.get("vpnDropProtection").getAsBoolean());
      assertEquals(
          SharingSettings.ENABLE_DISTRIBUTED_HASH_TABLE.getValue(),
          connection.get("dhtEnabled").getAsBoolean());
      assertEquals(
          ConnectionSettings.I2P_ENABLED.getValue(), connection.get("i2pEnabled").getAsBoolean());
      assertEquals(
          ConnectionSettings.I2P_HOSTNAME.getValue(), connection.get("i2pHostname").getAsString());
      assertEquals(ConnectionSettings.I2P_PORT.getValue(), connection.get("i2pPort").getAsInt());
      assertEquals(
          ConnectionSettings.I2P_ALLOW_MIXED.getValue(),
          connection.get("i2pAllowMixed").getAsBoolean());
      assertEquals(
          ConnectionSettings.PORT_RANGE_0.getValue(), connection.get("portRangeStart").getAsInt());
      assertEquals(
          ConnectionSettings.PORT_RANGE_1.getValue(), connection.get("portRangeEnd").getAsInt());
      assertFalse(connection.has("maxActiveDownloads"), "no session, no engine limits");
    } finally {
      context.close();
    }
  }

  @Test
  void libraryAndSharingCategoriesReportFoldersAndSeeding() {
    JsonObject library = get("library");
    assertEquals(
        SharingSettings.TORRENT_DATA_DIR_SETTING.getValue().getAbsolutePath(),
        library.get("torrentDataDir").getAsString());
    assertEquals(
        SharingSettings.TORRENTS_DIR_SETTING.getValue().getAbsolutePath(),
        library.get("torrentsDir").getAsString());

    JsonObject sharing = get("sharing");
    assertEquals(
        SharingSettings.SEED_FINISHED_TORRENTS.getValue(),
        sharing.get("seedFinishedTorrents").getAsBoolean());
    assertEquals(1, sharing.size(), "nothing else about sharing can be set");

    assertEquals(
        ConnectionSettings.VPN_DROP_PROTECTION.getValue(),
        get("vpn").get("dropProtectionEnabled").getAsBoolean());
  }

  @Test
  void searchCategoryReportsEveryEngineSwitch() {
    JsonObject engines = get("search").getAsJsonObject("engines");

    assertEquals(
        SearchEnginesSettings.TPB_SEARCH_ENABLED.getValue(), engines.get("tpb").getAsBoolean());
    assertEquals(
        SearchEnginesSettings.YT_SEARCH_ENABLED.getValue(), engines.get("yt").getAsBoolean());
    for (String key :
        List.of(
            "soundcloud",
            "archiveOrg",
            "frostclick",
            "nyaa",
            "1337x",
            "torrentz2",
            "apibay",
            "torrentscsv",
            "knaben",
            "bitsearch",
            "therarbg",
            "torrentdownload",
            "yts",
            "linuxtracker")) {
      assertTrue(engines.has(key), key);
    }
    assertEquals(BuildConfig.DEBUG, engines.has("local"), "the local engine is a debug build tool");
  }

  /**
   * An engine that is removed must go from here too: its switch would be accepted and do nothing.
   */
  @Test
  void theEngineSwitchesAreThoseOfTheEnginesThatExist() throws Exception {
    Set<BooleanSetting> existing = new HashSet<>();
    for (SearchEngine engine : DesktopSearchEngines.all()) {
      // Only frostwire_search_engine_toggle switches distributed search.
      if (engine.getId() != SearchEngineID.DISTRIBUTED_ID) {
        existing.add(DesktopSearchEngineAdapter.settingFor(engine.getId()));
      }
    }
    Set<BooleanSetting> offered = new HashSet<>();
    for (var key : rejected("NOPE").getAsJsonArray("allowedKeys")) {
      String name = key.getAsString();
      if (name.endsWith("_SEARCH_ENABLED") || name.equals("APIBAY_ENABLED")) {
        offered.add((BooleanSetting) SearchEnginesSettings.class.getField(name).get(null));
      }
    }

    assertEquals(existing, offered);
    assertEquals(existing.size(), get("search").getAsJsonObject("engines").size());
  }

  @Test
  void settingsThatChangeNothingAreRefused() {
    for (String key :
        List.of("ALLOW_PARTIAL_SHARING", "TELLURIDE_ENABLED", "TORRENTDOWNLOADS_SEARCH_ENABLED")) {
      JsonObject out = rejected(key);
      assertTrue(out.has("error"), key + " is accepted");
      assertEquals("Unknown or restricted setting key: " + key, out.get("error").getAsString());
      assertFalse(out.has("updated"), key);
    }
  }

  @Test
  void unknownCategoryListsTheValidOnes() {
    JsonObject out = get("passwords");

    assertEquals("Unknown category: passwords", out.get("error").getAsString());
    JsonArray valid = out.getAsJsonArray("validCategories");
    assertEquals(6, valid.size());
    for (var category : valid) {
      // Every category the error offers can be read without an error. Connection needs the engine.
      if (!category.getAsString().equals("connection")) {
        assertFalse(get(category.getAsString()).has("error"), category.getAsString());
      }
    }
  }

  @Test
  void setChangesBooleanAndIntSettingsAndReportsThePreviousValue() {
    boolean mixed = ConnectionSettings.I2P_ALLOW_MIXED.getValue();
    int port = ConnectionSettings.I2P_PORT.getValue();
    try {
      JsonObject bool = set("I2P_ALLOW_MIXED", !mixed);
      assertEquals("I2P_ALLOW_MIXED", bool.get("key").getAsString());
      assertTrue(bool.get("updated").getAsBoolean());
      assertEquals(String.valueOf(mixed), bool.get("previousValue").getAsString());
      assertEquals(String.valueOf(!mixed), bool.get("value").getAsString());
      assertEquals(!mixed, ConnectionSettings.I2P_ALLOW_MIXED.getValue());

      JsonObject number = set("I2P_PORT", port + 1);
      assertTrue(number.get("updated").getAsBoolean());
      assertEquals(port + 1, ConnectionSettings.I2P_PORT.getValue());
      assertEquals(String.valueOf(port), number.get("previousValue").getAsString());
    } finally {
      ConnectionSettings.I2P_ALLOW_MIXED.setValue(mixed);
      ConnectionSettings.I2P_PORT.setValue(port);
    }
  }

  @Test
  void setStoresTextValuesAsTheyWereSent() {
    String host = ConnectionSettings.I2P_HOSTNAME.getValue();
    int port = ConnectionSettings.I2P_PORT.getValue();
    boolean mixed = ConnectionSettings.I2P_ALLOW_MIXED.getValue();
    try {
      JsonObject text = set("I2P_HOSTNAME", "10.0.0.7");
      assertTrue(text.get("updated").getAsBoolean());
      assertEquals("10.0.0.7", ConnectionSettings.I2P_HOSTNAME.getValue(), "no JSON quotes");
      assertEquals("10.0.0.7", text.get("value").getAsString());

      // Clients may send numbers and booleans as strings too.
      assertTrue(set("I2P_PORT", String.valueOf(port + 2)).get("updated").getAsBoolean());
      assertEquals(port + 2, ConnectionSettings.I2P_PORT.getValue());
      assertTrue(set("I2P_ALLOW_MIXED", String.valueOf(!mixed)).get("updated").getAsBoolean());
      assertEquals(!mixed, ConnectionSettings.I2P_ALLOW_MIXED.getValue());
    } finally {
      ConnectionSettings.I2P_HOSTNAME.setValue(host);
      ConnectionSettings.I2P_PORT.setValue(port);
      ConnectionSettings.I2P_ALLOW_MIXED.setValue(mixed);
    }
  }

  @Test
  void setReportsAValueThatDoesNotFitTheSetting() {
    int port = ConnectionSettings.I2P_PORT.getValue();
    JsonObject args = new JsonObject();
    args.addProperty("key", "I2P_PORT");
    args.addProperty("value", "not a port");

    JsonObject out = new SettingsSetTool().execute(args);

    assertFalse(out.get("updated").getAsBoolean());
    assertEquals("Failed to set value for key: I2P_PORT", out.get("error").getAsString());
    assertFalse(out.has("value"));
    assertEquals(port, ConnectionSettings.I2P_PORT.getValue(), "the setting is unchanged");
  }

  @Test
  void i2pChangesReachTheRunningEngineOnce() {
    assertTrue(set("I2P_ENABLED", true).get("updated").getAsBoolean());
    assertEquals(1, engine.packs());
    assertEquals(ConnectionSettings.I2P_HOSTNAME.getValue(), engine.lastI2pHost());

    set("I2P_HOSTNAME", " 10.0.0.7 ");
    assertEquals("10.0.0.7", engine.lastI2pHost());
    set("I2P_PORT", 7777);
    assertEquals(7777, engine.lastI2pPort());
    boolean mixed = !ConnectionSettings.I2P_ALLOW_MIXED.getValue();
    set("I2P_ALLOW_MIXED", mixed);
    assertEquals(mixed, engine.lastI2pMixed());
    assertEquals(4, engine.packs());

    assertFalse(set("I2P_ALLOW_MIXED", mixed).get("restartRequired").getAsBoolean());
    assertEquals(4, engine.packs(), "the same value again changes nothing");
    set("I2P_ENABLED", false);
    assertEquals("", engine.lastI2pHost(), "no router turns I2P off");
  }

  @Test
  void choosingAnExternalRouterStopsTheBuiltInOne() {
    engine.builtinRouterRunning = true;
    set("I2P_ENABLED", true);

    assertEquals(1, engine.builtinStops());
    assertTrue(ConnectionSettings.I2P_ENABLED.getValue());
    assertEquals(0, engine.packs(), "stopping it gives the engine the saved router");
  }

  @Test
  void choosingAnExternalRouterStopsABuiltInOneThatIsStillStarting() {
    engine.builtinRouterStarting = true;
    set("I2P_ENABLED", true);

    assertEquals(1, engine.builtinStops());
    assertEquals(ConnectionSettings.I2P_HOSTNAME.getValue(), engine.lastI2pHost());
  }

  @Test
  void turningSeedingOffStopsWhatIsSeedingNow() {
    set("SEED_FINISHED_TORRENTS", true);
    assertEquals(0, engine.finishedStops());

    assertFalse(set("SEED_FINISHED_TORRENTS", false).get("restartRequired").getAsBoolean());
    assertFalse(SharingSettings.SEED_FINISHED_TORRENTS.getValue());
    assertEquals(1, engine.finishedStops());
  }

  @Test
  void dhtAndVpnDropChangesReachTheRunningEngine() {
    assertFalse(set("ENABLE_DHT", false).get("restartRequired").getAsBoolean());
    assertFalse(SharingSettings.ENABLE_DISTRIBUTED_HASH_TABLE.getValue());
    set("ENABLE_DHT", true);
    assertEquals(List.of(false, true), engine.dht());

    set("VPN_DROP_PROTECTION", true);
    assertTrue(ConnectionSettings.VPN_DROP_PROTECTION.getValue());
    set("VPN_DROP_PROTECTION", "FALSE");
    assertEquals(List.of(true, false), engine.vpnDropProtection());
  }

  @Test
  void aValueThatWouldBeMisreadIsRefusedAndNothingChanges() {
    set("VPN_DROP_PROTECTION", true);
    int port = ConnectionSettings.I2P_PORT.getValue();

    assertFalse(set("VPN_DROP_PROTECTION", "yes").get("updated").getAsBoolean());
    assertFalse(set("I2P_PORT", 0).get("updated").getAsBoolean());
    assertFalse(set("I2P_PORT", 65536).get("updated").getAsBoolean());
    assertFalse(set("I2P_HOSTNAME", " ").get("updated").getAsBoolean());

    assertTrue(ConnectionSettings.VPN_DROP_PROTECTION.getValue(), "yes is not read as false");
    assertEquals(List.of(true), engine.vpnDropProtection());
    assertEquals(port, ConnectionSettings.I2P_PORT.getValue());
    assertEquals(0, engine.packs());
  }

  @Test
  void iceBridgeChangesSayTheyNeedARestart() {
    JsonObject out = set("ICEBRIDGE_ROLE", SearchEnginesSettings.ICEBRIDGE_ROLE.getValue());

    assertTrue(out.get("updated").getAsBoolean());
    assertTrue(out.get("restartRequired").getAsBoolean());
  }

  @Test
  void setRejectsUnknownKeysAndListsTheKeysItAccepts() {
    JsonObject out = rejected("MAX_UPLOADS");

    assertEquals("Unknown or restricted setting key: MAX_UPLOADS", out.get("error").getAsString());
    JsonArray allowed = out.getAsJsonArray("allowedKeys");
    assertTrue(allowed.size() > 20);
    for (var key : allowed) {
      assertTrue(
          SettingsAdapter.isKnownSetting(key.getAsString()),
          "every advertised key can be set: " + key);
      assertTrue(SettingsAdapter.getSettingValue(key.getAsString()) != null, "and read: " + key);
    }
  }

  @Test
  void adapterRefusesUnknownSettings() {
    assertFalse(SettingsAdapter.setSetting("NOPE", "1"));
    assertNull(SettingsAdapter.getSettingValue("NOPE"));
    assertFalse(SettingsAdapter.isKnownSetting("NOPE"));
  }

  @Test
  void toolsDeclareTheirRequiredArguments() {
    JsonObject getSchema = new SettingsGetTool().inputSchema();
    assertEquals("category", getSchema.getAsJsonArray("required").get(0).getAsString());
    JsonObject setSchema = new SettingsSetTool().inputSchema();
    JsonArray required = setSchema.getAsJsonArray("required");
    assertEquals(2, required.size());
    for (var name : required) {
      assertTrue(setSchema.getAsJsonObject("properties").has(name.getAsString()));
    }
  }

  private static JsonObject rejected(String key) {
    return set(key, true);
  }

  private static JsonObject get(String category) {
    JsonObject args = new JsonObject();
    args.addProperty("category", category);
    return new SettingsGetTool().execute(args);
  }

  private static JsonObject set(String key, Object value) {
    JsonObject args = new JsonObject();
    args.addProperty("key", key);
    if (value instanceof Number number) {
      args.addProperty("value", number);
    } else if (value instanceof Boolean bool) {
      args.addProperty("value", bool);
    } else {
      args.addProperty("value", String.valueOf(value));
    }
    return new SettingsSetTool().execute(args);
  }
}
