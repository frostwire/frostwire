/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The life of FrostWire's own I2P router: off, starting, started, stopping. Both UIs bind to it
 * (the desktop icon, the Android manual switch); the router itself is behind {@link Runner}, so
 * this class has no I2P dependency and is shared by desktop and Android.
 *
 * <p>The router never starts by itself: only {@link #start()} starts it (it costs battery, CPU and
 * bandwidth, so the user chooses). Every start and stop runs on one background thread, in order, so
 * a stop asked for while the router is still starting waits for the start to end and then stops it.
 * A failed start returns to {@link State#OFF} with {@link #getLastError()} set.
 */
public final class I2pRouterLifecycle {

  /**
   * The router's lifecycle states; the only transitions are OFF to STARTING to STARTED to STOPPING
   * to OFF, with a failed start going straight back to OFF.
   */
  public enum State {
    /** The router is not running (initial state, and the state after a stop or a failed start). */
    OFF,
    /** A start was requested and the runner has not yet returned. */
    STARTING,
    /** The router and its SAM bridge are up and accepting connections. */
    STARTED,
    /** A stop is in progress; the runner's stop() has not yet returned. */
    STOPPING
  }

  /** The router and its SAM bridge. Called one at a time, never on the UI thread. */
  public interface Runner {
    /** Starts the router and its SAM bridge; returns when the bridge accepts connections. */
    void start() throws Exception;

    /**
     * Stops the bridge and the router; returns when they are down. Must be safe after a failed
     * start.
     */
    void stop();
  }

  /** Receives state changes of an {@link I2pRouterLifecycle}. */
  public interface Listener {
    /**
     * Called on the lifecycle thread (never while a lock is held); {@code error} is null unless a
     * start failed.
     */
    void onStateChanged(State state, String error);
  }

  private final Runner runner;
  private final ExecutorService worker;
  private final List<Listener> listeners = new CopyOnWriteArrayList<>();
  private State state = State.OFF;
  private String lastError;
  private boolean stopWhenStarted;

  /**
   * Creates a lifecycle in the {@link State#OFF} state. Start and stop work runs on one daemon
   * thread named {@code I2pRouterLifecycle}.
   *
   * @param runner starts and stops the actual router and SAM bridge
   */
  public I2pRouterLifecycle(Runner runner) {
    this.runner = runner;
    this.worker =
        Executors.newSingleThreadExecutor(
            r -> {
              Thread t = new Thread(r, "I2pRouterLifecycle");
              t.setDaemon(true);
              return t;
            });
  }

  /**
   * Returns the current state; changes only through {@link #start()}, {@link #stop()} and their
   * completion on the lifecycle thread. Thread-safe.
   */
  public synchronized State getState() {
    return state;
  }

  /** Why the last start failed, or null. Cleared by the next start. */
  public synchronized String getLastError() {
    return lastError;
  }

  /**
   * Registers a listener for state changes; listeners are notified on the lifecycle thread (or the
   * caller's thread for the STARTING and STOPPING transitions of start/stop). Thread-safe.
   */
  public void addListener(Listener l) {
    listeners.add(l);
  }

  /**
   * Unregisters a listener previously added with {@link #addListener(Listener)}; no-op if absent.
   */
  public void removeListener(Listener l) {
    listeners.remove(l);
  }

  /**
   * Starts the router if it is off. Returns false (and does nothing) while it is starting, started
   * or stopping; a start asked for during a stop is not queued, the user asks again once it is off.
   */
  public boolean start() {
    synchronized (this) {
      if (state != State.OFF) {
        return false;
      }
      state = State.STARTING;
      lastError = null;
      stopWhenStarted = false;
    }
    notifyListeners(State.STARTING, null);
    worker.execute(this::doStart);
    return true;
  }

  /**
   * Stops the router. Returns false if it is already off or stopping. While it is still starting,
   * the stop happens as soon as the start has ended.
   */
  public boolean stop() {
    synchronized (this) {
      if (state == State.OFF || state == State.STOPPING) {
        return false;
      }
      if (state == State.STARTING) {
        stopWhenStarted = true;
        return true;
      }
      state = State.STOPPING;
    }
    notifyListeners(State.STOPPING, null);
    worker.execute(this::doStop);
    return true;
  }

  private void doStart() {
    String error = null;
    try {
      runner.start();
    } catch (Throwable t) {
      error = t.getMessage() != null ? t.getMessage() : t.getClass().getName();
    }
    if (error != null) {
      try {
        runner.stop();
      } catch (Throwable ignored) {
        // the start already failed; the error to report is that one
      }
      synchronized (this) {
        state = State.OFF;
        lastError = error;
      }
      notifyListeners(State.OFF, error);
      return;
    }
    boolean stopNow;
    synchronized (this) {
      stopNow = stopWhenStarted;
      state = stopNow ? State.STOPPING : State.STARTED;
    }
    notifyListeners(stopNow ? State.STOPPING : State.STARTED, null);
    if (stopNow) {
      doStop();
    }
  }

  private void doStop() {
    String error = null;
    try {
      runner.stop();
    } catch (Throwable t) {
      error = t.getMessage() != null ? t.getMessage() : t.getClass().getName();
    }
    synchronized (this) {
      state = State.OFF;
      lastError = error;
    }
    notifyListeners(State.OFF, error);
  }

  private void notifyListeners(State s, String error) {
    for (Listener l : listeners) {
      try {
        l.onStateChanged(s, error);
      } catch (Throwable ignored) {
        // a listener must not break the lifecycle
      }
    }
  }
}
