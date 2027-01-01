/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import com.frostwire.gui.PerformanceMode;
import com.frostwire.gui.PerformanceSuggestion;
import com.frostwire.jlibtorrent.LibTorrent;
import com.frostwire.search.relay.LocalIndexTable;
import com.frostwire.search.telluride.TellurideBuild;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.JdkWarmUp;
import com.frostwire.util.Logger;
import com.frostwire.util.WarmUpProgress;
import com.frostwire.util.http.HttpClient;
import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import com.limegroup.gnutella.util.FrostWireUtils;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.SwingUtilities;
import org.limewire.util.CommonUtils;

/**
 * Stores anonymous crash reports locally and uploads them outside the failing thread. Nothing is
 * queued, spooled or uploaded while the user has opted out of Icebase reports ({@link
 * IcebaseReports#enabled()}), and reports already on disk are deleted unsent.
 */
public final class CrashReportSpooler {
  private static final Logger LOG = Logger.getLogger(CrashReportSpooler.class);
  private static final Gson GSON = new Gson();
  private static final String ENDPOINT = "https://icebase.frostwire.com/";
  private static final int MAX_REPORTS = 5;

  /** Maximum stack depth in a report, also used when sampling a monitor owner. */
  public static final int MAX_FRAMES = 64;

  private static final int MAX_CAUSE_HOPS = 10;
  // Per-key flood control on the Icebase path: at most THROTTLE_MAX_PER_KEY reports
  // per key per rolling THROTTLE_WINDOW_MILLIS window. Fail open on any internal error.
  private static final int THROTTLE_MAX_PER_KEY = 5;
  private static final long THROTTLE_WINDOW_MILLIS = 60L * 60L * 1000L;
  private static final int THROTTLE_MAX_KEYS = 1000;
  private static final ConcurrentHashMap<String, Slot> THROTTLE_SLOTS = new ConcurrentHashMap<>();
  private static final ExecutorService UPLOAD_QUEUE =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread thread = new Thread(r, "CrashReportUploader");
            thread.setDaemon(true);
            return thread;
          });
  private static volatile CrashReportSpooler INSTANCE;

  private final File directory;
  private final HttpClient client;
  private final String appVersion;

  /**
   * {@link #DEV_TAG} in front of every report's class for runs outside a distribution, so their
   * reports get their own Icebase issues instead of mixing with users' (frostwire/frostwire#1368).
   */
  private final String runTag;

  private final int appBuild;

  /**
   * The first lookup runs the Telluride launcher and reads its output, which is why reports are
   * built on the uploader thread (frostwire/frostwire#1395).
   */
  private final Supplier<String> tellurideBuild;

  /**
   * Creates a spooler that stores crash reports as files in {@code directory} and uploads them with
   * {@code client}. The run tag is derived from the {@code fw.running.from.distribution} system
   * property and whether the app runs from IntelliJ.
   *
   * @param directory the spool directory holding the pending reports
   * @param client the HTTP client used for uploads; may be null for a spooler that only spools
   * @param appVersion the FrostWire version string to stamp on the reports
   * @param appBuild the FrostWire build number to stamp on the reports
   */
  public CrashReportSpooler(File directory, HttpClient client, String appVersion, int appBuild) {
    this(
        directory,
        client,
        appVersion,
        appBuild,
        runTag(
            System.getProperty("fw.running.from.distribution"),
            CommonUtils.isRunningFromIntelliJ()));
  }

  CrashReportSpooler(
      File directory, HttpClient client, String appVersion, int appBuild, String runTag) {
    this(directory, client, appVersion, appBuild, runTag, CrashReportSpooler::detectTellurideBuild);
  }

  CrashReportSpooler(
      File directory,
      HttpClient client,
      String appVersion,
      int appBuild,
      String runTag,
      Supplier<String> tellurideBuild) {
    this.directory = directory;
    this.client = client;
    this.appVersion = appVersion;
    this.appBuild = appBuild;
    this.runTag = runTag;
    this.tellurideBuild = tellurideBuild;
  }

  /**
   * Creates the singleton spooler on first call and queues, on the background upload queue, the
   * detection of the Telluride build and the upload of reports spooled by earlier runs. Failures
   * are logged and swallowed.
   */
  public static void start() {
    try {
      if (INSTANCE == null) {
        INSTANCE =
            new CrashReportSpooler(
                spoolDirectory(),
                HttpClientFactory.newInstance(HttpClientFactory.HttpContext.MISC),
                FrostWireUtils.getFrostWireVersion(),
                FrostWireUtils.getBuildNumber());
      }
      CrashReportSpooler spooler = INSTANCE;
      UPLOAD_QUEUE.execute(spooler::tellurideBuild);
      UPLOAD_QUEUE.execute(spooler::uploadPending);
    } catch (Throwable ignored) {
      LOG.info("Unable to initialize anonymous crash reporting", ignored);
    }
  }

  private static File spoolDirectory() {
    return new File(CommonUtils.getUserSettingsDir(), "crash-reports");
  }

  /**
   * Deletes every report waiting on disk, on the uploader thread so the caller (the Options pane or
   * the setup wizard, on the EDT) does no file I/O. Called when the user opts out of Icebase
   * reports, so nothing recorded before is sent later.
   */
  public static void discardPendingReports() {
    try {
      UPLOAD_QUEUE.execute(
          () -> {
            CrashReportSpooler spooler = INSTANCE;
            if (spooler != null) {
              spooler.discardPending();
            } else {
              new CrashReportSpooler(spoolDirectory(), null, "", 0, "", () -> "").discardPending();
            }
          });
    } catch (Throwable ignored) {
      LOG.info("Unable to discard pending anonymous reports", ignored);
    }
  }

  /** Queues a synthetic anonymous report for verifying the Icebase pipeline. */
  public static void submitTestReport() {
    if (!IcebaseReports.enabled()) {
      return;
    }
    try {
      start();
      CrashReportSpooler spooler = INSTANCE;
      if (spooler != null) {
        Throwable test = new Throwable();
        queue(spooler, s -> s.spool(test), "test crash");
      }
    } catch (Throwable ignored) {
      LOG.info("Unable to submit anonymous test crash report", ignored);
    }
  }

  /**
   * Records a crash for the Icebase anonymous crash reports: always counts it in the live-presence
   * heartbeat, then, if Icebase reporting is enabled and the per-cause throttle allows it, spools
   * the report and queues an upload on the background upload queue. Never throws; failures are
   * logged. Reports of the same cause are throttled, but the crash is still counted.
   *
   * @param problem the throwable to report
   */
  public static void record(Throwable problem) {
    try {
      // Counted even when the report is throttled: the session still crashed.
      LivePresenceHeartbeat.crashRecorded();
    } catch (Throwable ignored) {
      // Presence is best effort.
    }
    if (!IcebaseReports.enabled()) {
      return;
    }
    try {
      String throttleKey = throttleKeyFor(problem);
      if (!tryAcquire(throttleKey)) {
        LOG.debug("Throttled anonymous crash report for " + throttleKey);
        return;
      }
      CrashReportSpooler spooler = INSTANCE;
      if (spooler != null) {
        queue(spooler, s -> s.spool(problem), "crash");
      }
    } catch (Throwable ignored) {
      LOG.info("Unable to queue anonymous crash report", ignored);
    }
  }

  /**
   * Synchronously spools a crash report without requiring {@link #start()} to have run and without
   * attempting any upload. Intended for fatal paths that exit immediately after. Deliberately
   * unthrottled: a fatal report must never be dropped.
   */
  public static void recordSync(Throwable problem) {
    if (IcebaseReports.enabled()) {
      try {
        CrashReportSpooler spooler =
            new CrashReportSpooler(
                spoolDirectory(),
                null,
                FrostWireUtils.getFrostWireVersion(),
                FrostWireUtils.getBuildNumber());
        spooler.spool(problem);
      } catch (Throwable ignored) {
        LOG.info("Unable to synchronously spool anonymous crash report", ignored);
      }
    }
    try {
      LivePresenceHeartbeat.crashRecorded();
    } catch (Throwable ignored) {
      // Presence is best effort.
    }
  }

  static String throttleKeyFor(Throwable problem) {
    try {
      return problem == null ? "unknown" : problem.getClass().getName();
    } catch (Throwable ignored) {
      return "unknown";
    }
  }

  static boolean tryAcquire(String key) {
    return tryAcquire(key, System.currentTimeMillis());
  }

  static boolean tryAcquire(String key, long nowMillis) {
    try {
      String slotKey = key == null ? "unknown" : key;
      if (THROTTLE_SLOTS.size() > THROTTLE_MAX_KEYS) {
        THROTTLE_SLOTS.clear();
      }
      Slot slot =
          THROTTLE_SLOTS.computeIfAbsent(
              slotKey,
              k -> {
                Slot created = new Slot();
                created.windowStartMillis = nowMillis;
                return created;
              });
      synchronized (slot) {
        if (nowMillis < slot.windowStartMillis
            || nowMillis - slot.windowStartMillis >= THROTTLE_WINDOW_MILLIS) {
          slot.windowStartMillis = nowMillis;
          slot.count = 0;
        }
        if (slot.count < THROTTLE_MAX_PER_KEY) {
          slot.count++;
          return true;
        }
        return false;
      }
    } catch (Throwable ignored) {
      return true;
    }
  }

  private static final class Slot {
    long windowStartMillis;
    int count;
  }

  /** Queues an anonymous StrictMode violation report for Icebase. No-op until {@link #start()}. */
  public static void recordStrictMode(String violationClass, int violationCount) {
    recordStrictMode(violationClass, violationCount, null);
  }

  /** Queues the captured violating thread's stack, not the reporting thread's stack. */
  public static void recordStrictMode(
      String violationClass, int violationCount, StackTraceElement[] capturedStack) {
    recordStrictMode(violationClass, violationCount, capturedStack, null);
  }

  /** Adds the GC activity during the end of the stalled event, when it was measured. */
  public static void recordStrictMode(
      String violationClass,
      int violationCount,
      StackTraceElement[] capturedStack,
      GcWindow gcWindow) {
    recordStrictMode(violationClass, violationCount, capturedStack, gcWindow, null, null);
  }

  /** Adds the CPU window and the blocking monitor's class and owner stack when available. */
  public static void recordStrictMode(
      String violationClass,
      int violationCount,
      StackTraceElement[] capturedStack,
      GcWindow gcWindow,
      StallCpu.Window cpuWindow,
      Cause cause) {
    try {
      // Counted even when the report is throttled: the session still stalled.
      LivePresenceHeartbeat.stallRecorded();
    } catch (Throwable ignored) {
      // Presence is best effort.
    }
    PerformanceSuggestion.stallRecorded();
    if (!IcebaseReports.enabled()) {
      return;
    }
    try {
      if (!tryAcquire("strictmode:" + sanitizeViolationClass(violationClass))) {
        LOG.debug("Throttled anonymous strictmode report");
        return;
      }
      CrashReportSpooler spooler = INSTANCE;
      if (spooler != null) {
        queue(
            spooler,
            s ->
                s.spoolStrictMode(
                    violationClass, violationCount, capturedStack, gcWindow, cpuWindow, cause),
            "strictmode");
      }
    } catch (Throwable ignored) {
      LOG.info("Unable to queue anonymous strictmode report", ignored);
    }
  }

  /** Queues an anonymous EDT watchdog report for Icebase. No-op until {@link #start()}. */
  public static void recordWatchdog(int missedHeartbeats) {
    try {
      LivePresenceHeartbeat.stallRecorded();
    } catch (Throwable ignored) {
      // Presence is best effort.
    }
    PerformanceSuggestion.stallRecorded();
    if (!IcebaseReports.enabled()) {
      return;
    }
    try {
      if (!tryAcquire("watchdog")) {
        LOG.debug("Throttled anonymous watchdog report");
        return;
      }
      CrashReportSpooler spooler = INSTANCE;
      if (spooler != null) {
        queue(spooler, s -> s.spoolWatchdog(missedHeartbeats), "watchdog");
      }
    } catch (Throwable ignored) {
      LOG.info("Unable to queue anonymous watchdog report", ignored);
    }
  }

  void spool(Throwable problem) {
    if (problem == null) {
      return;
    }
    try {
      Files.createDirectories(directory.toPath());
      Path temporary = Files.createTempFile(directory.toPath(), "crash-", ".tmp");
      Files.writeString(temporary, GSON.toJson(reportFor(problem)), StandardCharsets.UTF_8);
      Path report =
          directory.toPath().resolve(temporary.getFileName().toString().replace(".tmp", ".json"));
      try {
        Files.move(temporary, report, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException ignored) {
        Files.move(temporary, report);
      }
      prune();
    } catch (Throwable ignored) {
      LOG.debug("Unable to spool crash report");
    }
  }

  void spoolStrictMode(String violationClass, int violationCount) {
    spoolStrictMode(violationClass, violationCount, null);
  }

  void spoolStrictMode(
      String violationClass, int violationCount, StackTraceElement[] capturedStack) {
    spoolStrictMode(violationClass, violationCount, capturedStack, null);
  }

  void spoolStrictMode(
      String violationClass,
      int violationCount,
      StackTraceElement[] capturedStack,
      GcWindow gcWindow) {
    spoolStrictMode(violationClass, violationCount, capturedStack, gcWindow, null);
  }

  void spoolStrictMode(
      String violationClass,
      int violationCount,
      StackTraceElement[] capturedStack,
      GcWindow gcWindow,
      StallCpu.Window cpuWindow) {
    spoolStrictMode(violationClass, violationCount, capturedStack, gcWindow, cpuWindow, null);
  }

  void spoolStrictMode(
      String violationClass,
      int violationCount,
      StackTraceElement[] capturedStack,
      GcWindow gcWindow,
      StallCpu.Window cpuWindow,
      Cause cause) {
    spoolPayload(
        strictModeReportFor(
            violationClass, violationCount, capturedStack, gcWindow, cpuWindow, cause));
  }

  /**
   * Garbage collections, and the time spent in them, during the last {@code windowMs} of a stalled
   * event. A stall whose window is mostly GC time was a heap problem, not slow code.
   */
  public record GcWindow(int count, int timeMs, int windowMs) {}

  void spoolWatchdog(int missedHeartbeats) {
    spoolPayload(watchdogReportFor(missedHeartbeats));
  }

  /**
   * Writes {@code payload} as a new report. The report is written to a temporary file first and
   * renamed, so the uploader never reads half a report; the temporary file never outlives this
   * call, even when serializing or writing fails (frostwire/frostwire#1493).
   */
  void spoolPayload(Object payload) {
    if (payload == null) {
      return;
    }
    try {
      String json = GSON.toJson(payload);
      Files.createDirectories(directory.toPath());
      Path temporary = Files.createTempFile(directory.toPath(), "crash-", ".tmp");
      try {
        Files.writeString(temporary, json, StandardCharsets.UTF_8);
        Path report =
            directory.toPath().resolve(temporary.getFileName().toString().replace(".tmp", ".json"));
        try {
          Files.move(temporary, report, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
          Files.move(temporary, report);
        }
      } finally {
        Files.deleteIfExists(temporary);
      }
      prune();
    } catch (Throwable ignored) {
      LOG.debug("Unable to spool crash report");
    }
  }

  private CrashReport reportFor(Throwable problem) {
    Frame[] frames = framesFor(problem.getStackTrace());
    Throwable root = rootCause(problem);
    return new CrashReport(
        appVersion,
        appBuild,
        System.getProperty("os.name", "unknown"),
        System.getProperty("os.version", "unknown"),
        System.getProperty("os.arch", "unknown"),
        System.getProperty("java.version", "unknown"),
        System.getProperty("java.runtime.version", "unknown"),
        System.getProperty("java.vendor", "unknown"),
        jlibtorrentVersion(),
        tellurideBuild(),
        Runtime.getRuntime().availableProcessors(),
        Runtime.getRuntime().maxMemory() / (1024 * 1024),
        memoryBucket(),
        heapUsedMb(),
        ThreadCensus.take(),
        runTag + problem.getClass().getName(),
        oomKind(problem),
        missingClass(problem),
        frames,
        root == null ? null : new Cause(root.getClass().getName(), root.getStackTrace()),
        UUID.randomUUID().toString().replace("-", ""));
  }

  /**
   * The deepest cause of {@code problem}, following {@link Throwable#getCause()} at most {@link
   * #MAX_CAUSE_HOPS} times and stopping at a cycle; null when it has no cause, so the report leaves
   * out the cause fields. Only the class and frames of the result are reported, never its message
   * (frostwire/frostwire#1576).
   */
  static Throwable rootCause(Throwable problem) {
    Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    seen.add(problem);
    Throwable root = problem;
    for (int hop = 0; hop < MAX_CAUSE_HOPS; hop++) {
      Throwable cause = root.getCause();
      if (cause == null || !seen.add(cause)) {
        break;
      }
      root = cause;
    }
    return root == problem ? null : root;
  }

  private static Frame[] framesFor(StackTraceElement[] trace) {
    Frame[] frames = new Frame[Math.min(trace.length, MAX_FRAMES)];
    for (int i = 0; i < frames.length; i++) {
      StackTraceElement element = trace[i];
      frames[i] =
          new Frame(element.getClassName(), element.getMethodName(), element.getLineNumber());
    }
    return frames;
  }

  private StrictModeReport strictModeReportFor(
      String violationClass,
      int violationCount,
      StackTraceElement[] capturedStack,
      GcWindow gcWindow,
      StallCpu.Window cpuWindow,
      Cause cause) {
    // An unusually long suspension can exceed Icebase's one-hour limit. Keep the
    // stack, but never shorten the window or substitute lifetime allocations.
    ThreadCensus census =
        gcWindow == null ? ThreadCensus.take() : cpuWindow == null ? null : cpuWindow.census();
    if (gcWindow != null && (gcWindow.windowMs() > 3_600_000 || gcWindow.count() > 1_000_000)) {
      gcWindow = null;
      cpuWindow = null;
      census = null;
    }
    return new StrictModeReport(
        appVersion,
        appBuild,
        System.getProperty("os.name", "unknown"),
        System.getProperty("os.version", "unknown"),
        System.getProperty("os.arch", "unknown"),
        System.getProperty("java.version", "unknown"),
        System.getProperty("java.runtime.version", "unknown"),
        System.getProperty("java.vendor", "unknown"),
        jlibtorrentVersion(),
        tellurideBuild(),
        Runtime.getRuntime().availableProcessors(),
        Runtime.getRuntime().maxMemory() / (1024 * 1024),
        memoryBucket(),
        heapUsedMb(),
        census,
        runTag + sanitizeViolationClass(violationClass, 200 - runTag.length()),
        clamp(violationCount, 1, 1000),
        capturedStack == null ? null : framesFor(capturedStack),
        cause,
        gcWindow,
        cpuWindow,
        UUID.randomUUID().toString().replace("-", ""));
  }

  private WatchdogReport watchdogReportFor(int missedHeartbeats) {
    return new WatchdogReport(
        appVersion,
        appBuild,
        System.getProperty("os.name", "unknown"),
        System.getProperty("os.version", "unknown"),
        System.getProperty("os.arch", "unknown"),
        System.getProperty("java.version", "unknown"),
        System.getProperty("java.runtime.version", "unknown"),
        System.getProperty("java.vendor", "unknown"),
        jlibtorrentVersion(),
        tellurideBuild(),
        Runtime.getRuntime().availableProcessors(),
        Runtime.getRuntime().maxMemory() / (1024 * 1024),
        memoryBucket(),
        heapUsedMb(),
        ThreadCensus.take(),
        clamp(missedHeartbeats, 1, 100),
        UUID.randomUUID().toString().replace("-", ""));
  }

  private static String sanitizeViolationClass(String violationClass) {
    return sanitizeViolationClass(violationClass, 200);
  }

  private static String sanitizeViolationClass(String violationClass, int limit) {
    if (violationClass == null) {
      return "unknown";
    }
    StringBuilder ascii = new StringBuilder(Math.min(violationClass.length(), limit));
    for (int i = 0; i < violationClass.length() && ascii.length() < limit; i++) {
      char c = violationClass.charAt(i);
      ascii.append(c >= 0x20 && c <= 0x7E ? c : '?');
    }
    return ascii.length() == 0 ? "unknown" : ascii.toString();
  }

  /** Seconds since the JVM started, or null when the runtime can't say. */
  private static Long uptimeSeconds() {
    try {
      return ManagementFactory.getRuntimeMXBean().getUptime() / 1000;
    } catch (RuntimeException | LinkageError e) {
      return null;
    }
  }

  private static int clamp(int value, int min, int max) {
    return Math.max(min, Math.min(max, value));
  }

  private String jlibtorrentVersion() {
    try {
      return LibTorrent.jlibtorrentVersion();
    } catch (Throwable ignored) {
      return "unavailable";
    }
  }

  /** The Telluride build once a thread other than the EDT has looked it up, or null. */
  private volatile String tellurideBuildResolved;

  /**
   * The Telluride build for a report. The first lookup runs the Telluride launcher as a process,
   * which can take seconds (Icebase #d8f5dd69c221: the fatal-bug path built a report on the EDT and
   * spawned it there), so on the EDT it is never started: the value is "unavailable" until a
   * background thread has looked it up ({@link #start()} does it at startup).
   */
  private String tellurideBuild() {
    String resolved = tellurideBuildResolved;
    if (resolved != null) {
      return resolved;
    }
    if (SwingUtilities.isEventDispatchThread()) {
      return "unavailable";
    }
    try {
      resolved = tellurideBuild.get();
    } catch (Throwable ignored) {
      resolved = "unavailable";
    }
    tellurideBuildResolved = resolved;
    return resolved;
  }

  private static String detectTellurideBuild() {
    Integer build = TellurideBuild.detect(FrostWireUtils.getTellurideLauncherFile());
    return build == null ? "unavailable" : Integer.toString(build);
  }

  /**
   * Builds the report and uploads it on the uploader thread, never the caller's. Building one can
   * run the Telluride launcher, and the callers include the EDT (the About window's test report)
   * and threads reporting a frozen EDT (frostwire/frostwire#1395). recordSync stays synchronous for
   * fatal paths.
   */
  private static void queue(
      CrashReportSpooler spooler, Consumer<CrashReportSpooler> spool, String kind) {
    UPLOAD_QUEUE.execute(
        () -> {
          // The user may have opted out since the report was queued.
          if (!IcebaseReports.enabled()) {
            spooler.discardPending();
            return;
          }
          try {
            spool.accept(spooler);
            LOG.info("Automatically queued anonymous " + kind + " report for Icebase");
          } catch (Throwable t) {
            LOG.info("Unable to queue anonymous " + kind + " report", t);
          }
          spooler.uploadPending();
        });
  }

  /** A temporary report this old was left by an earlier run that failed while writing it. */
  private static final long STALE_TEMPORARY_MILLIS = 60L * 60L * 1000L;

  private void prune() throws Exception {
    long staleBefore = System.currentTimeMillis() - STALE_TEMPORARY_MILLIS;
    try (var files = Files.list(directory.toPath())) {
      files
          .filter(path -> path.getFileName().toString().endsWith(".tmp"))
          .filter(path -> lastModified(path) < staleBefore)
          .forEach(path -> path.toFile().delete());
    }
    try (var files = Files.list(directory.toPath())) {
      var reports =
          files
              .filter(path -> path.getFileName().toString().endsWith(".json"))
              .sorted(Comparator.comparingLong(this::lastModified))
              .toList();
      reports.stream()
          .limit(Math.max(0, reports.size() - MAX_REPORTS))
          .forEach(path -> path.toFile().delete());
    }
  }

  private long lastModified(Path path) {
    return path.toFile().lastModified();
  }

  private String memoryBucket() {
    long megabytes = Runtime.getRuntime().maxMemory() / (1024 * 1024);
    if (megabytes < 128) return "lt_128m";
    if (megabytes < 512) return "128_512m";
    if (megabytes < 2048) return "512m_2g";
    return "gte_2g";
  }

  /** Java heap in use now, in MB. */
  static int heapUsedMb() {
    Runtime runtime = Runtime.getRuntime();
    return (int) ((runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024));
  }

  static final String DEV_TAG = "dev:";

  /**
   * The tag for this run: {@link #DEV_TAG} when the launcher says it isn't a distribution ({@code
   * gradle run} sets {@code fw.running.from.distribution=false}) or it runs from an IDE. Release
   * launchers set the flag to true; one that sets nothing counts as a release.
   */
  static String runTag(String distributionFlag, boolean fromIde) {
    if ("true".equals(distributionFlag)) {
      return "";
    }
    return "false".equals(distributionFlag) || fromIde ? DEV_TAG : "";
  }

  private static final Pattern CLASS_NAME =
      Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)*");

  /**
   * The class a NoClassDefFoundError or ClassNotFoundException names, as a dotted class name, or
   * null for any other problem. Only a value that is a Java class name is reported, never the rest
   * of the message.
   */
  static String missingClass(Throwable problem) {
    if (problem instanceof ClassFormatError) {
      return malformedClass(problem);
    }
    if (!(problem instanceof NoClassDefFoundError)
        && !(problem instanceof ClassNotFoundException)) {
      return null;
    }
    String message = problem.getMessage();
    if (message == null) {
      return null;
    }
    message = message.trim();
    String initializationFailed = "Could not initialize class ";
    if (message.startsWith(initializationFailed)) {
      message = message.substring(initializationFailed.length());
    }
    String name = message.replace('/', '.');
    return name.length() <= 200 && CLASS_NAME.matcher(name).matches() ? name : null;
  }

  /**
   * The class a ClassFormatError says it could not define, from the JVM's message ("Incompatible
   * magic value 1 in class file com/foo/Bar"), as a dotted class name, or null when the message
   * names none (a "Truncated class file" does not). Only a Java class name is reported
   * (frostwire/frostwire#1541).
   */
  private static String malformedClass(Throwable problem) {
    String message = problem.getMessage();
    if (message == null) {
      return null;
    }
    Matcher matcher = MALFORMED_CLASS_FILE.matcher(message);
    if (!matcher.find()) {
      return null;
    }
    String name = matcher.group(1).replace('/', '.');
    return name.length() <= 200 && CLASS_NAME.matcher(name).matches() ? name : null;
  }

  private static final Pattern MALFORMED_CLASS_FILE =
      Pattern.compile("class file ([A-Za-z0-9_$./]+)");

  /**
   * What an OutOfMemoryError ran out of, from the JVM's message, or null for any other problem.
   * Only this fixed name is reported, never the message.
   */
  static String oomKind(Throwable problem) {
    if (!(problem instanceof OutOfMemoryError)) {
      return null;
    }
    String message = problem.getMessage() == null ? "" : problem.getMessage();
    if (message.contains("Java heap space")) return "heap";
    if (message.contains("GC overhead limit exceeded")) return "gc_overhead";
    if (message.contains("Compressed class space")) return "compressed_class";
    if (message.contains("Metaspace")) return "metaspace";
    if (message.contains("unable to create native thread")) return "native_thread";
    if (message.contains("irect buffer memory")) return "direct_buffer";
    if (message.contains("Requested array size exceeds VM limit")) return "array_size";
    return "other";
  }

  /**
   * Uploads the reports waiting on disk, oldest first, or deletes them unsent when the user has
   * opted out of Icebase reports.
   */
  void uploadPending() {
    if (!IcebaseReports.enabled()) {
      discardPending();
      return;
    }
    if (client == null || !directory.isDirectory()) return;
    try (var files = Files.list(directory.toPath())) {
      files
          .filter(path -> path.getFileName().toString().endsWith(".json"))
          .sorted(Comparator.comparingLong(this::lastModified))
          .forEach(this::upload);
    } catch (Throwable ignored) {
      LOG.debug("Unable to upload crash reports");
    }
  }

  private void upload(Path report) {
    try {
      // Checked for each report: the user may opt out while earlier ones are uploading.
      if (!IcebaseReports.enabled()) {
        Files.deleteIfExists(report);
        return;
      }
      String content = Files.readString(report, StandardCharsets.UTF_8);
      client.post(ENDPOINT, 6000, content, "application/json; charset=utf-8");
      Files.deleteIfExists(report);
    } catch (Throwable ignored) {
      LOG.debug("Unable to upload crash report");
    }
  }

  /** Deletes every report, and every partly written one, waiting in the spool directory. */
  void discardPending() {
    if (!directory.isDirectory()) {
      return;
    }
    try (var files = Files.list(directory.toPath())) {
      files
          .filter(
              path -> {
                String name = path.getFileName().toString();
                return name.endsWith(".json") || name.endsWith(".tmp");
              })
          .forEach(path -> path.toFile().delete());
    } catch (Throwable ignored) {
      LOG.debug("Unable to discard pending crash reports");
    }
  }

  /**
   * Why a report's own stack stopped where it did: the root exception of a crash with its stack, or
   * the lock a freeze waited for and the stack of the thread that held it.
   */
  public record Cause(String className, StackTraceElement[] stack) {
    private String reportedClass() {
      return sanitizeViolationClass(className);
    }

    private Frame[] reportedFrames() {
      return framesFor(stack);
    }
  }

  private static final class CrashReport {
    private final int schema_version = 1;
    private final String report_type = "crash";
    private final String platform = "desktop";
    private final String app_version;
    private final String app_build;
    private final String os_name;
    private final String os_version;
    private final String os_arch;
    private final String runtime_version;
    private final String jre_version;
    private final String java_vendor;
    private final String jlibtorrent_version;
    private final String telluride_build;
    private final String cpu_count;
    private final String max_memory_mb;
    private final String memory_bucket;
    private final int heap_used_mb;

    /** Null, and then left out of the JSON, when the thread census couldn't be taken. */
    private final Integer thread_count;

    private final Integer thread_peak;
    private final Integer thread_stack_mb;
    private final List<ThreadCensus.Group> thread_groups;

    /** How long the app had been running; null when it can't be read. */
    private final Long uptime_s;

    /** The startup warm-up's state; both null when it never started. */
    private final Boolean warmup_done;

    private final Long warmup_ms;

    /**
     * "full" or "lite", and whether Automatic chose it, so reports compare by mode
     * (frostwire/frostwire#1555).
     */
    private final String performance_mode;

    private final boolean performance_mode_auto;

    /**
     * The first text warm-up failure ("Class: message <- Class: message", home and user name
     * removed); null, and then left out of the JSON, when it never failed
     * (frostwire/frostwire#1587).
     */
    private final String text_warmup_failure;

    private final String exception_class;

    /** Null, and then left out of the JSON, for anything but an OutOfMemoryError. */
    private final String oom_kind;

    private final Long local_index_torrents;
    private final Long local_index_files_json_bytes;

    /** Null, and then left out of the JSON, for anything but a class loading error. */
    private final String missing_class;

    private final Frame[] stack_frames;

    /**
     * The root cause's class and top frames, never its message; both null, and then left out of the
     * JSON, when the exception has no cause (frostwire/frostwire#1576).
     */
    private final String cause_class;

    private final Frame[] cause_frames;
    private final String report_nonce;

    private CrashReport(
        String appVersion,
        int appBuild,
        String osName,
        String osVersion,
        String osArch,
        String runtimeVersion,
        String jreVersion,
        String javaVendor,
        String jlibtorrentVersion,
        String tellurideBuild,
        int cpuCount,
        long maxMemoryMb,
        String memoryBucket,
        int heapUsedMb,
        ThreadCensus threads,
        String exceptionClass,
        String oomKind,
        String missingClass,
        Frame[] stackFrames,
        Cause cause,
        String nonce) {
      this.app_version = appVersion;
      this.app_build = Integer.toString(appBuild);
      this.os_name = osName;
      this.os_version = osVersion;
      this.os_arch = osArch;
      this.runtime_version = runtimeVersion;
      this.jre_version = jreVersion;
      this.java_vendor = javaVendor;
      this.jlibtorrent_version = jlibtorrentVersion;
      this.telluride_build = tellurideBuild;
      this.cpu_count = Integer.toString(cpuCount);
      this.max_memory_mb = Long.toString(maxMemoryMb);
      this.memory_bucket = memoryBucket;
      this.heap_used_mb = heapUsedMb;
      this.thread_count = threads == null ? null : threads.count;
      this.thread_peak = threads == null ? null : threads.peak;
      this.thread_stack_mb = threads == null ? null : threads.stackMb;
      this.thread_groups = threads == null ? null : threads.groups;
      this.uptime_s = uptimeSeconds();
      WarmUpProgress.Snapshot warmUp = JdkWarmUp.progress();
      this.warmup_done = warmUp == null ? null : warmUp.done();
      this.warmup_ms = warmUp == null ? null : warmUp.elapsedMs();
      this.performance_mode = PerformanceMode.reportValue();
      this.performance_mode_auto = PerformanceMode.isAutomatic();
      this.text_warmup_failure = JdkWarmUp.firstTextWarmUpFailure();
      this.exception_class = exceptionClass;
      this.oom_kind = oomKind;
      LocalIndexTable.IndexTotals index = oomKind == null ? null : LocalIndexTable.cachedTotals();
      this.local_index_torrents =
          index == null || index.torrents() > 100_000_000L ? null : index.torrents();
      this.local_index_files_json_bytes =
          index == null || index.filesJsonBytes() > 1_099_511_627_776L
              ? null
              : index.filesJsonBytes();
      this.missing_class = missingClass;
      this.stack_frames = stackFrames;
      this.cause_class = cause == null ? null : cause.reportedClass();
      this.cause_frames = cause == null ? null : cause.reportedFrames();
      this.report_nonce = nonce;
    }
  }

  private static final class Frame {
    @SerializedName("class")
    private final String className;

    private final String method;
    private final int line;

    private Frame(String className, String method, int line) {
      this.className = className;
      this.method = method;
      this.line = line;
    }
  }

  private static final class StrictModeReport {
    private final int schema_version = 1;
    private final String report_type = "strictmode";
    private final String platform = "desktop";
    private final String app_version;
    private final String app_build;
    private final String os_name;
    private final String os_version;
    private final String os_arch;
    private final String runtime_version;
    private final String jre_version;
    private final String java_vendor;
    private final String jlibtorrent_version;
    private final String telluride_build;
    private final String cpu_count;
    private final String max_memory_mb;
    private final String memory_bucket;
    private final int heap_used_mb;

    /** Null, and then left out of the JSON, when the thread census couldn't be taken. */
    private final Integer thread_count;

    private final Integer thread_peak;
    private final Integer thread_stack_mb;
    private final List<ThreadCensus.Group> thread_groups;

    /** How long the app had been running; null when it can't be read. */
    private final Long uptime_s;

    /** The startup warm-up's state; both null when it never started. */
    private final Boolean warmup_done;

    private final Long warmup_ms;

    /**
     * "full" or "lite", and whether Automatic chose it, so reports compare by mode
     * (frostwire/frostwire#1555).
     */
    private final String performance_mode;

    private final boolean performance_mode_auto;

    /**
     * The first text warm-up failure ("Class: message <- Class: message", home and user name
     * removed); null, and then left out of the JSON, when it never failed
     * (frostwire/frostwire#1587).
     */
    private final String text_warmup_failure;

    private final String violation_class;
    private final int violation_count;
    private final Frame[] stack_frames;

    /** The lock the EDT waited for and its holder's stack; both null, and left out, without one. */
    private final String cause_class;

    private final Frame[] cause_frames;

    /** Null, and then left out of the JSON, when the stall's GC activity wasn't measured. */
    private final Integer gc_count;

    private final Integer gc_time_ms;
    private final Integer gc_window_ms;

    /** CPU use over the GC window; each is null, and left out, when it wasn't measured. */
    private final Integer edt_cpu_ms;

    private final Integer process_cpu_ms;
    private final Integer system_cpu_pct;
    private final Integer phys_free_mb;
    private final List<StallCpu.ThreadCpu> cpu_threads;

    private final String report_nonce;

    private StrictModeReport(
        String appVersion,
        int appBuild,
        String osName,
        String osVersion,
        String osArch,
        String runtimeVersion,
        String jreVersion,
        String javaVendor,
        String jlibtorrentVersion,
        String tellurideBuild,
        int cpuCount,
        long maxMemoryMb,
        String memoryBucket,
        int heapUsedMb,
        ThreadCensus threads,
        String violationClass,
        int violationCount,
        Frame[] stackFrames,
        Cause cause,
        GcWindow gcWindow,
        StallCpu.Window cpuWindow,
        String nonce) {
      this.app_version = appVersion;
      this.app_build = Integer.toString(appBuild);
      this.os_name = osName;
      this.os_version = osVersion;
      this.os_arch = osArch;
      this.runtime_version = runtimeVersion;
      this.jre_version = jreVersion;
      this.java_vendor = javaVendor;
      this.jlibtorrent_version = jlibtorrentVersion;
      this.telluride_build = tellurideBuild;
      this.cpu_count = Integer.toString(cpuCount);
      this.max_memory_mb = Long.toString(maxMemoryMb);
      this.memory_bucket = memoryBucket;
      this.heap_used_mb = heapUsedMb;
      this.thread_count = threads == null ? null : threads.count;
      this.thread_peak = threads == null ? null : threads.peak;
      this.thread_stack_mb = threads == null ? null : threads.stackMb;
      this.thread_groups = threads == null ? null : threads.groups;
      this.uptime_s = uptimeSeconds();
      WarmUpProgress.Snapshot warmUp = JdkWarmUp.progress();
      this.warmup_done = warmUp == null ? null : warmUp.done();
      this.warmup_ms = warmUp == null ? null : warmUp.elapsedMs();
      this.performance_mode = PerformanceMode.reportValue();
      this.performance_mode_auto = PerformanceMode.isAutomatic();
      this.text_warmup_failure = JdkWarmUp.firstTextWarmUpFailure();
      this.violation_class = violationClass;
      this.violation_count = violationCount;
      this.stack_frames = stackFrames;
      this.cause_class = cause == null ? null : cause.reportedClass();
      this.cause_frames = cause == null ? null : cause.reportedFrames();
      this.gc_count = gcWindow == null ? null : gcWindow.count();
      this.gc_time_ms = gcWindow == null ? null : gcWindow.timeMs();
      this.gc_window_ms = gcWindow == null ? null : gcWindow.windowMs();
      this.edt_cpu_ms = cpuWindow == null ? null : cpuWindow.edtCpuMs();
      this.process_cpu_ms = cpuWindow == null ? null : cpuWindow.processCpuMs();
      this.system_cpu_pct = cpuWindow == null ? null : cpuWindow.systemCpuPct();
      this.phys_free_mb = cpuWindow == null ? null : cpuWindow.physFreeMb();
      this.cpu_threads =
          cpuWindow == null || cpuWindow.busiestThreads().isEmpty()
              ? null
              : cpuWindow.busiestThreads();
      this.report_nonce = nonce;
    }
  }

  private static final class WatchdogReport {
    private final int schema_version = 1;
    private final String report_type = "watchdog";
    private final String platform = "desktop";
    private final String app_version;
    private final String app_build;
    private final String os_name;
    private final String os_version;
    private final String os_arch;
    private final String runtime_version;
    private final String jre_version;
    private final String java_vendor;
    private final String jlibtorrent_version;
    private final String telluride_build;
    private final String cpu_count;
    private final String max_memory_mb;
    private final String memory_bucket;
    private final int heap_used_mb;

    /** Null, and then left out of the JSON, when the thread census couldn't be taken. */
    private final Integer thread_count;

    private final Integer thread_peak;
    private final Integer thread_stack_mb;
    private final List<ThreadCensus.Group> thread_groups;

    /** How long the app had been running; null when it can't be read. */
    private final Long uptime_s;

    /** The startup warm-up's state; both null when it never started. */
    private final Boolean warmup_done;

    private final Long warmup_ms;

    /**
     * "full" or "lite", and whether Automatic chose it, so reports compare by mode
     * (frostwire/frostwire#1555).
     */
    private final String performance_mode;

    private final boolean performance_mode_auto;

    /**
     * The first text warm-up failure ("Class: message <- Class: message", home and user name
     * removed); null, and then left out of the JSON, when it never failed
     * (frostwire/frostwire#1587).
     */
    private final String text_warmup_failure;

    private final int missed_heartbeats;
    private final String report_nonce;

    private WatchdogReport(
        String appVersion,
        int appBuild,
        String osName,
        String osVersion,
        String osArch,
        String runtimeVersion,
        String jreVersion,
        String javaVendor,
        String jlibtorrentVersion,
        String tellurideBuild,
        int cpuCount,
        long maxMemoryMb,
        String memoryBucket,
        int heapUsedMb,
        ThreadCensus threads,
        int missedHeartbeats,
        String nonce) {
      this.app_version = appVersion;
      this.app_build = Integer.toString(appBuild);
      this.os_name = osName;
      this.os_version = osVersion;
      this.os_arch = osArch;
      this.runtime_version = runtimeVersion;
      this.jre_version = jreVersion;
      this.java_vendor = javaVendor;
      this.jlibtorrent_version = jlibtorrentVersion;
      this.telluride_build = tellurideBuild;
      this.cpu_count = Integer.toString(cpuCount);
      this.max_memory_mb = Long.toString(maxMemoryMb);
      this.memory_bucket = memoryBucket;
      this.heap_used_mb = heapUsedMb;
      this.thread_count = threads == null ? null : threads.count;
      this.thread_peak = threads == null ? null : threads.peak;
      this.thread_stack_mb = threads == null ? null : threads.stackMb;
      this.thread_groups = threads == null ? null : threads.groups;
      this.uptime_s = uptimeSeconds();
      WarmUpProgress.Snapshot warmUp = JdkWarmUp.progress();
      this.warmup_done = warmUp == null ? null : warmUp.done();
      this.warmup_ms = warmUp == null ? null : warmUp.elapsedMs();
      this.performance_mode = PerformanceMode.reportValue();
      this.performance_mode_auto = PerformanceMode.isAutomatic();
      this.text_warmup_failure = JdkWarmUp.firstTextWarmUpFailure();
      this.missed_heartbeats = missedHeartbeats;
      this.report_nonce = nonce;
    }
  }
}
