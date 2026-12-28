/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.android.gui.services;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Application;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.search.AndroidRelayStack;
import com.frostwire.android.util.ForegroundNotificationRecorder;
import com.frostwire.android.util.SystemUtils;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

/** Android 14: no custom notification views, background sticky restarts are refused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class EngineForegroundServiceModernAndroidTest {
  private Engine engine;
  private MockedStatic<SystemUtils> system;
  private MockedStatic<Engine> engineStatic;
  private MockedStatic<ConfigurationManager> configStatic;
  private MockedStatic<TransferManager> transfersStatic;
  private MockedStatic<AndroidRelayStack> relay;
  private ServiceController<EngineForegroundService> controller;
  private EngineForegroundService service;

  @Before
  public void setUp() {
    engine = mock(Engine.class);
    ConfigurationManager config = mock(ConfigurationManager.class);
    when(config.getBoolean(Constants.PREF_KEY_GUI_TOS_ACCEPTED)).thenReturn(true);
    system = mockStatic(SystemUtils.class);
    system.when(SystemUtils::isPrimaryExternalStorageMounted).thenReturn(true);
    engineStatic = mockStatic(Engine.class);
    engineStatic.when(Engine::instance).thenReturn(engine);
    configStatic = mockStatic(ConfigurationManager.class);
    configStatic.when(ConfigurationManager::instance).thenReturn(config);
    transfersStatic = mockStatic(TransferManager.class);
    transfersStatic.when(TransferManager::instance).thenReturn(mock(TransferManager.class));
    relay = mockStatic(AndroidRelayStack.class);
    relay.when(AndroidRelayStack::isNetworkAllowed).thenReturn(true);
    controller = Robolectric.buildService(EngineForegroundService.class);
    service = controller.create().get();
  }

  @After
  public void tearDown() {
    controller.destroy();
    relay.close();
    transfersStatic.close();
    configStatic.close();
    engineStatic.close();
    system.close();
  }

  @Test
  public void aBackgroundStickyRestartIsStoppedWithoutPromotion() {
    system.when(() -> SystemUtils.isAppInForeground(any())).thenReturn(false);
    assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 1));
    assertTrue(Shadows.shadowOf(service).isStoppedBySelf());
    assertFalse(service.acceptsStarts());
    verify(engine, never()).onForegroundServiceCreated(any());
  }

  @Test
  public void aStartFromTheForegroundIsPromotedWithASimpleNotification() {
    system.when(() -> SystemUtils.isAppInForeground(any())).thenReturn(true);
    assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 1));
    assertTrue(service.acceptsStarts());
    assertEquals(
        Service.START_STICKY,
        service.onStartCommand(new Intent(service, EngineForegroundService.class), 0, 2));
    assertFalse(Shadows.shadowOf(service).isForegroundStopped());
  }

  /**
   * Android 15+ kills an app whose dataSync service stays 6 hours in the background; phones that
   * announce it too late leave no time to stop (frostwire/frostwire#1702). specialUse has no limit.
   */
  @Test
  @Config(sdk = {34, 35})
  public void theServiceRunsAsATypeWithoutATimeLimit() {
    assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, promotedType());
  }

  /** The type is new in Android 14; there was no time limit before 15. */
  @Test
  @Config(sdk = 33)
  public void beforeAndroid14TheServiceKeepsTheTypeThatExists() {
    assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, promotedType());
  }

  private int promotedType() {
    system.when(() -> SystemUtils.isAppInForeground(any())).thenReturn(true);
    service.onStartCommand(new Intent(service, EngineForegroundService.class), 0, 1);
    return service.getForegroundServiceType();
  }

  /** A rejected notification crashes the app without naming it (frostwire/frostwire#1392). */
  @Test
  public void thePromotionIsRecordedForCrashReports() {
    system.when(() -> SystemUtils.isAppInForeground(any())).thenReturn(true);
    Map<String, String> keys = new HashMap<>();
    BiConsumer<String, String> realSink = ForegroundNotificationRecorder.sink;
    ForegroundNotificationRecorder.sink = keys::put;
    try {
      service.onStartCommand(new Intent(service, EngineForegroundService.class), 0, 1);
    } finally {
      ForegroundNotificationRecorder.sink = realSink;
    }
    String value = keys.get(ForegroundNotificationRecorder.ENGINE);
    assertTrue(value, value != null && value.startsWith("channel=frostwire importance=2 "));
  }
}
