/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.android.gui.util;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.DialogInterface.OnClickListener;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Environment;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.Toast;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.fragment.app.FragmentManager;
import com.andrew.apollo.utils.MusicUtils;
import com.frostwire.android.AndroidPaths;
import com.frostwire.android.BuildConfig;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.core.FWFileDescriptor;
import com.frostwire.android.core.player.CoreMediaPlayer;
import com.frostwire.android.core.player.EphemeralPlaylist;
import com.frostwire.android.gui.Librarian;
import com.frostwire.android.gui.activities.MainActivity;
import com.frostwire.android.gui.dialogs.YesNoDialog;
import com.frostwire.android.gui.services.Engine;
import com.frostwire.android.gui.views.ClearableEditTextView;
import com.frostwire.android.gui.views.EditTextDialog;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.util.Logger;
import com.frostwire.util.MimeDetector;
import com.frostwire.util.Ref;
import com.frostwire.util.StringUtils;
import com.frostwire.util.UrlUtils;
import com.google.android.material.snackbar.Snackbar;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;
import org.apache.commons.io.FilenameUtils;

/**
 * Static helpers shared by the Android screens: toasts and snackbars, dialogs, opening files and
 * URLs, the soft keyboard, size and speed formatting, and the support pitches. Methods that show
 * toasts must run on the main thread; those that post to a handler thread are noted.
 *
 * @author gubatron
 * @author aldenml
 * @author votaguz
 */
public final class UIUtils {

  private static final Logger LOG = Logger.getLogger(UIUtils.class);

  private static final String EXTRA_SHUTDOWN = "shutdown-frostwire";

  /** Known only to this process, so no other app can send it. */
  private static final String SHUTDOWN_TOKEN = UUID.randomUUID().toString();

  /** Localizable Number Format constant for the current default locale. */
  private static final NumberFormat NUMBER_FORMAT0; // localized "#,##0"

  private static final String[] BYTE_UNITS = new String[] {"b", "KB", "Mb", "Gb", "Tb"};

  private static final String GENERAL_UNIT_KBPSEC = "KB/s";

  // put "support" pitches at the beginning and play with the offset
  private static final int[] PITCHES = {
    R.string.support_frostwire, // 0
    R.string.support_free_software, // 1
    R.string.support_frostwire, // 2
    R.string.support_free_software, // 3
    R.string.save_bandwidth, // 4
    R.string.cheaper_than_drinks, // 5
    R.string.cheaper_than_lattes, // 6
    R.string.cheaper_than_parking, // 7
    R.string.cheaper_than_beer, // 8
    R.string.cheaper_than_cigarettes, // 9
    R.string.cheaper_than_gas, // 10
    R.string.try_it_free_for_a_half_hour,
    R.string.keep_the_project_alive
  };

  static {
    NUMBER_FORMAT0 = NumberFormat.getNumberInstance(Locale.getDefault());
    NUMBER_FORMAT0.setMaximumFractionDigits(0);
    NUMBER_FORMAT0.setMinimumFractionDigits(0);
    NUMBER_FORMAT0.setGroupingUsed(true);
  }

  private static void showToastMessage(
      Context context, String message, int duration, int gravity, int xOffset, int yOffset) {
    SystemUtils.ensureUIThreadOrCrash("UIUtils::showToastMessage");
    if (context != null && message != null) {
      Toast toast = Toast.makeText(context, message, duration);
      if (gravity != (Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM)) {
        toast.setGravity(gravity, xOffset, yOffset);
      }
      toast.show();
    }
  }

  /**
   * Shows a short snackbar anchored to a view.
   *
   * @param view any view in the screen that shows the message
   * @param resourceId string resource of the message
   */
  public static void showShortMessage(View view, int resourceId) {
    Snackbar.make(view, resourceId, Snackbar.LENGTH_SHORT).show();
  }

  /**
   * Shows a long snackbar anchored to a view.
   *
   * @param view any view in the screen that shows the message
   * @param resourceId string resource of the message
   */
  public static void showLongMessage(View view, int resourceId) {
    Snackbar.make(view, resourceId, Snackbar.LENGTH_LONG).show();
  }

  /**
   * Shows a long toast with a formatted string resource. Must run on the main thread.
   *
   * @param resourceId string resource with format placeholders
   * @param formatArgs values for the placeholders
   */
  public static void showLongMessage(Context context, int resourceId, Object... formatArgs) {
    showLongMessage(context, context.getResources().getString(resourceId, formatArgs));
  }

  /**
   * Shows a snackbar that stays until the user taps Dismiss. It posts to the UI thread itself, so
   * it is safe to call from any thread.
   *
   * @param view any view in the screen that shows the message
   * @param resourceId string resource of the message
   */
  public static void showDismissableMessage(View view, int resourceId) {
    SystemUtils.postToUIThread(
        () -> {
          final Snackbar snackbar = Snackbar.make(view, resourceId, Snackbar.LENGTH_INDEFINITE);
          snackbar.setAction(R.string.dismiss, v -> snackbar.dismiss()).show();
        });
  }

  /**
   * Asks {@code MainActivity} to shut the whole app down, by starting it with an intent that {@link
   * #isShutdownIntent} knows and clearing the task above it.
   *
   * @param ctx a context able to start activities
   */
  public static void sendShutdownIntent(Context ctx) {
    Intent i = new Intent(ctx, MainActivity.class);
    i.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
    i.putExtra(EXTRA_SHUTDOWN, SHUTDOWN_TOKEN);
    ctx.startActivity(i);
  }

  /**
   * Tells whether an intent comes from {@link #sendShutdownIntent} in this run of the app. Any app
   * can start {@code MainActivity} with any extra, so the extra alone proves nothing.
   *
   * @param intent the intent an activity got, or null
   */
  public static boolean isShutdownIntent(Intent intent) {
    return intent != null && SHUTDOWN_TOKEN.equals(intent.getStringExtra(EXTRA_SHUTDOWN));
  }

  /**
   * Shows a toast at the bottom center. Must run on the main thread (it crashes otherwise); a null
   * context or message is ignored.
   *
   * @param duration {@code Toast.LENGTH_SHORT} or {@code Toast.LENGTH_LONG}
   */
  public static void showToastMessage(Context context, String message, int duration) {
    showToastMessage(context, message, duration, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM, 0, 0);
  }

  /** Shows a short toast. Must run on the main thread; a null context or message is ignored. */
  public static void showShortMessage(Context context, String message) {
    showToastMessage(context, message, Toast.LENGTH_SHORT);
  }

  /** Shows a long toast. Must run on the main thread; a null context or message is ignored. */
  public static void showLongMessage(Context context, String message) {
    showToastMessage(context, message, Toast.LENGTH_LONG);
  }

  /** Shows a short toast with a string resource. Must run on the main thread. */
  public static void showShortMessage(Context context, int resId) {
    showShortMessage(context, context.getString(resId));
  }

  /** Shows a long toast with a string resource. Must run on the main thread. */
  public static void showLongMessage(Context context, @StringRes int resId) {
    showLongMessage(context, context.getString(resId));
  }

  /**
   * Shows a short toast with a formatted string resource. Must run on the main thread.
   *
   * @param resId string resource with format placeholders
   * @param formatArgs values for the placeholders
   */
  public static void showShortMessage(Context context, int resId, Object... formatArgs) {
    showShortMessage(context, context.getString(resId, formatArgs));
  }

  /**
   * Shows a yes/no dialog whose negative button simply dismisses it.
   *
   * @param fragmentManager the host's fragment manager
   * @param message the text shown
   * @param titleId string resource of the title
   * @param positiveListener called when the user answers yes
   */
  public static void showYesNoDialog(
      FragmentManager fragmentManager,
      String message,
      int titleId,
      OnClickListener positiveListener) {
    showYesNoDialog(
        fragmentManager, message, titleId, positiveListener, (dialog, which) -> dialog.dismiss());
  }

  /**
   * Shows a yes/no dialog and routes each answer to its listener, then dismisses the dialog.
   *
   * @param fragmentManager the host's fragment manager
   * @param message the text shown
   * @param titleId string resource of the title
   * @param positiveListener called on yes; may be null
   * @param negativeListener called on no; may be null
   */
  public static void showYesNoDialog(
      FragmentManager fragmentManager,
      String message,
      int titleId,
      OnClickListener positiveListener,
      OnClickListener negativeListener) {
    YesNoDialog yesNoDialog = YesNoDialog.newInstance(message, titleId, message, (byte) 0);
    yesNoDialog.setOnDialogClickListener(
        (tag, which) -> {
          if (which == Dialog.BUTTON_POSITIVE && positiveListener != null) {
            positiveListener.onClick(yesNoDialog.getDialog(), which);
          } else if (which == Dialog.BUTTON_NEGATIVE && negativeListener != null) {
            negativeListener.onClick(yesNoDialog.getDialog(), which);
          }
          yesNoDialog.dismiss();
        });
    yesNoDialog.show(fragmentManager);
  }

  /**
   * Shows a dialog with a text field and reports the text the user confirms.
   *
   * @param fragmentManager the host's fragment manager
   * @param messageStringId string resource of the message
   * @param titleStringId string resource of the title
   * @param positiveButtonStringId string resource of the confirm button
   * @param cancelable whether the user may dismiss the dialog without confirming
   * @param multilineInput whether the field accepts several lines
   * @param optionalEditTextValue initial text of the field, or null
   * @param callback receives the entered text
   */
  public static void showEditTextDialog(
      FragmentManager fragmentManager,
      int messageStringId,
      int titleStringId,
      int positiveButtonStringId,
      boolean cancelable,
      boolean multilineInput,
      String optionalEditTextValue,
      final EditTextDialog.TextViewInputDialogCallback callback) {
    new EditTextDialog()
        .init(
            titleStringId,
            messageStringId,
            positiveButtonStringId,
            cancelable,
            multilineInput,
            optionalEditTextValue,
            callback)
        .show(fragmentManager);
  }

  /**
   * Formats a byte count with two decimals and a unit that is chosen by dividing by 1024 while the
   * value is above 1024. The unit labels are {@code b}, {@code KB}, {@code Mb}, {@code Gb} and
   * {@code Tb}, and the decimal separator is always a dot.
   *
   * @param size the size in bytes
   */
  public static String getBytesInHuman(double size) {
    int i;
    float sizeFloat = (float) size;
    for (i = 0; sizeFloat > 1024; i++) {
      sizeFloat /= 1024f;
    }
    return String.format(Locale.US, "%.2f %s", sizeFloat, BYTE_UNITS[i]);
  }

  /** Converts an rate into a human readable and localized KB/s speed. */
  public static String rate2speed(double rate) {
    return NUMBER_FORMAT0.format(rate) + " " + GENERAL_UNIT_KBPSEC;
  }

  /**
   * Opens a file with the default FileProvider choice for the Android version. See {@link
   * #openFile(Context, String, String, boolean)}.
   */
  public static boolean openFile(Context context, String filePath, String mime) {
    return openFile(context, filePath, mime, SystemUtils.hasNougatOrNewer());
  }

  /** Opens the given file with the default Android activity for that File and mime type. */
  @SuppressWarnings(
      "deprecation") // Intent.ACTION_INSTALL_PACKAGE deprecated; ACTION_VIEW with APK mime routes
  // to installer correctly
  public static boolean openFile(
      Context context, String filePath, String mime, boolean useFileProvider) {
    LOG.info("UIUtils.openFile() called - posting to HIGH_PRIORITY: " + filePath);
    // Use HIGH_PRIORITY for instant response to user tap
    // Do NOT change to MISC - it reintroduces 3-5s delay when pool is backed up
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.HIGH_PRIORITY,
        () -> openFileBackground(context, filePath, mime, useFileProvider));
    LOG.info("UIUtils.openFile() posted to HIGH_PRIORITY");
    return true;
  }

  @SuppressWarnings(
      "deprecation") // Intent.ACTION_INSTALL_PACKAGE deprecated; ACTION_VIEW with APK mime routes
  // to installer correctly
  private static void openFileBackground(
      Context context, String filePath, String mime, boolean useFileProvider) {
    LOG.info("UIUtils.openFileBackground() BEGIN: " + filePath);
    try {
      File file = new File(filePath);

      if (!file.exists() && filePath.contains("Android/data/com.frostwire.android")) {
        filePath =
            AndroidPaths.getDestinationFileFromInternalFileInAndroid10(file).getAbsolutePath();
      }
      LOG.info("UIUtils.openFileBackground() calling openAudioInternal: " + filePath);
      boolean handledByAudioPlayer = openAudioInternal(context, filePath);
      LOG.info("UIUtils.openFileBackground() openAudioInternal returned: " + handledByAudioPlayer);

      if (filePath != null && !handledByAudioPlayer) {
        LOG.info("UIUtils.openFileBackground() audio not handled, using generic Intent");
        Intent i =
            new Intent(
                Constants.MIME_TYPE_ANDROID_PACKAGE_ARCHIVE.equals(mime)
                    ? Intent.ACTION_INSTALL_PACKAGE
                    : Intent.ACTION_VIEW);

        LOG.info("UIUtils.openFile(filePath=" + filePath + ", mime=" + mime + ")", false);
        Uri fileUri = getFileUri(context, filePath, useFileProvider);
        LOG.info("UIUtils.openFile(...) -> fileUri=" + fileUri.toString(), false);

        i.setDataAndType(fileUri, Intent.normalizeMimeType(mime));

        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (mime != null && mime.contains("video")) {
          if (MusicUtils.isPlaying()) {
            MusicUtils.playPauseOrResume();
          }
        }
        startFromBackground(context, i);
        LOG.info("UIUtils.openFileBackground() startActivity called");
      }
      LOG.info("UIUtils.openFileBackground() END");
    } catch (Throwable e) {
      SystemUtils.postToUIThread(() -> UIUtils.showShortMessage(context, R.string.cant_open_file));
      LOG.error("Failed to open file: " + filePath, e);
    }
  }

  /**
   * Takes a screenshot of the given view using modern Canvas-based rendering. Replaces deprecated
   * setDrawingCacheEnabled() API (removed in Android 12+).
   *
   * @param view The view to capture
   * @return File with jpeg of the screenshot taken. null if there was a problem.
   */
  public static File takeScreenshot(View view) {
    if (view == null || view.getWidth() <= 0 || view.getHeight() <= 0) {
      return null;
    }

    Bitmap screenshotBitmap = null;
    try {
      // Modern approach: Use Canvas to draw the view
      screenshotBitmap =
          Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
      android.graphics.Canvas canvas = new android.graphics.Canvas(screenshotBitmap);
      view.draw(canvas);
    } catch (Throwable t) {
      LOG.error("Failed to create screenshot bitmap", t);
      return null;
    }

    if (screenshotBitmap == null) {
      return null;
    }

    File screenshotFile =
        new File(
            Environment.getExternalStorageDirectory().toString(), "fwPlayerScreenshot.tmp.jpg");
    if (screenshotFile.exists()) {
      screenshotFile.delete();
      try {
        screenshotFile.createNewFile();
      } catch (IOException ignore) {
      }
    }

    try {
      FileOutputStream fos = new FileOutputStream(screenshotFile);
      screenshotBitmap.compress(Bitmap.CompressFormat.JPEG, 100, fos);
      fos.flush();
      fos.close();
    } catch (Throwable t) {
      LOG.error("Failed to save screenshot to file", t);
      screenshotFile.delete();
      screenshotFile = null;
    } finally {
      // Recycle bitmap to free memory immediately
      if (screenshotBitmap != null && !screenshotBitmap.isRecycled()) {
        screenshotBitmap.recycle();
      }
    }

    return screenshotFile;
  }

  /**
   * Returns the URI to share the file at {@code filePath}, using a FileProvider on Android 7
   * (Nougat) and newer.
   */
  public static Uri getFileUri(Context context, String filePath) {
    return getFileUri(context, new File(filePath));
  }

  /** Returns the URI to share a file, using a FileProvider on Android 7 (Nougat) and newer. */
  public static Uri getFileUri(Context context, File file) {
    return getFileUri(context, file, SystemUtils.hasNougatOrNewer());
  }

  /**
   * Returns the URI to share a file.
   *
   * @param useFileProvider true for a {@code content://} URI from the app's {@code .fileprovider},
   *     false for a plain {@code file://} URI, which recent Android versions refuse to share
   */
  public static Uri getFileUri(Context context, File file, boolean useFileProvider) {
    return useFileProvider
        ? FileProvider.getUriForFile(context, BuildConfig.APPLICATION_ID + ".fileprovider", file)
        : Uri.fromFile(file);
  }

  /**
   * Returns the URI to share the file at {@code filePath}; see {@link #getFileUri(Context, File,
   * boolean)}.
   */
  public static Uri getFileUri(Context context, String filePath, boolean useFileProvider) {
    return getFileUri(context, new File(filePath), useFileProvider);
  }

  /**
   * Opens a file, deducing its MIME type from the extension. The work is posted to the
   * HIGH_PRIORITY handler thread.
   *
   * @return always true, since the open is asynchronous
   */
  public static boolean openFile(Context context, File file) {
    return openFile(
        context,
        file.getAbsolutePath(),
        getMimeType(file.getAbsolutePath()),
        SystemUtils.hasNougatOrNewer());
  }

  /**
   * Opens a file, deducing its MIME type from the extension, and choosing between a FileProvider
   * and a plain file URI. The work is posted to the HIGH_PRIORITY handler thread.
   */
  public static void openFile(Context context, File file, boolean useFileProvider) {
    openFile(context, file.getAbsolutePath(), getMimeType(file.getAbsolutePath()), useFileProvider);
  }

  /**
   * Opens a web page in the browser, or a magnet link in the app that handles those, from the
   * HIGH_PRIORITY handler thread. Shows a toast when there is no such app, and for any other kind
   * of address: many come from websites, and Android starts other apps by address too. A null
   * context, or a null or blank URL, is ignored with a warning.
   *
   * @param context any context; the browser is started in its own task
   * @param url the link, trimmed before use
   */
  public static void openURL(Context context, String url) {
    if (context == null || url == null) {
      LOG.warn("openURL: invalid context or url");
      return;
    }

    String trimmedUrl = url.trim();
    if (trimmedUrl.isEmpty()) {
      LOG.warn("openURL: empty url after trimming");
      return;
    }

    if (!UrlUtils.isWebOrMagnetAddress(trimmedUrl)) {
      LOG.warn("openURL: neither a web page nor a magnet link");
      SystemUtils.postToUIThread(() -> showShortMessage(context, R.string.cant_open_file));
      return;
    }

    Uri uri = Uri.parse(trimmedUrl);
    Intent intent = new Intent(Intent.ACTION_VIEW, uri);
    intent.addCategory(Intent.CATEGORY_BROWSABLE);

    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.HIGH_PRIORITY,
        () -> {
          try {
            startFromBackground(context, intent);
          } catch (ActivityNotFoundException e) {
            LOG.error("openURL: No activity found to open URL: " + trimmedUrl, e);
            SystemUtils.postToUIThread(() -> showShortMessage(context, R.string.no_browser_found));
          }
        });
  }

  /**
   * Starts an activity of another app from a background thread, where the call to the system can
   * take its time. Never through an {@code Activity}: that walks its views, which only the main
   * thread may touch.
   */
  private static void startFromBackground(Context context, Intent intent) {
    Context applicationContext = context.getApplicationContext();
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    (applicationContext != null ? applicationContext : context).startActivity(intent);
  }

  /**
   * Makes a view open a link in the browser when clicked.
   *
   * @param v the view to make clickable
   * @param url the link to open
   */
  public static void setupClickUrl(View v, final String url) {
    v.setOnClickListener(view -> UIUtils.openURL(view.getContext(), url));
  }

  /**
   * Returns the MIME type for a file extension.
   *
   * @param filePath a path or file name, from which only the extension is used
   * @return the MIME type, or {@code MimeDetector.UNKNOWN} when it cannot be determined
   */
  public static String getMimeType(String filePath) {
    try {
      return MimeDetector.getMimeType(FilenameUtils.getExtension(filePath));
    } catch (Throwable e) {
      LOG.error("Failed to read mime type for: " + filePath);
      return MimeDetector.UNKNOWN;
    }
  }

  /**
   * Create an ephemeral playlist with the files of the same type that live on the folder of the
   * given file descriptor and play it.
   */
  public static void playEphemeralPlaylist(final Context context, final FWFileDescriptor fd) {
    // Use HIGH_PRIORITY for instant playback response
    // Note: Often called from already-background thread, but HIGH_PRIORITY is no-op overhead if so
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.HIGH_PRIORITY, () -> playEphemeralPlaylistTask(context, fd));
  }

  private static boolean openAudioInternal(final Context context, String filePath) {
    LOG.info("openAudioInternal() BEGIN: " + filePath);
    // Fast path: if file exists on disk as audio, play directly without MediaStore scan.
    // The LIKE '%...%' MediaStore query can take seconds on large libraries, and
    // freshly downloaded files aren't indexed yet anyway.
    if (isAudioFile(filePath)) {
      LOG.info("openAudioInternal() file is audio");
      File file = new File(filePath);
      if (!file.exists() && filePath.contains("Android/data/com.frostwire.android")) {
        try {
          file = AndroidPaths.getDestinationFileFromInternalFileInAndroid10(new File(filePath));
        } catch (Throwable ignored) {
        }
      }
      if (file.exists()) {
        LOG.info("openAudioInternal() file exists, building FWFileDescriptor");
        FWFileDescriptor fd = new FWFileDescriptor();
        fd.id = -1;
        fd.filePath = file.getAbsolutePath();
        fd.fileType = Constants.FILE_TYPE_AUDIO;
        fd.mime = getMimeType(file.getAbsolutePath());
        fd.fileSize = file.length();
        fd.dateAdded = file.lastModified() / 1000;
        fd.dateModified = file.lastModified() / 1000;
        fd.deletable = true;
        LOG.info("openAudioInternal() calling playEphemeralPlaylist");
        playEphemeralPlaylist(context, fd);
        LOG.info("openAudioInternal() playEphemeralPlaylist returned");
        return true;
      } else {
        LOG.warn("openAudioInternal() file does not exist: " + file.getAbsolutePath());
      }
    } else {
      LOG.info("openAudioInternal() not an audio file: " + filePath);
    }

    return false;
  }

  /**
   * Tells whether a path is audio that the in-app music player should handle: its MIME type starts
   * with {@code audio/} or its extension is a known audio one. Containers that may also hold video,
   * like webm, mp4 and 3gp, deliberately do not count.
   *
   * @param filePath the file path; null returns false
   */
  public static boolean isAudioFile(String filePath) {
    if (filePath == null) return false;
    String mime = getMimeType(filePath);
    if (mime != null && mime.startsWith("audio/")) {
      return true;
    }
    // Only real audio extensions route to the in-app music player. Video
    // containers that can also carry audio (webm, mp4, 3gp) must NOT: opening
    // a .webm movie must suggest a video player, not Apollo.
    String lowerPath = filePath.toLowerCase();
    return lowerPath.endsWith(".mp3")
        || lowerPath.endsWith(".m4a")
        || lowerPath.endsWith(".aac")
        || lowerPath.endsWith(".ogg")
        || lowerPath.endsWith(".oga")
        || lowerPath.endsWith(".opus")
        || lowerPath.endsWith(".wav")
        || lowerPath.endsWith(".wma")
        || lowerPath.endsWith(".flac")
        || lowerPath.endsWith(".mka")
        || lowerPath.endsWith(".amr")
        || lowerPath.endsWith(".m4b")
        || lowerPath.endsWith(".aiff")
        || lowerPath.endsWith(".aif")
        || lowerPath.endsWith(".mid")
        || lowerPath.endsWith(".midi");
  }

  /**
   * Brings the Transfers screen up after a download starts, but only if the user's preference to
   * show transfers on download start is on. It uses the live {@code MainActivity} when there is
   * one, otherwise it starts the activity.
   *
   * @param context a context used to start the activity; null does nothing
   */
  public static void showTransfersOnDownloadStart(Context context) {
    if (context == null || !ConfigurationManager.instance().showTransfersOnDownloadStart()) {
      return;
    }
    MainActivity activity = MainActivity.instance();
    if (activity != null && !activity.isFinishing()) {
      activity.switchToTransfers();
      return;
    }
    Intent i = new Intent(context.getApplicationContext(), MainActivity.class);
    i.setAction(Constants.ACTION_SHOW_TRANSFERS);
    i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NEW_TASK);
    context.getApplicationContext().startActivity(i);
  }

  /**
   * Forces the soft keyboard up: on the focused view of the activity if there is one, else through
   * the window insets controller (Android 11+) or the legacy toggle.
   *
   * @param context preferably an {@code Activity}
   */
  @SuppressWarnings("deprecation") // toggleSoftInput fallback for no-focus case on API < 30
  public static void forceShowKeyboard(Context context) {
    InputMethodManager imm =
        (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
    if (imm == null) return;
    // Prefer showSoftInput on the focused view if available.
    View focusedView =
        (context instanceof Activity) ? ((Activity) context).getCurrentFocus() : null;
    if (focusedView != null) {
      imm.showSoftInput(focusedView, InputMethodManager.SHOW_FORCED);
    } else {
      // No focused view — use WindowInsetsController when possible, otherwise
      // fall back to the deprecated toggleSoftInput (harmless on older paths).
      if (context instanceof Activity
          && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
        android.view.Window window = ((Activity) context).getWindow();
        if (window != null) {
          window.getInsetsController().show(android.view.WindowInsets.Type.ime());
          return;
        }
      }
      //noinspection deprecation
      imm.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0);
    }
  }

  // SHOW_IMPLICIT is deprecated only on the newest API; it still matters on the API 26+ devices
  // the app supports.
  /**
   * Gives the view focus and asks for the soft keyboard to be shown implicitly.
   *
   * @param view the view that should receive the typing
   */
  @SuppressWarnings("deprecation")
  public static void showKeyboard(Context context, View view) {
    view.requestFocus();
    InputMethodManager imm =
        (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
    if (imm != null) {
      imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT);
    }
  }

  /**
   * Hides the soft keyboard of the activity's window, using its currently focused view's token when
   * there is one.
   */
  public static void hideKeyboardFromActivity(Activity activity) {
    InputMethodManager inputMethodManager =
        (InputMethodManager) activity.getSystemService(Activity.INPUT_METHOD_SERVICE);
    View view = activity.getCurrentFocus();
    if (view == null) {
      view = new View(activity);
    }
    if (inputMethodManager != null) {
      inputMethodManager.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }
  }

  /**
   * Restarts {@code MainActivity} on a clear task without animation and finishes the given
   * activity.
   */
  @SuppressWarnings("deprecation") // overridePendingTransition fallback for API < 34
  public static void goToFrostWireMainActivity(Activity activity) {
    final Intent intent = new Intent(activity, MainActivity.class);
    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
    activity.startActivity(intent);
    activity.finish();
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0);
    } else {
      //noinspection deprecation
      activity.overridePendingTransition(0, 0);
    }
  }

  /**
   * Shows a dialog with the Facebook and Twitter page buttons, which open the pages with a {@code
   * ?ref=android_} suffix for tracking where the click came from.
   *
   * @param context containing Context.
   * @param showInstallationCompleteSection true to display the "Your installation is now complete.
   *     Thank You" section
   * @param dismissListener what happens when the dialog is dismissed
   * @param referrerContextSuffix string appended after {@code ?ref=android_} in the social page
   *     URLs
   */
  public static void showSocialLinksDialog(
      final Context context,
      boolean showInstallationCompleteSection,
      DialogInterface.OnDismissListener dismissListener,
      String referrerContextSuffix) {
    AlertDialog.Builder builder = new AlertDialog.Builder(context);
    View customView = View.inflate(context, R.layout.view_social_buttons, null);
    builder.setView(customView);
    builder.setPositiveButton(
        context.getString(android.R.string.ok), (dialog, which) -> dialog.dismiss());
    final AlertDialog socialLinksDialog = builder.create();
    socialLinksDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    socialLinksDialog.setOnDismissListener(dismissListener);
    ImageButton fbButton = customView.findViewById(R.id.view_social_buttons_facebook_button);
    ImageButton twitterButton = customView.findViewById(R.id.view_social_buttons_twitter_button);
    final String referrerParam =
        "?ref=android_" + ((referrerContextSuffix != null) ? referrerContextSuffix.trim() : "");
    fbButton.setOnClickListener(
        v -> UIUtils.openURL(v.getContext(), Constants.SOCIAL_URL_FACEBOOK_PAGE + referrerParam));
    twitterButton.setOnClickListener(
        v -> UIUtils.openURL(v.getContext(), Constants.SOCIAL_URL_TWITTER_PAGE + referrerParam));
    if (showInstallationCompleteSection) {
      LinearLayout installationCompleteLayout =
          customView.findViewById(R.id.view_social_buttons_installation_complete_layout);
      installationCompleteLayout.setVisibility(View.VISIBLE);
      ImageButton dismissCheckButton =
          customView.findViewById(R.id.view_social_buttons_dismiss_check);
      dismissCheckButton.setOnClickListener(v -> socialLinksDialog.dismiss());
    }
    socialLinksDialog.show();
  }

  // tried playing around with <T> but at the moment I only need ByteExtra's, no need to over
  // engineer.
  /**
   * A name and byte value pair to be put as an extra on a broadcast intent; see {@link
   * #broadcastAction}.
   */
  public static class IntentByteExtra {
    /** The key of the extra. */
    public final String name;

    /** The byte value of the extra. */
    public final byte value;

    /**
     * Creates the pair.
     *
     * @param name the extra's key
     * @param value the extra's byte value
     */
    public IntentByteExtra(String name, byte value) {
      this.name = name;
      this.value = value;
    }
  }

  /**
   * Sends a broadcast with the given action and byte extras. Does nothing when the context or the
   * action is null.
   *
   * @param ctx the context that sends the broadcast
   * @param actionCode the intent action
   * @param extras byte extras to attach; may be empty or null
   */
  public static void broadcastAction(Context ctx, String actionCode, IntentByteExtra... extras) {
    if (ctx == null || actionCode == null) {
      return;
    }
    final Intent intent = new Intent(actionCode);
    if (extras != null && extras.length > 0) {
      for (IntentByteExtra extra : extras) {
        intent.putExtra(extra.name, extra.value);
      }
    }
    ctx.sendBroadcast(intent);
  }

  /**
   * Picks a random fundraising pitch string. On builds that are not Google Play distributions (or
   * debug builds of the basic flavor) the price-comparison pitches are replaced by the free-trial
   * one.
   *
   * @param avoidSupportPitches true to skip the first four pitches (the plain "support" ones)
   * @return a string resource id
   */
  public static int randomPitchResId(boolean avoidSupportPitches) {
    if ((!Constants.IS_GOOGLE_PLAY_DISTRIBUTION || Constants.IS_BASIC_AND_DEBUG)
        && PITCHES[5] != R.string.try_it_free_for_a_half_hour) {
      PITCHES[5] = R.string.try_it_free_for_a_half_hour;
      PITCHES[6] = R.string.try_it_free_for_a_half_hour;
      PITCHES[7] = R.string.try_it_free_for_a_half_hour;
      PITCHES[8] = R.string.try_it_free_for_a_half_hour;
      PITCHES[9] = R.string.try_it_free_for_a_half_hour;
      PITCHES[10] = R.string.try_it_free_for_a_half_hour;
    }
    int offsetRemoveAds = 4;
    int offset = !avoidSupportPitches ? 0 : offsetRemoveAds;
    return PITCHES[offset + new Random().nextInt(PITCHES.length - offset)];
  }

  /**
   * Computes the diagonal of the screen in inches from the window size in pixels and the physical
   * dots per inch on each axis.
   *
   * @param activity the activity whose window and display are measured
   */
  @SuppressWarnings("deprecation") // Display.getMetrics fallback for API < 30
  public static double getScreenInches(Activity activity) {
    DisplayMetrics dm = new DisplayMetrics();
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
      // Use WindowMetrics bounds + display density for accurate physical size
      android.graphics.Rect bounds =
          activity.getWindowManager().getCurrentWindowMetrics().getBounds();
      dm.widthPixels = bounds.width();
      dm.heightPixels = bounds.height();
      dm.xdpi = activity.getResources().getDisplayMetrics().xdpi;
      dm.ydpi = activity.getResources().getDisplayMetrics().ydpi;
    } else {
      activity.getWindowManager().getDefaultDisplay().getMetrics(dm);
    }
    double x_sq = Math.pow(dm.widthPixels / dm.xdpi, 2);
    double y_sq = Math.pow(dm.heightPixels / dm.ydpi, 2);
    // Thank you Pitagoras
    return Math.sqrt(x_sq + y_sq);
  }

  /**
   * Decides by chance whether to show something, given a percentage kept in the preferences: a
   * threshold of 0 or less never passes, 100 or more always passes, and in between a roll of 1 to
   * 100 passes when it is at most the threshold.
   *
   * @param cm the configuration manager
   * @param thresholdPreferenceKey preference key of an int threshold
   * @return true if the threshold is at least 100, otherwise true if the dice roll is within the
   *     threshold
   */
  public static boolean diceRollPassesThreshold(
      ConfigurationManager cm, String thresholdPreferenceKey) {
    int thresholdValue = cm.getInt(thresholdPreferenceKey);
    if (thresholdValue <= 0) {
      LOG.info(
          "diceRollPassesThreshold("
              + thresholdPreferenceKey
              + "="
              + thresholdValue
              + ") -> false");
      return false;
    }
    if (thresholdValue >= 100) {
      LOG.info(
          "diceRollPassesThreshold("
              + thresholdPreferenceKey
              + "="
              + thresholdValue
              + ") -> true (always)");
      return true;
    }
    int diceRoll = new Random().nextInt(100) + 1; // 1-100
    LOG.info(
        "diceRollPassesThreshold("
            + thresholdPreferenceKey
            + "="
            + thresholdValue
            + ", roll="
            + diceRoll
            + ") -> "
            + (diceRoll <= thresholdValue));
    return diceRoll <= thresholdValue;
  }

  private static void playEphemeralPlaylistTask(Context context, final FWFileDescriptor fd) {
    LOG.info(
        "playEphemeralPlaylistTask() is MusicPlaybackService running? "
            + MusicUtils.isMusicPlaybackServiceRunning());
    final CoreMediaPlayer mediaPlayer = Engine.instance().getMediaPlayer();
    final WeakReference<Context> contextRef = Ref.weak(context);
    if (!MusicUtils.isMusicPlaybackServiceRunning()) {
      Runnable playEphemeralPlaylistOfOneCallback =
          () -> {
            try {
              LOG.info(
                  "playEphemeralPlaylistTask::playEphemeralPlaylistOfOneCallback for "
                      + fd.filePath,
                  true);
              if (mediaPlayer != null && Ref.alive(contextRef)) {
                EphemeralPlaylist ephemeralPlaylist =
                    Librarian.instance().createEphemeralPlaylist(contextRef.get(), fd);
                LOG.info(
                    "playEphemeralPlaylistTask::playEphemeralPlaylistOfOneCallback created ephemeral playlist "
                        + fd.filePath,
                    true);
                mediaPlayer.play(ephemeralPlaylist);
              }
            } catch (Throwable ignored) {
              // possible Runtime error thrown by Librarian.instance()
            } finally {
              Ref.free(contextRef);
            }
          };

      // Service not running - start it and wait for connection before playing
      LOG.info(
          "playEphemeralPlaylistTask() service is not running, starting it and waiting for connection");
      MusicUtils.startMusicPlaybackService(
          context,
          MusicUtils.buildStartMusicPlaybackServiceIntent(context),
          playEphemeralPlaylistOfOneCallback);

    } else {
      try {
        if (mediaPlayer != null) {
          EphemeralPlaylist ephemeralPlaylist =
              Librarian.instance().createEphemeralPlaylist(context, fd);
          mediaPlayer.play(ephemeralPlaylist);
        }
      } catch (Throwable t) {
        // possible Runtime error thrown by Librarian.instance()
        LOG.error(t.getMessage(), t);
      }
    }
  }

  /**
   * Returns true when the keyguard is locked. A null context, or a missing keyguard service, also
   * returns true.
   */
  public static boolean isScreenLocked(final Context context) {
    if (context == null) {
      return true;
    }
    KeyguardManager km = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
    if (km == null) {
      return true;
    }
    return km.isKeyguardLocked();
  }

  /**
   * Pastes the first clipboard item into the field when it is text that starts with {@code http} or
   * is a magnet link, after trimming it. Anything else leaves the field unchanged, and so does a
   * field that already has text: what the user typed is never replaced.
   *
   * @param targetTextView the field to fill
   */
  public static void autoPasteMagnetOrURL(Context context, ClearableEditTextView targetTextView) {
    if (!StringUtils.isNullOrEmpty(targetTextView.getText(), true)) {
      return;
    }
    ClipboardManager clipboard =
        (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
    if (clipboard == null) {
      return;
    }
    ClipData primaryClip = clipboard.getPrimaryClip();
    if (primaryClip != null) {
      ClipData.Item itemAt = primaryClip.getItemAt(0);
      try {
        CharSequence charSequence = itemAt.getText();
        if (charSequence != null) {
          String text;
          if (charSequence instanceof String) {
            text = (String) charSequence;
          } else {
            text = charSequence.toString();
          }
          String link = text == null ? null : text.trim();
          if (!StringUtils.isNullOrEmpty(link)
              && (link.startsWith("http") || UrlUtils.isMagnetLink(link))) {
            targetTextView.setText(link);
          }
        }
      } catch (Throwable ignored) {
      }
    }
  }

  /**
   * Returns the app icon's primary color ({@code R.color.app_icon_primary}) resolved for the
   * context's theme, as an ARGB int.
   */
  public static int getAppIconPrimaryColor(Context context) {
    return ContextCompat.getColor(context, R.color.app_icon_primary);
  }
}
