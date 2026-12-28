/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import android.view.ViewGroup;
import android.widget.ImageView;
import androidx.test.core.app.ApplicationProvider;
import com.andrew.apollo.cache.ImageFetcher;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

/**
 * FWImageLoader over a real Coil loader. Coil's own decoding doesn't run to completion under
 * Robolectric, so these tests check what FWImageLoader itself does: the instance lifecycle, the
 * guards, and the request it prepares on the UI thread (the placeholder goes in first). Its own SDK
 * level keeps it away from tests that start the loader's static background handler, whose looper
 * Robolectric quits after each test (a post to it is then silently dropped).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 31, application = Application.class)
public class FWImageLoaderLoadTest {

  @Rule public TemporaryFolder folder = new TemporaryFolder();

  private final Context context = ApplicationProvider.getApplicationContext();
  private FWImageLoader loader;
  private ImageView target;

  @Before
  public void setUp() {
    loader = FWImageLoader.getInstance(context);
    target = new ImageView(context);
  }

  @After
  public void tearDown() {
    loader.shutdown();
  }

  /**
   * Idles the main looper until the condition holds. When another test started the loader's
   * background handler the request reaches the UI thread a moment later, hence the wait.
   */
  private static boolean awaitMain(java.util.function.BooleanSupplier condition)
      throws InterruptedException {
    long deadline = System.nanoTime() + 10_000_000_000L;
    while (System.nanoTime() < deadline) {
      ShadowLooper.idleMainLooper();
      if (condition.getAsBoolean()) {
        return true;
      }
      Thread.sleep(5);
    }
    return condition.getAsBoolean();
  }

  /** A filter that pins a Context, which the loader refuses (it would leak the Activity). */
  private static final class LeakyFilter implements FWImageLoader.Filter {
    final Context leaked;

    LeakyFilter(Context leaked) {
      this.leaked = leaked;
    }

    @Override
    public Bitmap filter(Bitmap source) {
      return source;
    }

    @Override
    public String params() {
      return "leaky";
    }
  }

  private static final class LeakyCallback implements FWImageLoader.Callback {
    final Context leaked;

    LeakyCallback(Context leaked) {
      this.leaked = leaked;
    }

    @Override
    public void onSuccess() {}

    @Override
    public void onError(Throwable e) {}
  }

  @Test
  public void aLoadShowsThePlaceholderBeforeTheImageArrives() throws Exception {
    FWImageLoader.Params p = new FWImageLoader.Params();
    p.placeholderResId = android.R.drawable.ic_menu_gallery;
    p.targetWidth = 4;
    p.targetHeight = 4;
    p.noCache = true;
    loader.load(Uri.fromFile(new File(folder.getRoot(), "a.png")), target, p);
    assertTrue(awaitMain(() -> target.getDrawable() != null));
  }

  @Test
  public void everyLoadOverloadPreparesItsRequest() throws Exception {
    Uri uri = Uri.fromFile(new File(folder.getRoot(), "b.png"));
    int placeholder = android.R.drawable.ic_menu_gallery;
    ImageView[] views = new ImageView[6];
    for (int i = 0; i < views.length; i++) {
      views[i] = new ImageView(context);
    }
    loader.load(uri, views[0], 8, 8, placeholder);
    loader.load(placeholder, views[1], 8, 8, placeholder);
    loader.load(placeholder, views[2], placeholder);
    loader.load(uri, views[3], placeholder);
    loader.load(uri, views[4], 8, 8);
    loader.load(placeholder, views[5], 8, 8);
    loader.load(uri, new ImageView(context));
    loader.load(placeholder, new ImageView(context));
    loader.load(uri, uri, new ImageView(context), 8, 8);
    for (int i = 0; i < 4; i++) {
      final ImageView view = views[i];
      assertTrue("placeholder " + i, awaitMain(() -> view.getDrawable() != null));
    }
  }

  @Test
  public void aRetryUriMakesTheLoaderWatchTheFirstLoadForFailure() throws Exception {
    ImageView view = new ImageView(context);
    Uri primary = Uri.fromFile(new File(folder.getRoot(), "primary.png"));
    Uri retry = Uri.fromFile(new File(folder.getRoot(), "retry.png"));
    loader.load(primary, retry, null, view, true, android.R.drawable.ic_menu_gallery);
    assertTrue(awaitMain(() -> view.getDrawable() != null));
  }

  /** No album or artist has a cover here; every one asked for is written down. */
  public static final class NoCovers extends ContentProvider {
    static final List<String> asked = new CopyOnWriteArrayList<>();
    static volatile CountDownLatch answer = new CountDownLatch(0);

    @Override
    public boolean onCreate() {
      return true;
    }

    @Override
    public AssetFileDescriptor openTypedAssetFile(
        Uri uri, String type, Bundle options, CancellationSignal signal)
        throws FileNotFoundException {
      return openAssetFile(uri, "r");
    }

    @Override
    public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
      asked.add(uri.getLastPathSegment());
      await(answer);
      throw new FileNotFoundException(uri.toString());
    }

    @Override
    public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) {
      return null;
    }

    @Override
    public String getType(Uri uri) {
      return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
      return null;
    }

    @Override
    public int delete(Uri uri, String where, String[] args) {
      return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String where, String[] args) {
      return 0;
    }
  }

  private void noCovers() {
    // Coil loads nothing into a view without a size or a window.
    Robolectric.buildActivity(Activity.class)
        .setup()
        .get()
        .setContentView(target, new ViewGroup.LayoutParams(8, 8));
    NoCovers.asked.clear();
    NoCovers.answer = new CountDownLatch(0);
    Robolectric.setupContentProvider(NoCovers.class, MediaStore.AUTHORITY);
  }

  /** A song without a cover in MediaStore, and with one in a file next to it. */
  private String songWithCoverFile(String name) throws Exception {
    Bitmap cover = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
    try (FileOutputStream out =
        new FileOutputStream(new File(folder.getRoot(), "." + name + ".art"))) {
      cover.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    return new File(folder.getRoot(), name).getPath();
  }

  private boolean showsCoverFile() {
    return target.getDrawable() instanceof BitmapDrawable
        && String.valueOf(
                shadowOf(((BitmapDrawable) target.getDrawable()).getBitmap()).getCreatedFromPath())
            .endsWith(".art");
  }

  /** Keeps the thread that looks for fallback covers busy until the latch opens. */
  private static CountDownLatch holdFallbacks() {
    CountDownLatch hold = new CountDownLatch(1);
    SystemUtils.postToHandler(SystemUtils.HandlerThreadName.MISC, () -> await(hold));
    return hold;
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(20, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void awaitFallbacks() throws Exception {
    CountDownLatch done = new CountDownLatch(1);
    SystemUtils.postToHandler(SystemUtils.HandlerThreadName.MISC, done::countDown);
    assertTrue(done.await(20, TimeUnit.SECONDS));
    ShadowLooper.idleMainLooper();
  }

  private boolean failed(String album) throws Exception {
    return awaitMain(() -> NoCovers.asked.contains(album)) && awaitMain(() -> !isPending(target));
  }

  private static boolean isPending(ImageView view) {
    try {
      Field field = FWImageLoader.class.getDeclaredField("pendingRequests");
      field.setAccessible(true);
      Map<?, ?> pending = (Map<?, ?>) field.get(null);
      synchronized (pending) {
        return pending.containsKey(view);
      }
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(e);
    }
  }

  /** Coil waits for a view to be on screen, and tells nobody when that never happens. */
  @Test
  public void aViewThatNeverGetsOnScreenIsNotKept() throws Exception {
    noCovers();
    WeakReference<ImageView> view = new WeakReference<>(new ImageView(context));

    loader.load(FWImageLoader.getAlbumArtUri(1), view.get(), 0, null);

    assertTrue("the static map keeps the view", isCollected(view));
  }

  /** The screen closes while a cover still loads. */
  @Test
  public void aClosedScreenIsNotKeptByTheImageItWasLoading() throws Exception {
    noCovers();
    NoCovers.answer = new CountDownLatch(1);
    WeakReference<Activity> screen;
    try {
      screen = new WeakReference<>(screenLoadingAnImage());
    } finally {
      NoCovers.answer.countDown();
    }

    assertTrue("the static map keeps the screen", isCollected(screen));
  }

  private Activity screenLoadingAnImage() throws Exception {
    ActivityController<Activity> screen = Robolectric.buildActivity(Activity.class).setup();
    ImageView view = new ImageView(screen.get());
    screen.get().setContentView(view, new ViewGroup.LayoutParams(8, 8));
    loader.load(FWImageLoader.getAlbumArtUri(1), view, 0, null);
    assertTrue(awaitMain(() -> NoCovers.asked.contains("1")));
    screen.pause().stop().destroy();
    ShadowLooper.idleMainLooper();
    return screen.get();
  }

  private static boolean isCollected(WeakReference<?> object) throws Exception {
    for (int i = 0; i < 50 && object.get() != null; i++) {
      ShadowLooper.idleMainLooper();
      System.gc();
      Thread.sleep(20);
    }
    return object.get() == null;
  }

  /** Coil starts the request again itself, so the loader needn't when it is asked again. */
  @Test
  public void aViewTakenOffTheScreenGetsItsImageWhenItIsBack() throws Exception {
    noCovers();
    NoCovers.answer = new CountDownLatch(1);
    ViewGroup parent = (ViewGroup) target.getParent();
    try {
      loader.load(FWImageLoader.getAlbumArtUri(1), target, 0, null);
      assertTrue(awaitMain(() -> NoCovers.asked.contains("1")));
      parent.removeView(target);
      ShadowLooper.idleMainLooper();
      loader.load(FWImageLoader.getAlbumArtUri(1), target, 0, null);
      ShadowLooper.idleMainLooper();
      assertEquals(List.of("1"), NoCovers.asked);
    } finally {
      NoCovers.answer.countDown();
    }

    parent.addView(target);

    assertTrue(awaitMain(() -> NoCovers.asked.size() == 2));
    assertTrue(awaitMain(() -> !isPending(target)));
  }

  /** What an older image leaves behind when it fails is not the newer one's to lose. */
  @Test
  public void anOlderImageThatFailsDoesNotMakeTheNewerOneLoadTwice() throws Exception {
    noCovers();
    CountDownLatch first = new CountDownLatch(1);
    CountDownLatch second = new CountDownLatch(1);
    try {
      NoCovers.answer = first;
      loader.load(FWImageLoader.getAlbumArtUri(1), target, 0, null);
      assertTrue(awaitMain(() -> NoCovers.asked.contains("1")));
      NoCovers.answer = second;
      first.countDown();
      Thread.sleep(300); // the failure waits for the main thread
      loader.load(FWImageLoader.getAlbumArtUri(2), target, 0, null);
      assertTrue(awaitMain(() -> NoCovers.asked.contains("2")));
      loader.load(FWImageLoader.getAlbumArtUri(2), target, 0, null);
      for (int i = 0; i < 20; i++) {
        ShadowLooper.idleMainLooper();
        Thread.sleep(10);
      }
      assertEquals(List.of("1", "2"), NoCovers.asked);
    } finally {
      first.countDown();
      second.countDown();
    }
  }

  @Test
  public void anAlbumWithoutACoverShowsTheOneNextToItsSong() throws Exception {
    noCovers();
    int placeholder = android.R.drawable.ic_menu_gallery;
    String song = songWithCoverFile("one.mp3");

    loader.load(FWImageLoader.getAlbumArtUri(1), target, placeholder, song);
    assertTrue(failed("1"));
    awaitFallbacks();

    assertTrue(showsCoverFile());
  }

  /** GitHub #1754: a fallback cover that was found late went on the row's next song. */
  @Test
  public void aCoverFoundLateDoesNotGoOnTheSongTheRowShowsNow() throws Exception {
    noCovers();
    int placeholder = android.R.drawable.ic_menu_gallery;
    String song = songWithCoverFile("one.mp3");
    CountDownLatch hold = holdFallbacks();

    try {
      loader.load(FWImageLoader.getAlbumArtUri(1), target, placeholder, song);
      assertTrue(failed("1"));
      loader.load(FWImageLoader.getAlbumArtUri(2), target, placeholder, "/no/such/song.mp3");
      assertTrue(failed("2"));
    } finally {
      hold.countDown();
    }
    awaitFallbacks();

    assertFalse("album 1's cover on album 2", showsCoverFile());
  }

  /** The row now shows a song without an artist, or none: it gets no picture from the loader. */
  @Test
  public void aCoverFoundLateDoesNotGoOnARowWithoutAPicture() throws Exception {
    noCovers();
    ImageFetcher fetcher = ImageFetcher.getInstance(context);
    String song = songWithCoverFile("one.mp3");
    List<Runnable> noPicture =
        List.of(
            () -> fetcher.loadArtistImage(null, target), () -> fetcher.loadCurrentArtwork(target));

    for (Runnable show : noPicture) {
      NoCovers.asked.clear();
      CountDownLatch hold = holdFallbacks();
      try {
        loader.load(
            FWImageLoader.getAlbumArtUri(1), target, android.R.drawable.ic_menu_gallery, song);
        assertTrue(failed("1"));
        show.run();
      } finally {
        hold.countDown();
      }
      awaitFallbacks();
      assertFalse(showsCoverFile());
    }
  }

  @Test
  public void aLoadThatHasNotStartedDoesNotReplaceTheRowsNoPicture() throws Exception {
    noCovers();

    loader.load(
        FWImageLoader.getAlbumArtUri(1),
        target,
        android.R.drawable.ic_menu_gallery,
        songWithCoverFile("one.mp3"));
    ImageFetcher.getInstance(context).loadArtistImage(null, target);
    for (int i = 0; i < 20; i++) {
      ShadowLooper.idleMainLooper();
      Thread.sleep(10);
    }

    assertEquals(List.of(), NoCovers.asked);
  }

  /** Songs MediaStore doesn't know all have the album -1: only their files tell them apart. */
  @Test
  public void aCoverFoundLateDoesNotGoOnAnotherSongWithoutAnAlbum() throws Exception {
    noCovers();
    int placeholder = android.R.drawable.ic_menu_gallery;
    String song = songWithCoverFile("one.mp3");
    CountDownLatch hold = holdFallbacks();

    try {
      loader.load(FWImageLoader.getAlbumArtUri(-1), target, placeholder, song);
      assertTrue(failed("-1"));
      loader.load(FWImageLoader.getAlbumArtUri(-1), target, placeholder, "/no/such/song.mp3");
      assertTrue(awaitMain(() -> !isPending(target)));
    } finally {
      hold.countDown();
    }
    awaitFallbacks();

    assertFalse(showsCoverFile());
  }

  /** The row went back to the first song: its cover is right again. */
  @Test
  public void aCoverFoundLateIsShownWhenTheRowShowsItsSongAgain() throws Exception {
    noCovers();
    int placeholder = android.R.drawable.ic_menu_gallery;
    String song = songWithCoverFile("one.mp3");
    CountDownLatch hold = holdFallbacks();

    try {
      loader.load(FWImageLoader.getAlbumArtUri(1), target, placeholder, song);
      assertTrue(failed("1"));
      loader.load(FWImageLoader.getAlbumArtUri(2), target, placeholder, "/no/such/song.mp3");
      loader.load(FWImageLoader.getAlbumArtUri(1), target, placeholder, song);
      assertTrue(awaitMain(() -> !isPending(target)));
    } finally {
      hold.countDown();
    }
    awaitFallbacks();

    assertTrue(showsCoverFile());
  }

  /** The first image fails after the view was asked for another one, which hasn't started yet. */
  @Test
  public void aSecondImageIsNotTriedForAViewThatWantsAnotherOneByNow() throws Exception {
    noCovers();
    int placeholder = android.R.drawable.ic_menu_gallery;
    NoCovers.answer = new CountDownLatch(1);
    try {
      loader.load(
          FWImageLoader.getArtistArtUri("Ann"),
          FWImageLoader.getAlbumArtUri(1),
          null,
          target,
          true,
          placeholder);
      assertTrue(awaitMain(() -> NoCovers.asked.contains("Ann")));
    } finally {
      NoCovers.answer.countDown();
    }
    Thread.sleep(300); // the failure waits for the main thread

    loader.load(FWImageLoader.getAlbumArtUri(2), target, placeholder, "/no/such/song.mp3");
    assertTrue(awaitMain(() -> NoCovers.asked.size() > 1));
    assertTrue(awaitMain(() -> !isPending(target)));

    assertEquals(List.of("Ann", "2"), NoCovers.asked);
  }

  @Test
  public void aSecondImageIsTriedOnceWhenTheFirstFails() throws Exception {
    noCovers();

    loader.load(
        FWImageLoader.getArtistArtUri("Ann"),
        FWImageLoader.getAlbumArtUri(1),
        null,
        target,
        true,
        android.R.drawable.ic_menu_gallery);

    assertTrue(awaitMain(() -> NoCovers.asked.contains("1")));
    for (int i = 0; i < 20; i++) {
      ShadowLooper.idleMainLooper();
      Thread.sleep(10);
    }
    assertEquals(List.of("Ann", "1"), NoCovers.asked);
  }

  @Test
  public void aLoadWithNeitherAUriNorAResourceFailsLoudlyInDebugBuilds() {
    FWImageLoader.Params p = new FWImageLoader.Params();
    loader.load(-1, target, p);
    assertThrows(IllegalArgumentException.class, () -> awaitMain(() -> false));
  }

  @Test
  public void aFilterThatPinsAContextIsRejected() {
    RuntimeException e =
        assertThrows(
            RuntimeException.class,
            () ->
                loader.load(
                    Uri.parse("file:///x.png"),
                    null,
                    new LeakyFilter(new android.content.ContextWrapper(context)),
                    target,
                    false));
    assertTrue(e.getMessage().contains("context leak"));
  }

  @Test
  public void aCallbackThatPinsAContextIsNeverRun() {
    FWImageLoader.Params p = new FWImageLoader.Params();
    p.placeholderResId = android.R.drawable.ic_menu_gallery;
    p.callback = new LeakyCallback(new android.content.ContextWrapper(context));
    loader.load(Uri.parse("file:///leak.png"), target, p);
    ShadowLooper.idleMainLooper();
    assertNull("the load was abandoned before touching the view", target.getDrawable());
  }

  @Test
  public void aShutDownLoaderOnlyShowsThePlaceholder() {
    loader.shutdown();
    loader.shutdown(); // a second shutdown is a no-op
    FWImageLoader.Params p = new FWImageLoader.Params();
    p.placeholderResId = android.R.drawable.ic_menu_gallery;
    loader.load(Uri.parse("file:///nope.png"), target, p);
    assertNotNull(target.getDrawable());
    ImageView other = new ImageView(context);
    loader.load(Uri.parse("file:///nope.png"), other, new FWImageLoader.Params());
    assertNull(other.getDrawable());
  }

  @Test
  public void getInstanceReplacesAShutDownLoader() {
    loader.shutdown();
    FWImageLoader fresh = FWImageLoader.getInstance(context);
    assertNotSame(loader, fresh);
    assertSame(fresh, FWImageLoader.getInstance(context));
    assertSame(fresh, FWImageLoader.getInstanceIfExists());
    loader = fresh;
  }

  @Test
  public void ensureHealthyInstanceRebuildsAMissingLoader() {
    loader.shutdown();
    assertNull(FWImageLoader.getInstanceIfExists());
    FWImageLoader.ensureHealthyInstance(context);
    assertNotNull(FWImageLoader.getInstanceIfExists());
    loader = FWImageLoader.getInstanceIfExists();
    FWImageLoader.ensureHealthyInstance(context);
    assertSame(loader, FWImageLoader.getInstanceIfExists());
  }

  @Test
  public void backgroundingTheAppKeepsTheLoaderAndClearsMemory() {
    FWImageLoader.onAppBackgrounded();
    assertSame(loader, FWImageLoader.getInstanceIfExists());
    loader.clearMemoryCache();
    loader.clear();
    assertNull(
        "synchronous bitmap reads are not supported", loader.get(Uri.parse("file:///a.png")));
  }

  @Test
  public void aShutDownLoaderHasNoSynchronousBitmapsEither() {
    loader.shutdown();
    assertNull(loader.get(Uri.parse("file:///a.png")));
  }

  @Test
  public void albumAndArtistArtUrisAreBuiltFromTheirIds() {
    Uri album = FWImageLoader.getAlbumArtUri(42);
    assertEquals("content://media/external/audio/albumart/42", album.toString());
    assertEquals(42, ContentUris.parseId(album));
    Uri artist = FWImageLoader.getArtistArtUri("Some Artist");
    assertEquals("Some Artist", artist.getLastPathSegment());
    assertTrue(artist.toString().startsWith("content://media/external/audio/artists/"));
  }
}
