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

import static android.provider.MediaStore.Audio.AudioColumns.ALBUM_ID;

import android.app.Activity;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.database.Cursor;
import android.database.CursorIndexOutOfBoundsException;
import android.graphics.drawable.Drawable;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.BaseColumns;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.MediaStore.Audio.AlbumColumns;
import android.provider.MediaStore.Audio.ArtistColumns;
import android.provider.MediaStore.Audio.AudioColumns;
import android.provider.MediaStore.Audio.Media;
import android.provider.MediaStore.Audio.Playlists;
import android.provider.MediaStore.Audio.PlaylistsColumns;
import android.provider.MediaStore.MediaColumns;
import android.util.Log;
import android.view.Menu;
import android.view.SubMenu;
import android.widget.ArrayAdapter;
import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.loader.content.CursorLoader;
import com.andrew.apollo.MusicPlaybackService;
import com.andrew.apollo.PlaybackQueue;
import com.andrew.apollo.loaders.FavoritesLoader;
import com.andrew.apollo.loaders.LastAddedLoader;
import com.andrew.apollo.loaders.PlaylistLoader;
import com.andrew.apollo.loaders.SongLoader;
import com.andrew.apollo.menu.FragmentMenuItems;
import com.andrew.apollo.model.Playlist;
import com.andrew.apollo.model.Song;
import com.andrew.apollo.provider.FavoritesStore;
import com.andrew.apollo.provider.FavoritesStore.FavoriteColumns;
import com.andrew.apollo.provider.RecentStore;
import com.devspark.appmsg.AppMsg;
import com.frostwire.android.R;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.MainApplication;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.platform.FileSystem;
import com.frostwire.platform.Platforms;
import com.frostwire.util.Logger;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.commons.lang3.ArrayUtils;

/**
 * A collection of helpers directly related to music or Apollo's service.
 *
 * @author Andrew Neal (andrewdneal@gmail.com)
 */
@SuppressWarnings("deprecation")
public final class MusicUtils {

  private static final Logger LOG = Logger.getLogger(MusicUtils.class);
  private static final int DELETE_TRACKS_REQUEST_CODE = 0x4155;
  private static final Object pendingTrackDeleteLock = new Object();

  private static java.lang.ref.WeakReference<MusicPlaybackService> musicPlaybackServiceRef = null;
  private static PendingTrackDelete pendingTrackDelete;

  /** Returns the live service instance, or null if it has been GC'd or disconnected. */
  private static MusicPlaybackService getService() {
    MusicPlaybackService service =
        musicPlaybackServiceRef != null ? musicPlaybackServiceRef.get() : null;
    if (service == null) {
      service = MusicPlaybackService.getInstance();
      if (service != null) {
        musicPlaybackServiceRef = new java.lang.ref.WeakReference<>(service);
      }
    }
    return service;
  }

  private static Context getStableAppContext(Context context) {
    if (context == null) {
      return MainApplication.context();
    }
    Context appContext = context.getApplicationContext();
    return appContext != null ? appContext : context;
  }

  private static int sForegroundActivities = 0;

  private static final long[] sEmptyList;

  private static ServiceConnectionListener serviceConnectionListener;

  private static final Object startMusicPlaybackServiceLock = new Object();

  private static final Object getStartMusicPlaybackServiceLock = new Object();

  private static final class PendingTrackDelete {
    private final Context context;
    private final long[] trackIds;
    private final boolean showNotification;
    private final Runnable onConfirmed;
    private final Runnable onDeleted;

    private PendingTrackDelete(
        Context context,
        long[] trackIds,
        boolean showNotification,
        Runnable onConfirmed,
        Runnable onDeleted) {
      this.context = getStableAppContext(context);
      this.trackIds = trackIds;
      this.showNotification = showNotification;
      this.onConfirmed = onConfirmed;
      this.onDeleted = onDeleted;
    }
  }

  static {
    sEmptyList = new long[0];
  }

  /** Not meant to be instantiated: all methods are static. */
  public MusicUtils() {}

  /**
   * Builds the intent that starts {@link MusicPlaybackService} with the {@code SERVICECMD} action,
   * the new-task flag and the read-URI permission grant.
   *
   * @param context used to name the service class
   * @return the intent, to pass to {@link #startMusicPlaybackService}
   */
  public static Intent buildStartMusicPlaybackServiceIntent(final Context context) {
    Intent musicPlaybackServiceIntent = new Intent(context, MusicPlaybackService.class);
    musicPlaybackServiceIntent.setFlags(
        Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
    musicPlaybackServiceIntent.setAction(MusicPlaybackService.SERVICECMD);
    return musicPlaybackServiceIntent;
  }

  /**
   * Starts the playback service as a foreground service, binds to it and runs {@code
   * onServiceBoundCallback} once it is connected. On Android 12 (S) and later nothing happens, and
   * the callback is dropped, when the app is not in the foreground. A caller arriving while a bind
   * is still pending adds its callback to the same connection.
   *
   * @param context used to start and bind the service
   * @param intent the start intent, see {@link #buildStartMusicPlaybackServiceIntent}
   * @param onServiceBoundCallback task to run once the service is bound; null to only start the
   *     service
   */
  public static void startMusicPlaybackService(
      final Context context, final Intent intent, Runnable onServiceBoundCallback) {
    // MusicPlaybackService has to be a foreground service
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      // Check if conditions are appropriate for starting the service
      if (!SystemUtils.isAppInForeground(context)) {
        LOG.warn(
            "MusicUtils::startMusicPlaybackService() - App is not in foreground, delaying start.");
        return; // Delay or prevent the start if app is not in foreground
      }
    }
    try {
      LOG.info(
          "MusicUtils::startMusicPlaybackService() startForegroundService(MusicPlaybackService)",
          true);
      // should end with a android.app.Service#startForeground(int, android.app.Notification) call
      // otherwise if in 5 seconds it's not invoked, the system will crash the app
      ContextCompat.startForegroundService(context, intent);
    } catch (Throwable t) {
      LOG.error(t.getMessage(), t);
    }
    if (onServiceBoundCallback == null) {
      LOG.info(
          "MusicUtils::startMusicPlaybackService() onServiceBoundCallback is null, returning early");
      return;
    }
    try {
      synchronized (startMusicPlaybackServiceLock) {
        if (serviceConnectionListener == null
            || !serviceConnectionListener.isBound()
                && !context
                    .getApplicationContext()
                    .bindService(intent, serviceConnectionListener, 0)) {
          // No existing listener or it's no longer bound — create a fresh one
          serviceConnectionListener = new ServiceConnectionListener(onServiceBoundCallback);
          LOG.info(
              "MusicUtils::startMusicPlaybackService() let's bind the ServiceConnectionListener...");
          context
              .getApplicationContext()
              .bindService(intent, serviceConnectionListener, Context.BIND_AUTO_CREATE);
          LOG.info("MusicUtils::startMusicPlaybackService() ServiceConnectionListener bound");
        } else {
          // Service is already being connected — just add our callback to the existing listener
          // so it fires when the service is ready without overwriting others
          LOG.info(
              "MusicUtils::startMusicPlaybackService() appending callback to existing ServiceConnectionListener");
          serviceConnectionListener.addCallback(onServiceBoundCallback);
        }
      }
    } catch (Throwable t) {
      LOG.error(
          "MusicUtils::startMusicPlaybackService() error, ServiceConnectionListener not bound "
              + t.getMessage(),
          t);
    }
  }

  /**
   * Runs {@code runnable} once the playback service is ready: it is posted to the player thread
   * when the service already exists, otherwise the service is started and the task runs when it is
   * bound.
   *
   * @param context used to start the service when it is not running
   * @param runnable the task to run
   */
  public static void executeWithMusicPlaybackService(Context context, Runnable runnable) {
    if (!MusicPlaybackService.instanceReady()
        || MusicPlaybackService.getMusicPlayerHandler() == null) {
      MusicUtils.startMusicPlaybackService(
          context, MusicUtils.buildStartMusicPlaybackServiceIntent(context), runnable);
    } else {
      MusicPlaybackService.safePost(runnable);
    }
  }

  /**
   * Used to build and show a notification when Apollo is sent into the background
   *
   * @param context The {@link Context} to use.
   */
  public static void notifyForegroundStateChanged(final Context context, boolean inForeground) {
    int old = sForegroundActivities;
    if (inForeground) {
      sForegroundActivities++;
    } else {
      sForegroundActivities--;
    }
    LOG.info(
        "notifyForegroundStateChanged, inForeground="
            + inForeground
            + " oldForegroundActivities="
            + old
            + ", sForegroundActivities="
            + sForegroundActivities,
        true);
    if (old == 0 || sForegroundActivities == 0) {
      boolean startedServiceNow = false;
      LOG.info("notifyForegroundStateChanged trying to start the MusicPlaybackService");
      final Intent intent = new Intent(context, MusicPlaybackService.class);
      intent.setAction(MusicPlaybackService.FOREGROUND_STATE_CHANGED);
      intent.putExtra(MusicPlaybackService.NOW_IN_FOREGROUND, sForegroundActivities > 0);
      try {
        if (MusicUtils.isMusicPlaybackServiceRunning()) {
          // no need to be calling start service to make it do what we want if it's already there
          LOG.info(
              "notifyForegroundStateChanged() -> telling existing MusicPlaybackService to handle our intent (intent="
                  + intent
                  + ")",
              true);
          MusicUtils.getMusicPlaybackService().handleCommandIntent(intent);
        }
      } catch (Throwable t) {
        LOG.error("notifyForegroundStateChanged() failed:" + t.getMessage(), t);
      }
    }
  }

  /**
   * Returns the running playback service, or null when it is not running. Synchronized on a lock
   * shared with the service start-up.
   */
  public static MusicPlaybackService getMusicPlaybackService() {
    synchronized (getStartMusicPlaybackServiceLock) {
      return getService();
    }
  }

  /** Returns whether the playback service instance exists. */
  public static boolean isMusicPlaybackServiceRunning() {
    return getMusicPlaybackService() != null;
  }

  /**
   * Asks the running playback service to shut down at once, by handing it a forced {@code
   * SHUTDOWN_ACTION} intent; does nothing when it is not running.
   *
   * @param context used to build the intent, nothing happens when null
   */
  public static void requestMusicPlaybackServiceShutdown(Context context) {
    if (context == null) {
      LOG.warn("requestMusicPlaybackServiceShutdown() aborted. context is null.");
      return;
    }
    if (!MusicUtils.isMusicPlaybackServiceRunning()) {
      LOG.info(
          "requestMusicPlaybackServiceShutdown() aborted. MusicPlaybackService has already shutdown.");
      return;
    }
    try {
      final Intent shutdownIntent = new Intent(context, MusicPlaybackService.class);
      shutdownIntent.setAction(MusicPlaybackService.SHUTDOWN_ACTION);
      shutdownIntent.putExtra("force", true);
      LOG.info("MusicUtils.requestMusicPlaybackServiceShutdown() -> sending shut down intent now");
      LOG.info("MusicUtils.requestMusicPlaybackServiceShutdown() -> " + shutdownIntent);
      MusicUtils.getMusicPlaybackService().handleCommandIntent(shutdownIntent);
      // Commenting this, it disconnects, but when we launch the service again it doesn't re-connect
      //            if (serviceConnectionListener != null) {
      //                serviceConnectionListener.onServiceDisconnected(null);
      //            }
    } catch (Throwable t) {
      t.printStackTrace();
    }
  }

  /**
   * Returns true when playback is paused: something is loaded (not stopped) but it is not playing.
   */
  public static boolean isPaused() {
    return !MusicUtils.isPlaying() && !MusicUtils.isStopped();
  }

  /**
   * Takes over the playlists FrostWire created with no owner (an older FrostWire saved them through
   * the wrong URI on Android 11+, and then could not add to, rename or delete them): each is
   * recreated as FrostWire's, with its songs, and the ownerless one deleted. Before Android 11
   * playlists have no owner at all, so there is nothing to fix; on 11+ other apps' playlists are
   * theirs and left alone.
   */
  public static void fixPlaylistsOwnership(final Context context) {
    if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      return;
    }

    final String[] projection = {Playlists._ID, Playlists.NAME, "owner_package_name"};
    try (Cursor cursor =
        context
            .getContentResolver()
            .query(
                getPlaylistContentUri(),
                projection,
                "owner_package_name IS NULL",
                null,
                Playlists.DEFAULT_SORT_ORDER)) {
      while (cursor != null && cursor.moveToNext()) {
        final long playlistId = cursor.getLong(0);
        final String playlistName = cursor.getString(1);
        if (cursor.getString(2) != null || playlistName == null) {
          continue;
        }
        LOG.info("MusicUtils.fixPlaylistsOwnership: Fixing ownerless playlist: " + playlistName);
        final long newPlaylistId = createPlaylist(context, playlistName, true);
        if (newPlaylistId == -1) {
          LOG.error(
              "MusicUtils.fixPlaylistsOwnership: Failed to recreate ownerless playlist: "
                  + playlistName);
          continue;
        }
        LOG.info(
            "MusicUtils.fixPlaylistsOwnership: Recreated playlist: "
                + playlistName
                + " with new ID: "
                + newPlaylistId);
        migratePlaylistSongs(context, playlistId, newPlaylistId);
        try {
          deletePlaylist(context, playlistId);
        } catch (Throwable t) {
          LOG.warn(
              "MusicUtils.fixPlaylistsOwnership: Failed to delete ownerless playlist: "
                  + playlistName);
        }
      }
    } catch (Throwable t) {
      LOG.error("Error fixing playlists ownership", t);
    }
  }

  /** Migrates songs from one playlist to another. */
  private static void migratePlaylistSongs(
      Context context, long oldPlaylistId, long newPlaylistId) {
    Uri oldPlaylistMembersUri =
        MediaStore.Audio.Playlists.Members.getContentUri("external", oldPlaylistId);
    Uri newPlaylistMembersUri =
        MediaStore.Audio.Playlists.Members.getContentUri("external", newPlaylistId);

    Cursor cursor = null;

    try {
      cursor = context.getContentResolver().query(oldPlaylistMembersUri, null, null, null, null);
      if (cursor != null && cursor.moveToFirst()) {
        List<ContentValues> valuesList = new ArrayList<>();

        do {
          long audioId =
              cursor.getLong(
                  cursor.getColumnIndexOrThrow(MediaStore.Audio.Playlists.Members.AUDIO_ID));
          ContentValues values = new ContentValues();
          values.put(MediaStore.Audio.Playlists.Members.AUDIO_ID, audioId);
          values.put(MediaStore.Audio.Playlists.Members.PLAY_ORDER, valuesList.size());
          valuesList.add(values);
        } while (cursor.moveToNext());

        ContentValues[] valuesArray = valuesList.toArray(new ContentValues[0]);
        int inserted = context.getContentResolver().bulkInsert(newPlaylistMembersUri, valuesArray);

        LOG.info(
            "Migrated "
                + inserted
                + " songs from old playlist ID: "
                + oldPlaylistId
                + " to new playlist ID: "
                + newPlaylistId);
      }
    } catch (Throwable t) {
      LOG.error("Error migrating playlist songs", t);
    } finally {
      if (cursor != null) {
        cursor.close();
      }
    }
  }

  /**
   * Deletes a playlist from MediaStore on the MISC thread, then runs {@code onDeleted} on the main
   * thread if it was deleted.
   */
  public static void deletePlaylistInBackground(
      @NonNull final Context context, final long playlistId, final Runnable onDeleted) {
    deletePlaylistInBackground(context, playlistId, onDeleted, null);
  }

  /**
   * Like {@link #deletePlaylistInBackground(Context, long, Runnable)}, and runs {@code
   * onNotDeleted} on the main thread when nothing was deleted: on Android 11+ that is a playlist
   * another app owns, which FrostWire may not delete (frostwire/frostwire#1449).
   */
  public static void deletePlaylistInBackground(
      @NonNull final Context context,
      final long playlistId,
      final Runnable onDeleted,
      final Runnable onNotDeleted) {
    final Context appContext = getStableAppContext(context);
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          int deleted = 0;
          try {
            deleted = deletePlaylist(appContext, playlistId);
          } catch (Throwable t) {
            LOG.error(
                "deletePlaylistInBackground: delete of playlist " + playlistId + " failed", t);
          }
          if (deleted > 0) {
            refresh();
            if (onDeleted != null) {
              SystemUtils.postToUIThread(onDeleted);
            }
          } else {
            LOG.warn("deletePlaylistInBackground: playlist " + playlistId + " was not deleted");
            if (onNotDeleted != null) {
              SystemUtils.postToUIThread(onNotDeleted);
            }
          }
        });
  }

  /** Deletes a playlist from the MediaStore. */
  public static int deletePlaylist(@NonNull Context context, long playlistId) {
    if (context.getContentResolver() == null) {
      return 0;
    }
    Uri playlistUri = MusicUtils.getPlaylistContentUri();
    return context
        .getContentResolver()
        .delete(playlistUri, Playlists._ID + " = ?", new String[] {String.valueOf(playlistId)});
  }

  private static class ServiceConnectionListener implements ServiceConnection {
    private static final Logger LOG = Logger.getLogger(ServiceConnectionListener.class);
    // Use a list so multiple callers (e.g. playEphemeralPlaylistTask + AudioPlayerActivity)
    // can each register a callback without overwriting each other.
    private final java.util.List<Runnable> callbacks =
        new java.util.concurrent.CopyOnWriteArrayList<>();
    private final AtomicBoolean bound = new AtomicBoolean(false);

    public ServiceConnectionListener(Runnable callback) {
      if (callback != null) {
        callbacks.add(callback);
      }
    }

    public void addCallback(Runnable callback) {
      if (callback != null) {
        callbacks.add(callback);
      }
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
      MusicPlaybackService instance = MusicPlaybackService.getInstance();
      musicPlaybackServiceRef =
          instance != null ? new java.lang.ref.WeakReference<>(instance) : null;
      if (instance == null) {
        LOG.error(
            "MusicUtils::ServiceConnectionListener.onServiceConnected aborted, getService() is null");
        return;
      }
      try {
        LOG.info(
            "MusicUtils::ServiceConnectionListener::onServiceConnected(componentName="
                + name
                + ") -> MusicPlaybackService::updateNotification()!",
            true);
        instance.updateNotification();
      } catch (Throwable e) {
        LOG.error(
            "MusicUtils::ServiceConnectionListener::onServiceConnected(componentName="
                + name
                + ") "
                + e.getMessage(),
            e,
            true);
      }

      for (Runnable cb : callbacks) {
        try {
          LOG.info(
              "MusicUtils::ServiceConnectionListener::onServiceConnected() posting callback...");
          MusicPlaybackService.safePost(cb);
        } catch (Throwable t) {
          LOG.warn(
              "MusicUtils::ServiceConnectionListener::onServiceConnected() callback threw: "
                  + t.getMessage());
        }
      }
      try {
        LOG.info(
            "MusicUtils::ServiceConnectionListener::onServiceConnected() posting notification resync after callbacks");
        MusicPlaybackService.safePost(instance::updateNotification);
      } catch (Throwable t) {
        LOG.warn(
            "MusicUtils::ServiceConnectionListener::onServiceConnected() notification resync threw: "
                + t.getMessage());
      }
      callbacks.clear();
      bound.set(true);
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
      LOG.info("onServiceDisconnected() invoked!");
      musicPlaybackServiceRef = null;
      callbacks.clear();
      bound.set(false);
    }

    public boolean isBound() {
      return bound.get();
    }

    @Override
    public void onNullBinding(ComponentName name) {
      LOG.warn("onNullBinding(componentName=" + name + ")");
      callbacks.clear();
    }
  }

  /**
   * Used to make number of labels for the number of artists, albums, songs, genres, and playlists.
   *
   * @param context The {@link Context} to use.
   * @param pluralInt The ID of the plural string to use.
   * @param number The number of artists, albums, songs, genres, or playlists.
   * @return A {@link String} used as a label for the number of artists, albums, songs, genres, and
   *     playlists.
   */
  public static String makeLabel(final Context context, final int pluralInt, final int number) {
    return context.getResources().getQuantityString(pluralInt, number, number);
  }

  /**
   * * Used to create a formatted time string for the duration of tracks.
   *
   * @param context The {@link Context} to use.
   * @param secs The track in seconds.
   * @return Duration of a track that's properly formatted.
   */
  public static String makeTimeString(final Context context, long secs) {
    long hours, mins;

    hours = secs / 3600;
    secs -= hours * 3600;
    mins = secs / 60;
    secs -= mins * 60;

    final String durationFormat =
        context
            .getResources()
            .getString(hours == 0 ? R.string.durationformatshort : R.string.durationformatlong);
    return String.format(durationFormat, hours, mins, secs);
  }

  /** Changes to the next track, as a headset's "next" does, and plays it. */
  public static void next() {
    MusicPlaybackService.safePost(
        () -> {
          try {
            MusicPlaybackService svc = getService();
            if (svc != null) {
              svc.gotoNext();
              svc.play();
            }
          } catch (final Throwable ignored) {
          }
        });
  }

  /** Changes to the previous track, as a headset's "previous" does, and plays it. */
  public static void previous() {
    MusicPlaybackService.safePost(
        () -> {
          try {
            MusicPlaybackService svc = getService();
            if (svc != null) {
              svc.gotoPrev();
              svc.play();
            }
          } catch (final Throwable ignored) {
          }
        });
  }

  /** Starts Playback, Pauses, or Resumes. */
  public static void playPauseOrResume() {
    MusicPlaybackService.safePost(
        () -> {
          try {
            MusicPlaybackService svc = getService();
            if (svc != null) {
              if (svc.isPlaying()) {
                svc.pause();
              } else {
                // Paused, stopped or not started yet.
                svc.play();
              }
            }
          } catch (final Exception ignored) {
          }
        });
  }

  /** Gets back to playing whatever it was playing before. */
  public static void play() {
    MusicPlaybackService.safePost(
        () -> {
          try {
            MusicPlaybackService svc = getService();
            if (svc != null) {
              svc.play();
            }
          } catch (Throwable ignored) {
          }
        });
  }

  /**
   * Pauses playback by posting the pause to the player thread; does nothing when the service is not
   * running.
   */
  public static void pause() {
    MusicPlaybackService.safePost(
        () -> {
          try {
            MusicPlaybackService svc = getService();
            if (svc != null) {
              svc.pause();
            }
          } catch (Throwable ignored) {
          }
        });
  }

  /** Cycles through the repeat options. */
  public static void cycleRepeat() {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        switch (svc.getRepeatMode()) {
          case MusicPlaybackService.REPEAT_NONE:
            svc.setRepeatMode(MusicPlaybackService.REPEAT_ALL);
            break;
          case MusicPlaybackService.REPEAT_ALL:
            svc.setRepeatMode(MusicPlaybackService.REPEAT_CURRENT);
            break;
          default:
            svc.setRepeatMode(MusicPlaybackService.REPEAT_NONE);
            break;
        }
      }
    } catch (final Throwable ignored) {
    }
  }

  /** Cycles through the shuffle options. */
  public static void cycleShuffle() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        svc.enableShuffle(!isShuffleEnabled());
      } catch (Throwable ignored) {
      }
    }
  }

  /**
   * Returns whether the playback service is supposed to be playing; false when the service is not
   * running.
   */
  public static boolean isPlaying() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        return svc.isPlaying();
      } catch (final Throwable ignored) {
      }
    }
    return false;
  }

  /** Returns true when nothing is loaded in the player, or the service is not running. */
  public static boolean isStopped() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        return svc.isStopped();
      } catch (final Throwable ignored) {
      }
    }
    return true;
  }

  /** Returns whether shuffle is on; false when the service is not running. */
  public static boolean isShuffleEnabled() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        return svc.isShuffleEnabled();
      } catch (final Throwable ignored) {
      }
    }
    return false;
  }

  /**
   * Returns the current repeat mode, one of {@link MusicPlaybackService#REPEAT_NONE}, {@link
   * MusicPlaybackService#REPEAT_CURRENT} or {@link MusicPlaybackService#REPEAT_ALL}; {@code
   * REPEAT_NONE} when the service is not running.
   */
  public static int getRepeatMode() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        return svc.getRepeatMode();
      } catch (final Throwable ignored) {
      }
    }
    return 0;
  }

  /**
   * Returns the title of the current song, or null when nothing is loaded or the service is not
   * running.
   */
  public static String getTrackName() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        return svc.getTrackName();
      } catch (final Throwable ignored) {
      }
    }
    return null;
  }

  /**
   * Returns the artist of the current song, or null when nothing is loaded or the service is not
   * running.
   */
  public static String getArtistName() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        return svc.getArtistName();
      } catch (final Throwable ignored) {
      }
    }
    return null;
  }

  /**
   * Returns the album of the current song, or null when nothing is loaded or the service is not
   * running.
   */
  public static String getAlbumName() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        return svc.getAlbumName();
      } catch (final Throwable ignored) {
      }
    }
    return null;
  }

  /**
   * Returns the MediaStore album id of the current song, or -1 when unknown or the service is not
   * running.
   */
  public static long getCurrentAlbumId() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        return svc.getAlbumId();
      } catch (final Throwable ignored) {
      }
    }
    return -1;
  }

  /**
   * Returns the MediaStore audio id of the current song, or -1 when unknown or the service is not
   * running.
   */
  public static long getCurrentAudioId() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        return svc.getAudioId();
      } catch (final Throwable ignored) {
      }
    }
    return -1;
  }

  /**
   * Returns the MediaStore audio id of the file the preview player ({@link #playSimple}) is
   * playing, or -1 when there is none or the service is not running.
   */
  public static long getCurrentSimplePlayerAudioId() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        return svc.getCurrentSimplePlayerAudioId();
      } catch (final Throwable ignored) {
      }
    }
    return -1;
  }

  /**
   * Returns the MediaStore artist id of the current song, or -1 when unknown or the service is not
   * running.
   */
  public static long getCurrentArtistId() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        return svc.getArtistId();
      } catch (final Throwable ignored) {
      }
    }
    return -1;
  }

  /**
   * @return The audio session Id.
   */
  static int getAudioSessionId() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        return svc.getAudioSessionId();
      } catch (final Throwable ignored) {
      }
    }
    return -1;
  }

  /**
   * Returns the MediaStore ids of the songs in the play queue, in play order; an empty array when
   * the service is not running.
   */
  public static long[] getQueue() {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        return svc.getQueue();
      }
    } catch (final Throwable ignored) {
    }
    return sEmptyList;
  }

  /**
   * Removes the song from the play queue.
   *
   * @param id MediaStore id of the song
   * @return how many queue entries were removed, 0 when the service is not running
   */
  public static int removeTrack(final long id) {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        return svc.removeTrack(id);
      }
    } catch (final Throwable ignored) {
    }
    return 0;
  }

  /**
   * Removes the queue entry at {@code position} if it still is {@code id}, and no other copy of it.
   *
   * @return how many queue entries were removed, 0 when the service is not running
   */
  public static int removeQueueItem(final int position, final long id) {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        return svc.removeQueueItem(position, id);
      }
    } catch (final Throwable ignored) {
    }
    return 0;
  }

  /**
   * The queue as it is now: unlike {@link #getQueue()}, with the MediaItems of its songs. Empty
   * when the service is not running.
   */
  public static PlaybackQueue.Snapshot getQueueSnapshot() {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        return svc.queueSnapshot();
      }
    } catch (final Throwable ignored) {
    }
    return PlaybackQueue.Snapshot.EMPTY;
  }

  /**
   * Removes every instance of {@code ids} from the queue at once.
   *
   * @return how many queue entries were removed
   */
  public static int removeTracks(final long[] ids) {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        return svc.removeTracks(ids);
      }
    } catch (final Throwable ignored) {
    }
    return 0;
  }

  /**
   * The position of the current song in the queue, 0-based; -1 when the queue is empty, 0 when the
   * service is not running.
   */
  public static int getQueuePosition() {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        return svc.getQueuePosition();
      }
    } catch (final Throwable ignored) {
    }
    return 0;
  }

  /**
   * Reads all the song ids of a cursor and closes it. The ids are taken from the playlist member
   * {@code audio_id} column when the cursor has it, otherwise from {@code _id}.
   *
   * @param cursor the cursor to read, may be null
   * @return the ids in cursor order; an empty array for a null cursor
   */
  public static long[] getSongListForCursor(Cursor cursor) {
    if (cursor == null) {
      return sEmptyList;
    }
    final int len = cursor.getCount();
    final long[] list = new long[len];
    cursor.moveToFirst();
    int columnIndex;
    try {
      columnIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Playlists.Members.AUDIO_ID);
    } catch (final IllegalArgumentException notaplaylist) {
      columnIndex = cursor.getColumnIndexOrThrow(BaseColumns._ID);
    }
    for (int i = 0; i < len; i++) {
      list[i] = cursor.getLong(columnIndex);
      cursor.moveToNext();
    }
    cursor.close();
    return list;
  }

  /**
   * The songs with {@code songIds}, in that order, from one MediaStore query (as {@link #getSong}
   * reads each one). Ids that aren't music, or no longer exist, are left out.
   */
  public static List<Song> getSongs(final Context context, final long[] songIds) {
    final List<Song> songs = new ArrayList<>(songIds.length);
    if (context == null || songIds.length == 0) {
      return songs;
    }
    final String selection =
        BaseColumns._ID
            + " IN ("
            + joinIds(songIds)
            + ") AND "
            + AudioColumns.IS_MUSIC
            + "=1 AND "
            + AudioColumns.TITLE
            + " != ''";
    final Map<Long, Song> byId = new HashMap<>();
    try (Cursor cursor =
        context
            .getContentResolver()
            .query(
                Media.EXTERNAL_CONTENT_URI,
                new String[] {
                  BaseColumns._ID,
                  AudioColumns.TITLE,
                  AudioColumns.ARTIST,
                  AudioColumns.ALBUM,
                  AudioColumns.DURATION
                },
                selection,
                null,
                null)) {
      while (cursor != null && cursor.moveToNext()) {
        final long id = cursor.getLong(0);
        byId.put(
            id,
            new Song(
                id,
                cursor.getString(1),
                cursor.getString(2),
                cursor.getString(3),
                cursor.getInt(4)));
      }
    } catch (Throwable t) {
      LOG.error("getSongs: query failed", t);
    }
    for (long id : songIds) {
      final Song song = byId.get(id);
      if (song != null) {
        songs.add(song);
      }
    }
    return songs;
  }

  /**
   * Looks up one song in MediaStore. Only music with a non-empty title counts.
   *
   * @param context used to query MediaStore
   * @param songId MediaStore id of the song
   * @return the song, or null when no single matching row exists
   */
  public static Song getSong(Context context, final long songId) {
    String mSelection =
        BaseColumns._ID
            + "=?"
            + " AND "
            + AudioColumns.IS_MUSIC
            + "=1"
            + " AND "
            + AudioColumns.TITLE
            + " != ''"; //$NON-NLS-2$
    final Cursor cursor;
    cursor =
        context
            .getContentResolver()
            .query(
                Media.EXTERNAL_CONTENT_URI,
                new String[] {
                  /* 0 */
                  BaseColumns._ID,
                  /* 1 */
                  AudioColumns.TITLE,
                  /* 2 */
                  AudioColumns.ARTIST,
                  /* 3 */
                  AudioColumns.ALBUM,
                  /* 4 */
                  AudioColumns.DURATION
                },
                mSelection,
                new String[] {String.valueOf(songId)},
                PreferenceUtils.getInstance().getSongSortOrder());

    if (cursor != null && cursor.getCount() == 1) {
      cursor.moveToFirst();
      Song result =
          new Song(
              songId,
              cursor.getString(1),
              cursor.getString(2),
              cursor.getString(3),
              cursor.getInt(4));
      cursor.close();
      return result;
    } else {
      return null;
    }
  }

  /**
   * Returns the ids of the music of an artist, ordered by album and track. Call it off the main
   * thread: on the main thread it only posts the query to a background handler and returns an empty
   * list at once.
   *
   * @param context used to query MediaStore
   * @param id MediaStore artist id
   * @return the song ids, empty when none or on failure
   */
  public static long[] getSongListForArtist(final Context context, final long id) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC, () -> getSongListForArtist(context, id));
      return sEmptyList;
    }
    if (context == null) {
      return sEmptyList;
    }
    try {
      final String[] projection = new String[] {BaseColumns._ID};
      final String selection =
          AudioColumns.ARTIST_ID + "=" + id + " AND " + AudioColumns.IS_MUSIC + "=1";
      Cursor cursor =
          context
              .getContentResolver()
              .query(
                  MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                  projection,
                  selection,
                  null,
                  AudioColumns.ALBUM_KEY + "," + AudioColumns.TRACK);
      if (cursor != null) {
        final long[] mList = getSongListForCursor(cursor);
        cursor.close();
        if (mList == null || mList.length == 0) {
          return sEmptyList;
        }
        return mList;
      }
    } catch (Throwable t) {
      return sEmptyList;
    }
    return sEmptyList;
  }

  /**
   * Looks up the album id of a music file in MediaStore.
   *
   * @param context used to query MediaStore
   * @param songId MediaStore id of the song
   * @return the album id, or -1 when the song is not found
   */
  public static long getAlbumIdForSong(final Context context, final long songId) {
    long albumId = -1;
    final String[] projection = new String[] {AudioColumns.ALBUM_ID};
    // DEBUG (to get all fields, select *)
    // String[] projection = null;
    final String selection =
        AudioColumns._ID + "=" + songId + " AND " + AudioColumns.IS_MUSIC + "=1";
    Cursor cursor;
    try {
      cursor =
          context
              .getContentResolver()
              .query(
                  MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                  projection,
                  selection,
                  null,
                  null,
                  null);
    } catch (android.database.sqlite.SQLiteException t) {
      cursor = null;
    }
    if (cursor != null) {
      cursor.moveToFirst();
      try {
        // DEBUG: Show me all the fields and values of this table, do we not have an album ID?
        //                String[] columnNames = cursor.getColumnNames();
        //                int i=0;
        //                for (String column : columnNames) {
        //                    switch (cursor.getType(i)) {
        //                        case Cursor.FIELD_TYPE_STRING:
        //                            LOG.info("getAlbumIdForSong: " + column + " = " +
        // cursor.getString(i));
        //                            break;
        //                        case Cursor.FIELD_TYPE_INTEGER:
        //                            LOG.info("getAlbumIdForSong: " + column + " = " +
        // cursor.getLong(i));
        //                            break;
        //                    }
        //                    i++;
        //                }
        //              albumId = cursor.getLong(cursor.getColumnIndexOrThrow(ALBUM_ID));
        // END OF DEBUG CODE
        albumId = cursor.getLong(0);
      } catch (CursorIndexOutOfBoundsException oob) {
        return -1;
      } finally {
        if (!cursor.isClosed()) {
          cursor.close();
        }
      }
    }
    return albumId;
  }

  /**
   * Looks up the name of an album through one of its songs in MediaStore.
   *
   * @param context used to query MediaStore
   * @param id MediaStore album id
   * @return the album name
   */
  public static String getAlbumName(final Context context, final long id) {
    String albumName = null;
    final String[] projection = new String[] {AudioColumns.ALBUM};
    final String selection = ALBUM_ID + "=" + id + " AND " + AudioColumns.IS_MUSIC + "=1";
    Cursor cursor =
        context
            .getContentResolver()
            .query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                null,
                null);
    if (cursor != null) {
      cursor.moveToFirst();
      albumName = cursor.getString(0);
      cursor.close();
    }
    return albumName;
  }

  /**
   * Extracts the path in the DATA column of the media store entry convert a path like ->
   * content://media/external_primary/audio/media/117 to
   * content://com.frostwire.android.fileprovider/external_files/emulated/0/Android/data/com.frostwire.android/files/FrostWire/TorrentsData/looklikeyou-soundcloud.mp3
   */
  public static String getDataPathFromMediaStoreContentURI(Context context, Uri contentUri) {
    // Uri.getPath() never carries the scheme, the whole address has to be compared
    if (context == null
        || contentUri == null
        || !contentUri.toString().startsWith("content://media/")) {
      return null;
    }
    try (Cursor cursor =
        context
            .getContentResolver()
            .query(contentUri, new String[] {MediaColumns.DATA}, null, null, null)) {
      if (cursor == null || !cursor.moveToFirst()) {
        return null;
      }
      int column = cursor.getColumnIndex(MediaColumns.DATA);
      return column < 0 ? null : cursor.getString(column);
    } catch (Throwable t) {
      LOG.error("getDataPathFromMediaStoreContentURI: " + t.getMessage(), t);
      return null;
    }
  }

  // content://com.android.providers.downloads.documents/document/raw -> /storage/emulated/...
  /**
   * Turns the path or URI that the Downloads documents provider hands out into a real file path:
   * {@code /storage} and {@code /root} paths are returned as they are, {@code
   * content://media/external_primary} URIs are resolved through MediaStore, and for other document
   * URIs the second colon-separated part of their document id.
   *
   * @param context used to query MediaStore
   * @param path a file path or document URI string
   * @return the file path
   */
  public static String getFilePathFromComAndroidProvidersDownloadsDocumentsPath(
      Context context, String path) {
    if (path != null && (path.startsWith("/storage") || path.startsWith("/root"))) {
      return path;
    }
    if (path != null && path.startsWith("content://media/external_primary")) {
      return MusicUtils.getDataPathFromMediaStoreContentURI(context, Uri.parse(path));
    }
    String cleanFilePath = DocumentsContract.getDocumentId(Uri.parse(path)).split(":")[1];
    return cleanFilePath;
  }

  /**
   * Finds the MediaStore audio id of the file behind a Downloads documents provider path, see
   * {@link #getFilePathFromComAndroidProvidersDownloadsDocumentsPath}.
   *
   * @param context used to query MediaStore
   * @param path a file path or document URI string
   * @return the id, or -1 when the query returns no cursor
   */
  public static long getFileIdFromComAndroidProvidersDownloadsDocumentsPath(
      Context context, String path) {
    // remove the raw: from the result with the split "raw:/storage/emulated/... ->
    // /storage/emulated
    LOG.info("MusicUtils.getFileIdFromComAndroidProvidersDownloadsDocumentsPath(path=" + path);
    String selection = MediaColumns.DATA + " = ?";
    String[] selectionArgs = {
      getFilePathFromComAndroidProvidersDownloadsDocumentsPath(context, path)
    };
    String[] projection = {MediaColumns._ID};
    Uri uri = Uri.parse("content://media/external_primary/audio/media/");

    CursorLoader loader =
        new CursorLoader(context, uri, projection, selection, selectionArgs, null);
    Cursor cursor = loader.loadInBackground();
    int column_index;
    if (cursor != null) {
      column_index = cursor.getColumnIndexOrThrow(MediaColumns._ID);
      cursor.moveToFirst();
      long result = cursor.getLong(column_index);
      cursor.close();

      return result;
    }
    return -1;
  }

  /**
   * Returns the ids of the music of an album, in track order. Call it off the main thread: on the
   * main thread it only posts the query to a background handler and returns an empty list at once.
   *
   * @param context used to query MediaStore
   * @param id MediaStore album id
   * @return the song ids, empty when none or on failure
   */
  public static long[] getSongListForAlbum(final Context context, final long id) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC, () -> getSongListForAlbum(context, id));
      return sEmptyList;
    }
    if (context == null) {
      return sEmptyList;
    }
    try {
      final String[] projection = new String[] {BaseColumns._ID};
      final String selection = ALBUM_ID + "=" + id + " AND " + AudioColumns.IS_MUSIC + "=1";
      Cursor cursor =
          context
              .getContentResolver()
              .query(
                  MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                  projection,
                  selection,
                  null,
                  AudioColumns.TRACK + ", " + MediaStore.Audio.Media.DEFAULT_SORT_ORDER);
      if (cursor != null) {
        final long[] mList = getSongListForCursor(cursor);
        cursor.close();
        return mList;
      }
    } catch (Throwable t) {
      return sEmptyList;
    }
    return sEmptyList;
  }

  /**
   * Plays songs by an artist.
   *
   * @param context The {@link Context} to use.
   * @param artistId The artist Id.
   * @param position Specify where to start.
   */
  public static void playArtist(final Context context, final long artistId, int position) {
    final long[] artistList = getSongListForArtist(context, artistId);
    if (artistList != null) {
      playFDs(artistList, position, MusicUtils.isShuffleEnabled());
    }
  }

  /**
   * Returns the ids of the music with a title in a genre. Call it off the main thread: on the main
   * thread it only posts the query to a background handler and returns an empty list at once.
   *
   * @param context used to query MediaStore
   * @param id MediaStore genre id
   * @return the song ids, empty when none or on failure
   */
  public static long[] getSongListForGenre(final Context context, final long id) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC, () -> getSongListForGenre(context, id));
      return sEmptyList;
    }
    if (context == null) {
      return sEmptyList;
    }
    try {
      final String[] projection = new String[] {BaseColumns._ID};
      final Uri uri = MediaStore.Audio.Genres.Members.getContentUri("external", id);
      String selection = AudioColumns.IS_MUSIC + "=1" + " AND " + MediaColumns.TITLE + "!=''";
      Cursor cursor = context.getContentResolver().query(uri, projection, selection, null, null);
      if (cursor != null) {
        final long[] mList = getSongListForCursor(cursor);
        cursor.close();
        return mList;
      }
    } catch (Throwable t) {
      return sEmptyList;
    }
    return sEmptyList;
  }

  /**
   * Plays a file by its path rather than by MediaStore id; see {@link #playFileFromUri}.
   *
   * @param file the audio file
   * @return false when the service is not running, true when playback was requested
   */
  public static boolean playFile(final File file) {
    return playFileFromUri(Uri.fromFile(file));
  }

  /**
   * Plays a file the user tapped in a file list: by its MediaStore id when it has one, else by its
   * path, then opens the audio player when {@code context} is an Activity and playback started.
   * Starts the playback service first when needed.
   *
   * @param context used to start the service, and as the Activity that opens the player
   * @param file the audio file; nothing happens when it or the context is null
   */
  public static void playFileFromUserItemClick(final Context context, final File file) {
    if (context == null || file == null) {
      return;
    }
    executeWithMusicPlaybackService(
        context,
        () -> {
          long fileId = getMediaStoreAudioIdForFile(context, file);
          boolean started;
          if (fileId != -1) {
            playFDs(new long[] {fileId}, 0, false);
            started = true;
          } else {
            started = playFile(file);
          }
          if (started && context instanceof Activity) {
            Activity activity = (Activity) context;
            SystemUtils.postToUIThread(() -> NavUtils.openAudioPlayer(activity));
          }
        });
  }

  /**
   * Finds the MediaStore audio id of a file by its absolute path, trying the external, the {@code
   * external_primary} and then the internal audio tables.
   *
   * @param context used to query MediaStore
   * @param file the audio file
   * @return the id, or -1 when an argument is null or MediaStore does not know the file
   */
  public static long getMediaStoreAudioIdForFile(final Context context, final File file) {
    if (context == null || file == null) {
      return -1;
    }
    String path = file.getAbsolutePath();
    long id = queryAudioIdByPath(context, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, path);
    if (id != -1) {
      return id;
    }
    id =
        queryAudioIdByPath(
            context, Uri.parse("content://media/external_primary/audio/media/"), path);
    if (id != -1) {
      return id;
    }
    return queryAudioIdByPath(context, MediaStore.Audio.Media.INTERNAL_CONTENT_URI, path);
  }

  private static long queryAudioIdByPath(final Context context, final Uri uri, final String path) {
    String selection = MediaColumns.DATA + " = ?";
    String[] selectionArgs = {path};
    String[] projection = {MediaColumns._ID};
    CursorLoader loader =
        new CursorLoader(context, uri, projection, selection, selectionArgs, null);
    Cursor cursor = loader.loadInBackground();
    if (cursor != null) {
      try {
        if (cursor.moveToFirst()) {
          return cursor.getLong(cursor.getColumnIndexOrThrow(MediaColumns._ID));
        }
      } finally {
        cursor.close();
      }
    }
    return -1;
  }

  /**
   * Plays the audio at {@code uri}: a {@code file:} URI by its path, any other URI by its string
   * form. Off the player thread the work is posted to it.
   *
   * @param uri the source of the audio
   * @return false when {@code uri} is null or the service is not running, true when playback was
   *     requested
   */
  public static boolean playFileFromUri(final Uri uri) {
    if (uri == null || getService() == null) {
      return false;
    }

    // If this is a file:// URI, just use the path directly instead
    // of going through the open-from-file descriptor code path.
    String filename;
    String scheme = uri.getScheme();
    if ("file".equals(scheme)) {
      filename = uri.getPath();
    } else {
      filename = uri.toString();
    }

    // Check if we're on the music player handler thread to avoid ANR
    if (MusicPlaybackService.getMusicPlayerHandler() != null
        && MusicPlaybackService.getMusicPlayerHandler().getLooperThread()
            != Thread.currentThread()) {
      // Post to background thread to avoid ANR
      final String finalFilename = filename;
      MusicPlaybackService.safePost(() -> playFileFromUriOnHandlerThread(finalFilename));
      return true; // Return true optimistically since we've posted the work
    }

    return playFileFromUriOnHandlerThread(filename);
  }

  /**
   * Performs the actual file opening on the music player handler thread
   *
   * @param filename The filename to open
   * @return true if successful, false otherwise
   */
  private static boolean playFileFromUriOnHandlerThread(String filename) {
    try {
      MusicPlaybackService svc = getService();
      if (svc == null) {
        return false;
      }
      return svc.playTransientFile(filename);
    } catch (final Throwable t) {
      LOG.error(t.getMessage(), t);
      return false;
    }
  }

  /**
   * Replaces the play queue with the given songs and starts playing at {@code position}, starting
   * the playback service first when it is not running. Does nothing when the list is null or empty;
   * when called off the player thread the work is posted to it.
   *
   * @param list MediaStore ids of the songs
   * @param position 0-based index of the song to start with
   * @param forceShuffle true to turn shuffle on for this queue
   */
  public static void playFDs(final long[] list, int position, final boolean forceShuffle) {
    if (list == null) {
      LOG.info("playFDs() aborted, song list null");
      return;
    }
    if (list.length == 0) {
      LOG.info("playFDs() aborted, empty song list");
      return;
    }
    if (getService() == null) {
      LOG.info("playFDs() service not running, starting it first");
      // Without a service callers read shuffle as off: ask again once it has loaded the setting.
      startServiceAndRun(
          SystemUtils.getApplicationContext(),
          () -> playFDsOnHandlerThread(list, position, forceShuffle || isShuffleEnabled()));
      return;
    }

    // Check if we're on the music player handler thread to avoid ANR
    if (MusicPlaybackService.getMusicPlayerHandler() != null
        && MusicPlaybackService.getMusicPlayerHandler().getLooperThread()
            != Thread.currentThread()) {
      // Post to background thread to avoid ANR
      final int finalPosition = position;
      MusicPlaybackService.safePost(
          () -> playFDsOnHandlerThread(list, finalPosition, forceShuffle));
      return;
    }

    playFDsOnHandlerThread(list, position, forceShuffle);
  }

  /** Runs {@code task} on the player thread once the playback service, not running yet, is up. */
  private static void startServiceAndRun(final Context context, final Runnable task) {
    if (context == null) {
      LOG.warn("startServiceAndRun() aborted, no context to start the service with");
      return;
    }
    startMusicPlaybackService(context, buildStartMusicPlaybackServiceIntent(context), task);
  }

  /** Performs the actual playback operations on the music player handler thread */
  private static void playFDsOnHandlerThread(
      final long[] list, int position, final boolean forceShuffle) {
    try {
      MusicPlaybackService svc = getService();
      if (svc == null) {
        return;
      }
      svc.enableShuffle(forceShuffle);
      final long currentId = svc.getAudioId();
      final int currentQueuePosition = getQueuePosition();
      if (continuedPlayingCurrentQueue(list, position, currentId, currentQueuePosition)) {
        return;
      }
      if (position < 0) {
        position = 0;
      }
      svc.open(list, position);
      svc.play();
    } catch (NullPointerException e) {
      // we are getting this error because getService() is
      // a global static mutable variable, we can't do anything
      // until a full refactor in player
      LOG.error("playAll() Review code logic", e);
    } catch (final Throwable t) {
      LOG.error("playAll() " + t.getMessage(), t);
    }
  }

  private static boolean continuedPlayingCurrentQueue(
      long[] list, int position, long currentId, int currentQueuePosition) {
    if (position != -1 && currentQueuePosition == position && currentId == list[position]) {
      final long[] playlist = getQueue();
      if (Arrays.equals(list, playlist)) {
        try {
          MusicPlaybackService svc2 = getService();
          if (svc2 != null) {
            svc2.play();
          }
        } catch (Throwable t) {
          t.printStackTrace();
          return false;
        }
        return true;
      }
    }
    return false;
  }

  /**
   * Inserts the songs right after the current one in the play queue; does nothing when the service
   * is not running or {@code list} is null.
   *
   * @param list MediaStore ids of the songs
   */
  public static void playNext(final long[] list) {
    if (getService() == null || list == null) {
      return;
    }
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        svc.enqueue(list, MusicPlaybackService.NEXT);
      }
    } catch (final Throwable ignored) {
    }
  }

  /**
   * Replaces the play queue with every song on the device and plays it shuffled; when the same
   * queue is already playing it continues instead of restarting. The playback service is started
   * first when it is not running. Called on the main thread it posts the work to a background
   * handler.
   *
   * @param context used to query the songs
   */
  public static void shuffleAll(final Context context) {
    final Context appContext = getStableAppContext(context);
    if (appContext == null) {
      return;
    }
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.HIGH_PRIORITY, () -> shuffleAll(appContext));
      return;
    }
    // TODO: Check for PHONE_STATE Permissions here.
    Cursor cursor = null;
    try {
      cursor = new SongLoader(appContext).makeCursor(appContext);
      final long[] mTrackList = getSongListForCursor(cursor);
      if (mTrackList.length == 0) {
        return;
      }
      if (getService() == null) {
        startServiceAndRun(appContext, () -> shuffleSongs(mTrackList));
      } else {
        shuffleSongs(mTrackList);
      }
    } catch (final Throwable t) {
      LOG.error("shuffleAll() " + t.getMessage(), t);
    } finally {
      if (cursor != null) {
        cursor.close();
      }
    }
  }

  private static void shuffleSongs(final long[] trackList) {
    try {
      MusicPlaybackService svc = getService();
      if (svc == null) {
        return;
      }
      svc.enableShuffle(true);
      if (continuedPlayingCurrentQueue(trackList, 0, svc.getAudioId(), getQueuePosition())) {
        return;
      }
      svc.open(trackList, -1);
      svc.play();
    } catch (final Throwable t) {
      LOG.error("shuffleSongs() " + t.getMessage(), t);
    }
  }

  /**
   * Returns the id of FrostWire's playlist named {@code name}. On Android 11 and later only
   * playlists FrostWire owns count, as in {@link PlaylistLoader}: another app's playlist with the
   * same name is not FrostWire's to change.
   *
   * @param context The {@link Context} to use.
   * @param name The name of the playlist.
   * @return The ID for a playlist, or -1.
   */
  public static long getIdForPlaylist(final Context context, final String name) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC, () -> getIdForPlaylist(context, name));
      return -1;
    }
    if (context == null) {
      return -1;
    }
    Uri playlistContentUri = MusicUtils.getPlaylistContentUri();
    String selection = PlaylistsColumns.NAME + "=?";
    String[] selectionArgs = {name};
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      selection = "owner_package_name = ? AND " + selection;
      selectionArgs = new String[] {context.getPackageName(), name};
    }
    Cursor cursor =
        context
            .getContentResolver()
            .query(
                playlistContentUri,
                new String[] {BaseColumns._ID},
                selection,
                selectionArgs,
                PlaylistsColumns.NAME);
    return getFirstId(cursor, -1);
  }

  /**
   * Returns the Id for an artist.
   *
   * @param context The {@link Context} to use.
   * @param name The name of the artist.
   * @return The ID for an artist.
   */
  public static long getIdForArtist(final Context context, final String name) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC, () -> getIdForArtist(context, name));
      return -1;
    }
    if (context == null || name == null) {
      return -1;
    }
    try {
      Cursor cursor =
          context
              .getContentResolver()
              .query(
                  MediaStore.Audio.Artists.EXTERNAL_CONTENT_URI,
                  new String[] {BaseColumns._ID},
                  ArtistColumns.ARTIST + "=?",
                  new String[] {name},
                  ArtistColumns.ARTIST);
      return getFirstId(cursor, -1);
    } catch (Throwable t) {
      return -1;
    }
  }

  /**
   * Returns the ID for an album.
   *
   * @param context The {@link Context} to use.
   * @param albumName The name of the album.
   * @param artistName The name of the artist
   * @return The ID for an album.
   */
  public static long getIdForAlbum(
      final Context context, final String albumName, final String artistName) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC, () -> getIdForAlbum(context, albumName, artistName));
      return -1;
    }
    Cursor cursor;
    try {
      cursor =
          context
              .getContentResolver()
              .query(
                  MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI,
                  new String[] {BaseColumns._ID},
                  AlbumColumns.ALBUM + "=? AND " + AlbumColumns.ARTIST + "=?",
                  new String[] {albumName, artistName},
                  AlbumColumns.ALBUM);
    } catch (Throwable t) {
      return -1;
    }

    int id = -1;
    id = getFirstId(cursor, id);
    return id;
  }

  private static int getFirstId(Cursor cursor, int id) {
    if (cursor != null) {
      cursor.moveToFirst();
      if (!cursor.isAfterLast()) {
        id = cursor.getInt(0);
      }
      cursor.close();
    }
    return id;
  }

  /**
   * Plays songs from an album.
   *
   * @param context The {@link Context} to use.
   * @param albumId The album Id.
   * @param position Specify where to start.
   */
  public static void playAlbum(final Context context, final long albumId, int position) {
    final long[] albumList = getSongListForAlbum(context, albumId);
    if (albumList != null) {
      playFDs(albumList, position, MusicUtils.isShuffleEnabled());
    }
  }

  private static final int PLAYLIST_INSERT_BATCH = 1000;

  /**
   * The rows that add {@code ids[offset .. offset + count)} to a playlist, numbered from {@code
   * firstPlayOrder} in order.
   */
  static ContentValues[] playlistInsertValues(
      final long[] ids, final int offset, final int count, final long firstPlayOrder) {
    final ContentValues[] values = new ContentValues[count];
    for (int i = 0; i < count; i++) {
      values[i] = new ContentValues(2);
      values[i].put(Playlists.Members.PLAY_ORDER, firstPlayOrder + i);
      values[i].put(Playlists.Members.AUDIO_ID, ids[offset + i]);
    }
    return values;
  }

  /**
   * The members of playlist {@code playlistId}, on the volume {@link #getPlaylistContentUri()}
   * uses: "external_primary" exists only on Android 10 and later.
   */
  public static Uri getPlaylistMembersUri(final long playlistId) {
    return Uri.withAppendedPath(getPlaylistContentUri(), playlistId + "/members");
  }

  /**
   * Resolves the appropriate playlist content URI based on the Android version.
   *
   * @return the appropriate content URI for accessing playlists
   */
  public static Uri getPlaylistContentUri() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      return MediaStore.Audio.Playlists.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
    } else {
      return MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI;
    }
  }

  /**
   * Returns id and name of the playlists the playlist loader lists; empty when the query fails.
   *
   * @param context used to query MediaStore
   */
  public static List<Playlist> getPlaylists(final Context context) {
    final List<Playlist> result = new ArrayList<>();

    try {
      final Cursor cursor = PlaylistLoader.makePlaylistCursor(context);

      if (cursor != null) {
        if (cursor.moveToFirst()) {
          do {
            result.add(new Playlist(cursor.getLong(0), cursor.getString(1)));
          } while (cursor.moveToNext());
        }
        cursor.close();
      }
    } catch (Throwable e) {
      LOG.error("Could not fetch playlists", e);
    }

    return result;
  }

  /**
   * Creates a playlist in MediaStore. On the main thread nothing is created synchronously: the work
   * is posted to a background handler and 0 is returned. An empty or null name creates nothing and
   * returns -1.
   *
   * @param context used to reach MediaStore
   * @param name name of the new playlist
   * @param fixingOwnerlessPlaylist true when recreating a playlist that has no owner: the name gets
   *     a trailing space so it differs from the ownerless one, and nothing is created if the app
   *     already owns such a playlist
   * @return the new playlist id, 0 when the work was posted, or -1 when nothing was created
   */
  public static long createPlaylist(
      final Context context, final String name, boolean fixingOwnerlessPlaylist) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC,
          () -> createPlaylist(context, name, fixingOwnerlessPlaylist));
      return 0;
    }
    long result = -1;
    if (context != null && name != null && !name.isEmpty()) {
      final ContentResolver resolver = context.getContentResolver();
      List<String> projectionList = new ArrayList<>();
      projectionList.add(PlaylistsColumns.NAME);

      Uri playlistUri = MusicUtils.getPlaylistContentUri();
      ;
      if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
        projectionList.add("owner_package_name");
      }
      final String[] projection = projectionList.toArray(new String[0]);
      final String selection = PlaylistsColumns.NAME + " = ? OR " + PlaylistsColumns.NAME + " = ?";
      Cursor cursor =
          resolver.query(playlistUri, projection, selection, new String[] {name, name + " "}, null);

      String ownerPackageName = null;
      boolean alreadyFixed = false;

      if (cursor != null && cursor.moveToFirst()) {
        do {
          if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            try {
              ownerPackageName =
                  cursor.getString(cursor.getColumnIndexOrThrow("owner_package_name"));
            } catch (Throwable t) {
              LOG.error("createPlaylist() cursor.getString() failed: " + t.getMessage(), t, true);
            }
          }
          if (fixingOwnerlessPlaylist
              && ownerPackageName != null
              && ownerPackageName.equals(context.getPackageName())) {
            alreadyFixed = true;
            break;
          }
        } while (cursor.moveToNext());
      }

      if (cursor != null) {
        cursor.close();
      }

      if (!alreadyFixed) {
        final ContentValues values = new ContentValues();
        values.put(PlaylistsColumns.NAME, name + (fixingOwnerlessPlaylist ? " " : ""));
        values.put(MediaStore.Audio.Playlists.DATE_ADDED, System.currentTimeMillis() / 1000);
        values.put(MediaStore.Audio.Playlists.DATE_MODIFIED, System.currentTimeMillis() / 1000);

        final Uri newPlaylistUri = resolver.insert(playlistUri, values);

        if (newPlaylistUri != null && newPlaylistUri.getLastPathSegment() != null) {
          result = Long.parseLong(newPlaylistUri.getLastPathSegment());
        }
      } else {
        LOG.info("createPlaylist() Playlist with name '" + name + "' already fixed, skipping.");
      }
    }
    return result;
  }

  /**
   * Creates a playlist named {@code name}; see {@link #createPlaylist(Context, String, boolean)}.
   *
   * @param context used to reach MediaStore
   * @param name name of the new playlist
   * @return the new playlist id, 0 when posted from the main thread, or -1 when nothing was created
   */
  public static long createPlaylist(final Context context, final String name) {
    return createPlaylist(context, name, false);
  }

  /**
   * Removes every song from a playlist, leaving the playlist itself.
   *
   * @param context used to reach MediaStore, nothing happens when null
   * @param playlistId MediaStore id of the playlist
   */
  public static void clearPlaylist(final Context context, final int playlistId) {
    if (context != null) {
      final Uri uri = MediaStore.Audio.Playlists.Members.getContentUri("external", playlistId);
      context.getContentResolver().delete(uri, null, null);
    }
  }

  /**
   * Adds songs to the end of a playlist and shows a confirmation with the number added. The work is
   * moved off the main thread and, when every song of the playlist is already in the play queue,
   * the new songs are also added to the queue.
   *
   * @param context used to reach MediaStore and show the message
   * @param ids MediaStore ids of the songs
   * @param playlistid MediaStore id of the playlist
   */
  public static void addToPlaylist(final Context context, final long[] ids, final long playlistid) {
    addToPlaylistInternal(context, ids, playlistid, true);
  }

  /**
   * Same as {@link #addToPlaylist} but without the confirmation message.
   *
   * @param context used to reach MediaStore
   * @param ids MediaStore ids of the songs
   * @param playlistid MediaStore id of the playlist
   */
  public static void addToPlaylistSilently(
      final Context context, final long[] ids, final long playlistid) {
    addToPlaylistInternal(context, ids, playlistid, false);
  }

  private static void addToPlaylistInternal(
      final Context context,
      final long[] ids,
      final long playlistid,
      final boolean showConfirmationMessage) {
    if (context == null) {
      LOG.warn("context was null, not adding anything to playlist.");
      return;
    }

    if (ids == null) {
      LOG.warn("song ids given null, not adding anything to playlist.");
      return;
    }

    if (ids == sEmptyList) {
      LOG.warn("song ids was empty, not adding anything to playlist.");
      return;
    }

    if (MusicPlaybackService.getMusicPlayerHandler() != null
        && MusicPlaybackService.getMusicPlayerHandler().getLooperThread()
            != Thread.currentThread()) {
      MusicPlaybackService.safePost(
          () -> addToPlaylistInternal(context, ids, playlistid, showConfirmationMessage));
      return;
    }
    // No playback service: still keep MediaStore off the main thread ("Add to this playlist").
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC,
          () -> addToPlaylistInternal(context, ids, playlistid, showConfirmationMessage));
      return;
    }

    long[] currentQueue = getQueue();
    long[] playlist = getSongListForPlaylist(context, playlistid);
    boolean updateQueue = isPlaylistInQueue(currentQueue, playlist);
    final int size = ids.length;
    final ContentResolver resolver = context.getContentResolver();
    final String[] projection = new String[] {Playlists.Members.PLAY_ORDER};
    final Uri uri = getPlaylistMembersUri(playlistid);

    Cursor cursor = null;
    try {
      cursor = resolver.query(uri, projection, null, null, null);
    } catch (Throwable t) {
      LOG.error("addToPlaylist() resolver.query() failed: " + t.getMessage(), t, true);
    }

    if (cursor != null) {
      // New songs go after the last one, whatever numbers earlier adds and moves left.
      long nextPlayOrder = 0;
      while (cursor.moveToNext()) {
        nextPlayOrder = Math.max(nextPlayOrder, cursor.getLong(0) + 1);
      }
      cursor.close();
      int numinserted = 0;
      for (int offset = 0; offset < size; offset += PLAYLIST_INSERT_BATCH) {
        final int count = Math.min(PLAYLIST_INSERT_BATCH, size - offset);
        try {
          numinserted +=
              resolver.bulkInsert(
                  uri, playlistInsertValues(ids, offset, count, nextPlayOrder + offset));
        } catch (Throwable ignored) {
          LOG.error("MusicUtils.addToPlaylist() resolver.bulkInsert() failed", ignored, true);
        }
      }
      if (updateQueue) {
        addToQueue(context, ids);
      }
      final String message =
          context
              .getResources()
              .getQuantityString(R.plurals.NNNtrackstoplaylist, numinserted, numinserted);

      SystemUtils.postToUIThread(
          () -> {
            if (showConfirmationMessage) {
              AppMsg.makeText(context, message, AppMsg.STYLE_CONFIRM).show();
            }
            refresh();
          });
    } else {
      LOG.warn("Unable to complete addToPlaylist, review the logic");
    }
  }

  /** Whether every song of {@code playlist} is in {@code currentQueue}: it is being played. */
  private static boolean isPlaylistInQueue(long[] currentQueue, long[] playlist) {
    if (playlist.length == 0 || currentQueue.length == 0 || playlist.length > currentQueue.length) {
      return false;
    }
    for (long p : playlist) {
      boolean foundP = false;
      for (long q : currentQueue) {
        if (p == q) {
          foundP = true;
          break;
        }
      }
      if (!foundP) {
        return false;
      }
    }
    return true;
  }

  /**
   * Removes a single track from a given playlist
   *
   * @param context The {@link Context} to use.
   * @param songId The songId of the song to remove.
   * @param playlistId The songId of the playlist being removed from.
   */
  public static void removeFromPlaylist(
      final Context context, final long songId, final long playlistId) {
    if (context == null) {
      return;
    }

    // Avoid ANR by ensuring ContentResolver operations run on background thread
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC,
          () -> removeFromPlaylist(context, songId, playlistId));
      return;
    }

    final Uri uri = getPlaylistMembersUri(playlistId);

    final ContentResolver resolver = context.getContentResolver();
    try {
      int num_deleted =
          resolver.delete(
              uri, Playlists.Members.AUDIO_ID + " = ? ", new String[] {Long.toString(songId)});
      LOG.info(
          "MusicUtils.removeFromPlaylist: Removed "
              + num_deleted
              + " songs from playlist "
              + playlistId);
    } catch (Throwable ignored) {
      // could not acquire provider for uri
      LOG.error("MusicUtils.removeFromPlaylist() resolver.delete() failed", ignored, true);
    }
  }

  /**
   * Removes one row of a playlist, by its member id, so other copies of the same song stay. Runs
   * off the main thread.
   */
  public static void removePlaylistMember(
      final Context context, final long playlistId, final long memberId) {
    if (context == null) {
      return;
    }
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC,
          () -> removePlaylistMember(context, playlistId, memberId));
      return;
    }
    try {
      context
          .getContentResolver()
          .delete(
              getPlaylistMembersUri(playlistId),
              Playlists.Members._ID + "=?",
              new String[] {Long.toString(memberId)});
    } catch (Throwable t) {
      LOG.error("MusicUtils.removePlaylistMember() failed", t);
    }
  }

  /**
   * Moves playlist member {@code fromMemberId} to where {@code toMemberId} is. MediaStore moves by
   * position among all the playlist's members, which includes members the playlist screen hides
   * (not music, no title), so the positions are looked up here instead of taken from the screen.
   * Runs off the main thread.
   */
  public static void movePlaylistMember(
      final Context context,
      final long playlistId,
      final long fromMemberId,
      final long toMemberId) {
    if (context == null || fromMemberId == toMemberId) {
      return;
    }
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC,
          () -> movePlaylistMember(context, playlistId, fromMemberId, toMemberId));
      return;
    }
    final ContentResolver resolver = context.getContentResolver();
    int from = -1;
    int to = -1;
    try (Cursor cursor =
        resolver.query(
            Playlists.Members.getContentUri("external", playlistId),
            new String[] {Playlists.Members._ID},
            null,
            null,
            Playlists.Members.DEFAULT_SORT_ORDER)) {
      for (int position = 0; cursor != null && cursor.moveToNext(); position++) {
        final long memberId = cursor.getLong(0);
        if (memberId == fromMemberId) {
          from = position;
        } else if (memberId == toMemberId) {
          to = position;
        }
      }
    } catch (Throwable t) {
      LOG.error("MusicUtils.movePlaylistMember() query failed", t);
      return;
    }
    if (from < 0 || to < 0) {
      LOG.warn("MusicUtils.movePlaylistMember(): member gone, nothing moved");
      return;
    }
    try {
      Playlists.Members.moveItem(resolver, playlistId, from, to);
    } catch (Throwable t) {
      LOG.error("MusicUtils.movePlaylistMember() move failed", t);
    }
  }

  /**
   * Appends the songs to the end of the play queue and shows a confirmation message; does nothing
   * when the service is not running or an argument is null.
   *
   * @param context used to show the confirmation message
   * @param list MediaStore ids of the songs
   */
  public static void addToQueue(final Context context, final long[] list) {
    if (context == null || getService() == null || list == null) {
      return;
    }
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        svc.enqueue(list, MusicPlaybackService.LAST);
      }
      final String message = makeLabel(context, R.plurals.NNNtrackstoqueue, list.length);
      AppMsg.makeText(context, message, AppMsg.STYLE_CONFIRM).show();
    } catch (final Throwable ignored) {
    }
  }

  /** setRingtone runs on a worker thread; a Toast may only be shown from the UI thread. */
  private static void showRingtoneNotSet(Context context) {
    SystemUtils.postToUIThread(() -> UIUtils.showLongMessage(context, R.string.ringtone_not_set));
  }

  /**
   * Marks a song as ringtone and alarm in MediaStore, makes it the default ringtone and shows a
   * message with its title, or a failure message when that was not possible. Called on the main
   * thread it posts the work to a background handler.
   *
   * @param context used to reach MediaStore and show messages
   * @param id MediaStore id of the song
   * @param fileType media file type; for {@code Constants.FILE_TYPE_RINGTONES} the internal table
   *     is used instead of the external one
   */
  public static void setRingtone(final Context context, final long id, byte fileType) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC, () -> setRingtone(context, id, fileType));
      return;
    }
    if (context == null) {
      LOG.warn("context was null, not setting ringtone.");
      return;
    }
    final ContentResolver resolver = context.getContentResolver();

    Uri contentUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
    if (fileType == Constants.FILE_TYPE_RINGTONES) {
      contentUri = Media.INTERNAL_CONTENT_URI;
    }

    final Uri uri = ContentUris.withAppendedId(contentUri, id);
    try {
      final ContentValues values = new ContentValues(2);
      values.put(AudioColumns.IS_RINGTONE, "1");
      values.put(AudioColumns.IS_ALARM, "1");
      resolver.update(uri, values, null, null);
    } catch (final Throwable t) {
      // return;
      LOG.error(t.getMessage(), t);
    }

    final String[] projection =
        new String[] {BaseColumns._ID, MediaColumns.DATA, MediaColumns.TITLE};

    final String selection = BaseColumns._ID + "=" + id;
    try (Cursor cursor = resolver.query(contentUri, projection, selection, null, null)) {
      if (cursor != null && cursor.getCount() == 1) {
        cursor.moveToFirst();
        RingtoneManager.setActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE, uri);
        final String message = context.getString(R.string.set_as_ringtone, cursor.getString(2));
        AppMsg.makeText(context, message, AppMsg.STYLE_CONFIRM).show();
      } else {
        showRingtoneNotSet(context);
      }
    } catch (Throwable ignored) {
      showRingtoneNotSet(context);
    }
  }

  /**
   * Returns the number of songs of an album as a string, or null when unknown. Called on the main
   * thread it posts the query to a background handler and returns null at once.
   *
   * @param context used to query MediaStore
   * @param id MediaStore id of the album
   * @return the count as text, or null
   */
  public static String getSongCountForAlbum(final Context context, final long id) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC, () -> getSongCountForAlbum(context, id));
      return null;
    }
    if (context == null || id == -1) {
      return null;
    }
    try {
      Uri uri = ContentUris.withAppendedId(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, id);
      Cursor cursor =
          context
              .getContentResolver()
              .query(uri, new String[] {AlbumColumns.NUMBER_OF_SONGS}, null, null, null);
      return getFirstStringResult(cursor, true);
    } catch (Throwable e) {
      e.printStackTrace();
      return null;
    }
  }

  /**
   * Reads the first column of the first row of a cursor.
   *
   * @param cursor the cursor, may be null
   * @param closeCursor true to close the cursor after reading
   * @return the value, or null when the cursor is null or empty
   */
  public static String getFirstStringResult(Cursor cursor, boolean closeCursor) {
    String result = null;
    if (cursor != null) {
      cursor.moveToFirst();
      if (!cursor.isAfterLast()) {
        result = cursor.getString(0);
      }
      if (closeCursor) {
        cursor.close();
      }
    }
    return result;
  }

  /**
   * @param context The {@link Context} to use.
   * @param id The id of the album.
   * @return The release date for an album.
   */
  static String getReleaseDateForAlbum(final Context context, final long id) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC, () -> getReleaseDateForAlbum(context, id));
      return null;
    }
    if (context == null || id == -1) {
      return null;
    }
    try {
      Uri uri = ContentUris.withAppendedId(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, id);
      Cursor cursor =
          context
              .getContentResolver()
              .query(uri, new String[] {AlbumColumns.FIRST_YEAR}, null, null, null);
      return getFirstStringResult(cursor, true);
    } catch (Throwable e) {
      // ignore this error since it's not critical
      LOG.error("Error getting release date for album", e);
      return null;
    }
  }

  /**
   * Returns the file path of the current song, or null when nothing is loaded or the service is not
   * running.
   */
  public static String getFilePath() {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        return svc.getPath();
      }
    } catch (final Throwable ignored) {
    }
    return null;
  }

  /**
   * Moves the queue entry at {@code from} to {@code to}, if it still is {@code id}. Does nothing
   * when the service is not running.
   *
   * @param from 0-based index in the queue
   * @param to the index it gets
   * @param id its id in {@link #getQueue()}
   */
  public static void moveQueueItem(final int from, final int to, final long id) {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        svc.moveQueueItem(from, to, id);
      }
    } catch (final Throwable ignored) {
    }
  }

  /** Toggles the current song as a favorite. */
  public static void toggleFavorite() {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        svc.toggleFavorite();
      }
    } catch (final Throwable ignored) {
    }
  }

  /**
   * Returns whether the current song is in the favorites; false when the service is not running.
   */
  public static boolean isFavorite() {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        return svc.isFavorite();
      }
    } catch (final Throwable ignored) {
    }
    return false;
  }

  /**
   * Returns the ids of the songs of a playlist, in playlist order.
   *
   * @param context used to query MediaStore, an empty list when null
   * @param playlistId MediaStore playlist id
   * @return the song ids, empty when none or on failure
   */
  public static long[] getSongListForPlaylist(final Context context, final long playlistId) {
    if (context == null) {
      return sEmptyList;
    }

    try {
      final String[] projection = new String[] {MediaStore.Audio.Playlists.Members.AUDIO_ID};
      Cursor cursor =
          context
              .getContentResolver()
              .query(
                  MediaStore.Audio.Playlists.Members.getContentUri("external", playlistId),
                  projection,
                  null,
                  null,
                  MediaStore.Audio.Playlists.Members.DEFAULT_SORT_ORDER);
      if (cursor != null) {
        final long[] list = getSongListForCursor(cursor);
        cursor.close();
        return list;
      }
    } catch (Throwable t) {
      LOG.warn(t.getMessage(), t);
      return sEmptyList;
    }
    return sEmptyList;
  }

  /**
   * Plays a user created playlist.
   *
   * @param context The {@link Context} to use.
   * @param playlistId The playlist Id.
   */
  public static void playPlaylist(final Context context, final long playlistId) {
    final long[] playlistList = getSongListForPlaylist(context, playlistId);
    if (playlistList != null) {
      playFDs(playlistList, -1, MusicUtils.isShuffleEnabled());
    }
  }

  /**
   * @param cursor The {@link Cursor} used to gather the list in our favorites database
   * @return The song list for the favorite playlist
   */
  private static long[] getSongListForFavoritesCursor(Cursor cursor) {
    if (cursor == null) {
      return sEmptyList;
    }
    final int len = cursor.getCount();
    final long[] list = new long[len];
    cursor.moveToFirst();
    int colidx = -1;
    try {
      colidx = cursor.getColumnIndexOrThrow(FavoriteColumns.ID);
    } catch (final Exception ignored) {
    }
    for (int i = 0; i < len; i++) {
      list[i] = cursor.getLong(colidx);
      cursor.moveToNext();
    }
    cursor.close();
    return list;
  }

  /**
   * Returns the ids of the songs in the favorites, most played first.
   *
   * @param context used to open the favorites database, an empty list when null
   * @return the song ids, empty when there are none
   */
  public static long[] getSongListForFavorites(final Context context) {
    if (context == null) {
      return sEmptyList;
    }
    Cursor cursor = FavoritesLoader.makeFavoritesCursor(context);
    if (cursor != null) {
      final long[] list = getSongListForFavoritesCursor(cursor);
      cursor.close();
      return list;
    }
    return sEmptyList;
  }

  /**
   * Play the songs that have been marked as favorites.
   *
   * @param context The {@link Context} to use
   */
  public static void playFavorites(final Context context) {
    playFDs(getSongListForFavorites(context), 0, MusicUtils.isShuffleEnabled());
  }

  /**
   * Returns the ids of the music added in the last four weeks, newest first.
   *
   * @param context used to query MediaStore, an empty list when null
   * @return the song ids, empty when there are none
   */
  public static long[] getSongListForLastAdded(final Context context) {
    if (context == null) {
      return sEmptyList;
    }
    final Cursor cursor = LastAddedLoader.makeLastAddedCursor(context);
    if (cursor != null) {
      try {
        final int count = cursor.getCount();
        final long[] list = new long[count];
        for (int i = 0; i < count; i++) {
          cursor.moveToNext();
          list[i] = cursor.getLong(0);
        }
        return list;
      } finally {
        cursor.close();
      }
    }
    return sEmptyList;
  }

  /**
   * Plays the last added songs from the past two weeks.
   *
   * @param context The {@link Context} to use
   */
  public static void playLastAdded(final Context context) {
    playFDs(getSongListForLastAdded(context), 0, MusicUtils.isShuffleEnabled());
  }

  /**
   * Creates a sub menu used to add items to a new playlist or an existing one.
   *
   * @param context The {@link Context} to use.
   * @param groupId The group Id of the menu.
   * @param subMenu The {@link SubMenu} to add to.
   * @param showFavorites True if we should show the option to add to the Favorites cache.
   */
  public static void makePlaylistMenu(
      final Context context,
      final int groupId,
      final SubMenu subMenu,
      final boolean showFavorites) {
    if (context == null) {
      LOG.warn("context was null, not making playlist menu");
      return;
    }

    subMenu.clearHeader();
    if (showFavorites) {
      subMenu
          .add(groupId, FragmentMenuItems.ADD_TO_FAVORITES, Menu.NONE, R.string.add_to_favorites)
          .setIcon(R.drawable.contextmenu_icon_favorite);
    }
    subMenu
        .add(groupId, FragmentMenuItems.NEW_PLAYLIST, Menu.NONE, R.string.new_empty_playlist)
        .setIcon(R.drawable.contextmenu_icon_playlist_add_dark);

    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          final Cursor cursor = PlaylistLoader.makePlaylistCursor(context);

          if (cursor != null && cursor.getCount() > 0 && cursor.moveToFirst()) {
            while (!cursor.isAfterLast()) {
              final Intent intent = new Intent();
              String name = cursor.getString(1);
              if (name != null) {
                // The listed row's own id: a lookup by name could find another playlist.
                intent.putExtra("playlist", cursor.getLong(0));

                // Apply tint color to the icon
                Drawable icon =
                    ContextCompat.getDrawable(
                        context, R.drawable.contextmenu_icon_add_to_existing_playlist_dark);
                if (icon != null) {
                  icon = DrawableCompat.wrap(icon);
                  DrawableCompat.setTint(icon, UIUtils.getAppIconPrimaryColor(context));
                }
                final Drawable icon2 = icon;

                SystemUtils.postToUIThread(
                    () ->
                        subMenu
                            .add(groupId, FragmentMenuItems.PLAYLIST_SELECTED, Menu.NONE, name)
                            .setIntent(intent)
                            .setIcon(icon2));
              }
              cursor.moveToNext();
            }
          }
          if (cursor != null) {
            cursor.close();
          }
        });
  }

  /**
   * Called when one of the lists should refresh or re-query. Results in a throttled background task
   * submission on our MusicHandlerThread
   */
  public static void refresh() {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        svc.refresh();
      }
    } catch (final Throwable ignored) {
    }
  }

  /**
   * Queries {@link RecentStore} for the last album played by an artist
   *
   * @param context The {@link Context} to use
   * @param artistName The artist name
   * @return The last album name played by an artist
   */
  public static String getLastAlbumForArtist(final Context context, final String artistName) {
    RecentStore recentStore = RecentStore.getInstance(context);
    if (recentStore == null) {
      return null;
    }
    return recentStore.getAlbumName(artistName);
  }

  /**
   * Seeks the current track to a desired position
   *
   * @param position The position to seek to
   */
  public static void seek(final long position) {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        svc.seek(position);
      } catch (final Throwable ignored) {
      }
    }
  }

  /**
   * Returns the playback position in the current song in milliseconds; 0 when the service is not
   * running.
   */
  public static long position() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        return svc.position();
      } catch (final Throwable ignored) {
      }
    }
    return 0;
  }

  /**
   * Returns the length of the current song in milliseconds: 0 when the service is not running, and
   * the service's -1 while the length is still unknown.
   */
  public static long duration() {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        return svc.duration();
      } catch (final Throwable ignored) {
      }
    }
    return 0;
  }

  /**
   * Jumps to the song at {@code position} of the play queue without rebuilding the queue; does
   * nothing when the service is not running.
   *
   * @param position 0-based index in the queue
   * @param id the song's id in {@link #getQueue()}; if another one is there now, nothing plays
   */
  public static void setQueuePosition(final int position, final long id) {
    MusicPlaybackService svc = getService();
    if (svc != null) {
      try {
        svc.setQueuePosition(position, id);
      } catch (final Throwable ignored) {
      }
    }
  }

  /** Clears the queue but the playing song, which keeps playing. */
  public static void clearQueue() {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        svc.clearQueue();
      }
    } catch (final Throwable ignored) {
    }
  }

  /**
   * Permanently deletes {@code list} from the device. On Android 11 and later Android asks the user
   * first: the tracks are looked up off the main thread, then its dialog is launched from {@code
   * activity}, which receives the answer in {@link #handleDeleteTracksActivityResult}.
   *
   * @param onConfirmed runs on the main thread once the delete is certain to happen (right away
   *     before Android 11, when the user allows it after), so the caller can drop the rows. It
   *     never runs when the user cancels.
   * @param onDeleted runs on the main thread after the tracks and their queue, playlist, recent and
   *     favorite entries are gone.
   */
  public static void deleteTracks(
      final Activity activity,
      final long[] list,
      boolean showNotification,
      final Runnable onConfirmed,
      final Runnable onDeleted) {
    if (activity == null || list == null || list.length == 0) {
      return;
    }
    final Context appContext = getStableAppContext(activity);
    if (appContext == null) {
      return;
    }
    final long[] trackIds = Arrays.copyOf(list, list.length);
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            final ArrayList<Uri> uris = trackUris(appContext, trackIds);
            if (!uris.isEmpty()) {
              SystemUtils.postToUIThread(
                  () ->
                      requestTrackDelete(
                          activity, uris, trackIds, showNotification, onConfirmed, onDeleted));
              return;
            }
          }
          if (onConfirmed != null) {
            SystemUtils.postToUIThread(onConfirmed);
          }
          deleteTracks(appContext, trackIds, showNotification);
          if (onDeleted != null) {
            SystemUtils.postToUIThread(onDeleted);
          }
        });
  }

  /** Launches Android's delete confirmation for {@code uris}; runs on the main thread. */
  @RequiresApi(Build.VERSION_CODES.R)
  private static void requestTrackDelete(
      final Activity activity,
      final ArrayList<Uri> uris,
      final long[] trackIds,
      boolean showNotification,
      final Runnable onConfirmed,
      final Runnable onDeleted) {
    if (activity.isFinishing() || activity.isDestroyed()) {
      LOG.info("deleteTracks: activity gone before the delete request could be shown");
      return;
    }
    try {
      synchronized (pendingTrackDeleteLock) {
        pendingTrackDelete =
            new PendingTrackDelete(activity, trackIds, showNotification, onConfirmed, onDeleted);
      }
      activity.startIntentSenderForResult(
          MediaStore.createDeleteRequest(activity.getContentResolver(), uris).getIntentSender(),
          DELETE_TRACKS_REQUEST_CODE,
          null,
          0,
          0,
          0);
    } catch (Throwable t) {
      synchronized (pendingTrackDeleteLock) {
        pendingTrackDelete = null;
      }
      LOG.error("deleteTracks: failed to launch MediaStore delete request", t);
    }
  }

  private static final String PENDING_TRACK_DELETE_IDS = "com.andrew.apollo.pendingTrackDelete.ids";
  private static final String PENDING_TRACK_DELETE_NOTIFY =
      "com.andrew.apollo.pendingTrackDelete.notify";

  /**
   * Saves the songs waiting for Android's delete confirmation, so the answer can still clean them
   * up if Android kills the app while its dialog is showing. Call from the activity's {@code
   * onSaveInstanceState}; pair with {@link #restorePendingTrackDelete}.
   */
  public static void savePendingTrackDelete(final Bundle outState) {
    if (outState == null) {
      return;
    }
    synchronized (pendingTrackDeleteLock) {
      if (pendingTrackDelete != null) {
        outState.putLongArray(PENDING_TRACK_DELETE_IDS, pendingTrackDelete.trackIds);
        outState.putBoolean(PENDING_TRACK_DELETE_NOTIFY, pendingTrackDelete.showNotification);
      }
    }
  }

  /**
   * Restores what {@link #savePendingTrackDelete} saved, when this process no longer knows about a
   * delete in progress (it was killed and restarted). The callbacks of the original screen are
   * gone; the music lists refresh from MediaStore instead.
   */
  public static void restorePendingTrackDelete(final Context context, final Bundle savedState) {
    if (context == null || savedState == null) {
      return;
    }
    final long[] trackIds = savedState.getLongArray(PENDING_TRACK_DELETE_IDS);
    if (trackIds == null || trackIds.length == 0) {
      return;
    }
    synchronized (pendingTrackDeleteLock) {
      if (pendingTrackDelete == null) {
        pendingTrackDelete =
            new PendingTrackDelete(
                context, trackIds, savedState.getBoolean(PENDING_TRACK_DELETE_NOTIFY), null, null);
      }
    }
  }

  /**
   * Handles the result of Android's own delete confirmation dialog started by {@code deleteTracks}
   * on Android 11 and later. Call it from the activity's {@code onActivityResult}. When the user
   * allowed the delete, {@code onConfirmed} runs and then the cleanup of the queue, playlists,
   * recent and favorites happens off the main thread, followed by {@code onDeleted} on the main
   * thread; when cancelled nothing is touched.
   *
   * @param activity the activity that received the result
   * @param requestCode the request code of the result
   * @param resultCode the result code of the dialog
   * @return true when the result belonged to the delete request (even if nothing was pending),
   *     false for any other request code
   */
  public static boolean handleDeleteTracksActivityResult(
      final Activity activity, int requestCode, int resultCode) {
    if (requestCode != DELETE_TRACKS_REQUEST_CODE) {
      return false;
    }
    final PendingTrackDelete pendingDelete;
    synchronized (pendingTrackDeleteLock) {
      pendingDelete = pendingTrackDelete;
      pendingTrackDelete = null;
    }
    if (pendingDelete == null) {
      return true;
    }
    if (resultCode != Activity.RESULT_OK) {
      LOG.info("deleteTracks: MediaStore delete request cancelled");
      return true;
    }
    if (pendingDelete.onConfirmed != null) {
      pendingDelete.onConfirmed.run();
    }
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          cleanupDeletedTracks(
              pendingDelete.context, pendingDelete.trackIds, pendingDelete.showNotification);
          if (pendingDelete.onDeleted != null) {
            SystemUtils.postToUIThread(pendingDelete.onDeleted);
          }
        });
    return true;
  }

  /**
   * Permanently deletes the tracks: removes their MediaStore rows and files, and then drops them
   * from the queue, all playlists, the recent list and the favorites. Called on the main thread it
   * posts the work to a background handler.
   *
   * @param context used to reach MediaStore
   * @param list MediaStore ids of the tracks
   * @param showNotification true to show a message with the number of deleted tracks
   */
  public static void deleteTracks(
      final Context context, final long[] list, boolean showNotification) {
    final Context appContext = getStableAppContext(context);
    if (appContext == null || list == null) {
      return;
    }
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC,
          () -> deleteTracks(appContext, list, showNotification));
      return;
    }
    final String[] projection = new String[] {BaseColumns._ID, MediaColumns.DATA, ALBUM_ID};
    final String selection = buildTrackIdSelection(list);
    final Cursor c =
        appContext
            .getContentResolver()
            .query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, selection, null, null);
    if (c != null) {
      try {
        appContext
            .getContentResolver()
            .delete(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, selection, null);
        FileSystem fs = Platforms.fileSystem();
        if (c.moveToFirst()) {
          do {
            final String name = c.getString(1);
            try {
              final File f = new File(name);
              if (!fs.delete(f)) {
                Log.e("MusicUtils", "Failed to delete file " + name);
              }
            } catch (final Throwable ex) {
              LOG.debug("deleteTracks: file delete failed for " + name + ": " + ex.getMessage());
            }
          } while (c.moveToNext());
        }
      } finally {
        c.close();
      }
    }

    cleanupDeletedTracks(appContext, list, showNotification);
  }

  /** The MediaStore uris of the tracks in {@code list} that still exist. */
  private static ArrayList<Uri> trackUris(final Context context, final long[] list) {
    final ArrayList<Uri> uris = new ArrayList<>();
    try (Cursor cursor =
        context
            .getContentResolver()
            .query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                new String[] {BaseColumns._ID},
                buildTrackIdSelection(list),
                null,
                null)) {
      if (cursor != null && cursor.moveToFirst()) {
        do {
          uris.add(
              ContentUris.withAppendedId(
                  MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0)));
        } while (cursor.moveToNext());
      }
    } catch (Throwable t) {
      LOG.error("deleteTracks: failed to query track URIs", t);
    }
    return uris;
  }

  private static String buildTrackIdSelection(final long[] list) {
    return BaseColumns._ID + " IN (" + joinIds(list) + ")";
  }

  private static String joinIds(final long[] ids) {
    final StringBuilder joined = new StringBuilder();
    for (int i = 0; i < ids.length; i++) {
      if (i > 0) {
        joined.append(',');
      }
      joined.append(ids[i]);
    }
    return joined.toString();
  }

  private static void cleanupDeletedTracks(
      final Context context, final long[] list, boolean showNotification) {
    if (context == null || list == null) {
      return;
    }
    removeTracks(list);
    removeSongsFromAllPlaylists(context, list);

    final List<Long> ids = new ArrayList<>(list.length);
    for (long id : list) {
      ids.add(id);
    }
    RecentStore recentStore = RecentStore.getInstance(context);
    if (recentStore != null) {
      recentStore.removeItems(ids);
    }
    FavoritesStore favoritesStore = FavoritesStore.getInstance(context);
    if (favoritesStore != null) {
      favoritesStore.removeItems(ids);
    }

    if (showNotification) {
      try {
        final String message = makeLabel(context, R.plurals.NNNtracksdeleted, list.length);
        AppMsg.makeText(context, message, AppMsg.STYLE_CONFIRM).show();
      } catch (Throwable ignored) {
      }
    }

    context.getContentResolver().notifyChange(Uri.parse("content://media"), null);
    refresh();
  }

  /**
   * Permanently deletes the tracks without a confirmation message, see {@link
   * #deleteTracks(Context, long[], boolean)}; a SecurityException is logged and nothing is deleted.
   *
   * @param context used to reach MediaStore
   * @param list MediaStore ids of the tracks
   */
  public static void deleteTracks(final Context context, final long[] list) {
    // TODO: return the information of real tracks deleted to provide
    // better feedback
    // TODO: refactor to provide better handling of SecurityException
    // ignoring for now, since we can't do anything about it, the result
    // is not tracks are deleted without feedback
    try {
      deleteTracks(context, list, false);
    } catch (SecurityException e) {
      LOG.error("Error in deleteTracks", e);
    }
  }

  /**
   * Plays the songs of {@code adapter} starting at the clicked row; see the three-argument
   * overload.
   *
   * @param adapter the song list that was clicked
   * @param position position of the clicked row in the adapter
   */
  public static void playAllFromUserItemClick(
      final ArrayAdapter<Song> adapter, final int position) {
    playAllFromUserItemClick(adapter, position, null);
  }

  /**
   * Replaces the play queue with all the songs of {@code adapter} and starts playing at the clicked
   * row, starting the playback service first when it is not running. When the adapter has a header
   * row (more than one view type) a click on position 0 is ignored and the other positions are
   * shifted by one.
   *
   * @param adapter the song list that was clicked
   * @param position position of the clicked row in the adapter
   * @param playbackReadyCallback task posted to the main thread once playback was requested, may be
   *     null
   */
  public static void playAllFromUserItemClick(
      final ArrayAdapter<Song> adapter, final int position, final Runnable playbackReadyCallback) {
    if (adapter.getViewTypeCount() > 1 && position == 0) {
      return;
    }
    final long[] list = MusicUtils.getSongListFromAdapter(adapter);
    int pos = adapter.getViewTypeCount() > 1 ? position - 1 : position;
    if (list.length == 0) {
      pos = 0;
    }

    Runnable notifyPlaybackReady =
        () -> {
          if (playbackReadyCallback != null) {
            SystemUtils.postToUIThread(playbackReadyCallback);
          }
        };

    // Always use the service callback mechanism to ensure proper initialization
    // especially on first startup when service might not be fully connected
    if (!isMusicPlaybackServiceRunning()) {
      LOG.info("playAllFromUserItemClick() service not running, starting it with callback");
      final Context context = adapter.getContext();
      final int posCopy = pos;
      startMusicPlaybackService(
          context,
          buildStartMusicPlaybackServiceIntent(context),
          () -> {
            MusicUtils.playFDs(list, posCopy, MusicUtils.isShuffleEnabled());
            notifyPlaybackReady.run();
          });
    } else {
      LOG.info("playAllFromUserItemClick() service running, playing directly");
      MusicUtils.playFDs(list, pos, MusicUtils.isShuffleEnabled());
      notifyPlaybackReady.run();
    }
  }

  /**
   * Removes {@code songIds} from every playlist with one delete per playlist; off the main thread.
   */
  private static void removeSongsFromAllPlaylists(final Context context, final long[] songIds) {
    final List<Playlist> playlists = getPlaylists(context);
    if (playlists.isEmpty()) {
      return;
    }
    final String selection = Playlists.Members.AUDIO_ID + " IN (" + joinIds(songIds) + ")";
    final ContentResolver resolver = context.getContentResolver();
    for (Playlist playlist : playlists) {
      try {
        resolver.delete(getPlaylistMembersUri(playlist.mPlaylistId), selection, null);
      } catch (Throwable t) {
        LOG.error(
            "MusicUtils.removeSongsFromAllPlaylists() failed for playlist " + playlist.mPlaylistId,
            t);
      }
    }
  }

  private static long[] getSongListFromAdapter(final ArrayAdapter<Song> adapter) {
    if (adapter == null) {
      return sEmptyList;
    }

    int count = adapter.getCount() - (adapter.getViewTypeCount() > 1 ? 1 : 0);
    List<Long> songList = new LinkedList<>();
    for (int i = 0; i < count; i++) {
      try {
        long songId = Objects.requireNonNull(adapter.getItem(i)).mSongId;
        songList.add(songId);
      } catch (Throwable ignored) {
        // possible array out of bounds on adapter.getItem(i)
      }
    }

    if (songList.size() == 0) {
      return sEmptyList;
    }

    // until Java supports primitive types as generics, we'll live with this double copy. O(2n)
    Long[] list = new Long[songList.size()];
    long[] result = ArrayUtils.toPrimitive(songList.toArray(list));
    songList.clear();
    return result;
  }

  /**
   * Plays a single file as a preview apart from the play queue; see {@code
   * MusicPlaybackService#playSimple}. Does nothing when the service is not running.
   *
   * @param path file path or URI to preview
   */
  public static void playSimple(String path) {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        svc.playSimple(path);
      }
    } catch (Throwable ignored) {
    }
  }

  /**
   * Stops the preview started by {@link #playSimple}; does nothing when the service is not running.
   */
  public static void stopSimplePlayer() {
    try {
      MusicPlaybackService svc = getService();
      if (svc != null) {
        svc.stopSimplePlayer();
      }
    } catch (Throwable ignored) {
    }
  }
}
