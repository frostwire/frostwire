/*
 * Created by Angel Leon (@gubatron)
 * Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 * Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.android.search;

import java.util.function.LongSupplier;

/** Single-flight startup, monotonic deadlines, and bounded retry state without owning resources. */
public final class RelayStartupTracker {
  /** Lifecycle of the relay stack startup as seen by {@link RelayStartupTracker}. */
  public enum State {
    /**
     * Nothing running and no attempt in flight: the initial state, and the state after {@link
     * #cancel()}.
     */
    STOPPED,
    /** An attempt is in flight and has 90 seconds to finish. */
    STARTING,
    /**
     * The attempt did not finish within the 90 second deadline (failure {@code Timeout}). It is
     * still marked busy, and its resources are no longer permitted, until it finishes or is
     * cancelled.
     */
    DRAINING,
    /**
     * The last attempt failed and fewer than 3 attempts were made; the next automatic attempt is
     * allowed after a delay of 5 seconds times the number of attempts.
     */
    RETRY_WAIT,
    /** All 3 attempts failed; only a manual start (which resets the counter) can try again. */
    FAILED,
    /** An attempt finished successfully and the stack is up. */
    RUNNING
  }

  /** Step of the stack startup, in the order they are reported by {@code AndroidRelayStack}. */
  public enum Phase {
    /** The attempt was accepted but has not reported any step yet. */
    QUEUED,
    /** Loading or creating the node identity keys. */
    IDENTITY,
    /** Opening the local shared-torrents index. */
    INDEX,
    /** Opening the karma chain store. */
    KARMA,
    /** Starting the in-process IceBridge server. */
    SERVER,
    /** Starting the IceBridge client and search transport. */
    TRANSPORT,
    /** Starting peer discovery and advertising. */
    DISCOVERY
  }

  /**
   * Immutable view of the tracker for display.
   *
   * @param state the current state
   * @param phase the step last reported by the running attempt
   * @param seconds seconds left until the startup deadline while STARTING, or until the next retry
   *     while RETRY_WAIT, rounded up; 0 otherwise
   * @param failure short failure description, empty when there is none
   */
  public record Snapshot(State state, Phase phase, long seconds, String failure) {}

  private static final long START_TIMEOUT_MS = 90_000;
  private static final int MAX_ATTEMPTS = 3;
  private final LongSupplier clock;
  private long token;
  private long deadline;
  private long retryAt;
  private int attempts;
  private boolean busy;
  private State state = State.STOPPED;
  private Phase phase = Phase.QUEUED;
  private String failure = "";

  /**
   * Creates a tracker in the STOPPED state.
   *
   * @param clock supplies the current time in milliseconds; must be monotonic, tests inject a fake
   *     one
   */
  public RelayStartupTracker(LongSupplier clock) {
    this.clock = clock;
  }

  /**
   * Tries to start an attempt. Refuses (returns 0) if one is already in flight, if the automatic
   * request finds the stack RUNNING, if 3 attempts have been used, or if an automatic request
   * arrives before the retry delay has passed. A manual request resets the attempt counter first. A
   * successful begin moves to STARTING with a 90 second deadline.
   *
   * @param manual true when the user asked for the start, false for an automatic start or retry
   * @return the attempt token to pass to the other methods, or 0 if no attempt may start
   */
  public synchronized long begin(boolean manual) {
    if (busy) return 0;
    if (!manual && state == State.RUNNING) return 0;
    if (manual) attempts = 0;
    if (attempts >= MAX_ATTEMPTS || (!manual && clock.getAsLong() < retryAt)) return 0;
    busy = true;
    attempts++;
    token++;
    deadline = clock.getAsLong() + START_TIMEOUT_MS;
    state = State.STARTING;
    phase = Phase.QUEUED;
    failure = "";
    return token;
  }

  /**
   * Returns whether the given attempt may keep using resources: its token is the current one and
   * the tracker is RUNNING or still within the STARTING deadline. Notices an expired deadline
   * first, which moves the state to DRAINING.
   *
   * @param attempt a token returned by {@link #begin(boolean)}
   * @return true if the attempt is still current and allowed
   */
  public synchronized boolean permitted(long attempt) {
    expire();
    return token == attempt && (state == State.RUNNING || (busy && state == State.STARTING));
  }

  /**
   * Records the step the attempt reached, if {@link #permitted(long)} allows it.
   *
   * @param attempt the attempt token
   * @param phase the step just entered
   */
  public synchronized void phase(long attempt, Phase phase) {
    if (permitted(attempt)) this.phase = phase;
  }

  /**
   * Records why the attempt is failing, unless the token is stale or the state is DRAINING. Stores
   * the exception's simple class name; for a {@link LinkageError} it appends up to 160 characters
   * of its message, since a missing class or native symbol is useful for diagnosis. The state does
   * not change until {@link #finish(long, boolean)}.
   *
   * @param attempt the attempt token
   * @param error the failure
   */
  public synchronized void failed(long attempt, Throwable error) {
    if (token == attempt && state != State.DRAINING) {
      failure = error.getClass().getSimpleName();
      // Missing runtime classes/native symbols are actionable diagnostics, not user data.
      if (error instanceof LinkageError && error.getMessage() != null) {
        String symbol = error.getMessage();
        failure += ": " + symbol.substring(0, Math.min(symbol.length(), 160));
      }
    }
  }

  /**
   * Ends the attempt. If it succeeded and the deadline had not expired the state becomes RUNNING;
   * otherwise the failure is kept (or {@code StartupFailed} is used), a retry time is scheduled and
   * the state becomes RETRY_WAIT, or FAILED after 3 attempts. A stale token changes nothing.
   *
   * @param attempt the attempt token
   * @param running true if the stack started and is healthy
   * @return true if the tracker is RUNNING after the call
   */
  public synchronized boolean finish(long attempt, boolean running) {
    if (token != attempt) return false;
    if (!busy) return state == State.RUNNING;
    expire();
    busy = false;
    if (running && state == State.STARTING) {
      state = State.RUNNING;
      attempts = 0;
      retryAt = 0;
    } else {
      if (failure.isEmpty()) failure = "StartupFailed";
      retryAt = clock.getAsLong() + attempts * 5_000L;
      state = attempts < MAX_ATTEMPTS ? State.RETRY_WAIT : State.FAILED;
    }
    return state == State.RUNNING;
  }

  /** Commit a healthy result atomically; a rejected result must still finish cleanup. */
  public synchronized boolean accept(long attempt) {
    expire();
    if (token != attempt || !busy || state != State.STARTING) return false;
    busy = false;
    state = State.RUNNING;
    attempts = 0;
    retryAt = 0;
    return true;
  }

  /**
   * Returns whether the state is RETRY_WAIT, nothing is in flight, and the retry delay has elapsed.
   *
   * @return true if an automatic retry may be started now
   */
  public synchronized boolean retryDue() {
    return state == State.RETRY_WAIT && !busy && clock.getAsLong() >= retryAt;
  }

  /**
   * Returns whether an attempt is in flight. It stays true while DRAINING, until {@link
   * #finish(long, boolean)} or {@link #cancel()} is called.
   *
   * @return true while an attempt has begun and not finished
   */
  public synchronized boolean busy() {
    return busy;
  }

  /**
   * Forgets everything: invalidates the current attempt token, clears the counters and failure, and
   * goes back to STOPPED.
   */
  public synchronized void cancel() {
    token++;
    busy = false;
    attempts = 0;
    retryAt = 0;
    state = State.STOPPED;
    failure = "";
  }

  /**
   * Captures the current state for display, first noticing an expired deadline (STARTING becomes
   * DRAINING with failure {@code Timeout}).
   *
   * @return an immutable snapshot
   */
  public synchronized Snapshot snapshot() {
    expire();
    long target = state == State.STARTING ? deadline : state == State.RETRY_WAIT ? retryAt : 0;
    long seconds = Math.max(0, (target - clock.getAsLong() + 999) / 1000);
    return new Snapshot(state, phase, seconds, failure);
  }

  private void expire() {
    if (state == State.STARTING && clock.getAsLong() >= deadline) {
      state = State.DRAINING;
      failure = "Timeout";
    }
  }
}
