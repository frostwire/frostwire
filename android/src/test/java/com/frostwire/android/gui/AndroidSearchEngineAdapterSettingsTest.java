/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.android.gui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Application;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.ConfigurationRepository;
import com.frostwire.search.engines.SearchEngineID;
import com.frostwire.search.engines.TellurideSearchFactory;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The adapter reads and writes engine switches through the app's preferences. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class AndroidSearchEngineAdapterSettingsTest {

  @Test
  public void anEngineIsEnabledWhenItsPreferenceSaysSo() {
    ConfigurationManager config = mock(ConfigurationManager.class);
    String key = AndroidSearchEngineAdapter.preferenceKey(SearchEngineID.TPB_ID);
    when(config.getBoolean(key)).thenReturn(true);
    AndroidSearchEngineAdapter adapter = new AndroidSearchEngineAdapter();
    try (MockedStatic<ConfigurationManager> statics = mockStatic(ConfigurationManager.class)) {
      statics.when(ConfigurationManager::instance).thenReturn(config);
      assertTrue(adapter.isEnabled(SearchEngineID.TPB_ID));
      assertFalse(adapter.isEnabled(SearchEngineID.NYAA_ID));
      adapter.setEnabled(SearchEngineID.TPB_ID, false);
      verify(config).setBoolean(key, false);
    }
  }

  @Test
  public void thePlatformEnginesAreOfferedAccordingToTheBuild() {
    AndroidSearchEngineAdapter adapter = new AndroidSearchEngineAdapter();
    // the Local engine is a debug-build tool
    assertEquals(
        com.frostwire.android.BuildConfig.DEBUG, adapter.isOffered(SearchEngineID.LOCAL_ID));
    // YouTube is not offered on the Google Play distribution
    assertEquals(
        !com.frostwire.android.core.Constants.IS_GOOGLE_PLAY_DISTRIBUTION
            || com.frostwire.android.core.Constants.IS_BASIC_AND_DEBUG,
        adapter.isOffered(SearchEngineID.YT_ID));
    assertTrue(adapter.isOffered(SearchEngineID.TPB_ID));
  }

  @Test
  public void theUserAgentNamesTheAppVersionAndTheOs() {
    AndroidSearchEngineAdapter adapter = new AndroidSearchEngineAdapter();
    assertNotNull(adapter.userAgent());
    String os = AndroidSearchEngineAdapter.osVersionString();
    assertTrue(os.endsWith("_" + android.os.Build.VERSION.SDK_INT));
    assertEquals(4, os.split("_", -1).length);
  }

  @Test
  public void soundCloudCredentialsComeFromTheSoftwareUpdater() {
    AndroidSearchEngineAdapter adapter = new AndroidSearchEngineAdapter();
    assertEquals(SoftwareUpdater.getSoundCloudClientId(), adapter.soundCloudClientId());
    assertEquals(SoftwareUpdater.getSoundCloudAppVersion(), adapter.soundCloudAppVersion());
  }

  @Test
  public void tellurideIsPluggedInOnceThePythonRuntimeCan() {
    AndroidSearchEngineAdapter adapter = new AndroidSearchEngineAdapter();
    assertNull(adapter.telluride());
    TellurideSearchFactory factory = mock(TellurideSearchFactory.class);
    adapter.telluride(factory);
    assertSame(factory, adapter.telluride());
  }

  @Test
  public void theNewTorrentEnginesHaveTheirOwnSwitchesOnByDefault() throws Exception {
    Map<SearchEngineID, String> keys = new LinkedHashMap<>();
    keys.put(SearchEngineID.THERARBG_ID, "frostwire.prefs.search.use_therarbg");
    keys.put(SearchEngineID.TORRENTDOWNLOAD_ID, "frostwire.prefs.search.use_torrentdownload");
    keys.put(SearchEngineID.YTS_ID, "frostwire.prefs.search.use_yts");
    keys.put(SearchEngineID.LINUXTRACKER_ID, "frostwire.prefs.search.use_linuxtracker");
    String settings = readProjectFile("res/xml/settings_search_engines.xml");
    for (Map.Entry<SearchEngineID, String> e : keys.entrySet()) {
      String key = e.getValue();
      assertEquals(key, AndroidSearchEngineAdapter.preferenceKey(e.getKey()));
      assertEquals(key, Boolean.TRUE, ConfigurationRepository.getDefaultValues().get(key));
      Matcher checkBox =
          Pattern.compile("android:key=\"" + Pattern.quote(key) + "\"([^>]*?)/>", Pattern.DOTALL)
              .matcher(settings);
      assertTrue(key + " is not in the settings screen", checkBox.find());
      assertTrue(key, checkBox.group(1).contains("android:defaultValue=\"true\""));
    }
  }

  @Test
  public void theSettingsScreenHasOneSwitchForEachEngine() throws Exception {
    Set<String> expected = new TreeSet<>();
    for (SearchEngineID id : SearchEngineID.values()) {
      if (id != SearchEngineID.TELLURIDE_ID) {
        expected.add(AndroidSearchEngineAdapter.preferenceKey(id));
      }
    }
    Set<String> switches = new TreeSet<>();
    Matcher key =
        Pattern.compile("android:key=\"([^\"]+)\"")
            .matcher(readProjectFile("res/xml/settings_search_engines.xml"));
    while (key.find()) {
      switches.add(key.group(1));
    }
    assertTrue(switches.remove("frostwire.prefs.search.preference_category.select_all"));
    assertEquals(expected, switches);
  }

  private static String readProjectFile(String relativePath) throws Exception {
    File file = new File(relativePath);
    if (!file.isFile()) {
      file = new File("android", relativePath);
    }
    return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
  }
}
