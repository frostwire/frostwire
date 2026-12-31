/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.telluride;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** A Telluride that hangs must not hold the search thread for ever. */
final class TellurideSearchPerformerTimeoutTest {

  private static final class Listener implements TellurideSearchPerformerListener {
    final CountDownLatch error = new CountDownLatch(1);
    final List<String> errors = Collections.synchronizedList(new ArrayList<>());

    @Override
    public void onTellurideBinaryNotFound(IllegalArgumentException e) {}

    @Override
    public void onTellurideJSONResult(
        long token, TellurideSearchPerformer.TellurideJSONResult result) {}

    @Override
    public void onError(long token, String errorMessage) {
      errors.add(errorMessage);
      error.countDown();
    }

    @Override
    public void onSearchResults(long token, List<TellurideSearchResult> results) {}
  }

  private static File script(File tmp) throws Exception {
    Assumptions.assumeTrue(
        new File("/bin/sh").canExecute() && !System.getProperty("os.name").startsWith("Windows"));
    File script = new File(tmp, "telluride.sh");
    Files.writeString(script.toPath(), "#!/bin/sh\nsleep 120 &\necho $$ $! > \"$0.pids\"\nwait\n");
    Assumptions.assumeTrue(script.setExecutable(true));
    return script;
  }

  @Test
  @Timeout(30)
  void stoppingReleasesTheSearchThreadAndKillsTellurideAndItsChild(@TempDir File tmp)
      throws Exception {
    File script = script(tmp);
    File pids = new File(tmp, "telluride.sh.pids");
    Listener listener = new Listener();
    TellurideSearchPerformer performer =
        new TellurideSearchPerformer(1, "http://example.test/v", listener, script);
    FutureTask<Void> search = new FutureTask<>(performer::perform, null);
    Thread worker = new Thread(search);
    worker.start();
    List<ProcessHandle> processes = new ArrayList<>();
    try {
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
      while (!pids.isFile() || Files.readString(pids.toPath()).isBlank()) {
        if (search.isDone()) {
          search.get();
        }
        assertTrue(System.nanoTime() < deadline, "Telluride did not start");
        Thread.sleep(50);
      }
      for (String pid : Files.readString(pids.toPath()).trim().split(" ")) {
        processes.add(ProcessHandle.of(Long.parseLong(pid)).orElseThrow());
      }
      assertEquals(2, processes.size());

      performer.stop();
      search.get(5, TimeUnit.SECONDS);
      for (ProcessHandle process : processes) {
        process.onExit().get(5, TimeUnit.SECONDS);
      }
      // The launcher can report empty output just after the process exits.
      assertFalse(listener.error.await(1, TimeUnit.SECONDS), listener.errors::toString);
    } finally {
      worker.interrupt();
      for (ProcessHandle process : processes) {
        if (process.isAlive()) {
          process.destroyForcibly();
        }
      }
      worker.join(5000);
    }
  }

  @Test
  @Timeout(5)
  void stopBeforePerformSkipsTheLaunch(@TempDir File tmp) {
    Listener listener = new Listener();
    TellurideSearchPerformer performer =
        new TellurideSearchPerformer(
            1, "http://example.test/v", listener, new File(tmp, "missing"));

    performer.stop();
    performer.perform();

    assertTrue(performer.isStopped());
    assertTrue(listener.errors.isEmpty());
  }

  @Test
  @Timeout(60)
  void aTelluridethatNeverAnswersIsKilledAndTheSearchEndsWithOneError(@TempDir File tmp)
      throws Exception {
    File script = script(tmp);
    Listener listener = new Listener();
    long timeout = TellurideSearchPerformer.METADATA_TIMEOUT_SECONDS;
    TellurideSearchPerformer.METADATA_TIMEOUT_SECONDS = 1;
    try {
      TellurideSearchPerformer performer =
          new TellurideSearchPerformer(1, "http://example.test/v", listener, script, false);

      long start = System.nanoTime();
      performer.perform();
      long seconds = (System.nanoTime() - start) / 1_000_000_000L;

      assertTrue(seconds < 30, "perform() gave up after " + seconds + " s");
      Thread.sleep(500); // the killed process' own end must not report a second error
      assertEquals(List.of("Telluride did not answer in time"), listener.errors);
    } finally {
      TellurideSearchPerformer.METADATA_TIMEOUT_SECONDS = timeout;
    }
  }
}
