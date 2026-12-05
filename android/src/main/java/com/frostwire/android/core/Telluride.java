/*
 *     Created by Angel Leon (@gubatron)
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

package com.frostwire.android.core;

import android.app.ActivityManager;
import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.search.telluride.TellurideSearchPerformer;
import com.frostwire.search.telluride.TellurideSearchResult;
import com.frostwire.util.Logger;
import com.google.gson.Gson;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Telluride, FrostWire's media extractor, as three blocking functions. Every call may take seconds
 * (network, and for some video websites a JavaScript engine): call from a background thread.
 *
 * <p>Nothing here throws. A page Telluride can't read, a failed native call and malformed JSON all
 * come back as an empty list, logged.
 */
public final class Telluride {
  private static final Logger LOG = Logger.getLogger(Telluride.class);
  private static final Gson GSON = new Gson();
  private static final String UNAVAILABLE = "<unavailable>";

  // Solving a raw video website player peaks near 140 MB of the engine's own (native, not Java)
  // heap, and
  // fails for good below that: 128 MB made every such query re-download the player, fail, and
  // take 6 s. The library's own default is 256 MB.
  private static final long MIN_JS_HEAP_MB = 192;
  private static final long MAX_JS_HEAP_MB = 256;
  private static final long TOTAL_RAM_PER_JS_HEAP = 16;

  private Telluride() {}

  /** The seam to the native library; a fake in tests. */
  @VisibleForTesting
  interface Backend {
    String queryVideo(String url);

    String queryPlaylist(String url);

    String version();

    /** Solves the current video website player ahead of the first query; the player id or null. */
    default String warmUp() {
      return null;
    }
  }

  /**
   * The native library. Its class initializer runs {@link TellurideNative#init} exactly once,
   * before the first query, so no flag or lock is needed. Without the cache directory every such
   * query would download and solve the player again (about 4 s and 200 MB instead of under 1 s).
   */
  private static final class Native implements Backend {
    static final Native INSTANCE = new Native();

    private Native() {
      try {
        Context context = SystemUtils.getApplicationContext();
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        if (am != null) {
          am.getMemoryInfo(memory);
        }
        long heapMb = jsHeapLimitMb(memory.totalMem / (1024 * 1024));
        TellurideNative.init(new File(context.getCacheDir(), "telluride").getPath(), heapMb);
      } catch (Throwable t) {
        LOG.warn("Telluride: could not initialize the native library: " + t);
      }
    }

    @Override
    public String queryVideo(String url) {
      return TellurideNative.queryVideo(url);
    }

    @Override
    public String queryPlaylist(String url) {
      return TellurideNative.queryPlaylist(url);
    }

    @Override
    public String version() {
      return TellurideNative.version();
    }

    @Override
    public String warmUp() {
      return TellurideNative.warmUp();
    }
  }

  private static volatile Backend override;
  private static volatile String version;

  /** Replaces the native library with {@code fake}; null restores it. Forgets the version. */
  @VisibleForTesting
  static void setBackend(Backend fake) {
    override = fake;
    version = null;
  }

  private static Backend backend() {
    Backend fake = override;
    return fake != null ? fake : Native.INSTANCE;
  }

  /**
   * The JavaScript heap cap for a device with {@code totalRamMb} of RAM: a sixteenth of it, between
   * {@value #MIN_JS_HEAP_MB} and {@value #MAX_JS_HEAP_MB} MB. It is not tied to the per-app Java
   * heap: the engine allocates natively.
   */
  @VisibleForTesting
  static long jsHeapLimitMb(long totalRamMb) {
    return Math.max(MIN_JS_HEAP_MB, Math.min(MAX_JS_HEAP_MB, totalRamMb / TOTAL_RAM_PER_JS_HEAP));
  }

  /**
   * What Telluride found at a page: the results, or the reason there are none ({@code error}, null
   * when the page simply has nothing), e.g. "tik.porn is protected by Cloudflare's bot check ...".
   */
  public static final class Outcome {
    /** The media found; empty (never null) when there is none. */
    public final List<TellurideSearchResult> results;

    /** Reason why {@link #results} is empty, or null when the page simply has nothing. */
    public final String error;

    Outcome(List<TellurideSearchResult> results, String error) {
      this.results = results;
      this.error = error;
    }
  }

  /** The media behind a video page, best formats first; empty when there are none. */
  @NonNull
  public static List<TellurideSearchResult> video(String url) {
    return lookup(url, false).results;
  }

  /** The entries of a playlist or channel page; empty when there are none. */
  @NonNull
  public static List<TellurideSearchResult> playlist(String url) {
    return lookup(url, true).results;
  }

  /** Like {@link #video} / {@link #playlist}, and says why when there is nothing. */
  @NonNull
  public static Outcome lookup(String url, boolean playlist) {
    return query(url, playlist);
  }

  /** See {@link TellurideAnswer#errorMessage}. */
  @VisibleForTesting
  static String errorMessage(String json) {
    return TellurideAnswer.errorMessage(json);
  }

  private static Outcome query(String url, boolean playlist) {
    try {
      Backend b = backend();
      long started = System.nanoTime();
      String json = playlist ? b.queryPlaylist(url) : b.queryVideo(url);
      // `adb logcat -s Telluride` shows how long each page takes on the device
      LOG.info(
          "Telluride: "
              + (playlist ? "playlist" : "video")
              + " query took "
              + (System.nanoTime() - started) / 1_000_000
              + " ms for "
              + url);
      if (json == null) {
        LOG.warn("Telluride: nothing found at " + url);
        return new Outcome(new ArrayList<>(), null);
      }
      String error = errorMessage(json);
      if (error != null) {
        LOG.warn("Telluride: " + error + " (" + url + ")");
        return new Outcome(new ArrayList<>(), error.isEmpty() ? null : error);
      }
      List<TellurideSearchResult> results =
          playlist
              ? TellurideSearchPerformer.getValidPlaylistResults(json, GSON, null, -1, url)
              : TellurideSearchPerformer.getValidResults(json, GSON, null, -1, url);
      return new Outcome(results, null);
    } catch (Throwable t) {
      LOG.error("Telluride: " + (playlist ? "playlist" : "video") + " query failed for " + url, t);
      return new Outcome(new ArrayList<>(), null);
    }
  }

  /**
   * Gets the video website player ready before the user pastes a link: the first query for a new
   * player version spends seconds of CPU on it, this spends them in the background instead. Blocks;
   * call it from a low-priority background thread. Never throws.
   */
  public static void warmUp() {
    try {
      long started = System.nanoTime();
      String player = backend().warmUp();
      LOG.info(
          "Telluride: YouTube warm-up "
              + (player == null ? "found nothing" : "ready (player " + player + ")")
              + " in "
              + (System.nanoTime() - started) / 1_000_000
              + " ms");
    } catch (Throwable t) {
      LOG.error("Telluride: the YouTube warm-up failed", t);
    }
  }

  /** Telluride's version, e.g. {@code telluride-rs 49.0.0 (build 49)}, or "&lt;unavailable&gt;". */
  @NonNull
  public static String version() {
    String known = version;
    if (known != null) {
      return known;
    }
    try {
      known = backend().version();
    } catch (Throwable t) {
      LOG.error("Telluride: could not ask the native library for its version", t);
    }
    if (known == null) {
      return UNAVAILABLE;
    }
    version = known;
    return known;
  }
}
