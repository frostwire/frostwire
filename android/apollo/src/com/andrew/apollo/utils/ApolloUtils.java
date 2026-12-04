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

package com.andrew.apollo.utils;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver.OnGlobalLayoutListener;
import android.widget.Toast;
import com.andrew.apollo.Config;
import com.andrew.apollo.cache.AlbumArtwork;
import com.andrew.apollo.cache.ImageFetcher;
import com.andrew.apollo.ui.activities.ShortcutActivity;
import com.devspark.appmsg.AppMsg;
import com.frostwire.android.R;
import com.frostwire.android.gui.services.Engine;
import com.frostwire.util.Ref;
import java.lang.ref.WeakReference;

/**
 * Mostly general and UI helpers.
 *
 * @author Andrew Neal (andrewdneal@gmail.com)
 */
public final class ApolloUtils {

  /** Not meant to be instantiated: all methods are static. */
  public ApolloUtils() {}

  /**
   * Used to determine if the device is currently in landscape mode
   *
   * @param context The {@link Context} to use.
   * @return True if the device is in landscape mode, false otherwise.
   */
  public static boolean isLandscape(final Context context) {
    final int orientation = context.getResources().getConfiguration().orientation;
    return orientation == Configuration.ORIENTATION_LANDSCAPE;
  }

  /**
   * Display a {@link Toast} letting the user know what an item does when long pressed.
   *
   * @param view The {@link View} to copy the content description from.
   */
  public static void showCheatSheet(final View view) {

    final int[] screenPos = new int[2]; // origin is device display
    final Rect displayFrame = new Rect(); // includes decorations (e.g.
    // status bar)
    view.getLocationOnScreen(screenPos);
    view.getWindowVisibleDisplayFrame(displayFrame);

    final Context context = view.getContext();
    final int viewWidth = view.getWidth();
    final int viewHeight = view.getHeight();
    final int viewCenterX = screenPos[0] + viewWidth / 2;
    final int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
    final int estimatedToastHeight =
        (int) (48 * context.getResources().getDisplayMetrics().density);

    final Toast cheatSheet =
        Toast.makeText(context, view.getContentDescription(), Toast.LENGTH_SHORT);
    final boolean showBelow = screenPos[1] < estimatedToastHeight;
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      if (showBelow) {
        // Show below
        // Offsets are after decorations (e.g. status bar) are factored in
        cheatSheet.setGravity(
            Gravity.TOP | Gravity.CENTER_HORIZONTAL,
            viewCenterX - screenWidth / 2,
            screenPos[1] - displayFrame.top + viewHeight);
      } else {
        // Show above
        // Offsets are after decorations (e.g. status bar) are factored in
        cheatSheet.setGravity(
            Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL,
            viewCenterX - screenWidth / 2,
            displayFrame.bottom - screenPos[1]);
      }
    }
    cheatSheet.show();
  }

  /**
   * Runs a piece of code after the next layout run
   *
   * @param view The {@link View} used.
   * @param runnable The {@link Runnable} used after the next layout run
   */
  public static void doAfterLayout(final View view, final Runnable runnable) {
    final OnGlobalLayoutListener listener =
        new OnGlobalLayoutListener() {
          @Override
          public void onGlobalLayout() {
            view.getViewTreeObserver().removeOnGlobalLayoutListener(this);
            runnable.run();
          }
        };
    view.getViewTreeObserver().addOnGlobalLayoutListener(listener);
  }

  /**
   * The shared {@link ImageFetcher}
   *
   * @param activity The {@link Activity} to use.
   * @return A new {@link ImageFetcher} used to fetch images asynchronously.
   */
  public static ImageFetcher getImageFetcher(final Activity activity) {
    return ImageFetcher.getInstance(activity);
  }

  /**
   * The album whose artwork a home-screen shortcut shows: the album itself, an artist's last played
   * album, or the first song on an album of a playlist or genre. -1 if none. Queries MediaStore;
   * call it off the main thread.
   */
  @SuppressWarnings("deprecation") // MediaStore.Audio.Playlists, still how Apollo stores playlists
  static long shortcutAlbumId(
      final Context context,
      final String mimeType,
      final long id,
      final String displayName,
      final String artistName) {
    if (MediaStore.Audio.Albums.CONTENT_TYPE.equals(mimeType)) {
      return id;
    }
    if (MediaStore.Audio.Artists.CONTENT_TYPE.equals(mimeType)) {
      final String lastAlbum = MusicUtils.getLastAlbumForArtist(context, displayName);
      return lastAlbum != null ? MusicUtils.getIdForAlbum(context, lastAlbum, displayName) : -1;
    }
    final long[] songs =
        MediaStore.Audio.Playlists.CONTENT_TYPE.equals(mimeType)
            ? MusicUtils.getSongListForPlaylist(context, id)
            : MediaStore.Audio.Genres.CONTENT_TYPE.equals(mimeType)
                ? MusicUtils.getSongListForGenre(context, id)
                : null;
    return SongArtwork.firstAlbumId(songs, songId -> MusicUtils.getAlbumIdForSong(context, songId));
  }

  /**
   * Used to create shortcuts for an artist, album, or playlist that is then placed on the default
   * launcher homescreen
   *
   * @param displayName The shortcut name
   * @param id The ID of the artist, album, playlist, or genre
   * @param mimeType The MIME type of the shortcut
   * @param context The {@link Context} to use to
   */
  public static void createShortcutIntentAsync(
      final String displayName,
      final String artistName,
      final Long id,
      final String mimeType,
      final WeakReference<Activity> context) {
    Runnable task =
        () -> {
          if (!Ref.alive(context)) {
            return;
          }
          final ImageFetcher fetcher = getImageFetcher(context.get());
          Bitmap bitmap;
          boolean success = true;
          try {
            // The real artwork; it was looked up in a cache nothing ever wrote (#1461).
            bitmap =
                AlbumArtwork.decode(
                    context.get(),
                    shortcutAlbumId(context.get(), mimeType, id, displayName, artistName));
            if (bitmap == null) {
              bitmap = fetcher.getDefaultArtwork();
            }
            // check if activity context is still valid
            if (Ref.alive(context)) {
              final Intent shortcutIntent = new Intent(context.get(), ShortcutActivity.class);
              shortcutIntent.setAction(Intent.ACTION_VIEW);
              shortcutIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
              shortcutIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
              shortcutIntent.putExtra(Config.ID, id);
              shortcutIntent.putExtra(Config.NAME, displayName);
              shortcutIntent.putExtra(Config.MIME_TYPE, mimeType);

              // Pin shortcut using ShortcutManager (API 26+)
              final ShortcutManager shortcutManager =
                  context.get().getSystemService(ShortcutManager.class);
              if (shortcutManager != null && shortcutManager.isRequestPinShortcutSupported()) {
                final Bitmap iconBitmap =
                    bitmap != null
                        ? BitmapUtils.resizeAndCropCenter(bitmap, 96)
                        : fetcher.getDefaultArtwork();
                final Icon icon = Icon.createWithBitmap(iconBitmap);
                final String shortcutId = mimeType + "_" + id;
                final ShortcutInfo shortcutInfo =
                    new ShortcutInfo.Builder(context.get(), shortcutId)
                        .setShortLabel(displayName)
                        .setIcon(icon)
                        .setIntent(shortcutIntent)
                        .build();
                shortcutManager.requestPinShortcut(shortcutInfo, null);
              }
            }
          } catch (Exception e) {
            Log.e("ApolloUtils", "createShortcutIntent", e);
            success = false;
          }

          final boolean finalSuccess = success;

          if (Ref.alive(context)) {
            // UI thread portion
            Runnable postExecute =
                () -> {
                  if (finalSuccess) {
                    AppMsg.makeText(
                            context.get(),
                            context.get().getString(R.string.pinned_to_home_screen, displayName),
                            AppMsg.STYLE_CONFIRM)
                        .show();
                  } else {
                    AppMsg.makeText(
                            context.get(),
                            context
                                .get()
                                .getString(
                                    R.string.could_not_be_pinned_to_home_screen, displayName),
                            AppMsg.STYLE_ALERT)
                        .show();
                  }
                };
            context.get().runOnUiThread(postExecute);
          }
        };
    Engine.instance().getThreadPool().execute(task);
  }
}
