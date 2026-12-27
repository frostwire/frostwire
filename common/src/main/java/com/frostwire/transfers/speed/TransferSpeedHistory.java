/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import com.frostwire.transfers.TransferState;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * The in-memory speed history of one transfer: one sample per {@link #SAMPLE_MILLIS} (30 s) for the
 * last {@link #CAPACITY} samples (7 days), each with the average and the peak download and upload
 * speed, plus up to {@link #MAX_MARKERS} timestamped {@link SpeedEvent}s. Nothing is written to
 * disk; the history starts when the app does.
 *
 * <p>Feed it with {@link #observe} every second or so from a background thread; read it with {@link
 * #window} from any thread, the UI thread included. All methods are synchronized and cheap: the
 * samples live in primitive arrays that grow with the traffic (16 bytes a sample, at most about 315
 * KiB for 7 days, about 1 KB for a transfer that moves nothing).
 */
public final class TransferSpeedHistory {
  /** Length of one sample: 30 seconds. */
  public static final long SAMPLE_MILLIS = 30_000;

  /** Samples kept: 7 days of 30 second samples. */
  public static final int CAPACITY = 20_160;

  /** Event markers kept; the oldest goes first. */
  public static final int MAX_MARKERS = 256;

  /** Readings further apart than this are not spread over the gap between them. */
  static final long MAX_GAP_MILLIS = 2 * SAMPLE_MILLIS;

  private final SpeedSampleRing ring;
  private final SpeedAccumulator accumulator;
  private final ArrayDeque<SpeedMarker> markers = new ArrayDeque<>();
  private final int maxMarkers;
  private TransferState lastState;

  /** Creates an empty history with the default size: 7 days of samples, 256 markers. */
  public TransferSpeedHistory() {
    this(CAPACITY, MAX_MARKERS);
  }

  /**
   * Creates an empty history of a given size.
   *
   * @param capacity samples kept, at least 1
   * @param maxMarkers markers kept, at least 1
   */
  public TransferSpeedHistory(int capacity, int maxMarkers) {
    if (maxMarkers < 1) {
      throw new IllegalArgumentException("maxMarkers must be positive: " + maxMarkers);
    }
    this.ring = new SpeedSampleRing(capacity);
    this.accumulator = new SpeedAccumulator(SAMPLE_MILLIS, MAX_GAP_MILLIS, ring);
    this.maxMarkers = maxMarkers;
  }

  /**
   * Adds one reading of the transfer. A change of state that is a {@link SpeedEvent} adds a marker.
   *
   * @param nowMillis when the reading was taken, milliseconds since the epoch
   * @param totalDown the transfer's cumulative bytes received
   * @param totalUp the transfer's cumulative bytes sent
   * @param rateDown the engine's current download rate in bytes per second, or a negative value to
   *     derive it from the counters
   * @param rateUp the engine's current upload rate, or a negative value
   * @param state the transfer's state now; null leaves the markers alone
   */
  public synchronized void observe(
      long nowMillis,
      long totalDown,
      long totalUp,
      long rateDown,
      long rateUp,
      TransferState state) {
    accumulator.observe(nowMillis, totalDown, totalUp, rateDown, rateUp);
    if (state != null) {
      SpeedEvent event = SpeedEvent.between(lastState, state);
      if (event != null) {
        addMarker(new SpeedMarker(nowMillis, event));
      }
      lastState = state;
    }
  }

  /**
   * Adds an event marker by hand, for events the state alone does not show.
   *
   * @param timeMillis when it happened, milliseconds since the epoch
   * @param event what happened, not null
   */
  public synchronized void mark(long timeMillis, SpeedEvent event) {
    addMarker(new SpeedMarker(timeMillis, event));
  }

  private void addMarker(SpeedMarker marker) {
    markers.addLast(marker);
    while (markers.size() > maxMarkers) {
      markers.removeFirst();
    }
  }

  /**
   * The last state passed to {@link #observe}.
   *
   * @return the state, or null before the first one
   */
  public synchronized TransferState lastState() {
    return lastState;
  }

  /**
   * Number of samples stored, gaps included, not counting the one still being filled.
   *
   * @return 0 to the capacity
   */
  public synchronized int sampleCount() {
    return ring.size();
  }

  /** Memory the stored samples take. */
  synchronized long storedBytes() {
    return ring.storedBytes();
  }

  /** Forgets the oldest samples until the stored ones take at most {@code maxBytes}. */
  synchronized void trimTo(long maxBytes) {
    ring.trimTo(maxBytes);
  }

  /**
   * Start of the oldest sample, the one still being filled included.
   *
   * @return milliseconds since the epoch, or -1 when there is no sample yet
   */
  public synchronized long oldestMillis() {
    if (ring.size() > 0) {
      return ring.oldestSlot() * SAMPLE_MILLIS;
    }
    return accumulator.hasPartial() ? accumulator.partialSlot() * SAMPLE_MILLIS : -1;
  }

  /**
   * End of the newest measured time, the sample still being filled included.
   *
   * @return milliseconds since the epoch, or -1 when there is no sample yet
   */
  public synchronized long newestMillis() {
    if (accumulator.hasPartial()) {
      return accumulator.partialSlot() * SAMPLE_MILLIS + accumulator.partialMillis();
    }
    return ring.size() > 0 ? (ring.newestSlot() + 1) * SAMPLE_MILLIS : -1;
  }

  /**
   * The markers kept, oldest first.
   *
   * @return a copy
   */
  public synchronized List<SpeedMarker> markers() {
    return new ArrayList<>(markers);
  }

  /**
   * Copies the history between two times, merging consecutive samples so that at most {@code
   * maxPoints} points come back (one point per pixel column, say). Merged points start on multiples
   * of their length, so panning does not make them flicker. The sample still being filled is
   * included as the newest point, so the graph's live edge is at most a second old.
   *
   * @param fromMillis window start, milliseconds since the epoch
   * @param toMillis window end (exclusive), after {@code fromMillis}
   * @param maxPoints most points wanted, at least 1
   * @return the window; empty when no sample falls in it
   */
  public synchronized SpeedWindow window(long fromMillis, long toMillis, int maxPoints) {
    if (maxPoints < 1) {
      throw new IllegalArgumentException("maxPoints must be positive: " + maxPoints);
    }
    List<SpeedMarker> inWindow = new ArrayList<>();
    for (SpeedMarker m : markers) {
      if (m.timeMillis() >= fromMillis && m.timeMillis() < toMillis) {
        inWindow.add(m);
      }
    }
    boolean partial = accumulator.hasPartial();
    long firstStored = ring.size() > 0 ? ring.oldestSlot() : Long.MAX_VALUE;
    long lastStored = ring.size() > 0 ? ring.newestSlot() : Long.MIN_VALUE;
    long dataFirst = partial ? Math.min(firstStored, accumulator.partialSlot()) : firstStored;
    long dataLast = partial ? Math.max(lastStored, accumulator.partialSlot()) : lastStored;
    long fromSlot = Math.max(Math.floorDiv(fromMillis, SAMPLE_MILLIS), dataFirst);
    long toSlot = Math.min(Math.floorDiv(toMillis - 1, SAMPLE_MILLIS), dataLast);
    if (toMillis <= fromMillis || dataFirst == Long.MAX_VALUE || toSlot < fromSlot) {
      return emptyWindow(fromMillis, toMillis, inWindow);
    }
    long slots = toSlot - fromSlot + 1;
    int perPoint = (int) Math.max(1, (slots + maxPoints - 1) / maxPoints);
    long firstGroup = Math.floorDiv(fromSlot, perPoint);
    long lastGroup = Math.floorDiv(toSlot, perPoint);
    int points = (int) (lastGroup - firstGroup + 1);
    long[] times = new long[points];
    int[] down = new int[points];
    int[] up = new int[points];
    int[] peakDown = new int[points];
    int[] peakUp = new int[points];
    double sumDown = 0;
    double sumUp = 0;
    double totalDown = 0;
    double totalUp = 0;
    long measuredMillis = 0;
    for (int p = 0; p < points; p++) {
      long groupStart = (firstGroup + p) * perPoint;
      times[p] = groupStart * SAMPLE_MILLIS;
      long sDown = 0;
      long sUp = 0;
      int maxD = 0;
      int maxU = 0;
      int n = 0;
      long start = Math.max(groupStart, fromSlot);
      long end = Math.min(groupStart + perPoint - 1, toSlot);
      for (long s = start; s <= end; s++) {
        int d;
        int u;
        int pd;
        int pu;
        long millis;
        if (partial && s == accumulator.partialSlot()) {
          d = accumulator.partialDown();
          u = accumulator.partialUp();
          pd = accumulator.partialPeakDown();
          pu = accumulator.partialPeakUp();
          millis = accumulator.partialMillis();
        } else {
          int index = ring.indexOf(s);
          if (index < 0 || ring.down(index) == SpeedSampleRing.NO_DATA) {
            continue;
          }
          d = ring.down(index);
          u = ring.up(index);
          pd = ring.peakDown(index);
          pu = ring.peakUp(index);
          millis = SAMPLE_MILLIS;
        }
        n++;
        sDown += d;
        sUp += u;
        maxD = Math.max(maxD, pd);
        maxU = Math.max(maxU, pu);
        sumDown += d * (double) millis;
        sumUp += u * (double) millis;
        totalDown += d * (millis / 1000.0);
        totalUp += u * (millis / 1000.0);
        measuredMillis += millis;
      }
      if (n == 0) {
        down[p] = SpeedWindow.NO_DATA;
        up[p] = SpeedWindow.NO_DATA;
        peakDown[p] = SpeedWindow.NO_DATA;
        peakUp[p] = SpeedWindow.NO_DATA;
      } else {
        down[p] = (int) Math.round(sDown / (double) n);
        up[p] = (int) Math.round(sUp / (double) n);
        peakDown[p] = maxD;
        peakUp[p] = maxU;
      }
    }
    double avgDown = measuredMillis > 0 ? sumDown / measuredMillis : 0;
    double avgUp = measuredMillis > 0 ? sumUp / measuredMillis : 0;
    return new SpeedWindow(
        fromMillis,
        toMillis,
        perPoint * SAMPLE_MILLIS,
        times,
        down,
        up,
        peakDown,
        peakUp,
        avgDown,
        avgUp,
        Math.round(totalDown),
        Math.round(totalUp),
        inWindow);
  }

  private static SpeedWindow emptyWindow(long from, long to, List<SpeedMarker> markers) {
    return new SpeedWindow(
        from,
        to,
        SAMPLE_MILLIS,
        new long[0],
        new int[0],
        new int[0],
        new int[0],
        new int[0],
        0,
        0,
        0,
        0,
        markers);
  }
}
