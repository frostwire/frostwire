/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.activities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import androidx.test.core.app.ApplicationProvider;
import java.io.File;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The way from a tapped "download finished" notification to the file that is opened. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class DownloadFinishedActivityTest {
  private final Application app = ApplicationProvider.getApplicationContext();

  /** Taps the notification of {@code file}. */
  static DownloadFinishedActivity tap(File file) {
    Intent intent =
        shadowOf(
                DownloadFinishedActivity.createPendingIntent(
                    ApplicationProvider.getApplicationContext(), file))
            .getSavedIntent();
    return Robolectric.buildActivity(DownloadFinishedActivity.class, intent).create().get();
  }

  @Test
  public void theTappedFileIsHandedOverOnceAndNotInTheIntent() {
    File file = new File("/storage/emulated/0/Download/FrostWire/a.mp3");
    DownloadFinishedActivity activity = tap(file);

    assertTrue(activity.isFinishing());
    Intent toMain = shadowOf(activity).getNextStartedActivity();
    assertEquals(MainActivity.class.getName(), toMain.getComponent().getClassName());
    assertEquals("only the marker, no path", 1, toMain.getExtras().size());
    assertEquals(file, DownloadFinishedActivity.takeTappedFile());
    assertNull(DownloadFinishedActivity.takeTappedFile());
  }

  @Test
  public void otherAppsCannotStartItAndItStaysOutOfTheAppsTask() throws Exception {
    ActivityInfo info =
        app.getPackageManager()
            .getActivityInfo(new ComponentName(app, DownloadFinishedActivity.class), 0);
    assertFalse(info.exported);
    ActivityInfo main =
        app.getPackageManager().getActivityInfo(new ComponentName(app, MainActivity.class), 0);
    assertNotEquals(main.taskAffinity, info.taskAffinity);
  }
}
