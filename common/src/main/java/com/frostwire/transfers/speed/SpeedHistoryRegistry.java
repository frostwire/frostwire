/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import com.frostwire.transfers.TransferState;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The speed histories of all the transfers, one {@link TransferSpeedHistory} per key (the transfer
 * object itself, or its info hash). A sampler thread calls {@link #observe} for every transfer
 * about once a second, whether or not any screen shows it; the UI reads {@link #get}. Forget a
 * transfer with {@link #remove} (or {@link #retainAll}) when it is removed, so its history is
 * freed. All the histories together take at most a sixteenth of the memory the app may use: past
 * that, the longest ones forget their oldest samples. Thread-safe.
 *
 * @param <K> the key type; keys are compared with {@code equals}
 */
public final class SpeedHistoryRegistry<K> {
  private final ConcurrentMap<K, TransferSpeedHistory> histories = new ConcurrentHashMap<>();
  private final int capacity;
  private final int maxMarkers;
  private final long maxBytes;
  private final AtomicInteger readings = new AtomicInteger();

  /** Readings between two looks at the memory all the histories take. */
  static final int READINGS_PER_CHECK = 4096;

  /** Creates a registry whose histories keep 7 days of samples and 256 markers. */
  public SpeedHistoryRegistry() {
    this(TransferSpeedHistory.CAPACITY, TransferSpeedHistory.MAX_MARKERS);
  }

  /**
   * Creates a registry with a given history size.
   *
   * @param capacity samples kept per transfer, at least 1
   * @param maxMarkers markers kept per transfer, at least 1
   */
  public SpeedHistoryRegistry(int capacity, int maxMarkers) {
    this(capacity, maxMarkers, Runtime.getRuntime().maxMemory() / 16);
  }

  /** Creates a registry whose histories together take about {@code maxBytes} at most. */
  SpeedHistoryRegistry(int capacity, int maxMarkers, long maxBytes) {
    if (capacity < 1 || maxMarkers < 1) {
      throw new IllegalArgumentException("capacity and maxMarkers must be positive");
    }
    this.capacity = capacity;
    this.maxMarkers = maxMarkers;
    this.maxBytes = maxBytes;
  }

  /**
   * Adds one reading of a transfer, creating its history on first sight. See {@link
   * TransferSpeedHistory#observe}.
   *
   * @param key the transfer, not null
   * @param nowMillis when the reading was taken, milliseconds since the epoch
   * @param totalDown cumulative bytes received
   * @param totalUp cumulative bytes sent
   * @param rateDown the engine's download rate in bytes per second, or negative to derive it
   * @param rateUp the engine's upload rate in bytes per second, or negative to derive it
   * @param state the transfer's state, or null
   * @return the transfer's history
   */
  public TransferSpeedHistory observe(
      K key,
      long nowMillis,
      long totalDown,
      long totalUp,
      long rateDown,
      long rateUp,
      TransferState state) {
    TransferSpeedHistory history =
        histories.computeIfAbsent(key, k -> new TransferSpeedHistory(capacity, maxMarkers));
    history.observe(nowMillis, totalDown, totalUp, rateDown, rateUp, state);
    if (readings.incrementAndGet() % READINGS_PER_CHECK == 0) {
      trim();
    }
    return history;
  }

  /** Memory the samples of all the histories take. */
  long storedBytes() {
    long bytes = 0;
    for (TransferSpeedHistory history : histories.values()) {
      bytes += history.storedBytes();
    }
    return bytes;
  }

  /**
   * When the histories take too much, cuts the longest ones to one common size that brings the
   * total down to three quarters of the limit. Short histories are left alone.
   */
  private void trim() {
    List<TransferSpeedHistory> all = new ArrayList<>(histories.values());
    long[] sizes = all.stream().mapToLong(TransferSpeedHistory::storedBytes).sorted().toArray();
    if (Arrays.stream(sizes).sum() <= maxBytes) {
      return;
    }
    long left = maxBytes / 4 * 3;
    long limit = 0;
    for (int i = 0; i < sizes.length; i++) {
      limit = left / (sizes.length - i);
      if (sizes[i] > limit) {
        break;
      }
      left -= sizes[i];
    }
    for (TransferSpeedHistory history : all) {
      history.trimTo(limit);
    }
  }

  /**
   * The history of a transfer.
   *
   * @param key the transfer
   * @return its history, or null when it was never observed or was removed
   */
  public TransferSpeedHistory get(K key) {
    return key == null ? null : histories.get(key);
  }

  /**
   * Forgets a transfer and frees its history.
   *
   * @param key the transfer
   * @return the history that was dropped, or null
   */
  public TransferSpeedHistory remove(K key) {
    return key == null ? null : histories.remove(key);
  }

  /**
   * Forgets every transfer not in {@code live}, for callers that only know the current list.
   *
   * @param live the transfers that still exist
   * @return how many histories were dropped
   */
  public int retainAll(Collection<? extends K> live) {
    Set<K> keep = new HashSet<>(live);
    int before = histories.size();
    histories.keySet().removeIf(k -> !keep.contains(k));
    return Math.max(0, before - histories.size());
  }

  /**
   * Number of transfers with a history.
   *
   * @return the count
   */
  public int size() {
    return histories.size();
  }

  /** Forgets every transfer. */
  public void clear() {
    histories.clear();
  }
}
