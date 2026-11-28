/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.android.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.Application;
import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.frostwire.android.gui.services.Engine;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The yt-dlp version lookup runs on its own thread in production; it is called directly here on a
 * test thread because Mockito's static mocks are per thread. Every way the embedded Python can fail
 * must still answer the callback, or the About screen waits forever.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class TellurideCourierYtDlpVersionTest {

  @After
  public void forgetTheCachedVersion() throws Exception {
    cache(null);
  }

  private static void cache(String version) throws Exception {
    Field field = TellurideCourier.class.getDeclaredField("cachedYtDlpVersion");
    field.setAccessible(true);
    field.set(null, version);
  }

  private interface Body {
    void run(Python python, PyObject module, List<String> answers) throws Exception;
  }

  /** Runs the lookup with the given Python behaviour and returns every version it reported. */
  private static List<String> lookUp(
      boolean started, boolean startFails, boolean hasPython, Body arrange) throws Exception {
    Python python = mock(Python.class);
    PyObject module = mock(PyObject.class);
    List<String> answers = new ArrayList<>();
    AtomicReference<Throwable> failure = new AtomicReference<>();
    Thread worker =
        new Thread(
            () -> {
              try (MockedStatic<Python> py = Mockito.mockStatic(Python.class);
                  MockedStatic<Engine> engine = Mockito.mockStatic(Engine.class)) {
                py.when(Python::isStarted).thenReturn(started);
                if (startFails) {
                  engine.when(Engine::startPython).thenThrow(new IllegalStateException("no"));
                }
                engine.when(Engine::getPythonInstance).thenReturn(hasPython ? python : null);
                arrange.run(python, module, answers);
                Method lookup =
                    TellurideCourier.class.getDeclaredMethod(
                        "lookUpYtDlpVersion", TellurideCourier.OnYtDlpVersionCallback.class);
                lookup.setAccessible(true);
                lookup.invoke(null, (TellurideCourier.OnYtDlpVersionCallback) answers::add);
              } catch (Throwable t) {
                failure.set(t);
              }
            },
            "version-test-worker");
    worker.start();
    worker.join(30_000);
    if (worker.isAlive()) fail("worker did not finish");
    if (failure.get() != null) throw new AssertionError(failure.get());
    return answers;
  }

  // PyObject.toString() is native and cannot be stubbed, so the success path is left to the
  // device tests; every failure and cache path is covered here.
  @Test
  public void aVersionCachedWhileTheLookupWaitedItsTurnIsReusedWithoutAskingPython()
      throws Exception {
    cache("2026.01.01");
    List<String> answers = lookUp(true, false, true, (python, module, out) -> {});
    assertEquals(List.of("2026.01.01"), answers);
  }

  @Test
  public void aCachedVersionIsAnsweredRightAway() throws Exception {
    cache("2026.02.02");
    List<String> answers = new ArrayList<>();
    TellurideCourier.ytDlpVersion(answers::add);
    assertEquals(List.of("2026.02.02"), answers);
  }

  @Test
  public void everyPythonFailureAnswersUnavailableAndCachesNothing() throws Exception {
    assertEquals(
        "Python cannot start",
        List.of("<unavailable>"),
        lookUp(false, true, true, (python, module, out) -> {}));
    assertEquals(
        "no Python instance",
        List.of("<unavailable>"),
        lookUp(true, false, false, (python, module, out) -> {}));
    assertEquals(
        "module load fails",
        List.of("<unavailable>"),
        lookUp(
            true,
            false,
            true,
            (python, module, out) ->
                when(python.getModule("telluride")).thenThrow(new RuntimeException("no module"))));
    assertEquals(
        "module missing",
        List.of("<unavailable>"),
        lookUp(
            true,
            false,
            true,
            (python, module, out) -> when(python.getModule("telluride")).thenReturn(null)));
    assertEquals(
        "yt_dlp_version raises",
        List.of("<unavailable>"),
        lookUp(
            true,
            false,
            true,
            (python, module, out) -> {
              when(python.getModule("telluride")).thenReturn(module);
              when(module.callAttr("yt_dlp_version")).thenThrow(new RuntimeException("py"));
            }));
    assertEquals(
        "yt_dlp_version returns None",
        List.of("<unavailable>"),
        lookUp(
            true,
            false,
            true,
            (python, module, out) -> {
              when(python.getModule("telluride")).thenReturn(module);
              when(module.callAttr("yt_dlp_version")).thenReturn(null);
            }));
    assertNull(TellurideCourier.getCachedYtDlpVersion());
  }
}
