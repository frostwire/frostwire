/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.activities;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import com.frostwire.android.core.Constants;
import java.io.File;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Invisible trampoline behind the "download finished" notification: it remembers which file was
 * tapped, brings {@code MainActivity} to the front and finishes at once.
 *
 * <p>Other apps can start {@code MainActivity} with any extras, so a path in its intent can't be
 * trusted. They can't start this activity (it is not exported), so the file it hands over is always
 * the one FrostWire put in its own notification.
 *
 * <p>It runs in a task of its own (an empty {@code taskAffinity}): as the first activity of the
 * app's task it would keep that whole task out of the recent apps.
 */
public final class DownloadFinishedActivity extends Activity {
  static final String EXTRA_PATH = "path";
  private static final AtomicReference<File> TAPPED = new AtomicReference<>();

  /**
   * Builds the pending intent of the notification; it is immutable and replaces the one of an
   * earlier download.
   *
   * @param context used to name the activity and create the pending intent
   * @param file the finished file, opened when the notification is tapped
   */
  public static PendingIntent createPendingIntent(Context context, File file) {
    Intent intent = new Intent(context, DownloadFinishedActivity.class);
    intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    intent.putExtra(EXTRA_PATH, file.getAbsolutePath());
    return PendingIntent.getActivity(
        context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
  }

  /** Returns the file of the last tapped notification, once; null when there is none. */
  static File takeTappedFile() {
    return TAPPED.getAndSet(null);
  }

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    String path = getIntent().getStringExtra(EXTRA_PATH);
    TAPPED.set(path != null ? new File(path) : null);
    startActivity(
        new Intent(this, MainActivity.class)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(Constants.EXTRA_DOWNLOAD_COMPLETE_NOTIFICATION, true));
    finish();
  }
}
