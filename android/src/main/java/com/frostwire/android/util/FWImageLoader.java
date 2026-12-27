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

package com.frostwire.android.util;

import android.content.ContentUris;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.StatFs;
import android.widget.ImageView;
import coil3.ComponentRegistry;
import coil3.disk.DiskCache;
import coil3.memory.MemoryCache;
import coil3.network.okhttp.OkHttpNetworkFetcher;
import coil3.request.CachePolicy;
import coil3.request.ErrorResult;
import coil3.request.ImageRequest;
import coil3.request.SuccessResult;
import coil3.target.ImageViewTarget;
import coil3.util.CoilUtils;
import coil3.util.DebugLogger;
import com.frostwire.android.BuildConfig;
import com.frostwire.android.gui.MainApplication;
import com.frostwire.util.Logger;
import com.frostwire.util.Ref;
import com.frostwire.util.http.OkHttpClientWrapper;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import kotlin.jvm.internal.Reflection;
import kotlin.reflect.KClass;
import okhttp3.OkHttpClient;
import okio.Path;

/**
 * FrostWire Image Loader - Wrapper around Coil image loading library. Renamed from ImageLoader to
 * FWImageLoader to avoid confusion with coil3.ImageLoader.
 *
 * @author gubatron
 * @author aldenml
 */
public final class FWImageLoader {

  private static final HandlerThread imageLoaderThread =
      new HandlerThread("FWImageLoader-Thread", Process.THREAD_PRIORITY_DISPLAY);

  private static Handler handler;

  private static final Logger LOG = Logger.getLogger(FWImageLoader.class);

  private static final Uri ALBUM_THUMBNAILS_URI =
      Uri.parse("content://media/external/audio/albumart");

  private static final Uri ARTIST_THUMBNAILS_URI =
      Uri.parse("content://media/external/audio/artists");

  private static final boolean DEBUG_ERRORS = false;

  /**
   * The image each view is loading. Weak: a view that leaves the screen first never gets an answer,
   * and Coil starts its request again only if it comes back.
   */
  private static final Map<ImageView, String> pendingRequests = new WeakHashMap<>();

  /**
   * The image each view was last asked to show, also once it loaded or failed. A list gives its
   * views to other rows, so what is found late for one may not be what it shows by then (#1754).
   * Guarded by {@link #pendingRequests}.
   */
  private static final Map<ImageView, String> wantedImages = new WeakHashMap<>();

  private coil3.ImageLoader coilImageLoader;

  private volatile boolean shutdown;

  private static volatile FWImageLoader instance;

  /**
   * Returns the process-wide loader, creating it (and shutting down a previously shut down Coil
   * loader) if needed. Thread-safe: creation is synchronized on the class.
   *
   * @param context any context, only its application context is kept
   * @return the shared loader, never null
   *     <p>Returns the process-wide loader, creating it (and shutting down a previously shut down
   *     Coil loader) if needed. Thread-safe: creation is synchronized on the class.
   * @param context any context, only its application context is kept
   * @return the shared loader, never null
   */
  public static FWImageLoader getInstance(Context context) {
    if (instance == null || instance.shutdown) {
      synchronized (FWImageLoader.class) {
        if (instance == null || instance.shutdown) {
          LOG.info(
              "Creating new FWImageLoader instance"
                  + (instance != null && instance.shutdown ? " (previous was shutdown)" : ""));

          // If there's an old instance being replaced, properly shut down its Coil ImageLoader
          if (instance != null && instance.coilImageLoader != null) {
            try {
              LOG.info("Shutting down old Coil ImageLoader instance");
              instance.coilImageLoader.shutdown();
            } catch (Throwable t) {
              LOG.warn("Error shutting down old Coil ImageLoader instance", t);
            }
          }

          instance = new FWImageLoader(context);
        }
      }
    }
    return instance;
  }

  /**
   * Gets the current FWImageLoader instance without creating a new one. Returns null if no instance
   * exists or it has been shutdown.
   */
  public static synchronized FWImageLoader getInstanceIfExists() {
    if (instance != null && !instance.shutdown && instance.coilImageLoader != null) {
      return instance;
    }
    return null;
  }

  /**
   * Checks if the current FWImageLoader instance is healthy and recreates it if needed. This helps
   * recover from internal crashes.
   */
  public static synchronized void ensureHealthyInstance(Context context) {
    if (instance == null || instance.shutdown || instance.coilImageLoader == null) {
      LOG.info("Recreating FWImageLoader instance due to unhealthy state");

      // If there's an old instance being replaced, properly shut down its Coil ImageLoader
      if (instance != null && instance.coilImageLoader != null) {
        try {
          LOG.info("Shutting down old Coil ImageLoader instance");
          instance.coilImageLoader.shutdown();
        } catch (Throwable t) {
          LOG.warn("Error shutting down old Coil ImageLoader instance", t);
        }
      }

      instance = new FWImageLoader(context);
    }
  }

  /**
   * Builds the MediaStore album art URI ({@code content://media/external/audio/albumart/<id>}).
   *
   * @param albumId the MediaStore album id
   * @return the album art URI
   *     <p>Builds the MediaStore album art URI ({@code
   *     content://media/external/audio/albumart/<id>}).
   * @param albumId the MediaStore album id
   * @return the album art URI
   */
  public static Uri getAlbumArtUri(long albumId) {
    return ContentUris.withAppendedId(ALBUM_THUMBNAILS_URI, albumId);
    // return
    // ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"),albumId);
  }

  /**
   * Builds the URI {@code content://media/external/audio/artists/<name>} for an artist.
   *
   * @param artistName the artist name, appended as a path segment
   * @return the artist art URI
   *     <p>Builds the URI {@code content://media/external/audio/artists/<name>} for an artist.
   * @param artistName the artist name, appended as a path segment
   * @return the artist art URI
   */
  public static Uri getArtistArtUri(String artistName) {
    return Uri.withAppendedPath(ARTIST_THUMBNAILS_URI, artistName);
  }

  private FWImageLoader(Context context) {
    // Coil doesn't have the NetworkBroadcastReceiver issues that Picasso had,
    // so we can use the context directly without SafeContextWrapper
    Context appContext = context.getApplicationContext();

    // Build Coil ImageLoader with simplified configuration
    try {
      coil3.ImageLoader.Builder coilBuilder = new coil3.ImageLoader.Builder(appContext);

      final OkHttpClient okHttpClient = createHttpClient(appContext);
      @SuppressWarnings("unchecked")
      KClass<coil3.Uri> uriKClass =
          (KClass<coil3.Uri>) (KClass<?>) Reflection.getOrCreateKotlinClass(coil3.Uri.class);
      coilBuilder.components(
          new ComponentRegistry.Builder()
              .add(OkHttpNetworkFetcher.factory(okHttpClient), uriKClass)
              .build());

      // Configure memory cache
      MemoryCache memCache = new MemoryCache.Builder().maxSizePercent(appContext, 0.25).build();
      coilBuilder.memoryCache(() -> memCache);

      // Configure disk cache using okio.Path. Coil calls this factory lazily on its own threads.
      // Building it here did storage I/O (getExternalFilesDir is a binder call that may create
      // the folder, then StatFs) while getInstance held the class lock that the main thread waits
      // on (frostwire/frostwire#1389).
      coilBuilder.diskCache(
          () -> {
            File cacheDir = createDefaultCacheDir(appContext);
            long maxSize = calculateDiskCacheSize(cacheDir);
            Path cachePath = Path.get(cacheDir.getAbsolutePath());
            return new DiskCache.Builder().directory(cachePath).maxSizeBytes(maxSize).build();
          });

      if (DEBUG_ERRORS) {
        coilBuilder.logger(new DebugLogger());
      }

      this.coilImageLoader = coilBuilder.build();
      LOG.info("Coil ImageLoader instance created successfully");
    } catch (Throwable t) {
      LOG.error("Failed to build Coil ImageLoader instance", t);
      // Create a fallback builder with minimal configuration
      try {
        this.coilImageLoader = new coil3.ImageLoader.Builder(appContext).build();
      } catch (Throwable fallbackError) {
        LOG.error("Failed to create fallback Coil ImageLoader instance", fallbackError);
        throw new RuntimeException("Unable to initialize Coil ImageLoader", fallbackError);
      }
    }
  }

  /**
   * Loads {@code primaryUri} into the view and, if that fails, retries once with {@code
   * secondaryUri}.
   *
   * @param primaryUri the first image to try
   * @param secondaryUri the image to try if the first fails, may be null for no retry
   * @param filter stored in the request parameters, may be null; see {@link Params#filter}
   * @param target the view that receives the image
   * @param noCache true to bypass both the memory and the disk cache
   */
  public void load(
      Uri primaryUri, Uri secondaryUri, Filter filter, ImageView target, boolean noCache) {
    load(primaryUri, secondaryUri, filter, target, noCache, 0);
  }

  /**
   * Same as the five argument variant, and shows a placeholder drawable while loading and on error.
   *
   * @param primaryUri the first image to try
   * @param secondaryUri the image to try if the first fails, may be null for no retry
   * @param filter stored in the request parameters, may be null; see {@link Params#filter}
   * @param target the view that receives the image
   * @param noCache true to bypass both the memory and the disk cache
   * @param placeholderResId drawable resource id of the placeholder, 0 for none
   */
  public void load(
      Uri primaryUri,
      Uri secondaryUri,
      Filter filter,
      ImageView target,
      boolean noCache,
      int placeholderResId) {
    if (Debug.hasContext(filter)) {
      throw new RuntimeException("Possible context leak");
    }

    Params p = new Params();
    p.noCache = noCache;
    p.filter = filter;
    p.placeholderResId = placeholderResId;

    if (secondaryUri != null) {
      p.callback = new RetryCallback(this, secondaryUri, target, p);
    }

    load(primaryUri, target, p);
  }

  /**
   * Loads an image from a URI into the view, without a cross fade.
   *
   * @param uri the image location
   * @param target the view that receives the image
   */
  public void load(Uri uri, ImageView target) {
    Params p = new Params();
    p.noFade = true;
    load(uri, target, p);
  }

  /**
   * Loads a drawable resource into the view, without a cross fade.
   *
   * @param resourceId the drawable resource id
   * @param target the view that receives the image
   */
  public void load(int resourceId, ImageView target) {
    Params p = new Params();
    p.noFade = true;
    load(resourceId, target, p);
  }

  /**
   * Loads an image from a URI, decoded at a requested size.
   *
   * @param uri the image location
   * @param target the view that receives the image
   * @param targetWidth the requested width in pixels, 0 for the view's own size
   * @param targetHeight the requested height in pixels, 0 for the view's own size
   */
  public void load(Uri uri, ImageView target, int targetWidth, int targetHeight) {
    Params p = new Params();
    p.targetWidth = targetWidth;
    p.targetHeight = targetHeight;
    p.noFade = true;
    load(uri, target, p);
  }

  /**
   * Loads a drawable resource, decoded at a requested size.
   *
   * @param resourceId the drawable resource id
   * @param target the view that receives the image
   * @param targetWidth the requested width in pixels, 0 for the view's own size
   * @param targetHeight the requested height in pixels, 0 for the view's own size
   */
  public void load(int resourceId, ImageView target, int targetWidth, int targetHeight) {
    Params p = new Params();
    p.targetWidth = targetWidth;
    p.targetHeight = targetHeight;
    p.noFade = true;
    load(resourceId, target, p);
  }

  /**
   * Loads an image from a URI, showing a placeholder while loading and if the load fails.
   *
   * @param uri the image location
   * @param target the view that receives the image
   * @param placeholderResId drawable resource id of the placeholder, 0 for none
   */
  public void load(Uri uri, ImageView target, int placeholderResId) {
    load(uri, target, placeholderResId, null);
  }

  /**
   * Like {@link #load(Uri, ImageView, int)}. For {@code albumart} URIs that fail to load, the album
   * art is then read from the audio file's embedded picture, or from a {@code .<name>.art} sidecar
   * file next to it.
   *
   * @param uri the image location
   * @param target the view that receives the image
   * @param placeholderResId drawable resource id of the placeholder, 0 for none
   * @param fallbackFilePath audio file used for the embedded picture fallback, may be null to look
   *     one up by album id
   */
  public void load(Uri uri, ImageView target, int placeholderResId, String fallbackFilePath) {
    Params p = new Params();
    p.placeholderResId = placeholderResId;
    p.noFade = true;
    p.fallbackFilePath = fallbackFilePath;
    load(uri, target, p);
  }

  /**
   * Loads a drawable resource, showing a placeholder while loading and if the load fails.
   *
   * @param resourceId the drawable resource id
   * @param target the view that receives the image
   * @param placeholderResId drawable resource id of the placeholder, 0 for none
   */
  public void load(int resourceId, ImageView target, int placeholderResId) {
    Params p = new Params();
    p.placeholderResId = placeholderResId;
    p.noFade = true;
    load(resourceId, target, p);
  }

  /**
   * Loads an image from a URI at a requested size with a placeholder.
   *
   * @param uri the image location
   * @param target the view that receives the image
   * @param targetWidth the requested width in pixels, 0 for the view's own size
   * @param targetHeight the requested height in pixels, 0 for the view's own size
   * @param placeholderResId drawable resource id of the placeholder, 0 for none
   */
  public void load(
      Uri uri, ImageView target, int targetWidth, int targetHeight, int placeholderResId) {
    Params p = new Params();
    p.targetWidth = targetWidth;
    p.targetHeight = targetHeight;
    p.placeholderResId = placeholderResId;
    p.noFade = true;
    load(uri, target, p);
  }

  /**
   * Loads a drawable resource at a requested size with a placeholder.
   *
   * @param resourceId the drawable resource id
   * @param target the view that receives the image
   * @param targetWidth the requested width in pixels, 0 for the view's own size
   * @param targetHeight the requested height in pixels, 0 for the view's own size
   * @param placeholderResId drawable resource id of the placeholder, 0 for none
   */
  public void load(
      int resourceId, ImageView target, int targetWidth, int targetHeight, int placeholderResId) {
    Params p = new Params();
    p.targetWidth = targetWidth;
    p.targetHeight = targetHeight;
    p.placeholderResId = placeholderResId;
    p.noFade = true;
    load(resourceId, target, p);
  }

  /**
   * Loads an image at a requested size and, if it fails, tries {@code retryUri} once.
   *
   * @param uri the first image to try
   * @param retryUri the image to try if the first fails, may be null for no retry
   * @param target the view that receives the image
   * @param targetWidth the requested width in pixels, 0 for the view's own size
   * @param targetHeight the requested height in pixels, 0 for the view's own size
   */
  public void load(Uri uri, Uri retryUri, ImageView target, int targetWidth, int targetHeight) {
    Params p = new Params();
    p.targetWidth = targetWidth;
    p.targetHeight = targetHeight;
    p.noFade = true;

    if (retryUri != null) {
      p.callback = new RetryCallback(this, retryUri, target, p);
    }

    load(uri, target, p);
  }

  /**
   * Loads a drawable resource with full control over the options. The request is queued on the
   * loader's background handler thread and the Coil request is then enqueued on the main thread.
   * Does nothing but show the placeholder if the loader is shut down, and skips a request identical
   * to the one already pending for the same view.
   *
   * @param resourceId the drawable resource id
   * @param target the view that receives the image; held weakly
   * @param p the options, must not be null
   */
  public void load(int resourceId, ImageView target, Params p) {
    load(resourceId, null, target, p);
  }

  /**
   * Loads an image from a URI with full control over the options. Same threading and de-duplication
   * as {@link #load(int, ImageView, Params)}.
   *
   * @param uri the image location
   * @param target the view that receives the image; held weakly
   * @param p the options, must not be null
   */
  public void load(Uri uri, ImageView target, Params p) {
    load(-1, uri, target, p);
  }

  private void load(int resourceId, Uri uri, ImageView target, Params p) {
    if (shutdown) {
      LOG.info("FWImageLoader is shutdown, skipping load request");
      if (target != null && p != null && p.placeholderResId != 0) {
        target.setImageResource(p.placeholderResId);
      }
      return;
    }
    if (coilImageLoader == null) {
      LOG.warn("Coil ImageLoader instance is null, cannot load image");
      if (target != null && p != null && p.placeholderResId != 0) {
        target.setImageResource(p.placeholderResId);
      }
      return;
    }
    String requestKey = requestKey(resourceId, uri, p);
    synchronized (pendingRequests) {
      String existing = pendingRequests.get(target);
      if (requestKey.equals(existing)) {
        return;
      }
      pendingRequests.put(target, requestKey);
      wantedImages.put(target, requestKey);
    }
    AsyncLoader asyncLoader =
        new AsyncLoader(resourceId, uri, Ref.weak(target), p, shutdown, Ref.weak(coilImageLoader));

    try {
      handler.post(asyncLoader);
    } catch (Throwable t) {
      LOG.error("Failed to post AsyncLoader to handler", t);
      // Try to run directly on current thread if handler is not available
      try {
        asyncLoader.run();
      } catch (Throwable fallbackError) {
        LOG.error("Failed to run AsyncLoader directly", fallbackError);
      }
    }
  }

  /**
   * Drops what a view was asked to show, loading or still to be found, for a caller that puts its
   * own image or none on it. Without this the older image could replace it.
   *
   * @param target the view; call on the main thread
   */
  public static void cancel(ImageView target) {
    synchronized (pendingRequests) {
      pendingRequests.remove(target);
      wantedImages.remove(target);
    }
    CoilUtils.dispose(target);
  }

  /** Songs MediaStore doesn't know share one album URI; the file their cover is in differs. */
  private static String requestKey(int resourceId, Uri uri, Params p) {
    final String key = uri != null ? uri.toString() : String.valueOf(resourceId);
    return p.fallbackFilePath != null ? key + '\n' + p.fallbackFilePath : key;
  }

  /** Ends a request, unless the view is loading a newer one by now. */
  private static void finished(ImageView target, String requestKey) {
    synchronized (pendingRequests) {
      pendingRequests.remove(target, requestKey);
    }
  }

  private static boolean isStillWanted(ImageView target, String requestKey) {
    synchronized (pendingRequests) {
      return requestKey.equals(wantedImages.get(target));
    }
  }

  private static class AsyncLoader implements Runnable {

    private final int resourceId;
    private final Uri uri;
    private final WeakReference<ImageView> targetRef;
    private final Params p;
    private final boolean shutdown;
    private final WeakReference<coil3.ImageLoader> coilImageLoader;

    AsyncLoader(
        int resourceId,
        Uri uri,
        WeakReference<ImageView> targetRef,
        Params p,
        boolean shutdown,
        WeakReference<coil3.ImageLoader> coilImageLoaderRef) {
      this.resourceId = resourceId;
      this.uri = uri;
      this.targetRef = targetRef;
      this.p = p;
      this.shutdown = shutdown;
      this.coilImageLoader = coilImageLoaderRef;
    }

    @Override
    public void run() {
      if (shutdown) {
        return;
      }
      if (!Ref.alive(coilImageLoader)) {
        LOG.info(
            "AsyncLoader.run() main thread update cancelled, coilImageLoader target reference lost.");
        return;
      }
      if (!Ref.alive(targetRef)) {
        LOG.warn("AsyncLoader.run() aborted: Target ImageView reference lost");
        return;
      }
      if (p == null) {
        throw new IllegalArgumentException("Params to load image can't be null");
      }
      if (p.callback != null
          && !(p.callback instanceof RetryCallback)
          && // don't ask this recursively
          Debug.hasContext(p.callback)) {
        throw new RuntimeException("Possible context leak");
      }
      if (p.filter != null && Debug.hasContext(p.filter)) {
        throw new RuntimeException("Possible context leak");
      }

      SystemUtils.postToUIThread(
          () -> {
            try {
              if (!Ref.alive(targetRef)) {
                LOG.info(
                    "FWImageLoader.load() main thread update cancelled, ImageView target reference lost.");
                return;
              }

              ImageView target = targetRef.get();
              if (!isStillWanted(target, requestKey(resourceId, uri, p))) {
                return; // a newer request, or cancel(), came first
              }
              Context context = target.getContext();

              // Build Coil request
              ImageRequest.Builder requestBuilder = new ImageRequest.Builder(context);

              if (uri != null) {
                LOG.info("FWImageLoader loading image from URI: " + uri);
                requestBuilder.data(uri);
              } else if (resourceId != -1) {
                LOG.info("FWImageLoader loading image from resource ID: " + resourceId);
                requestBuilder.data(resourceId);
              } else {
                throw new IllegalArgumentException(
                    "resourceId == -1 and uri == null, check your logic");
              }

              // Set target ImageView using ImageViewTarget
              if (p.placeholderResId != 0) {
                target.setImageResource(p.placeholderResId);
                requestBuilder.target(
                    new ImageViewTarget(target) {
                      @Override
                      public void onError(@org.jetbrains.annotations.NotNull coil3.Image error) {
                        if (p.placeholderResId != 0) {
                          target.setImageResource(p.placeholderResId);
                        } else {
                          super.onError(error);
                        }
                      }
                    });
              } else {
                requestBuilder.target(new ImageViewTarget(target));
              }

              if (p.targetWidth != 0 && p.targetHeight != 0) {
                requestBuilder.size(p.targetWidth, p.targetHeight);
              }

              if (p.noCache) {
                requestBuilder.memoryCachePolicy(CachePolicy.DISABLED);
                requestBuilder.diskCachePolicy(CachePolicy.DISABLED);
              }

              // Add listener for logging and callbacks
              final Callback callback = p.callback;
              requestBuilder.listener(
                  new coil3.request.ImageRequest.Listener() {
                    @Override
                    public void onStart(@org.jetbrains.annotations.NotNull ImageRequest request) {
                      LOG.info("FWImageLoader: Image load started");
                    }

                    @Override
                    public void onSuccess(
                        @org.jetbrains.annotations.NotNull ImageRequest request,
                        @org.jetbrains.annotations.NotNull SuccessResult result) {
                      LOG.info("FWImageLoader: Image loaded successfully");
                      finished(target, requestKey(resourceId, uri, p));
                      if (callback != null) {
                        callback.onSuccess();
                      }
                    }

                    @Override
                    public void onError(
                        @org.jetbrains.annotations.NotNull ImageRequest request,
                        @org.jetbrains.annotations.NotNull ErrorResult result) {
                      LOG.warn(
                          "FWImageLoader: Image load failed: "
                              + result.getThrowable().getMessage());
                      finished(target, requestKey(resourceId, uri, p));
                      final boolean wanted = isStillWanted(target, requestKey(resourceId, uri, p));
                      if (wanted && uri != null && uri.toString().contains("albumart")) {
                        loadAlbumArtFallback(
                            target, uri, p.fallbackFilePath, requestKey(resourceId, uri, p));
                      }
                      if (callback != null && (wanted || !(callback instanceof RetryCallback))) {
                        callback.onError(result.getThrowable());
                      }
                    }

                    @Override
                    public void onCancel(@org.jetbrains.annotations.NotNull ImageRequest request) {
                      LOG.info("FWImageLoader: Image load cancelled");
                    }
                  });

              // Execute request
              ImageRequest request = requestBuilder.build();
              LOG.info("FWImageLoader enqueueing Coil request");
              coilImageLoader.get().enqueue(request);
              LOG.info("FWImageLoader request enqueued successfully");

            } catch (Throwable t) {
              if (BuildConfig.DEBUG) {
                LOG.error(
                    "FWImageLoader::AsyncLoader::run() error posting to main looper in DEBUG mode",
                    t);
                throw t;
              }
              LOG.error(
                  "FWImageLoader::AsyncLoader::run() error posted caught posting to main looper: "
                      + t.getMessage(),
                  t);
            }
          });
    }
  }

  private static void loadAlbumArtFallback(
      ImageView target, Uri albumArtUri, String fallbackFilePath, String requestKey) {
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          try {
            Bitmap bitmap = null;
            Context context = target.getContext();
            String filePath = fallbackFilePath;
            if (filePath == null && albumArtUri != null) {
              long albumId = ContentUris.parseId(albumArtUri);
              filePath = findAnyAudioFilePathForAlbum(context, albumId);
            }
            android.media.MediaMetadataRetriever mmr = new android.media.MediaMetadataRetriever();
            try {
              if (filePath != null) {
                try {
                  mmr.setDataSource(filePath);
                } catch (Exception e) {
                  android.content.ContentResolver cr = context.getContentResolver();
                  android.database.Cursor cursor =
                      cr.query(
                          android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                          new String[] {android.provider.MediaStore.Audio.Media._ID},
                          android.provider.MediaStore.Audio.Media.ALBUM_ID + "=?",
                          new String[] {String.valueOf(ContentUris.parseId(albumArtUri))},
                          "LIMIT 1");
                  if (cursor != null) {
                    try {
                      if (cursor.moveToFirst()) {
                        long audioId = cursor.getLong(0);
                        Uri audioUri =
                            ContentUris.withAppendedId(
                                android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                audioId);
                        mmr.setDataSource(context, audioUri);
                      }
                    } finally {
                      cursor.close();
                    }
                  }
                }
                byte[] embeddedPic = mmr.getEmbeddedPicture();
                if (embeddedPic != null) {
                  bitmap = BitmapFactory.decodeByteArray(embeddedPic, 0, embeddedPic.length);
                }
              }
            } finally {
              mmr.release();
            }
            if (bitmap == null && filePath != null) {
              File sidecar =
                  new File(
                      new File(filePath).getParent(), "." + new File(filePath).getName() + ".art");
              if (sidecar.exists()) {
                bitmap = BitmapFactory.decodeFile(sidecar.getAbsolutePath());
              }
            }
            if (bitmap != null) {
              final Bitmap finalBitmap = bitmap;
              SystemUtils.postToUIThread(
                  () -> {
                    if (isStillWanted(target, requestKey)) {
                      target.setImageBitmap(finalBitmap);
                    }
                  });
            }
          } catch (Throwable t) {
            LOG.warn("loadAlbumArtFallback() failed: " + t.getMessage());
          }
        });
  }

  private static String findAnyAudioFilePathForAlbum(Context context, long albumId) {
    if (albumId < 0) return null;
    try {
      android.database.Cursor cursor =
          context
              .getContentResolver()
              .query(
                  android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                  new String[] {android.provider.MediaStore.Audio.Media.DATA},
                  android.provider.MediaStore.Audio.Media.ALBUM_ID + "=?",
                  new String[] {String.valueOf(albumId)},
                  null);
      if (cursor != null) {
        try {
          if (cursor.moveToFirst()) {
            return cursor.getString(0);
          }
        } finally {
          cursor.close();
        }
      }
    } catch (Throwable t) {
      LOG.warn("findAnyAudioFilePathForAlbum() failed: " + t.getMessage());
    }
    return null;
  }

  /**
   * Synchronous bitmap loading, which Coil 3 does not support from Java. Deprecated in practice:
   * always logs a warning.
   *
   * @param uri the image location, only logged
   * @return always null
   */
  public Bitmap get(Uri uri) {
    if (shutdown || coilImageLoader == null) {
      LOG.info(
          "FWImageLoader is shutdown or coilImageLoader is null, returning null for get() request");
      return null;
    }

    // NOTE: Coil 3.x execute() is a suspend function and cannot be called synchronously from Java.
    // This method is deprecated and should not be used. Use the async load() methods instead.
    // For now, we return null and log a warning.
    LOG.warn(
        "Synchronous bitmap loading (get()) is not supported with Coil 3.x. Use async load() methods instead. URI: "
            + uri);
    return null;
  }

  /** Frees the memory cache only: no disk I/O, so it is safe on the main thread. */
  public void clearMemoryCache() {
    if (coilImageLoader != null) {
      try {
        MemoryCache memoryCache = coilImageLoader.getMemoryCache();
        if (memoryCache != null) {
          memoryCache.clear();
        }
      } catch (RuntimeException e) {
        LOG.error("Error while clearing Coil memory cache", e);
      }
    }
  }

  /**
   * The app went to the background: frees the memory cache, so the process holds less while it can
   * be killed, and keeps the disk cache. The disk cache is what spares re-downloading artwork on
   * the next visit; its size is already bounded (2% of the storage, 5 to 50 MB, least recently used
   * evicted first). Clearing it here wiped it on every app switch (frostwire/frostwire#1389). Main
   * thread safe.
   */
  public static void onAppBackgrounded() {
    FWImageLoader loader = getInstanceIfExists();
    if (loader != null) {
      loader.clearMemoryCache();
    }
  }

  /** Clears the memory and disk caches. Disk I/O: never on the main thread. */
  public void clear() {
    if (coilImageLoader != null) {
      try {
        // Clear memory cache
        MemoryCache memoryCache = coilImageLoader.getMemoryCache();
        if (memoryCache != null) {
          memoryCache.clear();
        }
        // Clear disk cache
        DiskCache diskCache = coilImageLoader.getDiskCache();
        if (diskCache != null) {
          diskCache.clear();
        }
      } catch (Throwable t) {
        LOG.error("Error while clearing Coil cache", t);
      }
    }
  }

  /**
   * Shuts this loader down: marks it unusable, clears the singleton if it is this instance, empties
   * the memory and disk caches (disk I/O, so not for the main thread) and shuts down the Coil
   * loader. Calling it twice has no effect; a later {@link #getInstance(Context)} creates a new
   * loader.
   */
  public void shutdown() {
    synchronized (FWImageLoader.class) {
      if (shutdown) {
        LOG.info("FWImageLoader already shutdown, skipping");
        return;
      }
      LOG.info("FWImageLoader shutdown requested");
      shutdown = true;
      // Null out the singleton instance reference
      if (instance == this) {
        instance = null;
      }
    }
    // Outside the class lock: clearing the disk cache is disk I/O, and getInstance callers on the
    // main thread wait for that lock (frostwire/frostwire#1389).
    if (coilImageLoader != null) {
      try {
        LOG.info("Clearing Coil cache during shutdown");
        clear();
        LOG.info("Shutting down Coil ImageLoader");
        coilImageLoader.shutdown();
      } catch (Throwable t) {
        LOG.warn("Failed to clear/shutdown Coil ImageLoader during shutdown", t);
      }
    }
  }

  /**
   * Starts the loader's background thread (once) and creates the singleton on it at the front of
   * its queue, so app startup does not block on Coil initialization. Errors are logged; on failure
   * it tries to create the instance on the calling thread.
   *
   * @param mainApplication the application used as the context
   */
  public static void start(final MainApplication mainApplication) {
    try {
      if (!imageLoaderThread.isAlive()) {
        imageLoaderThread.start();
        handler = new Handler(imageLoaderThread.getLooper());
      }
      if (handler != null) {
        handler.postAtFrontOfQueue(() -> startImageLoaderBackground(mainApplication));
      } else {
        LOG.error("Handler is null after thread start, running directly");
        startImageLoaderBackground(mainApplication);
      }
    } catch (Throwable t) {
      LOG.error("Error starting FWImageLoader", t);
      // Try to initialize directly if thread approach fails
      try {
        startImageLoaderBackground(mainApplication);
      } catch (Throwable fallbackError) {
        LOG.error("Failed to start FWImageLoader with fallback", fallbackError);
      }
    }
  }

  private static void startImageLoaderBackground(MainApplication mainApplication) {
    try {
      if (instance == null || instance.shutdown) {
        LOG.info("Creating FWImageLoader instance in background thread");
        FWImageLoader.getInstance(mainApplication);
      } else {
        LOG.info("FWImageLoader instance already exists and is healthy");
      }
    } catch (Throwable t) {
      LOG.error("Error creating FWImageLoader instance in background", t);
    }
  }

  /**
   * Options of one image load. A plain mutable holder: set the public fields before passing it to a
   * {@code load} method.
   */
  @SuppressWarnings("WeakerAccess")
  public static final class Params {
    /**
     * Requested width in pixels; applied only together with a non-zero {@link #targetHeight}. 0
     * means the view's own size.
     */
    public int targetWidth = 0;

    /** Requested height in pixels; applied only together with a non-zero {@link #targetWidth}. */
    public int targetHeight = 0;

    /** Drawable resource id shown while loading and when the load fails, 0 for none. */
    public int placeholderResId = 0;

    /** Always false and not read by the current Coil based loader. */
    public final boolean fit = false;

    /** Not read by the current Coil based loader. */
    public boolean centerInside = false;

    /** Set by most convenience overloads, but not read by the current Coil based loader. */
    public boolean noFade = false;

    /** True to disable both the memory and the disk cache for this request. */
    public boolean noCache = false;

    /**
     * Optional bitmap filter. The current Coil based loader only checks it for leaked contexts and
     * does not apply it.
     */
    public Filter filter = null;

    /** Optional listener told when the Coil request succeeds or fails; may be null. */
    public Callback callback = null;

    /**
     * Audio file whose embedded cover is used when an {@code albumart} URI fails to load; may be
     * null.
     */
    public String fallbackFilePath = null;
  }

  /** Listener for the outcome of an image load. */
  public interface Callback {

    /** Called when the image was loaded and set on the view. */
    void onSuccess();

    /**
     * Called when loading failed.
     *
     * @param e the cause of the failure
     */
    void onError(Throwable e);
  }

  /**
   * Bitmap transformation hook of an image load. Declared for {@link Params#filter}; the current
   * Coil based loader does not apply it.
   */
  public interface Filter {

    /**
     * Transforms a loaded bitmap.
     *
     * @param source the loaded bitmap
     * @return the transformed bitmap
     */
    Bitmap filter(Bitmap source);

    /**
     * Returns a string that identifies the filter's settings, for use in a cache key.
     *
     * @return the filter parameters as text
     */
    String params();
  }

  /**
   * This class is necessary, because passing an anonymous inline class pin the ImageView target to
   * memory with a hard reference in the background thread pool, creating a potential memory leak.
   * Coil already creates a weak reference to the target while creating and submitting the callable
   * to the background.
   */
  private static final class RetryCallback implements Callback {

    // FWImageLoader is a singleton already
    private final WeakReference<FWImageLoader> loader;
    private final Uri uri;
    private final WeakReference<ImageView> target;
    private final Params params;

    RetryCallback(FWImageLoader loader, Uri uri, ImageView target, Params params) {
      this.loader = Ref.weak(loader);
      this.uri = uri;
      this.target = Ref.weak(target);
      this.params = params;
    }

    @Override
    public void onSuccess() {}

    @Override
    public void onError(Throwable e) {
      LOG.warn("RetryCallback.onError() attempting retry for URI: " + uri, e);
      if (Ref.alive(target) && Ref.alive(loader)) {
        try {
          params.callback = null; // once: this failing too would try it again, without end
          loader.get().load(uri, target.get(), params);
        } catch (Throwable retryError) {
          LOG.error("Failed to retry image loading for URI: " + uri, retryError);
        }
      } else {
        LOG.info("RetryCallback.onError() skipping retry due to dead references");
      }
    }
  }

  // Transformation wrapper removed for Picasso 3 migration

  private static OkHttpClient createHttpClient(Context context) {
    OkHttpClient.Builder b = new OkHttpClient.Builder();
    OkHttpClientWrapper.configNullSsl(b);
    return b.build();
  }

  // Cache configuration for Coil image loading

  private static final String IMAGE_CACHE = "image-cache";
  private static final int MIN_DISK_CACHE_SIZE = 5 * 1024 * 1024; // 5MB
  private static final int MAX_DISK_CACHE_SIZE = 50 * 1024 * 1024; // 50MB

  private static File createDefaultCacheDir(Context context) {
    File cache = SystemUtils.getCacheDir(context, IMAGE_CACHE);
    if (!cache.exists()) {
      //noinspection ResultOfMethodCallIgnored
      cache.mkdirs();
    }
    return cache;
  }

  private static long calculateDiskCacheSize(File dir) {
    long size = MIN_DISK_CACHE_SIZE;

    try {
      StatFs statFs = new StatFs(dir.getAbsolutePath());
      long blockCount = statFs.getBlockCountLong();
      long blockSize = statFs.getBlockSizeLong();
      long available = blockCount * blockSize;
      // Target 2% of the total space.
      size = available / 50;
    } catch (IllegalArgumentException | NoSuchMethodError ignored) {
    }

    // Bound inside min/max size for disk cache.
    return Math.max(Math.min(size, MAX_DISK_CACHE_SIZE), MIN_DISK_CACHE_SIZE);
  }
}
