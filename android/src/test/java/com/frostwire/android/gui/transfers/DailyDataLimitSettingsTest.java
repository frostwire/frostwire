/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.transfers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mockStatic;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.MainApplication;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPendingIntent;

/**
 * The daily data limit's settings (frostwire/frostwire#28): off by default, 500 MB, only on mobile
 * data, no count yet; what the app's environment reads from them; and the settings screen that
 * edits them.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class DailyDataLimitSettingsTest {

  private ConfigurationManager cm;

  @Before
  public void createOrReuseTheManager() throws Exception {
    Context context = ApplicationProvider.getApplicationContext();
    CompletableFuture<ConfigurationManager> published = new CompletableFuture<>();
    try {
      ConfigurationManager.create(
          context, () -> published.complete(ConfigurationManager.instance()));
      published.get(10, TimeUnit.SECONDS);
    } catch (RuntimeException alreadyCreatedByAnEarlierTest) {
      // create() is once per JVM class loader
    }
    cm = ConfigurationManager.instance();
    cm.resetToDefaults();
    DailyDataLimit.resetForTests();
  }

  @After
  public void tearDown() {
    cm.resetToDefaults();
    DailyDataLimit.resetForTests();
  }

  @Test
  public void theLimitIsOffByDefaultAt500MegabytesOnlyOnMobileData() {
    assertFalse(cm.getBoolean(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_ENABLED));
    assertEquals("500", cm.getString(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MB));
    assertTrue(cm.getBoolean(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MOBILE_ONLY));
    assertEquals(0L, cm.getLong(Constants.PREF_KEY_NETWORK_DAILY_DATA_USED_BYTES, 7L));
    assertEquals(-1L, cm.getLong(Constants.PREF_KEY_NETWORK_DAILY_DATA_USED_DAY, 7L));
  }

  @Test
  public void theAppsEnvironmentReadsTheSettings() {
    AndroidDailyDataLimitEnvironment env = new AndroidDailyDataLimitEnvironment();
    assertFalse(env.isEnabled());
    assertEquals(500L * DailyDataLimit.BYTES_PER_MB, env.limitBytes());
    assertTrue(env.isMobileDataOnly());

    cm.setBoolean(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_ENABLED, true);
    cm.setString(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MB, "64");
    cm.setBoolean(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MOBILE_ONLY, false);
    assertTrue(env.isEnabled());
    assertEquals(64L * DailyDataLimit.BYTES_PER_MB, env.limitBytes());
    assertFalse(env.isMobileDataOnly());
    // a broken value falls back to the default instead of no limit at all
    cm.setString(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MB, "lots");
    assertEquals(500L * DailyDataLimit.BYTES_PER_MB, env.limitBytes());
  }

  @Test
  public void theCountIsKeptInTheSettingsAcrossInstances() {
    AndroidDailyDataLimitEnvironment env = new AndroidDailyDataLimitEnvironment();
    assertEquals(-1L, env.store().loadDay());
    assertEquals(0L, env.store().loadUsedBytes());

    env.store().save(20_000L, 123_456L);

    AndroidDailyDataLimitEnvironment later = new AndroidDailyDataLimitEnvironment();
    assertEquals(20_000L, later.store().loadDay());
    assertEquals(123_456L, later.store().loadUsedBytes());
  }

  @Test
  public void withTheDefaultsTheLimitDoesNothing() {
    DailyDataLimit limit = new DailyDataLimit(new AndroidDailyDataLimitEnvironment());

    assertFalse(limit.check());
    assertFalse(DailyDataLimit.isLimitReached());
    assertEquals(0L, cm.getLong(Constants.PREF_KEY_NETWORK_DAILY_DATA_USED_BYTES, 7L));
    assertEquals(-1L, cm.getLong(Constants.PREF_KEY_NETWORK_DAILY_DATA_USED_DAY, 7L));
  }

  @Test
  public void theNoticeOpensTheTransfersWithAnIntentOfItsOwn() {
    Context context = ApplicationProvider.getApplicationContext();
    try (MockedStatic<MainApplication> main = mockStatic(MainApplication.class)) {
      main.when(MainApplication::context).thenReturn(context);
      AndroidDailyDataLimitEnvironment env = new AndroidDailyDataLimitEnvironment();

      env.notifyLimitReached(300 * DailyDataLimit.BYTES_PER_MB);

      NotificationManager manager =
          (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
      Notification notice =
          shadowOf(manager).getNotification(Constants.NOTIFICATION_DAILY_DATA_LIMIT_REACHED);
      assertNotNull(notice);
      assertEquals(
          context.getString(R.string.daily_data_limit_reached_title),
          shadowOf(notice).getContentTitle().toString());
      assertTrue(shadowOf(notice).getContentText().toString().contains("300"));
      // the download-finished notice uses request code 0 and no action: sharing one
      // PendingIntent would let each rewrite the other's extras
      ShadowPendingIntent tap = shadowOf(notice.contentIntent);
      assertEquals(Constants.NOTIFICATION_DAILY_DATA_LIMIT_REACHED, tap.getRequestCode());
      assertEquals(Constants.ACTION_SHOW_TRANSFERS, tap.getSavedIntent().getAction());

      env.clearLimitNotice();
      assertNull(
          shadowOf(manager).getNotification(Constants.NOTIFICATION_DAILY_DATA_LIMIT_REACHED));
    }
  }

  @Test
  public void theApplicationSettingsScreenEditsTheThreeSettings() throws Exception {
    File xml = new File("res/xml/settings_application.xml");
    if (!xml.exists()) {
      xml = new File("android/res/xml/settings_application.xml");
    }
    String screen = new String(Files.readAllBytes(xml.toPath()), StandardCharsets.UTF_8);
    assertTrue(
        screen.contains(
            "android:key=\"" + Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_ENABLED + "\""));
    String dependsOnTheSwitch =
        "android:dependency=\"" + Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_ENABLED + "\"";
    for (String key :
        new String[] {
          Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MB,
          Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MOBILE_ONLY
        }) {
      int at = screen.indexOf("android:key=\"" + key + "\"");
      assertTrue(key, at > 0);
      int element = screen.lastIndexOf('<', at);
      assertTrue(
          key + " is greyed out while the limit is off",
          screen.substring(element, at).contains(dependsOnTheSwitch));
    }
  }
}
