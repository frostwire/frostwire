/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Where the CPU went while the EDT was stalled, measured over the same window as the stall's GC
 * numbers (frostwire/frostwire#1512). A sampled EDT stack that stops in a cheap frame says nothing
 * about the stall; these numbers tell which of four cases it was:
 *
 * <ul>
 *   <li>EDT CPU close to the window: the EDT was busy, the work is on the EDT.
 *   <li>EDT CPU low, process CPU high: the app's own threads starved the EDT; {@code cpu_threads}
 *       names them.
 *   <li>Both low, system load high: other processes took the machine.
 *   <li>Everything low: the process wasn't running at all (paged out, suspended); free physical
 *       memory tells paging apart.
 * </ul>
 *
 * Thread names are grouped like {@link ThreadCensus#groupName(String)}, so they carry no search
 * text or URLs. Needs the {@code jdk.management} module; each number it can't read is left out.
 */
public final class StallCpu {
  static final int MAX_THREAD_GROUPS = 5;

  private static final String JIT = "JitCompiler";
  private static final String GC = "GarbageCollector";

  private static final Comparator<ThreadCpu> BUSIEST_FIRST =
      Comparator.comparingLong(ThreadCpu::cpuMs).reversed().thenComparing(ThreadCpu::name);

  /** CPU counters at one moment. */
  public static final class Snapshot {
    final long edtCpuNs;
    final long processCpuNs;
    final long[] ids;
    final long[] cpuNs;
    final long[] allocated;

    /** What the JVM's own threads used so far, in nanoseconds; -1 when the JVM can't tell. */
    final long jitNs;

    final long gcCpuNs;

    Snapshot(long edtCpuNs, long processCpuNs, long[] ids, long[] cpuNs, long[] allocated) {
      this(edtCpuNs, processCpuNs, ids, cpuNs, allocated, -1, -1);
    }

    Snapshot(
        long edtCpuNs,
        long processCpuNs,
        long[] ids,
        long[] cpuNs,
        long[] allocated,
        long jitNs,
        long gcCpuNs) {
      this.edtCpuNs = edtCpuNs;
      this.processCpuNs = processCpuNs;
      this.ids = ids;
      this.cpuNs = cpuNs;
      this.allocated = allocated;
      this.jitNs = jitNs;
      this.gcCpuNs = gcCpuNs;
    }
  }

  /** A thread group and the CPU time its threads used in the window. Fields are JSON keys. */
  public static final class ThreadCpu {
    private final String name;
    private final long cpu_ms;

    ThreadCpu(String name, long cpuMs) {
      this.name = name;
      this.cpu_ms = cpuMs;
    }

    /**
     * Returns the thread group name, grouped as {@link ThreadCensus#groupName(String)} does so it
     * carries no search text or URLs.
     */
    public String name() {
      return name;
    }

    /**
     * Returns the CPU time, in milliseconds, used by the threads of this group inside the measured
     * window.
     */
    public long cpuMs() {
      return cpu_ms;
    }
  }

  /**
   * CPU and allocation use in a window. The census ranks allocation deltas, and CPU groups include
   * OtherJava (remaining live threads), JitCompiler (an estimate) and GarbageCollector and
   * Unattributed (the rest of the process, such as libtorrent) when available. System load is the
   * JVM's recent estimate at the end. Missing counters are null and omitted from the report.
   */
  public record Window(
      Integer edtCpuMs,
      Integer processCpuMs,
      Integer systemCpuPct,
      Integer physFreeMb,
      List<ThreadCpu> busiestThreads,
      ThreadCensus census) {
    /** A CPU-only sample, without allocation measurements. */
    public Window(
        Integer edtCpuMs,
        Integer processCpuMs,
        Integer systemCpuPct,
        Integer physFreeMb,
        List<ThreadCpu> busiestThreads) {
      this(edtCpuMs, processCpuMs, systemCpuPct, physFreeMb, busiestThreads, null);
    }
  }

  private StallCpu() {}

  /**
   * The counters now, or null when they can't be read. Also asks for the system CPU load once, so
   * that the reading at the end of the window has a previous sample to compare with.
   */
  public static Snapshot take(Thread edt) {
    return take(edt, true);
  }

  private static Snapshot take(Thread edt, boolean primeSystemLoad) {
    try {
      ThreadMXBean threads = ManagementFactory.getThreadMXBean();
      long[] ids = threads.getAllThreadIds();
      long[] cpu = HotSpot.AVAILABLE ? HotSpot.threadCpuTimes(threads, ids) : null;
      long[] allocated = ThreadCensus.allocatedBytes(threads, ids);
      long edtCpu = threadCpuNs(edt);
      long processCpu = HotSpot.AVAILABLE ? HotSpot.processCpuTime() : -1;
      if (primeSystemLoad && HotSpot.AVAILABLE) {
        // Prime implementations that measure since the previous call. The JVM
        // does not guarantee an exact interval across platforms.
        HotSpot.systemCpuLoad();
      }
      return new Snapshot(edtCpu, processCpu, ids, cpu, allocated, jitNs(), gcCpuNs());
    } catch (RuntimeException | LinkageError e) {
      return null;
    }
  }

  /** CPU use between {@code start} and now, or null without a start. */
  public static Window since(Snapshot start, Thread edt) {
    if (start == null) {
      return null;
    }
    try {
      ThreadMXBean threads = ManagementFactory.getThreadMXBean();
      Snapshot end = take(edt, false);
      if (end == null) {
        return null;
      }
      Integer systemPct = null;
      Integer freeMb = null;
      if (HotSpot.AVAILABLE) {
        double load = HotSpot.systemCpuLoad();
        if (load >= 0) {
          systemPct = (int) Math.round(Math.min(1, load) * 100);
        }
        long free = HotSpot.freeMemoryBytes();
        if (free >= 0) {
          freeMb = (int) Math.min(Integer.MAX_VALUE, free / (1024 * 1024));
        }
      }
      return between(start, end, ThreadCensus.names(threads, end.ids), systemPct, freeMb);
    } catch (RuntimeException | LinkageError e) {
      return null;
    }
  }

  static Window between(
      Snapshot start, Snapshot end, String[] names, Integer systemPct, Integer freeMb) {
    long[] cpu = deltas(start.ids, start.cpuNs, end.ids, end.cpuNs);
    Integer edtMs = deltaMs(start.edtCpuNs, end.edtCpuNs);
    Integer processMs = deltaMs(start.processCpuNs, end.processCpuNs);
    return new Window(
        edtMs != null && edtMs > 3_600_000 ? null : edtMs,
        processMs,
        systemPct,
        freeMb,
        cpu == null
            ? List.of()
            : accounted(
                names,
                cpu,
                processMs,
                deltaMs(start.jitNs, end.jitNs),
                deltaMs(start.gcCpuNs, end.gcCpuNs)),
        ThreadCensus.from(names, deltas(start.ids, start.allocated, end.ids, end.allocated)));
  }

  // Icebase takes five groups: the four largest, or three and OtherJava, and the residual. The
  // JVM's own threads compete with ours for a place (#1692: most of a busy process had no name).
  // Include all measurable Java CPU before rounding, even sub-ms groups and threads too far down
  // the list to name separately.
  private static List<ThreadCpu> accounted(
      String[] names, long[] cpu, Integer processMs, Integer jitMs, Integer gcMs) {
    List<ThreadCpu> ours = busiest(names, cpu);
    if (processMs == null) return ours;
    long javaNs = 0;
    for (int i = 0; i < names.length; i++) {
      if (names[i] != null && cpu[i] > 0) javaNs += cpu[i];
    }
    long other = TimeUnit.NANOSECONDS.toMillis(javaNs);
    long unseen = Math.max(0, processMs - other);
    long gc = gcMs == null ? 0 : Math.min(gcMs, unseen);
    // The JVM counts compile time by the clock, so it is a guess at the CPU used. More than there
    // is to explain says nothing about the compiler's part, which then stays unattributed.
    long jit = jitMs == null || jitMs > unseen - gc ? 0 : jitMs;
    List<ThreadCpu> ranked = new ArrayList<>(ours);
    if (jit > 0) ranked.add(new ThreadCpu(JIT, jit));
    if (gc > 0) ranked.add(new ThreadCpu(GC, gc));
    ranked.sort(BUSIEST_FIRST);
    List<ThreadCpu> result = new ArrayList<>();
    for (ThreadCpu group : ranked) {
      boolean jvm = group.name().equals(JIT) || group.name().equals(GC);
      long left = jvm ? other : other - group.cpuMs();
      // The last free place goes to OtherJava when some of our threads are still unnamed.
      if (result.size() == MAX_THREAD_GROUPS - 1
          || (result.size() == MAX_THREAD_GROUPS - 2 && left > 0)) {
        break;
      }
      result.add(group);
      if (jvm) unseen -= group.cpuMs();
      other = left;
    }
    if (other > 0) result.add(new ThreadCpu("OtherJava", other));
    result.add(new ThreadCpu("Unattributed", unseen));
    return result;
  }

  // A new thread started within the window. An existing thread with an unreadable
  // baseline must never contribute its lifetime total.
  private static long[] deltas(long[] ids, long[] before, long[] endIds, long[] after) {
    if (before == null || after == null) return null;
    Map<Long, Long> baseline = new HashMap<>();
    for (int i = 0; i < ids.length; i++) baseline.put(ids[i], before[i]);
    long[] result = new long[endIds.length];
    for (int i = 0; i < endIds.length; i++) {
      long start = baseline.getOrDefault(endIds[i], 0L);
      result[i] = start < 0 || after[i] < start ? -1 : after[i] - start;
    }
    return result;
  }

  /**
   * The {@link #MAX_THREAD_GROUPS} thread groups that used the most CPU, most first, leaving out
   * groups that used none. {@code cpuNs} is parallel to {@code names}; a null name is a thread that
   * ended and isn't counted.
   */
  static List<ThreadCpu> busiest(String[] names, long[] cpuNs) {
    Map<String, Long> totals = new HashMap<>();
    for (int i = 0; i < names.length; i++) {
      if (names[i] != null && cpuNs[i] > 0) {
        totals.merge(ThreadCensus.groupName(names[i]), cpuNs[i], Long::sum);
      }
    }
    List<ThreadCpu> groups = new ArrayList<>();
    totals.forEach(
        (name, ns) -> {
          long ms = TimeUnit.NANOSECONDS.toMillis(ns);
          if (ms > 0) {
            groups.add(new ThreadCpu(name, ms));
          }
        });
    groups.sort(BUSIEST_FIRST);
    return groups.size() > MAX_THREAD_GROUPS
        ? List.copyOf(groups.subList(0, MAX_THREAD_GROUPS))
        : groups;
  }

  /** {@code end - start} in whole milliseconds, or null when either reading is missing. */
  public static Integer deltaMs(long startNs, long endNs) {
    if (startNs < 0 || endNs < startNs) {
      return null;
    }
    return (int) Math.min(Integer.MAX_VALUE, TimeUnit.NANOSECONDS.toMillis(endNs - startNs));
  }

  /** CPU time {@code thread} has used, in nanoseconds; -1 when the JVM can't tell. */
  public static long threadCpuNs(Thread thread) {
    try {
      ThreadMXBean threads = ManagementFactory.getThreadMXBean();
      return threadCpuTimeSupported(threads) ? threads.getThreadCpuTime(thread.threadId()) : -1;
    } catch (RuntimeException | LinkageError e) {
      return -1;
    }
  }

  /** Time spent compiling since the JVM started, or -1 when it can't tell. */
  private static long jitNs() {
    try {
      var compiler = ManagementFactory.getCompilationMXBean();
      return compiler != null && compiler.isCompilationTimeMonitoringSupported()
          ? TimeUnit.MILLISECONDS.toNanos(compiler.getTotalCompilationTime())
          : -1;
    } catch (RuntimeException | LinkageError e) {
      return -1;
    }
  }

  /** CPU time of the garbage collector's threads since the JVM started, or -1. */
  private static long gcCpuNs() {
    try {
      return ManagementFactory.getMemoryMXBean().getTotalGcCpuTime();
    } catch (RuntimeException | LinkageError e) {
      return -1; // Java 25 and older don't have it; the other counters still count.
    }
  }

  private static boolean threadCpuTimeSupported(ThreadMXBean threads) {
    return threads.isThreadCpuTimeSupported() && threads.isThreadCpuTimeEnabled();
  }

  /**
   * The HotSpot-specific counters, from {@code jdk.management}, in a class of their own so a
   * runtime without that module never links {@code com.sun.management}.
   */
  private static final class HotSpot {
    static final boolean AVAILABLE = ModuleLayer.boot().findModule("jdk.management").isPresent();

    static long[] threadCpuTimes(ThreadMXBean threads, long[] ids) {
      if (threads instanceof com.sun.management.ThreadMXBean hotSpot
          && threadCpuTimeSupported(threads)) {
        return hotSpot.getThreadCpuTime(ids);
      }
      return null;
    }

    private static com.sun.management.OperatingSystemMXBean os() {
      return ManagementFactory.getPlatformMXBean(com.sun.management.OperatingSystemMXBean.class);
    }

    static long processCpuTime() {
      return os().getProcessCpuTime();
    }

    /** Machine-wide CPU load from 0 to 1, or negative when not available yet. */
    static double systemCpuLoad() {
      return os().getCpuLoad();
    }

    static long freeMemoryBytes() {
      return os().getFreeMemorySize();
    }
  }
}
