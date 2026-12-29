/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Service;
import android.os.Looper;
import androidx.test.core.app.ApplicationProvider;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.ConfigurationRepository;
import com.frostwire.android.core.Constants;
import com.frostwire.icebase.Icebase;
import com.frostwire.icebase.IcebaseAndroid;
import com.google.firebase.crashlytics.internal.common.CrashlyticsTestHandler;
import java.lang.Thread.UncaughtExceptionHandler;
import java.nio.file.Files;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 34)
public class IcebaseReportsTest {
  private static final String LOCAL = "http://127.0.0.1:1";
  private static final String KEY = Constants.PREF_KEY_GUI_ICEBASE_ENABLED;
  private final Application app = ApplicationProvider.getApplicationContext();
  private final ConfigurationManager settings = mock(ConfigurationManager.class);

  @Before
  public void startWithNoForegroundServices() {
    // Robolectric reuses the class loader across applications. Other tests promote services
    // without destroying them, whereas a real process starts with an empty set.
    ReflectionHelpers.<Set<Service>>getStaticField(IcebaseReports.class, "foreground").clear();
  }

  private void ready(Runnable start, String process) {
    try (var config = mockStatic(ConfigurationManager.class);
        var application = mockStatic(Application.class)) {
      config.when(ConfigurationManager::instance).thenReturn(settings);
      application.when(Application::getProcessName).thenReturn(process);
      start.run();
    }
    shadowOf(Looper.getMainLooper()).idle();
  }

  @Test
  public void crashlyticsFirst() throws Exception {
    crash(true);
  }

  @Test
  public void icebaseFirst() throws Exception {
    crash(false);
  }

  private void crash(boolean firebaseFirst) throws Exception {
    UncaughtExceptionHandler original = Thread.getDefaultUncaughtExceptionHandler();
    UncaughtExceptionHandler terminal = mock(UncaughtExceptionHandler.class);
    UncaughtExceptionHandler firebase = mock(UncaughtExceptionHandler.class);
    String preview = System.setProperty("icebase.preview", "false");
    try {
      Thread.setDefaultUncaughtExceptionHandler(terminal);
      if (firebaseFirst) CrashlyticsTestHandler.install(firebase);
      when(settings.getBoolean(KEY)).thenReturn(true);
      ready(IcebaseReports.prepare(app, () -> 1, LOCAL), app.getPackageName());
      // Wait for the adapter to write this run's exit record before simulating a fatal crash.
      var history = app.getNoBackupFilesDir().toPath().resolve("icebase-android");
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (!Files.exists(history) && System.nanoTime() < deadline) Thread.sleep(10);
      assertTrue(Files.exists(history));
      // The first activity started while the preferences were loading.
      var handler = Thread.getDefaultUncaughtExceptionHandler();
      assertTrue(ReflectionHelpers.<Boolean>callInstanceMethod(handler, "active"));
      ((Application.ActivityLifecycleCallbacks) handler).onActivityStopped(null);
      assertFalse(ReflectionHelpers.<Boolean>callInstanceMethod(handler, "active"));
      if (!firebaseFirst) CrashlyticsTestHandler.install(firebase);
      Thread thread = Thread.currentThread();
      Throwable error = new IllegalStateException("private");
      Thread.getDefaultUncaughtExceptionHandler().uncaughtException(thread, error);
      verify(firebase).uncaughtException(thread, error);
      verify(terminal).uncaughtException(thread, error);
      try (var files = Files.walk(app.getNoBackupFilesDir().toPath())) {
        var reports = files.filter(p -> p.toString().endsWith(".json")).toList();
        assertEquals(1, reports.size());
        assertTrue(
            Files.readString(reports.get(0)).contains("dev:java.lang.IllegalStateException"));
      }
    } finally {
      Icebase.stop();
      Thread.setDefaultUncaughtExceptionHandler(original);
      if (preview == null) System.clearProperty("icebase.preview");
      else System.setProperty("icebase.preview", preview);
    }
  }

  @Test
  public void noInstallBeforePreferencesOrOutsideMainProcessAndChangesApplyImmediately() {
    IcebaseAndroid adapter = mock(IcebaseAndroid.class, org.mockito.Answers.RETURNS_SELF);
    try (var sdk = mockStatic(IcebaseAndroid.class)) {
      sdk.when(() -> IcebaseAndroid.configure(app)).thenReturn(adapter);
      Runnable start = IcebaseReports.prepare(app, () -> 0, LOCAL);
      verify(adapter, never()).install();
      ready(start, app.getPackageName() + ":remote");
      verify(adapter, never()).install();
      ready(start, app.getPackageName());
      verify(adapter).enabled(false);
      verify(adapter, never()).enabled(true);
      verify(adapter).install();
      var listener =
          ArgumentCaptor.forClass(ConfigurationRepository.OnPreferenceChangeListener.class);
      verify(settings).registerOnPreferenceChange(listener.capture());
      when(settings.getBoolean(KEY)).thenReturn(true);
      listener.getValue().onPreferenceChanged(KEY);
      sdk.verify(() -> IcebaseAndroid.setEnabled(true));
      when(settings.getBoolean(KEY)).thenReturn(false);
      listener.getValue().onPreferenceChanged(KEY);
      sdk.verify(() -> IcebaseAndroid.setEnabled(false));
    }
  }

  @Test
  public void adapterFailureDoesNotPreventStartup() {
    try (var sdk = mockStatic(IcebaseAndroid.class)) {
      sdk.when(() -> IcebaseAndroid.configure(app)).thenThrow(new LinkageError());
      IcebaseReports.prepare(app, () -> 0, LOCAL).run();
    }
  }

  @Test
  public void repeatedPromotionsAndStopsDoNotEndTheOtherService() {
    Service engine = mock(Service.class);
    Service music = mock(Service.class);
    try (var sdk = mockStatic(IcebaseAndroid.class)) {
      IcebaseReports.working(engine, true);
      IcebaseReports.working(engine, true);
      IcebaseReports.working(music, true);
      IcebaseReports.working(engine, false);
      IcebaseReports.working(engine, false);
      sdk.verify(() -> IcebaseAndroid.working(true));
      sdk.verify(() -> IcebaseAndroid.working(false), never());
      IcebaseReports.working(music, false);
      sdk.verify(() -> IcebaseAndroid.working(false));
    } finally {
      IcebaseReports.working(engine, false);
      IcebaseReports.working(music, false);
    }
  }
}
