package com.frostwire.util;

// StrictEdtMode.java

import com.limegroup.gnutella.gui.CrashReportSpooler;
import com.limegroup.gnutella.gui.StallCpu;
import java.awt.*;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.time.Duration;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;

/**
 * Drop this utility in your app and call it before you create any Swing UI. It will:
 *
 * <p>watch the AWT Event Dispatch Thread (EDT),
 *
 * <p>if any event takes longer than your threshold (e.g., 300 ms), it will dump the EDT stack and
 * terminate the process (so you get a crash report pointing at the culprit).
 */
public final class StrictEdtMode {
  private static final ScheduledExecutorService SCH = newWatchdogScheduler();
  private static final TimeUnit MS = TimeUnit.MILLISECONDS;

  /**
   * One timer is armed per dispatched event and cancelled when the event finishes, so cancelled
   * timers must leave the queue at once; otherwise every event would leave a task behind for the
   * whole threshold (tens of thousands queued during event storms).
   */
  static ScheduledThreadPoolExecutor newWatchdogScheduler() {
    ScheduledThreadPoolExecutor scheduler =
        new ScheduledThreadPoolExecutor(
            1,
            runnable -> {
              Thread thread = new Thread(runnable, "edt-strict-watchdog");
              thread.setDaemon(true);
              return thread;
            });
    scheduler.setRemoveOnCancelPolicy(true);
    return scheduler;
  }

  /**
   * Installs a watchdog on the AWT event queue: if one event is still being dispatched after {@code
   * threshold}, it dumps the event, the EDT stack and lock info to stderr and halts the JVM with
   * exit code 42, unless the stall is a pure JDK paint with no application frames, which is only
   * logged. Call before any Swing UI is created.
   *
   * @param threshold the longest an event may take, at least 1 ms
   */
  public static void install(Duration threshold) {
    EventQueue queue = Toolkit.getDefaultToolkit().getSystemEventQueue();
    queue.push(new TimingEventQueue(threshold));
  }

  /**
   * Production variant: same breach detection and stderr dump as {@link #install(Duration)}, but
   * never halts. Instead it queues a throttled Icebase strictmode report and keeps dispatching
   * events.
   */
  public static void installProduction(Duration threshold) {
    EventQueue queue = Toolkit.getDefaultToolkit().getSystemEventQueue();
    queue.push(new ProductionTimingEventQueue(threshold));
  }

  private static final class TimingEventQueue extends EventQueue {
    private final long thresholdMs;
    private final AtomicLong ticket = new AtomicLong();
    private volatile long currentTicket = -1;
    private volatile Thread edt;

    TimingEventQueue(Duration threshold) {
      this.thresholdMs = Math.max(1, threshold.toMillis());
    }

    @Override
    protected void dispatchEvent(AWTEvent event) {
      if (edt == null) edt = Thread.currentThread(); // capture EDT reference
      final long my = ticket.incrementAndGet();
      currentTicket = my;

      // arm a one-shot timer: if we're still handling THIS event after threshold -> dump & crash
      ScheduledFuture<?> stallTimer =
          SCH.schedule(
              () -> {
                if (currentTicket == my) {
                  dumpEdtAndCrash(event, edt, thresholdMs);
                }
              },
              thresholdMs,
              TimeUnit.MILLISECONDS);

      try {
        super.dispatchEvent(event);
      } finally {
        stallTimer.cancel(false);
        if (currentTicket == my) {
          currentTicket = -1;
        }
      }
    }

    private static void dumpEdtAndCrash(AWTEvent event, Thread edt, long thresholdMs) {
      System.err.printf(
          "=== STRICT-EDT VIOLATION: event took > %,d ms on %s ===%n", thresholdMs, edt);
      System.err.println("Event: " + event);

      StackTraceElement[] edtStack = edt.getStackTrace();
      System.err.println("--- EDT stack ---");
      for (StackTraceElement ste : edtStack) {
        System.err.println("\tat " + ste);
      }
      // Also include lock info (who might be blocking us)
      ThreadMXBean mx = ManagementFactory.getThreadMXBean();
      ThreadInfo ti = mx.getThreadInfo(edt.threadId());
      if (ti != null) {
        System.err.println("--- EDT lock info ---");
        System.err.println(ti.toString());
      }

      System.err.flush();
      if (isRenderPipelineStall(edtStack)) {
        System.err.println(
            "Strict EDT mode: render pipeline stall (pure JDK/Swing paint, no app frames); process"
                + " will continue.");
        System.err.flush();
        return;
      }
      // Hard-fail the process so CI/test runs surface the problem immediately.
      Runtime.getRuntime().halt(42);
    }
  }

  private static final class ProductionTimingEventQueue extends EventQueue {
    private static final long REPORT_COOLDOWN_MS = 60_000;

    /** Grace period for the window-close event that runs the shutdown sequence. */
    static final long SHUTDOWN_THRESHOLD_MS = 10_000;

    private static volatile long lastProductionReportMillis;
    private final long firstDelayMs;
    private final long thresholdMs;
    private final AtomicLong ticket = new AtomicLong();
    private volatile long currentTicket = -1;
    private volatile Thread edt;

    ProductionTimingEventQueue(Duration threshold) {
      this.thresholdMs = Math.max(1, threshold.toMillis());
      firstDelayMs = baselineDelayMs(thresholdMs);
    }

    @Override
    protected void dispatchEvent(AWTEvent event) {
      if (edt == null) edt = Thread.currentThread(); // capture EDT reference
      final long my = ticket.incrementAndGet();
      currentTicket = my;

      // One timer per event, re-armed in steps: counters, halfway stack, threshold.
      StallWatch watch = new StallWatch(event, my);
      watch.timer = SCH.schedule(watch::startWindow, firstDelayMs, MS);

      try {
        super.dispatchEvent(event);
      } finally {
        // A stall already being reported (or the shutdown re-arm) has started; cancel(false)
        // never interrupts it, and only drops timers for events that finished in time.
        watch.timer.cancel(false);
        if (currentTicket == my) {
          currentTicket = -1;
        }
      }
    }

    /**
     * The timer steps of one dispatched event. Steps run one after another on the single watchdog
     * thread; {@link #timer} is volatile because the EDT reads it to cancel the pending step.
     */
    private final class StallWatch {
      private final AWTEvent event;
      private final long my;
      private volatile ScheduledFuture<?> timer;

      /** The EDT stack halfway to the threshold, while this event was still running; or null. */
      private StackTraceElement[] earlySample;

      private Baseline baseline;
      private long halfwayNanos;
      private GcTotals halfwayGc;
      private long halfwayEdtCpuNs = -1;

      private EdtWaits halfwayWaits;

      /**
       * Read first: a warm-up that ends during the event can still be what the event waited for.
       */
      private boolean warmedUp;

      StallWatch(AWTEvent event, long my) {
        this.event = event;
        this.my = my;
      }

      private boolean stillRunning() {
        return currentTicket == my;
      }

      /**
       * Reads the counters the report compares against. Only events already running this long pay
       * for it; a fast one still costs one timer, scheduled and cancelled.
       */
      void startWindow() {
        if (!stillRunning()) {
          return;
        }
        WarmUpProgress.Snapshot warmUp = JdkWarmUp.progress();
        warmedUp = warmUp != null && warmUp.done();
        GcTotals gc = GcTotals.now();
        StallCpu.Snapshot cpu = StallCpu.take(edt);
        baseline = new Baseline(System.nanoTime(), gc, cpu);
        scheduleAfter(this::takeEarlySample, earlySampleDelayMs(thresholdMs) - firstDelayMs);
      }

      /**
       * Counts from now, not from the dispatch: after the computer slept, the event gets the rest
       * of its time to finish instead of being reported at once.
       */
      private void scheduleAfter(Runnable action, long delayMs) {
        timer = SCH.schedule(action, delayMs, MS);
      }

      /**
       * Samples the EDT halfway to the threshold, so a stall that ends just before the threshold
       * sample still has a stack showing what it was doing.
       */
      void takeEarlySample() {
        if (!stillRunning()) {
          return;
        }
        halfwayGc = GcTotals.now();
        halfwayEdtCpuNs = StallCpu.threadCpuNs(edt);
        halfwayNanos = System.nanoTime();
        halfwayWaits = EdtWaits.of(edt);
        StackTraceElement[] stack = edt.getStackTrace();
        if (stillRunning() && isInsideWatchedDispatch(stack)) {
          earlySample = stack;
        }
        scheduleAfter(this::checkThreshold, thresholdMs - earlySampleDelayMs(thresholdMs));
      }

      void checkThreshold() {
        if (!stillRunning()) {
          return;
        }
        // Only the event running Finalizer.shutdown gets extra time; everything else,
        // including later events while the app exits, keeps the normal threshold.
        if (isShutdownSequence(edt.getStackTrace()) && SHUTDOWN_THRESHOLD_MS > thresholdMs) {
          scheduleAfter(
              () -> {
                if (stillRunning()) finish(SHUTDOWN_THRESHOLD_MS, SHUTDOWN_TAG);
              },
              SHUTDOWN_THRESHOLD_MS - thresholdMs);
        } else {
          finish(thresholdMs, "");
        }
      }

      private void finish(long limit, String tag) {
        GcTotals end = GcTotals.now();
        long now = System.nanoTime();
        var window = baseline.window(end, now);
        // The tags describe the second half, as in earlier builds: they are part of Icebase's
        // fingerprint, and work early in the event would hide a later pause.
        Integer edtCpuMs = StallCpu.deltaMs(halfwayEdtCpuNs, StallCpu.threadCpuNs(edt));
        var secondHalf = gcWindow(halfwayGc, halfwayNanos, end, now);
        String processTag = tag.isEmpty() ? processStallTag(secondHalf, thresholdMs) : "";
        StallCpu.Window cpu = StallCpu.since(baseline.cpu(), edt);
        boolean ownLoad = isOwnLoad(cpu, window, Runtime.getRuntime().availableProcessors());
        dumpEdtAndQueueReport(
            event,
            edt,
            limit,
            tag,
            this::stillRunning,
            earlySample,
            window,
            cpu,
            processTag,
            (report, info) -> {
              boolean waited = EdtWaits.waited(halfwayWaits, EdtWaits.from(info));
              String starved =
                  waited || ownLoad || !warmedUp
                      ? ""
                      : starvedTag(secondHalf, edtCpuMs, report.tag(), report.stack());
              return starved.isEmpty() || isAClassBeingInitialized(edt) ? "" : starved;
            });
      }
    }

    private static void dumpEdtAndQueueReport(
        AWTEvent event,
        Thread edt,
        long thresholdMs,
        String tag,
        BooleanSupplier stalledEventStillRunning,
        StackTraceElement[] earlySample,
        CrashReportSpooler.GcWindow gcWindow,
        StallCpu.Window cpuWindow,
        String windowTag,
        BiFunction<StallReport, ThreadInfo, String> starvedTag) {
      // Read the stack, monitor and wait counters together so they describe the same instant.
      ThreadInfo info = threadInfo(edt, Integer.MAX_VALUE);
      StackTraceElement[] edtStack = info == null ? edt.getStackTrace() : info.getStackTrace();
      boolean sampledTheStalledEvent = stalledEventStillRunning.getAsBoolean();
      StallReport report = stallReport(tag, edtStack, sampledTheStalledEvent, earlySample);
      boolean renderStall = isRenderPipelineStall(edtStack);
      boolean toolkitStall = isWindowsToolkitOnlyStall(report.stack());
      long now = System.currentTimeMillis();
      boolean queue =
          !renderStall && !toolkitStall && now - lastProductionReportMillis >= REPORT_COOLDOWN_MS;
      // Never attach a threshold owner to an earlier sample or to a different event.
      var cause =
          queue
                  && sampledTheStalledEvent
                  && report.stack() == edtStack
                  && !STACK_MISSED_TAG.equals(report.tag())
              ? lockCause(info)
              : null;

      System.err.printf(
          "=== STRICT-EDT VIOLATION: event took > %,d ms on %s ===%n", thresholdMs, edt);
      System.err.println("Event: " + event);
      System.err.println("--- EDT stack ---");
      for (StackTraceElement ste : edtStack) {
        System.err.println("\tat " + ste);
      }
      if (info != null) {
        System.err.println("--- EDT lock info ---");
        System.err.println(info);
      }

      System.err.flush();
      if (renderStall) {
        System.err.println("Strict EDT mode: render pipeline stall; skipping Icebase report.");
        System.err.flush();
        return;
      }
      if (toolkitStall) {
        System.err.println("Strict EDT mode: Windows toolkit-only stall; skipping Icebase report.");
        System.err.flush();
        return;
      }
      if (report.stack() != edtStack) {
        System.err.println("--- EDT stack halfway to the threshold (reported instead) ---");
        for (StackTraceElement ste : report.stack()) {
          System.err.println("\tat " + ste);
        }
        System.err.flush();
      }
      // Production never halts: queue a throttled Icebase report and keep dispatching.
      // Bounded descriptor on purpose: the raw event string can carry coordinates and
      // other high-cardinality data that would explode server-side issue grouping.
      if (gcWindow != null) {
        System.err.printf(
            "--- GC: %d collections, %,d ms in the last %,d ms ---%n",
            gcWindow.count(), gcWindow.timeMs(), gcWindow.windowMs());
        System.err.flush();
      }
      if (cpuWindow != null) {
        System.err.printf(
            "--- CPU in that window: EDT %s ms, process %s ms, system %s%% ---%n",
            cpuWindow.edtCpuMs(), cpuWindow.processCpuMs(), cpuWindow.systemCpuPct());
        System.err.flush();
      }
      System.err.printf(
          "--- CPU, GC and allocation cover the event's last %,d ms ---%n", gcWindow.windowMs());
      if (windowTag.isEmpty() && tag.isEmpty()) {
        windowTag = starvedTag.apply(report, info);
      }
      String title = windowTag + report.tag() + event.getClass().getName() + "#" + event.getID();
      System.err.println("--- Reported as " + title + " ---");
      System.err.flush();
      if (queue) {
        lastProductionReportMillis = now;
        try {
          CrashReportSpooler.recordStrictMode(title, 1, report.stack(), gcWindow, cpuWindow, cause);
        } catch (Throwable failure) {
          System.err.println("Unable to queue EDT stall report: " + failure);
        }
      }
    }
  }

  private static ThreadInfo threadInfo(Thread thread, int depth) {
    try {
      return ManagementFactory.getThreadMXBean().getThreadInfo(thread.threadId(), depth);
    } catch (RuntimeException | LinkageError failure) {
      System.err.println("Unable to sample EDT: " + failure);
      return null;
    }
  }

  static CrashReportSpooler.Cause lockCause(ThreadInfo blocked) {
    return lockCause(
        blocked, (ids, depth) -> ManagementFactory.getThreadMXBean().getThreadInfo(ids, depth));
  }

  static CrashReportSpooler.Cause lockCause(
      ThreadInfo blocked, BiFunction<long[], Integer, ThreadInfo[]> sample) {
    if (blocked == null
        || blocked.getThreadState() != Thread.State.BLOCKED
        || blocked.getLockInfo() == null
        || blocked.getLockOwnerId() < 0) {
      return null;
    }
    try {
      // A separate recheck can miss the owner releasing and reacquiring the monitor.
      ThreadInfo[] pair =
          sample.apply(
              new long[] {blocked.getThreadId(), blocked.getLockOwnerId()},
              CrashReportSpooler.MAX_FRAMES);
      ThreadInfo after = pair[0];
      ThreadInfo owner = pair[1];
      String lockClass = blocked.getLockInfo().getClassName();
      if (owner == null
          || after == null
          || after.getThreadState() != Thread.State.BLOCKED
          || after.getBlockedCount() != blocked.getBlockedCount()
          || after.getLockOwnerId() != blocked.getLockOwnerId()
          || after.getLockInfo() == null
          || !lockClass.equals(after.getLockInfo().getClassName())) {
        return null;
      }
      StackTraceElement[] stack = owner.getStackTrace();
      return stack.length == 0 ? null : new CrashReportSpooler.Cause(lockClass, stack);
    } catch (RuntimeException | LinkageError failure) {
      System.err.println("Unable to sample EDT monitor owner: " + failure);
      return null;
    }
  }

  /** When the counters are first read: early in the event, but late enough to skip fast ones. */
  static long baselineDelayMs(long thresholdMs) {
    return Math.min(250, earlySampleDelayMs(thresholdMs));
  }

  /** The counters early in a slow event, and when they were read. */
  record Baseline(long sampledNanos, GcTotals gc, StallCpu.Snapshot cpu) {
    CrashReportSpooler.GcWindow window(GcTotals end, long now) {
      return gcWindow(gc, sampledNanos, end, now);
    }
  }

  /** Collections and time spent in them since the JVM started, over every collector. */
  record GcTotals(long count, long timeMs) {
    static GcTotals now() {
      long count = 0;
      long timeMs = 0;
      for (GarbageCollectorMXBean collector : ManagementFactory.getGarbageCollectorMXBeans()) {
        // -1 when a collector doesn't track it.
        count += Math.max(0, collector.getCollectionCount());
        timeMs += Math.max(0, collector.getCollectionTime());
      }
      return new GcTotals(count, timeMs);
    }
  }

  /**
   * The GC activity between two readings, or null without a first one. GC time is counted in whole
   * milliseconds per collection, so it is capped at the window it was measured in.
   */
  static CrashReportSpooler.GcWindow gcWindow(
      GcTotals start, long startNanos, GcTotals end, long endNanos) {
    if (start == null || end == null) {
      return null;
    }
    int windowMs =
        (int)
            Math.min(
                Integer.MAX_VALUE,
                Math.max(1, TimeUnit.NANOSECONDS.toMillis(endNanos - startNanos)));
    int count = (int) Math.max(0, end.count() - start.count());
    int timeMs = (int) Math.min(windowMs, Math.max(0, end.timeMs() - start.timeMs()));
    return new CrashReportSpooler.GcWindow(count, timeMs, windowMs);
  }

  static final String PROCESS_STALL_TAG = "process-stall:";

  /** How late the watchdog has to run, beyond what GC explains, to call it a process stall. */
  static final int PROCESS_STALL_LATE_MS = 1000;

  /**
   * {@link #PROCESS_STALL_TAG} when the watchdog itself ran late, otherwise an empty string. The
   * watchdog samples the EDT halfway to the threshold and again at the threshold, on its own
   * thread, so {@code gcWindow} should span the second half of the threshold. A window that is much
   * longer, with no GC pause to account for it, means the watchdog thread could not run either: the
   * whole process (or the machine) was stalled, and the EDT stack is whatever line it happened to
   * be on (frostwire/frostwire#1512). Icebase groups these reports per build instead of per stack.
   *
   * <p>Thread-safe: stateless.
   */
  static String processStallTag(CrashReportSpooler.GcWindow gcWindow, long thresholdMs) {
    if (gcWindow == null) {
      return "";
    }
    long expectedWindowMs = thresholdMs - earlySampleDelayMs(thresholdMs);
    long lateMs = gcWindow.windowMs() - expectedWindowMs;
    return lateMs - gcWindow.timeMs() >= PROCESS_STALL_LATE_MS ? PROCESS_STALL_TAG : "";
  }

  /** How often the EDT had waited, for a lock or otherwise, when it was looked at. */
  record EdtWaits(boolean blocked, long blockedCount, long waitedCount) {
    /** The EDT's waits so far, or null when the JVM can't tell. */
    static EdtWaits of(Thread edt) {
      return from(threadInfo(edt, 0));
    }

    static EdtWaits from(ThreadInfo info) {
      return info == null
          ? null
          : new EdtWaits(
              info.getThreadState() == Thread.State.BLOCKED,
              info.getBlockedCount(),
              info.getWaitedCount());
    }

    /**
     * True when the EDT waited between the two readings, or that isn't known. Waiting for a {@code
     * synchronized} lock looks like plain Java code in a stack, but its owner is ours to fix.
     */
    static boolean waited(EdtWaits start, EdtWaits end) {
      return start == null
          || end == null
          || start.blocked
          || end.blocked
          || start.blockedCount != end.blockedCount
          || start.waitedCount != end.waitedCount;
    }
  }

  /** FrostWire using this share (percent) of all processors can be what starved the EDT. */
  static final int OWN_LOAD_PCT = 40;

  /**
   * True when FrostWire itself used {@link #OWN_LOAD_PCT} percent or more of the machine's {@code
   * processors} during {@code window}, or that wasn't measured (frostwire/frostwire#1760).
   */
  static boolean isOwnLoad(
      StallCpu.Window cpu, CrashReportSpooler.GcWindow window, int processors) {
    return cpu == null
        || cpu.processCpuMs() == null
        || window == null
        || cpu.processCpuMs() * 100L >= (long) window.windowMs() * processors * OWN_LOAD_PCT;
  }

  /**
   * True when a thread other than the EDT is running a static initializer. An EDT that needs that
   * class waits for it, which the JVM reports as running plain Java code, with no wait counted.
   */
  static boolean isAClassBeingInitialized(Thread edt) {
    for (var entry : Thread.getAllStackTraces().entrySet()) {
      if (entry.getKey() == edt) {
        continue;
      }
      for (StackTraceElement frame : entry.getValue()) {
        if ("<clinit>".equals(frame.getMethodName())) {
          return true;
        }
      }
    }
    return false;
  }

  static final String STARVED_TAG = "starved:";

  /** With this share (percent) of the window or more, the EDT's own work can explain the stall. */
  static final int STARVED_MAX_EDT_PCT = 10;

  /** With this share (percent) of the window or more in GC, the heap can explain the stall. */
  static final int STARVED_MAX_GC_PCT = 25;

  /**
   * {@link #STARVED_TAG} when the EDT wanted to run and hardly could: it got under {@link
   * #STARVED_MAX_EDT_PCT} percent of {@code window} and the stalled event's stack is plain Java
   * code, with no native call and no wait in it. The computer held it up (its memory was on disk,
   * other programs had the processors, or the process was paused), and the stack is whatever line
   * it was on (frostwire/frostwire#1692). Icebase keeps these reports in one issue per build, so
   * the caller first rules out what FrostWire can fix and a stack doesn't show: {@link
   * EdtWaits#waited}, {@link #isOwnLoad}, {@link #isAClassBeingInitialized} and a warm-up still
   * running. A more specific tag is never replaced, except {@link #EARLY_SAMPLE_TAG}, which stays
   * behind this one.
   *
   * <p>Builds 338 to 343 sent {@code idle-stall:} for some of these, without those checks.
   *
   * <p>Thread-safe: stateless.
   */
  static String starvedTag(
      CrashReportSpooler.GcWindow window,
      Integer edtCpuMs,
      String reportTag,
      StackTraceElement[] stack) {
    if (window == null
        || edtCpuMs == null
        || edtCpuMs * 100L >= (long) window.windowMs() * STARVED_MAX_EDT_PCT
        || window.timeMs() * 100L >= (long) window.windowMs() * STARVED_MAX_GC_PCT
        || !(reportTag.isEmpty() || EARLY_SAMPLE_TAG.equals(reportTag))
        || !isInsideWatchedDispatch(stack)) {
      return "";
    }
    for (StackTraceElement frame : stack) {
      if (frame == null || frame.getClassName() == null) {
        continue;
      }
      if (frame.getClassName().startsWith(WATCHDOG_PREFIX)) {
        break; // Below is the event that opened a dialog, not the stalled one.
      }
      if (frame.isNativeMethod() || isWaitingFrame(frame.getClassName())) {
        return "";
      }
    }
    return STARVED_TAG;
  }

  private static final String[] WAITING_FRAME_PREFIXES = {
    "java.util.concurrent.locks.",
    "jdk.internal.misc.Unsafe",
    "java.lang.Object",
    "java.lang.Thread",
    "java.io.",
    "java.net.",
    "java.nio.",
    "sun.nio.",
    "sun.awt.SunToolkit",
    "sun.java2d.pipe.RenderQueue",
    "sun.java2d.d3d.",
    "sun.java2d.opengl.",
    "sun.java2d.metal.",
    "sun.awt.windows.",
    "sun.lwawt.",
    "sun.awt.datatransfer.",
    "java.awt.WaitDispatchSupport",
  };

  private static boolean isWaitingFrame(String className) {
    for (String prefix : WAITING_FRAME_PREFIXES) {
      if (className.startsWith(prefix)) {
        return true;
      }
    }
    return false;
  }

  /**
   * The title prefix that groups a production stall report: the caller's tag when it has one,
   * otherwise one derived from the sampled stack. {@code sampledTheStalledEvent} is false when the
   * stalled event had already finished (or a nested event was running) once the stack was taken, so
   * the stack belongs to other work.
   *
   * <p>Thread-safe: stateless.
   */
  static String reportTag(String tag, StackTraceElement[] stack, boolean sampledTheStalledEvent) {
    if (!tag.isEmpty()) {
      return tag;
    }
    if (!sampledTheStalledEvent || !isInsideWatchedDispatch(stack)) {
      return STACK_MISSED_TAG;
    }
    if (isRenderQueueLockWait(stack)) {
      return RENDER_QUEUE_TAG;
    }
    if (isNativeWindowCall(stack)) {
      return NATIVE_MENU_TAG;
    }
    if (isNativeModalDialogShow(stack)) {
      return NATIVE_MODAL_TAG;
    }
    if (isJdkShellFolderStall(stack)) {
      return SHELL_FOLDER_TAG;
    }
    return "";
  }

  /** A production stall report's title prefix and the EDT stack it carries. */
  record StallReport(String tag, StackTraceElement[] stack) {}

  /**
   * Picks the stack and title prefix of a production stall report. The threshold sample is used
   * unless it missed the stalled event (see {@link #reportTag}); then an {@code earlySample} taken
   * halfway to the threshold, while the same event was still running, is reported instead under
   * {@link #EARLY_SAMPLE_TAG} (followed by any tag derived from that stack). Without an early
   * sample the report stays {@link #STACK_MISSED_TAG} with the threshold sample, as before.
   *
   * <p>Thread-safe: stateless.
   */
  static StallReport stallReport(
      String tag,
      StackTraceElement[] atThreshold,
      boolean sampledTheStalledEvent,
      StackTraceElement[] earlySample) {
    String thresholdTag = reportTag(tag, atThreshold, sampledTheStalledEvent);
    if (STACK_MISSED_TAG.equals(thresholdTag) && isInsideWatchedDispatch(earlySample)) {
      return new StallReport(EARLY_SAMPLE_TAG + reportTag("", earlySample, true), earlySample);
    }
    return new StallReport(thresholdTag, atThreshold);
  }

  /**
   * When the early sample is taken: halfway to the threshold.
   *
   * <p>Thread-safe: stateless.
   */
  static long earlySampleDelayMs(long thresholdMs) {
    return thresholdMs / 2;
  }

  static final String SHUTDOWN_TAG = "shutdown:";
  static final String SHELL_FOLDER_TAG = "jdk-shellfolder:";
  static final String STACK_MISSED_TAG = "stack-missed:";
  static final String EARLY_SAMPLE_TAG = "early-sample:";
  static final String RENDER_QUEUE_TAG = "render-queue:";
  static final String NATIVE_MENU_TAG = "native-menu:";
  static final String NATIVE_MODAL_TAG = "native-modal:";

  /**
   * The native window calls grouped under {@link #NATIVE_MENU_TAG}, as {class, method} pairs: each
   * one asks the AWT-Windows toolkit thread to do something and waits for it, so the EDT stalls
   * whenever that thread is busy or blocked, with no app work involved (frostwire/frostwire#1552).
   * Adding a call is one line here.
   *
   * <ul>
   *   <li>{@code WPopupMenuPeer._show} runs the native menu's modal loop and returns only when the
   *       user dismisses it (the tray icon's menu, frostwire/frostwire#1499);
   *   <li>{@code WGlobalCursorManager.findHeavyweightUnderCursor} and {@code setCursor}, reached
   *       from {@code Component.updateCursorImmediately}, for example on every {@code
   *       Container.validate} (Icebase #0207d9b0209b, #0ab7e5a75f25, #5a5796b0a26d);
   *   <li>{@code WComponentPeer.hide} (Icebase #6766a5018c2b) and {@code getLocationOnScreen}
   *       (#c36b43eff471, #37c8cfe0aa82);
   *   <li>{@code WCanvasPeer.create}, the native window of a medium-weight popup's panel (Icebase
   *       #2bb3702e758c);
   *   <li>{@code WPopupMenuPeer.createMenu}, creating the tray icon's menu (Icebase #8ac10f3d3031),
   *       and {@code WMenuPeer.createMenu}/{@code createSubMenu}, creating a menu or submenu;
   *   <li>{@code WComponentPeer.pShow}, showing a window or dialog (Icebase #dc79ef979b03,
   *       #a1f9553d4623), {@code WWindowPeer.getScreenImOn} (#bcf919f0e79e) and {@code
   *       WComponentPeer.addNativeDropTarget}, registering a frame's native drop target
   *       (#bdcd85ffe9a8), added on the maintainer's OK of 2026-11-22.
   * </ul>
   *
   * Deliberately absent: {@code WWindowPeer.setFocusableWindow} and {@code
   * WDialogPeer.createAwtDialog} (not part of the maintainer's decision).
   */
  private static final String[][] NATIVE_WINDOW_CALLS = {
    {"sun.awt.windows.WPopupMenuPeer", "_show"},
    {"sun.awt.windows.WGlobalCursorManager", "findHeavyweightUnderCursor"},
    {"sun.awt.windows.WGlobalCursorManager", "setCursor"},
    {"sun.awt.windows.WComponentPeer", "hide"},
    {"sun.awt.windows.WComponentPeer", "getLocationOnScreen"},
    {"sun.awt.windows.WCanvasPeer", "create"},
    {"sun.awt.windows.WPopupMenuPeer", "createMenu"},
    {"sun.awt.windows.WMenuPeer", "createMenu"},
    {"sun.awt.windows.WMenuPeer", "createSubMenu"},
    {"sun.awt.windows.WComponentPeer", "pShow"},
    {"sun.awt.windows.WWindowPeer", "getScreenImOn"},
    {"sun.awt.windows.WComponentPeer", "addNativeDropTarget"},
  };

  /**
   * True when the EDT is inside one of the {@link #NATIVE_WINDOW_CALLS}. Only the frames above the
   * native call count: an app frame there is app work while the call is made and is not tagged. The
   * report is kept and uploaded; only its title prefix changes.
   *
   * <p>Thread-safe: stateless stack inspection.
   */
  static boolean isNativeWindowCall(StackTraceElement[] stack) {
    return isNativeLoop(stack, NATIVE_WINDOW_CALLS);
  }

  /**
   * True when the EDT is inside a modal dialog's native loop: {@code WDialogPeer.showModal} returns
   * only when the user closes the dialog, so the event that opened it "stalls" for as long as the
   * dialog stays open (the torrent-details dialog of a torrent link, Icebase #20673ed7668e,
   * frostwire/frostwire#1547). Only the frames above the native call count: an app frame there is
   * app work and is not tagged.
   *
   * <p>Thread-safe: stateless stack inspection.
   */
  static boolean isNativeModalDialogShow(StackTraceElement[] stack) {
    return isNativeLoop(stack, new String[][] {{"sun.awt.windows.WDialogPeer", "showModal"}});
  }

  /**
   * The stack's innermost frames, up to the first watchdog or app frame, include one of these
   * {class, method} calls.
   */
  private static boolean isNativeLoop(StackTraceElement[] stack, String[][] nativeCalls) {
    if (stack == null) {
      return false;
    }
    for (StackTraceElement frame : stack) {
      if (frame == null || frame.getClassName() == null) {
        continue;
      }
      String className = frame.getClassName();
      if (className.startsWith(WATCHDOG_PREFIX)) {
        return false;
      }
      for (String appPrefix : APP_FRAME_PREFIXES) {
        if (className.startsWith(appPrefix)) {
          return false;
        }
      }
      for (String[] call : nativeCalls) {
        if (call[0].equals(className) && call[1].equals(frame.getMethodName())) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * True when the EDT is blocked acquiring {@code SunToolkit.awtLock} inside Java2D's {@code
   * RenderQueue.lock}: the render-queue flusher holds that lock while it waits on the GPU driver
   * (OpenGL on Windows, Metal on macOS), so any drawing call on the EDT waits. Only the frames
   * above the lock wait count; app paint code below it (the caller) is expected, but an app frame
   * above it is not. Only the JDK takes awtLock, so app locks never match.
   *
   * <p>The EDT also waits on the GPU without the lock: Direct3D's {@code
   * D3DScreenUpdateManager.runUpdateNow} waits for the screen update, and the {@code RenderQueue}
   * classes' {@code flushNow}, {@code flushAndInvokeNow} and {@code flushBuffer} (Direct3D, OpenGL,
   * Metal) wait for the flusher or run the driver call. Those frames count too (Icebase
   * #2b1089fbcfa1 and #7f60e8dd6328, frostwire/frostwire#1306).
   *
   * <p>Thread-safe: stateless stack inspection.
   */
  static boolean isRenderQueueLockWait(StackTraceElement[] stack) {
    if (stack == null) {
      return false;
    }
    boolean waitingOnAwtLock = false;
    for (StackTraceElement frame : stack) {
      if (frame == null || frame.getClassName() == null) {
        continue;
      }
      String className = frame.getClassName();
      if (className.startsWith(WATCHDOG_PREFIX)) {
        return false;
      }
      for (String appPrefix : APP_FRAME_PREFIXES) {
        if (className.startsWith(appPrefix)) {
          return false;
        }
      }
      if (isGpuFlushFrame(className, frame.getMethodName())) {
        return true;
      }
      if ("sun.awt.SunToolkit".equals(className) && "awtLock".equals(frame.getMethodName())) {
        waitingOnAwtLock = true;
      } else if (waitingOnAwtLock
          && "sun.java2d.pipe.RenderQueue".equals(className)
          && "lock".equals(frame.getMethodName())) {
        return true;
      }
    }
    return false;
  }

  /** A JDK Java2D frame that waits for the GPU pipeline, see {@link #isRenderQueueLockWait}. */
  private static boolean isGpuFlushFrame(String className, String method) {
    if (!className.startsWith("sun.java2d.")) {
      return false;
    }
    if (className.endsWith("RenderQueue") || className.contains("RenderQueue$QueueFlusher")) {
      return "flushNow".equals(method)
          || "flushAndInvokeNow".equals(method)
          || "flushBuffer".equals(method);
    }
    return className.endsWith("ScreenUpdateManager") && "runUpdateNow".equals(method);
  }

  /**
   * True when the EDT stack still shows the watchdog dispatching an event. False means the stalled
   * event finished between the timer firing and the stack being sampled (the EDT is idle or on a
   * new event's pump), so the stack says nothing about what stalled.
   *
   * <p>Read from the top: an EDT waiting in {@code EventQueue.getNextEvent} is idle even when a
   * watched dispatch sits further down, as when the stalled event opened a modal dialog and the
   * dialog's nested event loop is now waiting. The frames below still name the event that ran long,
   * but not the work that made it slow.
   *
   * <p>Thread-safe: stateless stack inspection.
   */
  static boolean isInsideWatchedDispatch(StackTraceElement[] stack) {
    if (stack == null) {
      return false;
    }
    for (StackTraceElement frame : stack) {
      if (frame == null || frame.getClassName() == null) {
        continue;
      }
      if ("java.awt.EventQueue".equals(frame.getClassName())
          && "getNextEvent".equals(frame.getMethodName())) {
        return false;
      }
      if (frame.getClassName().startsWith(WATCHDOG_PREFIX)
          && "dispatchEvent".equals(frame.getMethodName())) {
        return true;
      }
    }
    return false;
  }

  private static final String SHELL_FOLDER_PREFIX = "sun.awt.shell.";

  /**
   * True when the stalled event is stuck in the JDK's shell-folder layer (e.g. JFileChooser listing
   * or checking access to a slow, network or cloud-placeholder folder through {@code
   * sun.awt.shell.*}, including the Windows COM thread) with no app code involved. Only the frames
   * above the innermost watchdog dispatch are considered: those belong to the stalled event, while
   * app frames further down (the code that opened a modal dialog) do not disqualify it. Any app
   * frame in the stalled event's own frames does.
   *
   * <p>Thread-safe: stateless stack inspection.
   */
  static boolean isJdkShellFolderStall(StackTraceElement[] stack) {
    if (stack == null) {
      return false;
    }
    boolean hasShellFolder = false;
    for (StackTraceElement frame : stack) {
      if (frame == null || frame.getClassName() == null) {
        continue;
      }
      String className = frame.getClassName();
      if (className.startsWith(WATCHDOG_PREFIX)) {
        return hasShellFolder;
      }
      for (String appPrefix : APP_FRAME_PREFIXES) {
        if (className.startsWith(appPrefix)) {
          return false;
        }
      }
      if (className.startsWith(SHELL_FOLDER_PREFIX)) {
        hasShellFolder = true;
      }
    }
    return false;
  }

  private static final String FINALIZER_CLASS = "com.limegroup.gnutella.gui.Finalizer";

  /**
   * True when the EDT is inside {@code Finalizer.shutdown}, i.e. handling the event that starts the
   * app's exit sequence. Stateless stack inspection, safe from any thread.
   */
  static boolean isShutdownSequence(StackTraceElement[] stack) {
    if (stack == null) {
      return false;
    }
    for (StackTraceElement frame : stack) {
      if (frame != null
          && FINALIZER_CLASS.equals(frame.getClassName())
          && "shutdown".equals(frame.getMethodName())) {
        return true;
      }
    }
    return false;
  }

  private static final String JAVA2D_PREFIX = "sun.java2d.";
  private static final String SWING_PREFIX = "javax.swing.";
  private static final String FLATLAF_PREFIX = "com.formdev.";
  private static final String WATCHDOG_PREFIX = "com.frostwire.util.StrictEdtMode";
  private static final String[] APP_FRAME_PREFIXES = {
    "com.frostwire.", "com.limegroup.", "org.limewire."
  };

  /**
   * First element of a {@link #WINDOWS_TOOLKIT_ONLY_STALLS} signature whose top frames vary: any
   * number of JDK frames ({@link #JDK_FRAME_PREFIXES}) may sit above the rest of the signature.
   */
  static final String ANY_JDK_FRAMES = "*";

  private static final String[] JDK_FRAME_PREFIXES = {"java.", "javax.", "sun.", "jdk."};

  /**
   * Stalled events spent entirely inside a Windows toolkit call FrostWire neither makes nor can
   * change, sampled while the machine or the toolkit thread was busy. Each entry is the exact
   * stalled segment as "class.method", top of stack first. Icebase drops the same signatures at
   * ingest (frostwire-cloud {@code icebase.frostwire.com/src/report_filter.php}); keep both lists
   * in sync.
   */
  static final String[][] WINDOWS_TOOLKIT_ONLY_STALLS = {
    // The cursor manager's own periodic update, posted by the toolkit: finding the window under
    // the cursor, or setting the cursor on it (Icebase #ee3999fb71eb).
    {
      "sun.awt.windows.WGlobalCursorManager.findHeavyweightUnderCursor",
      "sun.awt.GlobalCursorManager._updateCursor",
      "sun.awt.GlobalCursorManager$NativeUpdater.run"
    },
    {
      "sun.awt.windows.WGlobalCursorManager.setCursor",
      "sun.awt.GlobalCursorManager._updateCursor",
      "sun.awt.GlobalCursorManager$NativeUpdater.run"
    },
    // Validation start of a native window resize event.
    {
      "sun.awt.windows.WComponentPeer.beginValidate",
      "java.awt.Container.validate",
      "java.awt.Window.dispatchEventImpl",
      "java.awt.Component.dispatchEvent"
    },
    // The toolkit asking Windows whether to show the touch keyboard, which AWT does for every mouse
    // release on a component before any listener sees it (Icebase #81f177418e06, GitHub #1438).
    {
      "sun.awt.windows.WToolkit.showTouchKeyboard",
      "sun.awt.windows.WToolkit.showOrHideTouchKeyboard",
      "java.awt.Component.dispatchEventImpl",
      "java.awt.Container.dispatchEventImpl",
      "java.awt.Component.dispatchEvent",
      "java.awt.LightweightDispatcher.retargetMouseEvent",
      "java.awt.LightweightDispatcher.processMouseEvent",
      "java.awt.LightweightDispatcher.dispatchEvent",
      "java.awt.Container.dispatchEventImpl",
      "java.awt.Window.dispatchEventImpl",
      "java.awt.Component.dispatchEvent"
    },
    // The Windows input method (IME) deactivating on a focus change, before any focus listener
    // runs; the sample lands anywhere in the JDK code the native call goes back into.
    {
      ANY_JDK_FRAMES,
      "sun.awt.windows.WInputMethod.getNativeLocale",
      "sun.awt.windows.WInputMethod.getLocale",
      "sun.awt.windows.WInputMethod.deactivate",
      "sun.awt.im.InputContext.deactivateInputMethod",
      "sun.awt.im.InputContext.focusLost",
      "sun.awt.im.InputContext.dispatchEvent",
      "sun.awt.im.InputMethodContext.dispatchEvent",
      "java.awt.Component.dispatchEventImpl",
      "java.awt.Container.dispatchEventImpl",
      "java.awt.Component.dispatchEvent",
      "java.awt.KeyboardFocusManager.redispatchEvent",
      "java.awt.DefaultKeyboardFocusManager.typeAheadAssertions",
      "java.awt.DefaultKeyboardFocusManager.dispatchEvent",
      "java.awt.Component.dispatchEventImpl",
      "java.awt.Container.dispatchEventImpl",
      "java.awt.Component.dispatchEvent"
    },
    // The toolkit's own request to open the Windows input method's candidate list while the user
    // types with an IME: posted by WInputMethod itself, with no FrostWire frame (Icebase
    // #cd014524ede8, GitHub #1351; 4 reports in 11 days, builds 337 and 338).
    {"sun.awt.windows.WInputMethod.openCandidateWindow", "sun.awt.windows.WInputMethod$1.run"},
    // The Windows input method handling a key event: the key goes to the IME before any key
    // listener, and the native call waits on Windows' text input service (Icebase
    // #04da2e144187, 15 ms of EDT CPU in the stall window). Not Windows-only in name: the macOS
    // signature below is the same kind of stall and shares this list.
    {
      ANY_JDK_FRAMES,
      "sun.awt.windows.WInputMethod.handleNativeIMEEvent",
      "sun.awt.windows.WInputMethod.dispatchEvent",
      "sun.awt.im.InputContext.dispatchEvent",
      "sun.awt.im.InputMethodContext.dispatchEvent",
      "java.awt.Component.dispatchEventImpl",
      "java.awt.Container.dispatchEventImpl",
      "java.awt.Component.dispatchEvent",
      "java.awt.KeyboardFocusManager.redispatchEvent",
      "java.awt.DefaultKeyboardFocusManager.dispatchKeyEvent",
      "java.awt.DefaultKeyboardFocusManager.preDispatchKeyEvent",
      "java.awt.DefaultKeyboardFocusManager.typeAheadAssertions",
      "java.awt.DefaultKeyboardFocusManager.dispatchEvent",
      "java.awt.Component.dispatchEventImpl",
      "java.awt.Container.dispatchEventImpl",
      "java.awt.Window.dispatchEventImpl",
      "java.awt.Component.dispatchEvent"
    },
    // macOS: the first mouse event over a window makes the input context ask the system for the
    // installed input methods, a native call into AppKit that FrostWire does not make (Icebase
    // #f78543105350, 0 ms of EDT CPU in the stall window).
    {
      ANY_JDK_FRAMES,
      "sun.lwawt.macosx.CInputMethodDescriptor.nativeGetAvailableLocales",
      "sun.lwawt.macosx.CInputMethodDescriptor.getAvailableLocalesInternal",
      "sun.lwawt.macosx.CInputMethod.setLocale",
      "sun.lwawt.macosx.CInputMethod.setLocale",
      "sun.awt.im.InputContext.getInputMethodInstance",
      "sun.awt.im.InputContext.getInputMethod",
      "sun.awt.im.InputContext.dispatchEvent",
      "sun.awt.im.InputMethodContext.dispatchEvent",
      "java.awt.Component.dispatchEventImpl",
      "java.awt.Container.dispatchEventImpl",
      "java.awt.Component.dispatchEvent",
      "java.awt.LightweightDispatcher.retargetMouseEvent",
      "java.awt.LightweightDispatcher.retargetMouseEnterExit",
      "java.awt.LightweightDispatcher.trackMouseEnterExit",
      "java.awt.LightweightDispatcher.processMouseEvent",
      "java.awt.LightweightDispatcher.dispatchEvent",
      "java.awt.Container.dispatchEventImpl",
      "java.awt.Window.dispatchEventImpl",
      "java.awt.Component.dispatchEvent"
    }
  };

  /** Frames where the EDT's event loop dispatches; frames above the first one are the stall. */
  private static final String[] DISPATCH_FRAME_PREFIXES = {
    "java.awt.EventQueue",
    "java.awt.EventDispatchThread",
    "java.awt.event.InvocationEvent",
    WATCHDOG_PREFIX
  };

  /**
   * True when the frames above the event dispatch are exactly one of {@link
   * #WINDOWS_TOOLKIT_ONLY_STALLS}. The same native call reached from FrostWire code or from a Swing
   * layout pass (where an app revalidate storm can be the cause, GitHub #1321) does not match, so
   * it is still reported.
   *
   * <p>Thread-safe: stateless stack inspection.
   */
  static boolean isWindowsToolkitOnlyStall(StackTraceElement[] stack) {
    if (stack == null) {
      return false;
    }
    java.util.List<String> segment = new java.util.ArrayList<>();
    for (StackTraceElement frame : stack) {
      if (frame == null || frame.getClassName() == null) {
        return false;
      }
      String className = frame.getClassName();
      boolean dispatch = false;
      for (String prefix : DISPATCH_FRAME_PREFIXES) {
        if (className.startsWith(prefix)) {
          dispatch = true;
          break;
        }
      }
      if (dispatch) {
        break;
      }
      segment.add(className + "." + frame.getMethodName());
    }
    for (String[] signature : WINDOWS_TOOLKIT_ONLY_STALLS) {
      if (matchesStallSignature(signature, segment)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether the stalled segment is the signature: exactly, or for a signature starting with {@link
   * #ANY_JDK_FRAMES}, the rest of the signature below only JDK frames.
   */
  private static boolean matchesStallSignature(String[] signature, java.util.List<String> segment) {
    java.util.List<String> frames = java.util.Arrays.asList(signature);
    if (frames.isEmpty() || !ANY_JDK_FRAMES.equals(frames.get(0))) {
      return frames.equals(segment);
    }
    java.util.List<String> tail = frames.subList(1, frames.size());
    int above = segment.size() - tail.size();
    if (above < 0 || !segment.subList(above, segment.size()).equals(tail)) {
      return false;
    }
    for (String frame : segment.subList(0, above)) {
      boolean jdk = false;
      for (String prefix : JDK_FRAME_PREFIXES) {
        jdk |= frame.startsWith(prefix);
      }
      if (!jdk) {
        return false;
      }
    }
    return true;
  }

  static boolean isMacMetalRenderPipelineStall(StackTraceElement[] stack) {
    if (stack == null) {
      return false;
    }
    for (StackTraceElement frame : stack) {
      if (frame != null
          && "sun.java2d.metal.MTLRenderQueue$QueueFlusher".equals(frame.getClassName())
          && "flushNow".equals(frame.getMethodName())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Pure JDK/Swing paint stall (render pipeline, not an app defect).
   *
   * <p>Thread-safe: stateless stack inspection, no shared mutable state.
   *
   * <p>True when the EDT is busy inside the Java2D software/hardware rasterizer ({@code
   * sun.java2d.*}) reached from Swing/AWT paint, with no FrostWire app frames on the stack. This
   * covers pure JDK paint stalls (MaskBlit/Blit via SpanShapeRenderer, image blits, glyph runs)
   * that can exceed the Strict-EDT threshold while RUNNABLE in native code. Any {@code
   * com.frostwire.*}, {@code com.limegroup.*} or {@code org.limewire.*} frame disqualifies the
   * exemption so real app work on the EDT still fails fast. The watchdog's own {@code
   * StrictEdtMode$TimingEventQueue.dispatchEvent} frame is always on the EDT stack and is ignored.
   */
  static boolean isRenderPipelineStall(StackTraceElement[] stack) {
    if (stack == null || stack.length == 0) {
      return false;
    }
    if (isMacMetalRenderPipelineStall(stack)) {
      return true;
    }
    boolean hasJava2dRaster = false;
    boolean hasSwingPaint = false;
    for (StackTraceElement frame : stack) {
      if (frame == null) {
        continue;
      }
      String className = frame.getClassName();
      if (className == null) {
        continue;
      }
      if (className.startsWith(WATCHDOG_PREFIX)) {
        continue;
      }
      for (String appPrefix : APP_FRAME_PREFIXES) {
        if (className.startsWith(appPrefix)) {
          return false;
        }
      }
      if (className.startsWith(JAVA2D_PREFIX)) {
        hasJava2dRaster = true;
      }
      if (className.startsWith(SWING_PREFIX)
          || className.startsWith(FLATLAF_PREFIX)
          || "sun.awt.SunGraphicsCallback".equals(className)
          || "java.awt.GraphicsCallback".equals(className)) {
        hasSwingPaint = true;
      } else if (className.startsWith("java.awt.")
          && frame.getMethodName() != null
          && frame.getMethodName().contains("paint")) {
        hasSwingPaint = true;
      }
    }
    return hasJava2dRaster && hasSwingPaint;
  }
}
