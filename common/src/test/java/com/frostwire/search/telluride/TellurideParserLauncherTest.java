/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.telluride;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.concurrent.concurrent.ThreadExecutor;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class TellurideParserLauncherTest {

  /** Records every callback in order. */
  private static class Recorder implements TellurideListener {
    final List<String> events = new ArrayList<>();
    final CountDownLatch finished = new CountDownLatch(1);
    volatile boolean abort;

    public void onProgress(float pct, float size, String su, float rate, String ru, String eta) {
      events.add("progress " + pct + " " + size + su + " " + rate + ru + " " + eta);
    }

    public void onError(String message) {
      events.add("error " + message);
    }

    public void onFinished(int exitCode) {
      events.add("finished " + exitCode);
      finished.countDown();
    }

    public void onDestination(String outputFilename) {
      events.add("destination " + outputFilename);
    }

    public boolean aborted() {
      return abort;
    }

    public void onMeta(String json) {
      events.add("meta " + json);
    }
  }

  @Test
  void parsesDownloadProgressDestinationAndErrors() {
    Recorder rec = new Recorder();
    TellurideParser parser = new TellurideParser(rec, false);
    parser.parse("");
    parser.parse("[download] Destination: video.mp4");
    parser.parse("[download]  30.5% of 277.93MiB at 507.50KiB/s ETA 06:29");
    parser.parse("some unrelated chatter");
    parser.parse("ERROR: boom");
    parser.done(); // only meta mode reports at the end
    assertEquals(
        List.of(
            "destination video.mp4",
            "progress 30.5 277.93MiB 507.5KiB/s 06:29",
            "error ERROR: boom"),
        rec.events);
  }

  @Test
  void metaModeAccumulatesOutputAndReportsTheJsonAtTheEnd() {
    Recorder rec = new Recorder();
    TellurideParser parser = new TellurideParser(rec, true);
    parser.parse("warning: noise before {\"title\":");
    parser.parse("\"x\"}");
    parser.done();
    assertEquals(List.of("meta {\"title\":\"x\"}"), rec.events);
  }

  @Test
  void metaModeWithoutJsonOrOutputReportsAnError() {
    Recorder none = new Recorder();
    new TellurideParser(none, true).done();
    assertEquals(List.of("error Could not find downloadable media at the given URL"), none.events);

    Recorder noJson = new Recorder();
    TellurideParser parser = new TellurideParser(noJson, true);
    parser.parse("nothing useful");
    parser.done();
    assertEquals(
        List.of("error Could not find downloadable media at the given URL"), noJson.events);
  }

  @Test
  void metaCallbackFailuresBecomeErrors() {
    Recorder rec =
        new Recorder() {
          @Override
          public void onMeta(String json) {
            throw new IllegalStateException("bad json");
          }
        };
    TellurideParser parser = new TellurideParser(rec, true);
    parser.parse("{}");
    parser.done();
    assertEquals(List.of("error Could not find downloadable media at the given URL"), rec.events);
  }

  @Test
  void aFileThatIsAlreadyThereIsReportedAsTheDestination() {
    Recorder rec = new Recorder();
    TellurideParser parser = new TellurideParser(rec, false);
    parser.parse("[download] My video-[id 1].mp4 has already been downloaded");
    parser.parse("[download] has already been downloaded");
    assertEquals(List.of("destination My video-[id 1].mp4"), rec.events);
  }

  @Test
  void theExtractedAudioFileIsReportedAsTheDestination() {
    Recorder rec = new Recorder();
    TellurideParser parser = new TellurideParser(rec, false);
    parser.parse("[download] Destination: video.mp4");
    parser.parse("[ExtractAudio] Destination: video.mp3");
    assertEquals(List.of("destination video.mp4", "destination video.mp3"), rec.events);
  }

  @Test
  void launcherRejectsMissingOrNonExecutableFiles(@TempDir File tmp) throws IOException {
    assertThrows(
        IllegalArgumentException.class,
        () -> TellurideLauncher.launch(null, "u", tmp, false, false, false, false, null));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            TellurideLauncher.launch(
                new File(tmp, "missing"), "u", tmp, false, false, false, false, null));
    File plain = new File(tmp, "plain");
    Files.writeString(plain.toPath(), "data");
    assertTrue(plain.setExecutable(false));
    Assumptions.assumeFalse(plain.canExecute(), "filesystem ignores the executable bit");
    assertThrows(
        IllegalArgumentException.class,
        () -> TellurideLauncher.launch(plain, "u", tmp, false, false, false, false, null));
  }

  private static File fakeTelluride(File dir) throws IOException {
    File script = new File(dir, "telluride.sh");
    Files.writeString(
        script.toPath(),
        "#!/bin/sh\n"
            + "echo \"ARGS:$*\"\n"
            + "echo '[download] Destination: out.mp4'\n"
            + "echo '[download]  50.0% of 10.00MiB at 1.00MiB/s ETA 00:05'\n"
            + "exit 3\n");
    assertTrue(script.setExecutable(true));
    return script;
  }

  @Test
  void launcherRunsTheExecutableAndStreamsItsOutputToTheListener(@TempDir File tmp)
      throws Exception {
    Assumptions.assumeTrue(
        new File("/bin/sh").canExecute() && !System.getProperty("os.name").startsWith("Windows"));
    File script = fakeTelluride(tmp);
    Recorder rec = new Recorder();
    TellurideLauncher.launch(script, "http://example.test/v", tmp, false, false, false, false, rec);
    assertTrue(rec.finished.await(30, TimeUnit.SECONDS));
    assertEquals(
        List.of("destination out.mp4", "progress 50.0 10.0MiB 1.0MiB/s 00:05", "finished 3"),
        rec.events);
  }

  @Test
  void launcherPassesModeFlagsAndHonoursAbort(@TempDir File tmp) throws Exception {
    Assumptions.assumeTrue(
        new File("/bin/sh").canExecute() && !System.getProperty("os.name").startsWith("Windows"));
    File script = fakeTelluride(tmp);
    Recorder meta = new Recorder();
    TellurideLauncher.launch(script, "http://example.test/v", tmp, false, true, false, false, meta);
    assertTrue(meta.finished.await(30, TimeUnit.SECONDS));
    // metadata mode collects the whole output and reports an error: it holds no JSON object
    assertTrue(meta.events.contains("error Could not find downloadable media at the given URL"));

    Recorder aborted = new Recorder();
    aborted.abort = true;
    TellurideLauncher.launch(
        script, "http://example.test/v", tmp, true, false, true, false, aborted);
    assertTrue(aborted.finished.await(30, TimeUnit.SECONDS));
    assertTrue(aborted.events.get(aborted.events.size() - 1).startsWith("finished"));
    for (String event : aborted.events) {
      assertTrue(event.startsWith("error") || event.startsWith("finished"), event);
    }
  }

  private static void assumeShell() {
    Assumptions.assumeTrue(
        new File("/bin/sh").canExecute() && !System.getProperty("os.name").startsWith("Windows"));
  }

  private static File script(File dir, String body) throws IOException {
    File script = new File(dir, "t-" + System.nanoTime() + ".sh");
    Files.writeString(script.toPath(), "#!/bin/sh\n" + body);
    assertTrue(script.setExecutable(true));
    return script;
  }

  /**
   * A process that prints nothing (the metadata fetch, a merge, a stalled connection) gives the
   * output loop no line to check aborted() on: the handle kills it at once.
   */
  @Test
  void aSilentProcessIsKilledByTheHandleNotOnItsNextLine(@TempDir File tmp) throws Exception {
    assumeShell();
    File silent = script(tmp, "sleep 60\n");
    Recorder rec = new Recorder();

    TellurideLauncher.Handle handle =
        TellurideLauncher.launch(
            silent, "http://example.test/v", tmp, false, false, false, false, rec);
    Thread.sleep(500);
    handle.destroy();

    assertTrue(rec.finished.await(10, TimeUnit.SECONDS), "the process died without printing");
    assertTrue(handle.isDestroyed());
  }

  @Test
  void destroyingBeforeTheProcessStartedStillKillsIt(@TempDir File tmp) throws Exception {
    assumeShell();
    File silent = script(tmp, "sleep 60\n");
    Recorder rec = new Recorder();
    TellurideLauncher.Handle handle =
        TellurideLauncher.launch(
            silent, "http://example.test/v", tmp, false, false, false, false, rec);
    handle.destroy(); // the thread may not have started the process yet

    assertTrue(rec.finished.await(10, TimeUnit.SECONDS));
  }

  /** What the process started (a merge) must not outlive a cancel. */
  @Test
  void theHandleKillsTheChildrenOfTheProcessToo(@TempDir File tmp) throws Exception {
    assumeShell();
    File pidFile = new File(tmp, "child.pid");
    File parent = script(tmp, "sleep 60 &\necho $! > '" + pidFile.getPath() + "'\nwait\n");
    Recorder rec = new Recorder();
    TellurideLauncher.Handle handle =
        TellurideLauncher.launch(
            parent, "http://example.test/v", tmp, false, false, false, false, rec);
    long end = System.currentTimeMillis() + 10_000;
    while (!pidFile.isFile() || Files.readString(pidFile.toPath()).isBlank()) {
      assertTrue(System.currentTimeMillis() < end, "the child started");
      Thread.sleep(50);
    }
    long pid = Long.parseLong(Files.readString(pidFile.toPath()).trim());
    assertTrue(ProcessHandle.of(pid).isPresent());

    handle.destroy();

    assertTrue(rec.finished.await(10, TimeUnit.SECONDS));
    long killed = System.currentTimeMillis() + 10_000;
    while (ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)) {
      assertTrue(System.currentTimeMillis() < killed, "the child process was left running");
      Thread.sleep(50);
    }
  }

  /** A binary that cannot run (exec format error): whoever waits for it must hear it is over. */
  @Test
  void aProcessThatCannotStartEndsWithAnErrorAndFinished(@TempDir File tmp) throws Exception {
    assumeShell();
    File broken = new File(tmp, "broken");
    Files.writeString(broken.toPath(), "#!/nonexistent/interpreter\n"); // the exec fails
    assertTrue(broken.setExecutable(true));
    Recorder rec = new Recorder();

    TellurideLauncher.launch(broken, "http://example.test/v", tmp, false, false, false, false, rec);

    assertTrue(rec.finished.await(10, TimeUnit.SECONDS), "finished was never reported");
    assertTrue(
        rec.events.get(0).startsWith("error ERROR: could not run telluride"),
        rec.events.toString());
    assertEquals("finished -1", rec.events.get(rec.events.size() - 1));
  }

  /** A link that starts with a dash is a link: "--" ends the options. */
  @Test
  void theLinkComesAfterDashDash(@TempDir File tmp) throws Exception {
    assumeShell();
    File args = new File(tmp, "args.txt");
    File script = script(tmp, "echo \"$*\" > '" + args.getPath() + "'\n");
    Recorder rec = new Recorder();

    TellurideLauncher.launch(script, "-evil", tmp, true, false, false, false, rec);

    assertTrue(rec.finished.await(10, TimeUnit.SECONDS));
    assertEquals("-a -- -evil", Files.readString(args.toPath()).trim());
  }

  private static final String LINK = "http://example.test/v";

  private static TellurideLauncher.Handle download(File program, File dir, Recorder rec) {
    return TellurideLauncher.launch(program, LINK, dir, false, false, false, false, rec);
  }

  private static void awaitFile(File file) throws InterruptedException {
    long end = System.currentTimeMillis() + 10_000;
    while (!file.isFile()) {
      assertTrue(System.currentTimeMillis() < end, file.getName() + " was never written");
      Thread.sleep(20);
    }
  }

  /**
   * A download takes as long as the video is large. The shared worker of ThreadExecutor saves
   * torrents and sorts tables, and a link looked up meanwhile gave up waiting for its turn.
   */
  @Test
  void aRunningDownloadHoldsUpNeitherOtherWorkNorALookup(@TempDir File tmp) throws Exception {
    assumeShell();
    TellurideLauncher.Handle running =
        download(script(tmp, "touch running\nsleep 60\n"), tmp, new Recorder());
    try {
      awaitFile(new File(tmp, "running"));

      CountDownLatch otherWork = new CountDownLatch(1);
      ThreadExecutor.startThread(otherWork::countDown, "other work");
      Recorder lookup = new Recorder();
      TellurideLauncher.launch(
          script(tmp, "echo '{}'\n"), LINK, tmp, false, true, false, false, lookup);

      assertTrue(otherWork.await(10, TimeUnit.SECONDS), "other work waits for the download");
      assertTrue(lookup.finished.await(10, TimeUnit.SECONDS), "a lookup waits for the download");
      assertEquals(List.of("meta {}", "finished 0"), lookup.events);
    } finally {
      running.destroy();
    }
  }

  /** Two downloads of one video would write the same .part file. */
  @Test
  void downloadsRunOneAfterAnotherAndAWaitingOneCanBeCancelled(@TempDir File tmp) throws Exception {
    assumeShell();
    Recorder firstEvents = new Recorder();
    Recorder cancelledEvents = new Recorder();
    Recorder lastEvents = new Recorder();
    TellurideLauncher.Handle first =
        download(script(tmp, "touch first\nsleep 60\n"), tmp, firstEvents);
    TellurideLauncher.Handle last = null;
    try {
      awaitFile(new File(tmp, "first"));
      TellurideLauncher.Handle cancelled =
          download(script(tmp, "touch cancelled\n"), tmp, cancelledEvents);
      last = download(script(tmp, "touch last\n"), tmp, lastEvents);

      assertFalse(lastEvents.finished.await(500, TimeUnit.MILLISECONDS), "it waits its turn");
      cancelled.destroy();
      assertTrue(
          cancelledEvents.finished.await(10, TimeUnit.SECONDS), "a cancel need not wait its turn");
      assertEquals(List.of("finished -1"), cancelledEvents.events);
      assertFalse(new File(tmp, "last").exists());

      first.destroy();
      assertTrue(lastEvents.finished.await(10, TimeUnit.SECONDS), "the next one has its turn");
      assertEquals(List.of("finished 0"), lastEvents.events);
      assertFalse(new File(tmp, "cancelled").exists());
    } finally {
      first.destroy();
      if (last != null) {
        last.destroy();
      }
    }
  }
}
