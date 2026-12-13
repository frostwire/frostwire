/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import com.frostwire.bittorrent.BTDownload;
import com.frostwire.transfers.speed.SpeedHistoryRegistry;
import com.frostwire.transfers.speed.TransferSpeedHistory;
import com.frostwire.util.Logger;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Records the speed history of every torrent from the moment it is added, whether or not the
 * transfer detail pane is open: a daemon thread reads each tracked torrent's byte counters, rates
 * and state once a second (cached libtorrent status, so no native round trip) into a {@link
 * SpeedHistoryRegistry}. A removed torrent is untracked and its history freed. History lives in
 * memory only. Thread-safe; nothing here runs on the EDT.
 */
public final class TransferSpeedSampler {
  private static final Logger LOG = Logger.getLogger(TransferSpeedSampler.class);
  private static final long PERIOD_MILLIS = 1000;
  private static final TransferSpeedSampler INSTANCE = new TransferSpeedSampler();

  private final SpeedHistoryRegistry<BTDownload> registry = new SpeedHistoryRegistry<>();
  private final Set<BTDownload> tracked = ConcurrentHashMap.newKeySet();
  private volatile ScheduledExecutorService executor;

  private TransferSpeedSampler() {}

  /**
   * The app's sampler.
   *
   * @return the shared instance
   */
  public static TransferSpeedSampler instance() {
    return INSTANCE;
  }

  /**
   * Starts recording a torrent; the sampling thread starts with the first one.
   *
   * @param dl the torrent; null is ignored
   */
  public void track(BTDownload dl) {
    if (dl == null) {
      return;
    }
    tracked.add(dl);
    ensureStarted();
  }

  /**
   * Stops recording a removed torrent and frees its history.
   *
   * @param dl the torrent; null is ignored
   */
  public void untrack(BTDownload dl) {
    if (dl == null) {
      return;
    }
    tracked.remove(dl);
    registry.remove(dl);
  }

  /**
   * The history of a torrent, for the speed graph.
   *
   * @param dl the torrent
   * @return its history, or null when it is not tracked or not sampled yet
   */
  public TransferSpeedHistory history(BTDownload dl) {
    return registry.get(dl);
  }

  private void ensureStarted() {
    if (executor != null) {
      return;
    }
    synchronized (this) {
      if (executor != null) {
        return;
      }
      ScheduledExecutorService ses =
          Executors.newSingleThreadScheduledExecutor(
              r -> {
                Thread t = new Thread(r, "TransferSpeedSampler");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
              });
      ses.scheduleAtFixedRate(this::sampleAll, 0, PERIOD_MILLIS, TimeUnit.MILLISECONDS);
      executor = ses;
    }
  }

  private void sampleAll() {
    long now = System.currentTimeMillis();
    for (BTDownload dl : tracked) {
      try {
        registry.observe(
            dl,
            now,
            dl.getTotalBytesReceived(),
            dl.getTotalBytesSent(),
            dl.getDownloadSpeed(),
            dl.getUploadSpeed(),
            dl.getState());
      } catch (Throwable t) {
        // One torrent going away mid-read must not stop the others, nor the timer.
        LOG.debug("speed sample failed: " + t.getMessage());
      }
    }
  }
}
