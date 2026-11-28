/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Looper;
import androidx.media3.session.MediaNotification;
import androidx.media3.session.MediaSession;
import com.frostwire.platform.Platform;
import com.frostwire.platform.Platforms;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Collections;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * While the app is in the background on Android 12+, Media3 must not be asked to promote the
 * service to the foreground again: the notification is refreshed from the one it built before.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class MusicPlaybackServiceNotificationUpdateTest {

  private static final int NOTIFICATION_ID = 4242;

  private MusicPlaybackService service;
  private RememberingMediaNotificationProvider provider;
  private MediaSession session;

  @Before
  public void setUp() throws Exception {
    Platforms.set(
        (Platform)
            Proxy.newProxyInstance(
                Platform.class.getClassLoader(),
                new Class<?>[] {Platform.class},
                (proxy, method, args) ->
                    "isUIThread".equals(method.getName())
                        ? Looper.myLooper() == Looper.getMainLooper()
                        : null));
    service = Robolectric.buildService(MusicPlaybackService.class).create().get();
    provider = mock(RememberingMediaNotificationProvider.class);
    session = mock(MediaSession.class);
    setField("mNotificationProvider", provider);
    inTheBackground();
  }

  private void setField(String name, Object value) throws Exception {
    Field field = MusicPlaybackService.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(service, value);
  }

  private boolean foregroundFlag() throws Exception {
    Field field = MusicPlaybackService.class.getDeclaredField("mForegroundNotificationStarted");
    field.setAccessible(true);
    return field.getBoolean(service);
  }

  private void inTheBackground() {
    ActivityManager.RunningAppProcessInfo process = new ActivityManager.RunningAppProcessInfo();
    process.processName = service.getPackageName();
    process.importance = ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED;
    ActivityManager activityManager =
        (ActivityManager) service.getSystemService(Context.ACTIVITY_SERVICE);
    shadowOf(activityManager).setProcesses(Collections.singletonList(process));
  }

  private Notification posted() {
    NotificationManager manager =
        (NotificationManager) service.getSystemService(Context.NOTIFICATION_SERVICE);
    return shadowOf(manager).getNotification(NOTIFICATION_ID);
  }

  @Test
  public void aBackgroundUpdateRepostsTheCachedNotificationThroughTheNotificationManager() {
    Notification cached = new Notification.Builder(service, "channel").build();
    when(provider.getCachedNotification(session))
        .thenReturn(new MediaNotification(NOTIFICATION_ID, cached));

    service.onUpdateNotification(session, true);

    assertNotNull(posted());
  }

  @Test
  public void withoutACachedNotificationAForegroundServiceIsLeftAsItIs() throws Exception {
    setField("mForegroundNotificationStarted", true);

    service.onUpdateNotification(session, true);

    assertNull(posted());
    assertTrue(foregroundFlag());
  }

  @Test
  public void withoutACachedNotificationAndNotInTheForegroundMedia3DoesTheUpdate()
      throws Exception {
    service.onUpdateNotification(session, true);

    assertNull(posted());
    assertFalse(foregroundFlag());
  }

  @Test
  public void withoutANotificationProviderThereIsNothingToRepost() throws Exception {
    setField("mNotificationProvider", null);

    service.onUpdateNotification(session, true);

    assertNull(posted());
    assertFalse(foregroundFlag());
  }

  @Test
  public void aVisibleAppLetsMedia3PromoteTheServiceAndAFailureStaysInside() throws Exception {
    setField("musicPlaybackActivityInForeground", true);

    service.onUpdateNotification(session, true);

    assertNull(posted());
  }

  @Test
  public void anUpdateThatDoesNotNeedTheForegroundGoesToMedia3() {
    service.onUpdateNotification(session, false);

    assertNull(posted());
  }

  @Test
  public void aTaskRemovedBeforeThePlayerThreadExistsIsHandledInline() {
    service.onTaskRemoved(null);
  }
}
