/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.google.firebase.crashlytics.internal.common;

import static org.mockito.Mockito.mock;

import com.google.firebase.crashlytics.internal.CrashlyticsNativeComponent;
import com.google.firebase.crashlytics.internal.settings.SettingsProvider;
import java.lang.Thread.UncaughtExceptionHandler;

/** Use the SDK's package-private handler with a local recorder instead of a Firebase backend. */
public final class CrashlyticsTestHandler {
  public static void install(UncaughtExceptionHandler recorder) {
    Thread.setDefaultUncaughtExceptionHandler(
        new CrashlyticsUncaughtExceptionHandler(
            (settings, thread, error) -> recorder.uncaughtException(thread, error),
            mock(SettingsProvider.class),
            Thread.getDefaultUncaughtExceptionHandler(),
            mock(CrashlyticsNativeComponent.class)));
  }
}
