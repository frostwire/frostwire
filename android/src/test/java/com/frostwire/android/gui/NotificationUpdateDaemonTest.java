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
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Parcel;
import android.os.PowerManager;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.transfers.TransferManager;
import java.time.Duration;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

/** The permanent status notification with custom RemoteViews (before Android 14). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class NotificationUpdateDaemonTest {
  private ConfigurationManager config;
  private TransferManager transfers;
  private NotificationManager manager;
  private Context context;
  private MockedStatic<ConfigurationManager> configStatic;
  private MockedStatic<TransferManager> transfersStatic;

  @Before
  public void setUp() {
    config = mock(ConfigurationManager.class);
    transfers = mock(TransferManager.class);
    manager = mock(NotificationManager.class);
    when(config.getBoolean(Constants.PREF_KEY_GUI_ENABLE_PERMANENT_STATUS_NOTIFICATION))
        .thenReturn(true);
    configStatic = mockStatic(ConfigurationManager.class);
    configStatic.when(ConfigurationManager::instance).thenReturn(config);
    transfersStatic = mockStatic(TransferManager.class);
    transfersStatic.when(TransferManager::instance).thenReturn(transfers);
    Application app = ApplicationProvider.getApplicationContext();
    context =
        new ContextWrapper(app) {
          @Override
          public Context getApplicationContext() {
            return this;
          }

          @Override
          public Object getSystemService(String name) {
            return Context.NOTIFICATION_SERVICE.equals(name)
                ? manager
                : super.getSystemService(name);
          }
        };
  }

  @After
  public void tearDown() {
    transfersStatic.close();
    configStatic.close();
  }

  @Test
  public void aDisabledNotificationIsNeverBuiltOrPosted() {
    when(config.getBoolean(Constants.PREF_KEY_GUI_ENABLE_PERMANENT_STATUS_NOTIFICATION))
        .thenReturn(false);
    NotificationUpdateDaemon daemon = new NotificationUpdateDaemon(context);
    assertEquals(15000, daemon.updateNotification());
    verify(manager, never()).notify(anyInt(), any(Notification.class));
    // stop() on a never-started daemon does nothing
    daemon.stop();
    verify(manager, never()).cancel(anyInt());
  }

  @Test
  public void anIdleUpdatePostsTheStatusAtTheSlowInterval() {
    NotificationUpdateDaemon daemon = new NotificationUpdateDaemon(context);
    assertEquals(15000, daemon.updateNotification());
    assertNotNull("it has its own layout before Android 14", lastPostedViews());
  }

  @Test
  public void activeTransfersUpdateTheStatusAtTheFastInterval() {
    when(transfers.getActiveDownloads()).thenReturn(2);
    when(transfers.getDownloadsBandwidth()).thenReturn(2048L);
    NotificationUpdateDaemon daemon = new NotificationUpdateDaemon(context);
    assertEquals(1000, daemon.updateNotification());
    when(transfers.getActiveDownloads()).thenReturn(0);
    when(transfers.getActiveUploads()).thenReturn(1);
    assertEquals(1000, daemon.updateNotification());
    verify(manager, times(2))
        .notify(eq(Constants.NOTIFICATION_FROSTWIRE_STATUS), any(Notification.class));
  }

  /** RemoteViews keeps every change made to it, and each post sends all of them. */
  @Test
  public void aPostIsAsSmallAfterManyUpdatesAsAtFirst() {
    NotificationUpdateDaemon daemon = new NotificationUpdateDaemon(context);
    daemon.updateNotification();
    int first = parcelSize(lastPostedViews());
    long since = lastPosted().when;
    for (int i = 0; i < 100; i++) {
      when(transfers.getActiveDownloads()).thenReturn(1 + i % 9);
      daemon.updateNotification();
    }
    verifyPosts(101);
    assertEquals(first, parcelSize(lastPostedViews()));
    assertEquals("a new time would move it among the others", since, lastPosted().when);
  }

  @Test
  public void theLastPostShowsTheLatestNumbersAndItsButtonsWork() {
    NotificationUpdateDaemon daemon = new NotificationUpdateDaemon(context);
    daemon.updateNotification();
    when(transfers.getActiveDownloads()).thenReturn(2);
    when(transfers.getActiveUploads()).thenReturn(7);
    daemon.updateNotification();
    View view = lastPostedViews().apply(context, new FrameLayout(context));
    assertTrue(text(view, R.id.view_permanent_status_text_downloads).startsWith("2 @ "));
    assertTrue(text(view, R.id.view_permanent_status_text_uploads).startsWith("7 @ "));
    assertTrue(view.findViewById(R.id.view_permanent_status_text_title).hasOnClickListeners());
    assertTrue(view.findViewById(R.id.view_permanent_status_shutdown).hasOnClickListeners());
  }

  private static String text(View view, int id) {
    return ((TextView) view.findViewById(id)).getText().toString();
  }

  private Notification lastPosted() {
    ArgumentCaptor<Notification> posted = ArgumentCaptor.forClass(Notification.class);
    verify(manager, atLeastOnce())
        .notify(eq(Constants.NOTIFICATION_FROSTWIRE_STATUS), posted.capture());
    return posted.getValue();
  }

  @SuppressWarnings("deprecation") // only the builder of a new notification has a successor
  private RemoteViews lastPostedViews() {
    return lastPosted().contentView;
  }

  private static int parcelSize(RemoteViews views) {
    Parcel parcel = Parcel.obtain();
    try {
      views.writeToParcel(parcel, 0);
      return parcel.dataSize();
    } finally {
      parcel.recycle();
    }
  }

  @Test
  public void theSameNumbersArePostedAgainOnlyAfterFifteenSeconds() {
    NotificationUpdateDaemon daemon = seedingDaemon();
    everySecond(daemon, 15);
    verifyPosts(1);
    everySecond(daemon, 1);
    verifyPosts(2); // another notification with this id may have replaced it
  }

  @Test
  public void newNumbersWaitWhileTheScreenIsOff() {
    NotificationUpdateDaemon daemon = seedingDaemon();
    everySecond(daemon, 1);
    screen(false);
    when(transfers.getActiveUploads()).thenReturn(2);
    everySecond(daemon, 10);
    verifyPosts(1);
    screen(true);
    everySecond(daemon, 1);
    verifyPosts(2);
    screen(false);
    when(transfers.getActiveUploads()).thenReturn(3);
    everySecond(daemon, 16);
    verifyPosts(3);
  }

  @Test
  public void aFailedPostIsTriedAgainAtTheNextUpdate() {
    NotificationUpdateDaemon daemon = seedingDaemon();
    doThrow(new IllegalStateException("boom"))
        .doNothing()
        .when(manager)
        .notify(anyInt(), any(Notification.class));
    everySecond(daemon, 1);
    verifyPosts(1);
    everySecond(daemon, 3);
    verifyPosts(2);
  }

  /** The next look is 15 seconds away then, so the numbers would be old for longer. */
  @Test
  public void theEndOfTheLastTransferIsPostedAlsoWithTheScreenOff() {
    NotificationUpdateDaemon daemon = seedingDaemon();
    screen(false);
    everySecond(daemon, 14);
    when(transfers.getActiveUploads()).thenReturn(0);
    assertEquals(15000, daemon.updateNotification());
    verifyPosts(2);
  }

  /** The service has just put its own notification in the place of ours. */
  @Test
  public void startingAgainPostsTheSameNumbersAgain() {
    NotificationUpdateDaemon daemon = seedingDaemon();
    daemon.start();
    everySecond(daemon, 2);
    verifyPosts(1);
    daemon.start();
    everySecond(daemon, 2);
    verifyPosts(2);
    daemon.stop();
  }

  private NotificationUpdateDaemon seedingDaemon() {
    when(transfers.getActiveUploads()).thenReturn(1);
    return new NotificationUpdateDaemon(context);
  }

  private static void everySecond(NotificationUpdateDaemon daemon, int times) {
    for (int i = 0; i < times; i++) {
      daemon.updateNotification();
      ShadowSystemClock.advanceBy(Duration.ofSeconds(1));
    }
  }

  private void screen(boolean on) {
    shadowOf(context.getSystemService(PowerManager.class)).turnScreenOn(on);
  }

  private void verifyPosts(int count) {
    verify(manager, times(count))
        .notify(eq(Constants.NOTIFICATION_FROSTWIRE_STATUS), any(Notification.class));
  }

  @Test
  public void aMissingTransferManagerSkipsTheUpdate() {
    transfersStatic.when(TransferManager::instance).thenReturn(null);
    NotificationUpdateDaemon daemon = new NotificationUpdateDaemon(context);
    assertEquals(15000, daemon.updateNotification());
    verify(manager, never()).notify(anyInt(), any(Notification.class));
  }

  @Test
  public void postingFailuresAreSurvived() {
    NotificationUpdateDaemon daemon = new NotificationUpdateDaemon(context);
    doThrow(new SecurityException("no permission"))
        .when(manager)
        .notify(anyInt(), any(Notification.class));
    assertEquals(15000, daemon.updateNotification());
    doThrow(new IllegalStateException("boom"))
        .when(manager)
        .notify(anyInt(), any(Notification.class));
    assertEquals(15000, daemon.updateNotification());
    assertEquals(15000, daemon.updateNotification());
    verify(manager, times(3)).notify(anyInt(), any(Notification.class));
  }

  @Test
  public void aSettingTurnedOffLaterStopsTheUpdates() {
    NotificationUpdateDaemon daemon = new NotificationUpdateDaemon(context);
    when(config.getBoolean(Constants.PREF_KEY_GUI_ENABLE_PERMANENT_STATUS_NOTIFICATION))
        .thenReturn(false);
    assertEquals(15000, daemon.updateNotification());
    verify(manager, never()).notify(anyInt(), any(Notification.class));
  }

  @Test
  public void aSettingTurnedOnLaterBuildsTheNotificationOnDemand() {
    when(config.getBoolean(Constants.PREF_KEY_GUI_ENABLE_PERMANENT_STATUS_NOTIFICATION))
        .thenReturn(false);
    NotificationUpdateDaemon daemon = new NotificationUpdateDaemon(context);
    when(config.getBoolean(Constants.PREF_KEY_GUI_ENABLE_PERMANENT_STATUS_NOTIFICATION))
        .thenReturn(true);
    daemon.updateNotification();
    assertNotNull(lastPosted());
  }

  /** The service starts the updates only once, so they have to wait for the setting. */
  @Test
  public void startingWithTheSettingOffStillStartsTheUpdates() {
    when(config.getBoolean(Constants.PREF_KEY_GUI_ENABLE_PERMANENT_STATUS_NOTIFICATION))
        .thenReturn(false);
    NotificationUpdateDaemon daemon = new NotificationUpdateDaemon(context);
    daemon.start();
    assertTrue(daemon.isRunning());
    verify(manager, never()).notify(anyInt(), any(Notification.class));
    daemon.stop();
    assertFalse(daemon.isRunning());
  }

  @Test
  public void startingAndStoppingCancelsTheStatusNotification() {
    NotificationUpdateDaemon daemon = new NotificationUpdateDaemon(context);
    daemon.start();
    daemon.start(); // already running
    daemon.stop();
    verify(manager).cancel(Constants.NOTIFICATION_FROSTWIRE_STATUS);
    daemon.stop(); // nothing left to stop
    verify(manager, times(1)).cancel(Constants.NOTIFICATION_FROSTWIRE_STATUS);
  }

  @Test
  public void stoppingSurvivesAManagerThatRefusesToCancel() {
    NotificationUpdateDaemon daemon = new NotificationUpdateDaemon(context);
    daemon.start();
    doThrow(new SecurityException("no permission")).when(manager).cancel(anyInt());
    daemon.stop();
    verify(manager).cancel(Constants.NOTIFICATION_FROSTWIRE_STATUS);
  }
}
