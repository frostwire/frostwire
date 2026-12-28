/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.android.gui.services;

import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.app.Application;
import android.os.Looper;
import com.frostwire.android.util.ForegroundNotificationRecorder;
import com.frostwire.android.util.SystemUtils;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

/**
 * frostwire/frostwire#1702: some phones deliver Service.onTimeout after the grace period has
 * passed, so the service has to stop by itself before Android's 6 hour dataSync limit.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class BackgroundTimeLimitTest {
  private static final Duration ANDROID_LIMIT = Duration.ofHours(6);
  private static final Duration FIVE_HOURS = Duration.ofHours(5);

  private final List<Runnable> queued = new ArrayList<>();
  private final Engine engine = mock(Engine.class);
  private MockedStatic<Engine> engineStatic;
  private MockedStatic<EngineForegroundService> serviceStatic;
  private MockedStatic<SystemUtils> system;

  @Before
  public void setUp() {
    engineStatic = mockStatic(Engine.class);
    engineStatic.when(Engine::instance).thenReturn(engine);
    EngineForegroundService service = mock(EngineForegroundService.class);
    serviceStatic = mockStatic(EngineForegroundService.class);
    serviceStatic.when(EngineForegroundService::getInstance).thenReturn(service);
    system = mockStatic(SystemUtils.class);
    system
        .when(() -> SystemUtils.postToHandler(any(), any(Runnable.class)))
        .thenAnswer(
            call -> {
              queued.add(call.getArgument(1));
              return null;
            });
  }

  @After
  public void tearDown() {
    BackgroundTimeLimit.onAppForegrounded(); // drops the pending stop
    system.close();
    serviceStatic.close();
    engineStatic.close();
  }

  private void pass(Duration time) {
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(time);
    List<Runnable> work = new ArrayList<>(queued);
    queued.clear();
    work.forEach(Runnable::run);
  }

  @Test
  public void theEngineStopsInTheBackgroundBeforeAndroidsLimit() {
    BackgroundTimeLimit.onAppForegrounded();
    BackgroundTimeLimit.onAppBackgrounded();
    pass(FIVE_HOURS);
    verify(engine, never()).stopServices(anyBoolean());
    pass(ANDROID_LIMIT.minus(FIVE_HOURS).minusMinutes(15));
    // as for a lost connection, so opening the app resumes the transfers
    verify(engine).stopServices(true);
  }

  @Test
  public void openingTheAppStartsTheCountAgain() {
    BackgroundTimeLimit.onAppForegrounded();
    BackgroundTimeLimit.onAppBackgrounded();
    pass(FIVE_HOURS);
    BackgroundTimeLimit.onAppForegrounded();
    pass(ANDROID_LIMIT);
    verify(engine, never()).stopServices(anyBoolean());
    BackgroundTimeLimit.onAppBackgrounded();
    pass(FIVE_HOURS);
    verify(engine, never()).stopServices(anyBoolean());
    pass(Duration.ofMinutes(45));
    verify(engine).stopServices(true);
  }

  @Test
  public void aUserWhoReturnsWhileTheStopIsQueuedKeepsTheEngine() {
    BackgroundTimeLimit.onAppForegrounded();
    BackgroundTimeLimit.onAppBackgrounded();
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(ANDROID_LIMIT);
    assertTrue("the stop is queued", !queued.isEmpty());
    BackgroundTimeLimit.onAppForegrounded();
    pass(Duration.ZERO);
    verify(engine, never()).stopServices(anyBoolean());
  }

  @Test
  public void aServiceCreatedWithoutAnActivityIsLimitedToo() {
    BackgroundTimeLimit.onAppForegrounded();
    BackgroundTimeLimit.onServiceCreated();
    pass(ANDROID_LIMIT);
    verify(engine, never()).stopServices(anyBoolean());
    BackgroundTimeLimit.onAppBackgrounded();
    pass(FIVE_HOURS);
    BackgroundTimeLimit.onServiceCreated(); // a new service, a new count
    pass(FIVE_HOURS);
    verify(engine, never()).stopServices(anyBoolean());
    pass(Duration.ofMinutes(45));
    verify(engine).stopServices(true);
  }

  private String recordedOnTimeout() {
    Map<String, String> keys = new HashMap<>();
    BiConsumer<String, String> before = ForegroundNotificationRecorder.sink;
    ForegroundNotificationRecorder.sink = keys::put;
    try {
      BackgroundTimeLimit.onSystemTimeout();
    } finally {
      ForegroundNotificationRecorder.sink = before;
    }
    return keys.get(ForegroundNotificationRecorder.TIME_LIMIT);
  }

  @Test
  public void aTimeoutAfterOurOwnStopSaysWhenItRan() {
    BackgroundTimeLimit.onAppForegrounded();
    BackgroundTimeLimit.onAppBackgrounded();
    pass(ANDROID_LIMIT);
    String value = recordedOnTimeout();
    assertTrue(value, value.contains("visible=false"));
    assertTrue(value, value.contains(" countedMs=" + ANDROID_LIMIT.toMillis()));
    assertTrue(value, value.contains(" stopRanMsAgo=" + Duration.ofMinutes(30).toMillis()));
  }

  @Test
  public void aTimeoutWhileTheAppCountsAsVisibleSaysSo() {
    BackgroundTimeLimit.onAppForegrounded();
    String value = recordedOnTimeout();
    assertTrue(value, value.contains("visible=true"));
    assertTrue(value, value.contains(" countedMs=none"));
    assertTrue(value, value.contains(" stopRanMsAgo=never"));
  }

  @Test
  public void aCountThatStartedAgainForgetsTheEarlierStop() {
    BackgroundTimeLimit.onAppForegrounded();
    BackgroundTimeLimit.onAppBackgrounded();
    pass(ANDROID_LIMIT);
    BackgroundTimeLimit.onServiceCreated();
    pass(FIVE_HOURS);
    String value = recordedOnTimeout();
    assertTrue(value, value.contains(" countedMs=" + FIVE_HOURS.toMillis()));
    assertTrue(value, value.contains(" stopRanMsAgo=never"));
  }

  @Test
  public void nothingIsStoppedWithoutAService() {
    serviceStatic.when(EngineForegroundService::getInstance).thenReturn(null);
    BackgroundTimeLimit.onAppForegrounded();
    BackgroundTimeLimit.onAppBackgrounded();
    pass(ANDROID_LIMIT);
    assertTrue(queued.isEmpty());
    verify(engine, never()).stopServices(anyBoolean());
  }

  @Test
  @Config(sdk = 34)
  public void olderAndroidHasNoLimit() {
    BackgroundTimeLimit.onAppForegrounded();
    BackgroundTimeLimit.onAppBackgrounded();
    pass(ANDROID_LIMIT.multipliedBy(4));
    verify(engine, never()).stopServices(anyBoolean());
  }
}
