/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Service;
import android.content.ContentResolver;
import android.content.Intent;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;
import androidx.datastore.core.DataStore;
import androidx.datastore.preferences.core.Preferences;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;
import com.frostwire.android.core.DataStoreManager;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The service's start-up, the work queued before its thread exists, and its shutdown. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class MusicPlaybackServiceLifecycleTest {

  private ApolloServiceFixture fixture;
  private MusicPlaybackService service;

  @Before
  public void setUp() throws Exception {
    fixture = ApolloServiceFixture.start();
    FakeMediaStore.install();
    service = fixture.service;
  }

  @After
  public void tearDown() throws Exception {
    fixture.stop();
  }

  private static void idle() {
    shadowOf(Looper.getMainLooper()).idle();
  }

  @Test
  public void workPostedBeforeThePlayerThreadExistsRunsOnceTheServiceIsInitialized()
      throws Exception {
    MusicPlaybackService.MusicPlayerHandler handler = MusicPlaybackService.getMusicPlayerHandler();
    ApolloServiceFixture.setPlayerHandler(null);
    AtomicInteger ran = new AtomicInteger();

    MusicPlaybackService.safePost(ran::incrementAndGet);
    MusicPlaybackService.safePost(null);
    idle();
    assertEquals("nothing runs without a thread", 0, ran.get());

    ApolloServiceFixture.setPlayerHandler(handler);
    service.handleCommandIntent(new Intent());
    idle();

    assertEquals(1, ran.get());
  }

  @Test
  public void onlyTheNewestSixtyFourWaitingTasksAreKept() throws Exception {
    MusicPlaybackService.MusicPlayerHandler handler = MusicPlaybackService.getMusicPlayerHandler();
    ApolloServiceFixture.setPlayerHandler(null);
    AtomicInteger ran = new AtomicInteger();

    for (int i = 0; i < 70; i++) {
      MusicPlaybackService.safePost(ran::incrementAndGet);
    }
    ApolloServiceFixture.setPlayerHandler(handler);
    service.handleCommandIntent(new Intent());
    idle();

    assertEquals(64, ran.get());
  }

  @Test
  public void workPostedWhileTheServiceIsNotRunningIsDropped() throws Exception {
    ApolloServiceFixture.noService();
    AtomicInteger ran = new AtomicInteger();

    MusicPlaybackService.safePost(ran::incrementAndGet);
    idle();

    assertEquals(0, ran.get());
  }

  @Test
  public void workPostedToARunningServiceRunsOnItsThread() {
    AtomicInteger ran = new AtomicInteger();

    MusicPlaybackService.safePost(ran::incrementAndGet);
    idle();

    assertEquals(1, ran.get());
  }

  @Test
  public void aStartDeliveredToTheServiceIsStickyUnlessItIsAShutdown() {
    assertEquals(
        Service.START_STICKY,
        service.onStartCommand(new Intent(MusicPlaybackService.SERVICECMD), 0, 1));
    assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 2));
    assertEquals(
        Service.START_NOT_STICKY,
        service.onStartCommand(new Intent(MusicPlaybackService.SHUTDOWN_ACTION), 0, 3));
  }

  @Test
  public void startingTheServiceMakesItAForegroundServiceAtOnce() {
    service.onStartCommand(new Intent(MusicPlaybackService.SERVICECMD), 0, 1);

    assertNotNull(
        "the system kills an app whose started service doesn't call startForeground()",
        shadowOf(service).getLastForegroundNotification());
  }

  @Test
  public void removingTheTaskWhileNothingPlaysStopsTheService() {
    service.handleCommandIntent(new Intent());
    idle();
    service.open(new long[] {1, 2}, 0);
    service.pause();
    idle();

    service.onTaskRemoved(new Intent());
    idle();

    assertTrue(shadowOf(service).isStoppedBySelf());
  }

  @Test
  public void aMusicScreenInTheForegroundLetsTheNotificationBePromoted() {
    service.handleCommandIntent(new Intent());
    idle();
    service.open(new long[] {1, 2}, 0);
    idle();
    Intent foreground = new Intent(MusicPlaybackService.FOREGROUND_STATE_CHANGED);
    foreground.putExtra(MusicPlaybackService.NOW_IN_FOREGROUND, true);
    service.handleCommandIntent(foreground);
    idle();
    MediaSession session = service.getSessions().get(0);

    service.onUpdateNotification(session, true);

    assertNotNull(shadowOf(service).getLastForegroundNotification());
  }

  @Test
  public void aBackgroundedAppStillUpdatesTheNotificationWithoutCrashing() {
    service.handleCommandIntent(new Intent());
    idle();
    service.open(new long[] {1, 2}, 0);
    idle();
    MediaSession session = service.getSessions().get(0);

    service.onUpdateNotification(session, true);
    service.onUpdateNotification(session, false);

    assertFalse(service.isMusicActivityInForeground());
  }

  @Test
  public void destroyingTheServiceReleasesItsPlayerAndForgetsTheInstance() {
    service.handleCommandIntent(new Intent());
    idle();
    service.open(new long[] {1, 2}, 0);
    idle();

    fixture.controller.destroy();

    assertNull(MusicPlaybackService.getInstance());
    assertFalse(MusicPlaybackService.instanceReady());
  }

  /** Its player and session would stay for good: nothing releases a destroyed service's (#1705). */
  @Test
  public void aCommandThatReachesADestroyedServiceMakesNoPlayer() throws Exception {
    fixture.controller.destroy();
    idle();

    service.handleCommandIntent(new Intent());
    idle();

    assertNull(playerOf(service));
    assertNull(service.mMediaSession);
  }

  /**
   * The player thread is still starting the service when the main thread destroys it (#1705): its
   * player and session are released, the main thread doesn't wait for that, and the saved queue
   * stays for the next start.
   */
  @Test
  public void aServiceDestroyedAnywhereInItsStartReleasesItsPlayerAndSession() throws Exception {
    DataStore<Preferences> store =
        DataStoreManager.dataStore(service, "lifecycle-test-" + UUID.randomUUID());
    HandlerThread playerThread = usePlayerThread();
    try {
      for (String step :
          List.of(
              "getCardId",
              "attachPlayer",
              "setUpMediaSession",
              "reloadQueue",
              "setRepeatMode",
              "enableShuffle",
              "updateNotification")) {
        String saved = MusicPlaybackService.encodeQueue(new long[] {4, 5, 6});
        DataStoreManager.putString(store, "queue", saved);
        DataStoreManager.putInt(store, "curpos", 2);
        DataStoreManager.putInt(store, "cardid", -1);
        DataStoreManager.putLong(store, "seekpos", 1_234);
        StartingService starting = startUpTo(step, store);

        starting.onDestroy();
        assertTrue(step + ": not started yet", starting.mayGoOn.getCount() > 0);
        assertNull(step + ": no session for a new controller", starting.onGetSession(null));
        starting.mayGoOn.countDown();
        finish(playerThread);

        assertReleased(step, starting);
        assertEquals(step, saved, DataStoreManager.getString(store, "queue", ""));
        assertEquals(step, 2, DataStoreManager.getInt(store, "curpos", -5));
        assertEquals(step, 1_234, DataStoreManager.getLong(store, "seekpos", -5));
      }
    } finally {
      playerThread.quitSafely();
    }
  }

  /**
   * The start ends while onDestroy() is under way, before it cancels what waits for the player
   * thread, which is busy: the release must not be cancelled with it.
   */
  @Test
  public void destroyingTheServiceDoesNotCancelItsRelease() throws Exception {
    HandlerThread playerThread = usePlayerThread();
    try {
      StartingService starting = startUpTo("updateNotification", null);
      CountDownLatch started = new CountDownLatch(1);
      CountDownLatch destroyed = new CountDownLatch(1);
      new Handler(playerThread.getLooper())
          .post(
              () -> {
                started.countDown();
                await(destroyed);
              });
      starting.whileDestroying =
          () -> {
            starting.mayGoOn.countDown();
            await(started);
          };

      starting.onDestroy();
      destroyed.countDown();
      finish(playerThread);

      assertReleased("destroyed", starting);
    } finally {
      playerThread.quitSafely();
    }
  }

  /** The next service comes and goes while the player thread is still busy with this one. */
  @Test
  public void destroyingTheNextServiceDoesNotCancelTheReleaseOfTheOneBefore() throws Exception {
    HandlerThread playerThread = usePlayerThread();
    try {
      StartingService first = startUpTo("updateNotification", null);
      first.onDestroy();
      StartingService second = Robolectric.buildService(StartingService.class).create().get();
      second.handleCommandIntent(new Intent());
      second.onDestroy();
      first.mayGoOn.countDown();
      finish(playerThread);

      assertReleased("first", first);
      assertNull(playerOf(second));
    } finally {
      playerThread.quitSafely();
    }
  }

  /** The old player still speaks after its service is destroyed, until it is released. */
  @Test
  public void aDestroyedServicesPlayerDoesNotChangeTheNextService() throws Exception {
    HandlerThread playerThread = usePlayerThread();
    try {
      StartingService old = Robolectric.buildService(StartingService.class).create().get();
      old.handleCommandIntent(new Intent());
      finish(playerThread);
      ExoPlayer oldPlayer = old.exoPlayer;
      CountDownLatch replaced = new CountDownLatch(1);
      new Handler(playerThread.getLooper())
          .post(
              () -> {
                await(replaced);
                oldPlayer.setShuffleModeEnabled(true);
                oldPlayer.setRepeatMode(Player.REPEAT_MODE_ALL);
                oldPlayer.setPlayWhenReady(true);
              });

      old.onDestroy();
      StartingService next = Robolectric.buildService(StartingService.class).create().get();
      assertSame(next, MusicPlaybackService.getInstance());
      int repeatMode = next.getRepeatMode();
      replaced.countDown();
      finish(playerThread);

      assertFalse("playing", next.isPlaying());
      assertFalse("shuffling", next.isShuffleEnabled());
      assertEquals(repeatMode, next.getRepeatMode());
      assertReleased("old", old);

      next.handleCommandIntent(new Intent());
      finish(playerThread);
      assertNotNull("the next one starts", next.mMediaSession);
      assertNotSame(oldPlayer, next.exoPlayer);
      assertFalse(isReleased(next.exoPlayer));
      assertFalse(next.isPlaying());
      next.onDestroy();
      finish(playerThread);
      assertReleased("next", next);
    } finally {
      playerThread.quitSafely();
    }
  }

  private static HandlerThread usePlayerThread() throws Exception {
    HandlerThread thread = new HandlerThread("test player");
    thread.start();
    ApolloServiceFixture.setPlayerHandler(
        new MusicPlaybackService.MusicPlayerHandler(thread.getLooper()));
    return thread;
  }

  /** A service whose start waits in {@code step} on the player thread. */
  private static StartingService startUpTo(String step, DataStore<Preferences> store) {
    StartingService starting = Robolectric.buildService(StartingService.class).create().get();
    starting.step = step;
    starting.store = store;
    starting.handleCommandIntent(new Intent());
    await(starting.inStep);
    return starting;
  }

  /** Waits until the player thread did all it had to; nothing the service does cancels this. */
  private static void finish(HandlerThread playerThread) {
    for (int i = 0; i < 3; i++) { // what it does may post more
      CountDownLatch done = new CountDownLatch(1);
      new Handler(playerThread.getLooper()).post(done::countDown);
      await(done);
      idle();
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      assertTrue(latch.await(20, TimeUnit.SECONDS));
    } catch (InterruptedException e) {
      throw new AssertionError(e);
    }
  }

  private static boolean isReleased(ExoPlayer player) {
    AtomicBoolean released = new AtomicBoolean();
    CountDownLatch asked = new CountDownLatch(1);
    new Handler(player.getApplicationLooper())
        .post(
            () -> {
              released.set(player.isReleased());
              asked.countDown();
            });
    await(asked);
    return released.get();
  }

  private static void assertReleased(String step, StartingService service) throws Exception {
    assertNotNull(step, service.exoPlayer);
    assertTrue(step + ": the player is released", isReleased(service.exoPlayer));
    assertNull(step, playerOf(service));
    assertNull(step, service.mMediaSession);
    ExoPlayer other = new ExoPlayer.Builder(service).build();
    try {
      // Media3 throws while a session with this id isn't released.
      new MediaSession.Builder(service, other).setId("FrostWireApollo").build().release();
    } catch (IllegalStateException e) {
      throw new AssertionError(step + ": the session is not released", e);
    } finally {
      other.release();
    }
  }

  /** Its start waits inside the method {@link #step}, where that first needs something. */
  public static class StartingService extends MusicPlaybackService {
    final CountDownLatch inStep = new CountDownLatch(1);
    final CountDownLatch mayGoOn = new CountDownLatch(1);
    volatile String step = "none";
    volatile DataStore<Preferences> store;
    volatile ExoPlayer exoPlayer;
    volatile Runnable whileDestroying;

    private void waitIfIn(String method) {
      if (step.equals(method) && inStep.getCount() > 0) {
        inStep.countDown();
        MusicPlaybackServiceLifecycleTest.await(mayGoOn);
      }
    }

    private void waitIfInStep() {
      if (inStep.getCount() > 0
          && Arrays.stream(Thread.currentThread().getStackTrace())
              .anyMatch(frame -> frame.getMethodName().equals(step))) {
        waitIfIn(step);
      }
    }

    @Override
    void attachPlayer(ExoPlayer player) {
      exoPlayer = player;
      try {
        Field field = MusicPlaybackService.class.getDeclaredField("serviceDataStore");
        field.setAccessible(true);
        field.set(this, store);
      } catch (ReflectiveOperationException e) {
        throw new AssertionError(e);
      }
      super.attachPlayer(player);
      waitIfIn("attachPlayer");
    }

    @Override
    public void sendBroadcast(Intent intent) {
      if (whileDestroying != null) { // onDestroy() closes the audio effects with one
        Runnable task = whileDestroying;
        whileDestroying = null;
        task.run();
      }
      super.sendBroadcast(intent);
    }

    @Override
    public String getPackageName() {
      waitIfInStep();
      return super.getPackageName();
    }

    @Override
    public ContentResolver getContentResolver() {
      waitIfInStep();
      return super.getContentResolver();
    }

    @Override
    public void setRepeatMode(int repeatMode) {
      waitIfIn("setRepeatMode");
      super.setRepeatMode(repeatMode);
    }

    @Override
    public void enableShuffle(boolean on) {
      waitIfIn("enableShuffle");
      super.enableShuffle(on);
    }

    @Override
    public void updateNotification() {
      waitIfIn("updateNotification");
      super.updateNotification();
    }
  }

  private static Object playerOf(MusicPlaybackService service) throws Exception {
    Field player = MusicPlaybackService.class.getDeclaredField("mPlayer");
    player.setAccessible(true);
    return player.get(service);
  }

  @Test
  public void theHandlerFadesTheVolumeDownAndUpWithinItsLimits() {
    MusicPlaybackService.MusicPlayerHandler handler = MusicPlaybackService.getMusicPlayerHandler();
    service.handleCommandIntent(new Intent());
    idle();

    for (int i = 0; i < 40; i++) {
      handler.handleMessage(Message.obtain(handler, 6)); // FADE_DOWN
    }
    handler.removeMessages(6); // the fade re-posts itself until it is done
    idle();
    assertEquals("it fades down only to a fifth", 0.2f, currentVolume(), 0.001f);

    for (int i = 0; i < 100; i++) {
      handler.handleMessage(Message.obtain(handler, 7)); // FADE_UP
    }
    handler.removeMessages(7);
    idle();
    assertEquals("and back up to full", 1f, currentVolume(), 0.001f);

    handler.handleMessage(Message.obtain(handler, 4)); // SERVER_DIED with nothing wrong
    handler.handleMessage(Message.obtain(handler, 99));
    idle();
    assertEquals(1f, currentVolume(), 0.001f);
  }

  private float currentVolume() {
    // The service's own player, attached by its first command.
    return servicePlayer().getVolume();
  }

  private androidx.media3.exoplayer.ExoPlayer servicePlayer() {
    return (androidx.media3.exoplayer.ExoPlayer)
        ((SessionPlayer) service.getSessions().get(0).getPlayer()).getWrappedPlayer();
  }
}
