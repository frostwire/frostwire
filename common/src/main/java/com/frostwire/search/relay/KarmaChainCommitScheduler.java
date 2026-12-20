/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.concurrent.concurrent.ExecutorsHelper;
import com.frostwire.jlibtorrent.SessionManager;
import com.frostwire.util.Logger;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Background task that keeps the karma chain visible to other peers even when no downloads are
 * happening.
 *
 * <p>On each tick the scheduler:
 *
 * <ol>
 *   <li>Has the writer read the current Bitcoin epoch, the clock of received karma ({@link
 *       KarmaChainWriter#currentEpoch()}). It commits nothing: a chain commits only in epochs it
 *       endorses in, because a commitment for every idle epoch pushed its endorsements off the
 *       published pages within weeks.
 *   <li>Calls {@link KarmaChainPublisher#publishIfNeeded(com.frostwire.jlibtorrent.SessionManager)}
 *       so the pages stay in the DHT and peers can fetch the latest chain tail.
 * </ol>
 *
 * <p>While running, it also runs a tick right after each endorsement the writer appends, so a new
 * endorsement is published at once instead of on the next interval (frostwire/frostwire#1416).
 *
 * <p>Both steps fail-closed: any error is logged and swallowed. The chain never blocks on transient
 * network or DHT failures.
 *
 * <p>The scheduler uses a daemon {@link ScheduledExecutorService} from {@link ExecutorsHelper} so
 * it does not prevent JVM exit.
 *
 * <p><b>Thread-safety:</b> the scheduler's tasks run on the executor thread, which is independent
 * of the BTEngine thread that fires download completions. Both paths call the writer, which
 * serializes its own mutations through an internal lock.
 */
public final class KarmaChainCommitScheduler implements AutoCloseable {

  private static final Logger LOG = Logger.getLogger(KarmaChainCommitScheduler.class);

  private static final String THREAD_NAME = "karma-commit-scheduler";

  private final KarmaChainWriter writer;
  private final KarmaChainPublisher publisher;
  private final long intervalSec;
  private final DhtAdvertiser.Lifecycle lifecycle;
  private final Supplier<SessionManager> sessionSupplier;
  private final Runnable publishSoon = this::publishSoon;
  private final AtomicBoolean publishQueued = new AtomicBoolean();
  private volatile boolean running;
  private ScheduledExecutorService executor;
  private ScheduledFuture<?> task;

  /**
   * Creates a scheduler that resolves its DHT session from {@code BTEngine} and is never revoked.
   *
   * @param writer chain writer that reads the Bitcoin epoch on each tick; must not be null
   * @param publisher publishes the chain after each commit; must not be null
   * @param intervalSec seconds between ticks; must be positive
   * @throws IllegalArgumentException if an argument is null or the interval is not positive
   */
  public KarmaChainCommitScheduler(
      KarmaChainWriter writer, KarmaChainPublisher publisher, long intervalSec) {
    this(writer, publisher, intervalSec, () -> true);
  }

  /** The nonblocking predicate must identify this generation, not general network availability. */
  public KarmaChainCommitScheduler(
      KarmaChainWriter writer,
      KarmaChainPublisher publisher,
      long intervalSec,
      BooleanSupplier permitted) {
    this(
        writer,
        publisher,
        intervalSec,
        () -> {
          if (com.frostwire.bittorrent.BTEngine.ctx == null) {
            return null;
          }
          return com.frostwire.bittorrent.BTEngine.getInstance();
        },
        permitted);
  }

  /** Resolve the borrowed session on the worker, checking permission again after resolution. */
  public KarmaChainCommitScheduler(
      KarmaChainWriter writer,
      KarmaChainPublisher publisher,
      long intervalSec,
      Supplier<SessionManager> sessionSupplier,
      BooleanSupplier permitted) {
    if (writer == null) {
      throw new IllegalArgumentException("writer is null");
    }
    if (publisher == null) {
      throw new IllegalArgumentException("publisher is null");
    }
    if (intervalSec <= 0) {
      throw new IllegalArgumentException("intervalSec must be > 0");
    }
    this.writer = writer;
    this.publisher = publisher;
    this.intervalSec = intervalSec;
    if (sessionSupplier == null) {
      throw new IllegalArgumentException("sessionSupplier is null");
    }
    this.sessionSupplier = sessionSupplier;
    this.lifecycle = new DhtAdvertiser.Lifecycle(permitted);
  }

  /**
   * Start the periodic commit-and-publish task. No-op if already started or permanently stopped.
   * Use a fresh instance for a new generation.
   */
  public void start() {
    if (!lifecycle.getAsBoolean()) {
      return;
    }
    synchronized (lifecycle) {
      if (running || lifecycle.isClosed()) {
        return;
      }
      running = true;
      executor = ExecutorsHelper.newScheduledThreadPool(1, THREAD_NAME);
      task = executor.scheduleAtFixedRate(this::tick, 0, intervalSec, TimeUnit.SECONDS);
      writer.addEndorsementListener(publishSoon);
    }
    LOG.info("Karma commit scheduler started, interval=" + intervalSec + "s");
  }

  /**
   * Permanently revoke the task without waiting. An admitted provider call may finish, but the
   * writer and later publication stages recheck permission. This does not close the borrowed
   * writer, publisher, store or session.
   */
  public void stop() {
    synchronized (lifecycle) {
      lifecycle.close();
      running = false;
      writer.removeEndorsementListener(publishSoon);
      if (task != null) {
        task.cancel(false);
        task = null;
      }
      if (executor != null) {
        executor.shutdown();
      }
    }
  }

  @Override
  public void close() {
    stop();
  }

  /** Worker-only bounded drain after stop; false means a provider may still be using resources. */
  public boolean awaitStopped(long timeout, TimeUnit unit) throws InterruptedException {
    return lifecycle.awaitStopped(timeout, unit);
  }

  /** True between a successful start and stop. */
  public boolean isRunning() {
    return running && !lifecycle.isClosed();
  }

  /** Queues one tick on the scheduler's thread; endorsements in a burst share it. */
  private void publishSoon() {
    synchronized (lifecycle) {
      if (!running || lifecycle.isClosed() || !publishQueued.compareAndSet(false, true)) {
        return;
      }
      try {
        executor.execute(
            () -> {
              publishQueued.set(false);
              tick();
            });
      } catch (RejectedExecutionException e) {
        publishQueued.set(false);
      }
    }
  }

  private void tick() {
    if (!lifecycle.enter()) {
      stop();
      return;
    }
    try {
      writer.observeEpoch(lifecycle);
      if (!lifecycle.getAsBoolean()) {
        return;
      }
      SessionManager session = sessionSupplier.get();
      if (session != null && lifecycle.getAsBoolean()) {
        publisher.publishIfNeeded(new DhtAdvertiser.PublicationSession(session, lifecycle));
      }
    } catch (Throwable t) {
      LOG.warn("Karma commit tick failed", t);
    } finally {
      lifecycle.leave();
      if (lifecycle.isClosed()) {
        stop();
      }
    }
  }
}
