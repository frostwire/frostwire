/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.android.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The version lookup runs on its own thread; every way the native library can fail must still
 * answer the callback, or the About screen waits forever.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class TellurideCourierYtDlpVersionTest {

  @After
  public void restoreTheNativeBackendAndForgetTheVersion() {
    TellurideCourier.setBackend(null);
    TellurideCourier.forgetCachedVersion();
  }

  private interface Version {
    String get();
  }

  private static TellurideCourier.Backend backendAnswering(Version version) {
    return new TellurideCourier.Backend() {
      @Override
      public String queryVideo(String url) {
        return null;
      }

      @Override
      public String queryPlaylist(String url) {
        return null;
      }

      @Override
      public String version() {
        return version.get();
      }
    };
  }

  /** Asks for the version and waits for the one answer. */
  private static List<String> ask() throws Exception {
    List<String> answers = new CopyOnWriteArrayList<>();
    CountDownLatch answered = new CountDownLatch(1);
    TellurideCourier.ytDlpVersion(
        version -> {
          answers.add(version);
          answered.countDown();
        });
    assertTrue("the callback was never called", answered.await(10, TimeUnit.SECONDS));
    return answers;
  }

  @Test
  public void theVersionComesFromTheNativeLibraryAndIsCached() throws Exception {
    int[] asked = {0};
    TellurideCourier.setBackend(
        backendAnswering(
            () -> {
              asked[0]++;
              return "telluride-rs 49.0.0 (build 49)";
            }));

    assertEquals(List.of("telluride-rs 49.0.0 (build 49)"), ask());
    assertEquals("telluride-rs 49.0.0 (build 49)", TellurideCourier.getCachedYtDlpVersion());
    assertEquals(List.of("telluride-rs 49.0.0 (build 49)"), ask());
    assertEquals("the second answer came from the cache", 1, asked[0]);
  }

  @Test
  public void aCachedVersionIsAnsweredRightAway() {
    TellurideCourier.setBackend(backendAnswering(() -> "49"));
    CountDownLatch warm = new CountDownLatch(1);
    TellurideCourier.ytDlpVersion(v -> warm.countDown());
    try {
      assertTrue(warm.await(10, TimeUnit.SECONDS));
    } catch (InterruptedException e) {
      throw new AssertionError(e);
    }
    List<String> answers = new CopyOnWriteArrayList<>();
    TellurideCourier.ytDlpVersion(answers::add);
    assertEquals("answered on the calling thread, before this returns", List.of("49"), answers);
  }

  @Test
  public void everyNativeFailureAnswersUnavailableAndCachesNothing() throws Exception {
    TellurideCourier.setBackend(
        backendAnswering(
            () -> {
              throw new UnsatisfiedLinkError("libtelluride_jni.so");
            }));
    assertEquals("library cannot load", List.of("<unavailable>"), ask());

    TellurideCourier.setBackend(
        backendAnswering(
            () -> {
              throw new IllegalStateException("native crash");
            }));
    assertEquals("native call throws", List.of("<unavailable>"), ask());

    TellurideCourier.setBackend(backendAnswering(() -> null));
    assertEquals("null version", List.of("<unavailable>"), ask());

    assertNull(TellurideCourier.getCachedYtDlpVersion());
  }
}
