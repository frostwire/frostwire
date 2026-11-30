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
import android.system.Os;
import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import com.frostwire.android.gui.views.AbstractListAdapter;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.search.CrawlableSearchResult;
import com.frostwire.search.ISearchPerformer;
import com.frostwire.search.SearchListener;
import com.frostwire.search.telluride.TellurideSearchPerformer;
import com.frostwire.search.telluride.TellurideSearchResult;
import com.frostwire.util.Logger;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class TellurideCourier {
  private static final Logger LOG = Logger.getLogger(TellurideCourier.class);
  private static volatile Gson gson = null;
  private static volatile TellurideCourierCallback<?> lastKnownCallback = null;
  private static volatile String cachedVersion = null;

  private static final long MIN_JS_HEAP_MB = 128;
  private static final long MAX_JS_HEAP_MB = 256;

  /** What the courier asks Telluride: {@link TellurideNative} in the app, a fake in tests. */
  @VisibleForTesting
  interface Backend {
    /** The video JSON for {@code url}, or null when Telluride found nothing. */
    String queryVideo(String url);

    /** The playlist JSON for {@code url}, or null when Telluride could not answer at all. */
    String queryPlaylist(String url);

    String version();
  }

  private static final class NativeBackend implements Backend {
    private boolean prepared;

    // The first call points Telluride's cache at the app's cache directory and sets the JavaScript
    // heap cap, before any query can start the engine. Without a cache, every YouTube query would
    // download and solve the player again (about 4 s and 200 MB instead of under 1 s).
    private synchronized void prepareOnce() {
      if (prepared) {
        return;
      }
      prepared = true;
      try {
        Context context = SystemUtils.getApplicationContext();
        Os.setenv(
            "TELLURIDE_CACHE_DIR", new File(context.getCacheDir(), "telluride").getPath(), true);
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
          TellurideNative.setJsMemoryLimitMb(jsHeapLimitMb(am.getMemoryClass()));
        }
      } catch (Throwable t) {
        LOG.warn("TellurideCourier: could not prepare the native library: " + t.getMessage());
      }
    }

    @Override
    public String queryVideo(String url) {
      prepareOnce();
      return TellurideNative.queryVideo(url);
    }

    @Override
    public String queryPlaylist(String url) {
      prepareOnce();
      return TellurideNative.queryPlaylist(url);
    }

    @Override
    public String version() {
      return TellurideNative.version();
    }
  }

  private static volatile Backend backend = new NativeBackend();

  /** Replaces the native library with {@code replacement}; null restores it. */
  @VisibleForTesting
  static void setBackend(Backend replacement) {
    backend = replacement != null ? replacement : new NativeBackend();
  }

  /**
   * The JavaScript heap cap for a device whose per-app Java heap is {@code memoryClassMb}: half of
   * it, kept between 128 MB (YouTube's player does not fit in less) and the library's own 256 MB.
   */
  @VisibleForTesting
  static long jsHeapLimitMb(int memoryClassMb) {
    return Math.max(MIN_JS_HEAP_MB, Math.min(MAX_JS_HEAP_MB, memoryClassMb / 2L));
  }

  /** Forgets the cached version, so the next lookup asks the backend again. */
  @VisibleForTesting
  static void forgetCachedVersion() {
    cachedVersion = null;
  }

  /** Returns Telluride's cached version if available, otherwise null. */
  public static String getCachedYtDlpVersion() {
    return cachedVersion;
  }

  public static void abortCurrentQuery() {
    if (lastKnownCallback == null) {
      return;
    }

    lastKnownCallback.abort();
  }

  // runs on SEARCH_PERFORMER HandlerThread
  public static <T extends AbstractListAdapter<? super TellurideSearchResult>> void queryPage(
      String url, TellurideCourierCallback<T> callback) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.SEARCH_PERFORMER, () -> queryPage(url, callback));
      return;
    }
    if (callback != null) {
      lastKnownCallback = callback;
    }
    SystemUtils.ensureBackgroundThreadOrCrash("TellurideCourier::queryPage");
    boolean error = false;
    if (callback != null && callback.aborted()) {
      lastKnownCallback = null;
      LOG.info("TellurideCourier::queryPage aborted by TellurideCourierCallback (stage 1)");
      return;
    }
    String jsonQueryVideoResult;
    try {
      jsonQueryVideoResult = backend.queryVideo(url);
    } catch (Throwable t) {
      LOG.error("TellurideCourier::queryPage failed to call queryVideo", t);
      if (callback != null) {
        callback.onResults((List<TellurideSearchResult>) null, true);
      }
      return;
    }
    if (jsonQueryVideoResult == null) {
      if (callback != null) {
        callback.onResults((List<TellurideSearchResult>) null, true);
        lastKnownCallback = null;
      }
      return;
    }
    if (callback != null && callback.aborted()) {
      lastKnownCallback = null;
      LOG.info("TellurideCourier::queryPage aborted by TellurideCourierCallback (stage 2)");
      return;
    }

    if (gson == null) {
      gson = new GsonBuilder().create();
    }

    List<TellurideSearchResult> validResults =
        TellurideSearchPerformer.getValidResults(jsonQueryVideoResult, gson, null, -1, url);
    LOG.info(
        "TellurideCourier::queryPage: TellurideSearchPerformer.getValidResults() -> "
            + validResults.size());

    if (callback != null && !callback.aborted()) {
      callback.onResults(validResults, error);
      lastKnownCallback = null;
    }
  }

  public static <T extends AbstractListAdapter<? super TellurideSearchResult>> void queryPlaylist(
      String url, TellurideCourierCallback<T> callback) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.SEARCH_PERFORMER, () -> queryPlaylist(url, callback));
      return;
    }
    if (callback != null) {
      lastKnownCallback = callback;
    }
    SystemUtils.ensureBackgroundThreadOrCrash("TellurideCourier::queryPlaylist");
    String result;
    try {
      result = backend.queryPlaylist(url);
    } catch (Throwable t) {
      LOG.error("TellurideCourier::queryPlaylist failed to call queryPlaylist", t);
      if (callback != null) {
        callback.onResults((List<TellurideSearchResult>) null, true);
      }
      return;
    }
    // The library answers null only when it could not even run
    if (result == null) {
      LOG.error("TellurideCourier::queryPlaylist the native library returned nothing");
      if (callback != null) {
        callback.onResults((List<TellurideSearchResult>) null, true);
      }
      return;
    }
    if (callback != null && !callback.aborted()) {
      callback.onResults(result, true);
      lastKnownCallback = null;
    }
  }

  public interface OnYtDlpVersionCallback {
    void onVersion(String version);
  }

  /**
   * The single thread that looks the version up, so the first call never holds a shared handler
   * thread while the native library loads. One thread, so a second request finds the version the
   * first one cached.
   */
  private static final ExecutorService VERSION_LOOKUP =
      Executors.newSingleThreadExecutor(
          runnable -> {
            Thread thread = new Thread(runnable, "TellurideCourier-version");
            thread.setDaemon(true);
            return thread;
          });

  /**
   * Calls {@code callback} with Telluride's version: right away when it is cached, else from a
   * background thread ("&lt;unavailable&gt;" if the native library can't answer). Never blocks the
   * calling thread. (The name dates from when this was yt-dlp's version.)
   */
  public static void ytDlpVersion(@NonNull OnYtDlpVersionCallback callback) {
    final String cached = cachedVersion;
    if (cached != null) {
      callback.onVersion(cached);
      return;
    }
    VERSION_LOOKUP.execute(() -> lookUpVersion(callback));
  }

  private static void lookUpVersion(@NonNull OnYtDlpVersionCallback callback) {
    // Cached by an earlier lookup while this one waited its turn.
    if (cachedVersion != null) {
      callback.onVersion(cachedVersion);
      return;
    }
    String version;
    try {
      version = backend.version();
    } catch (Throwable t) {
      LOG.error("TellurideCourier::ytDlpVersion failed to ask the native library", t);
      callback.onVersion("<unavailable>");
      return;
    }
    if (version == null) {
      LOG.error("TellurideCourier::ytDlpVersion got a null version from the native library");
      callback.onVersion("<unavailable>");
      return;
    }
    cachedVersion = version; // cache for future calls
    callback.onVersion(version);
  }

  public static class SearchPerformer<T extends AbstractListAdapter<? super TellurideSearchResult>>
      implements ISearchPerformer {
    private final long token;
    private final String pageUrl;
    private final TellurideCourierCallback<T> courierCallback;

    protected boolean stopped;
    private SearchListener listener;

    public SearchPerformer(long token, String pageUrl, T adapter) {
      this.token = token;
      this.pageUrl = pageUrl;
      this.courierCallback = new TellurideCourierCallback<>(this, pageUrl, adapter);
    }

    @Override
    public void perform() {
      SystemUtils.ensureBackgroundThreadOrCrash("TellurideCourier.SearchPerformer.perform");
      TellurideCourier.queryPage(pageUrl, courierCallback);
    }

    @Override
    public void crawl(CrawlableSearchResult sr) {
      // nothing to crawl
    }

    @Override
    public long getToken() {
      return token;
    }

    @Override
    public void stop() {
      stopped = true;
      try {
        if (listener != null) {
          listener.onStopped(token);
        }
      } catch (Throwable e) {
        LOG.warn("Error sending finished signal to listener: " + e.getMessage());
      }
      courierCallback.abort();
      lastKnownCallback = null;
    }

    @Override
    public boolean isStopped() {
      return stopped;
    }

    @Override
    public SearchListener getListener() {
      return listener;
    }

    @Override
    public void setListener(SearchListener listener) {
      this.listener = listener;
    }

    @Override
    public boolean isDDOSProtectionActive() {
      return false;
    }

    @Override
    public boolean isCrawler() {
      return false;
    }
  }
}
