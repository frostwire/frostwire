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

import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** What a crash report says about our foreground notifications (frostwire/frostwire#1392). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class ForegroundNotificationRecorderTest {

  /** Any service. */
  public static class PlainService extends Service {
    @Override
    public IBinder onBind(Intent intent) {
      return null;
    }
  }

  private final Map<String, String> keys = new HashMap<>();
  private BiConsumer<String, String> realSink;
  private Service service;

  @Before
  public void setUp() {
    realSink = ForegroundNotificationRecorder.sink;
    ForegroundNotificationRecorder.sink = keys::put;
    service = Robolectric.buildService(PlainService.class).create().get();
  }

  @After
  public void tearDown() {
    ForegroundNotificationRecorder.sink = realSink;
  }

  private String recorded(Notification notification) {
    ForegroundNotificationRecorder.record(
        ForegroundNotificationRecorder.ENGINE, service, notification);
    assertEquals(1, keys.size());
    return keys.get(ForegroundNotificationRecorder.ENGINE);
  }

  @Test
  public void aChannelThatDoesNotExistIsNamedAsMissing() {
    String value = recorded(new Notification.Builder(service, "gone").build());

    assertTrue(value, value.startsWith("channel=gone missing enabled=true smallIcon=false "));
  }

  @Test
  public void theKindIsRecordedButNoText() {
    service
        .getSystemService(NotificationManager.class)
        .createNotificationChannel(
            new NotificationChannel("here", "Here", NotificationManager.IMPORTANCE_LOW));

    String value =
        recorded(
            new Notification.Builder(service, "here")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Private title")
                .setContentText("Private text")
                .setStyle(new Notification.MediaStyle())
                .build());

    assertTrue(value, value.startsWith("channel=here importance=2 enabled=true smallIcon=true "));
    assertTrue(value, value.contains(" style=android.app.Notification$MediaStyle "));
    assertFalse(value, value.contains("Private"));
  }

  @Test
  public void aFailureToRecordDoesNotReachTheService() {
    ForegroundNotificationRecorder.sink =
        (key, value) -> {
          throw new IllegalStateException("Crashlytics is not ready");
        };

    ForegroundNotificationRecorder.record(
        ForegroundNotificationRecorder.ENGINE,
        service,
        new Notification.Builder(service, "gone").build());
    ForegroundNotificationRecorder.record(ForegroundNotificationRecorder.ENGINE, service, null);

    assertTrue(keys.isEmpty());
  }
}
