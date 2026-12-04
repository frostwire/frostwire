package com.limegroup.gnutella;

/**
 * Controls the startup and shutdown of the application core. Startup runs in phases: {@link
 * #installListeners()}, {@link #loadBackgroundTasks()} and {@link #start()}; {@link #shutdown()}
 * runs the registered shutdown items, saves settings and stops the BitTorrent engine.
 */
public interface LifecycleManager {
  /**
   * Returns true while the lifecycle is starting or started, and false before {@link #start()} was
   * called and after shutdown began.
   */
  boolean isLoaded();

  /**
   * Returns true once startup has completed, and also after shutdown has begun, so it means "start
   * finished at some point" rather than "currently running".
   */
  boolean isStarted();

  /** Phase 1 of the startup process -- wires listeners together. */
  void installListeners();

  /** Phase 2 of the startup process -- loads any tasks that can be run in the background. */
  void loadBackgroundTasks();

  /** The core of the startup process, initializes all classes. */
  void start();

  /** Shuts down anything that requires shutdown. */
  void shutdown();

  /** Shuts down and executes something after shutdown completes. */
  void shutdown(String toExecute);

  /** Adds something that requires shutting down. */
  void addShutdownItem(Thread t);
}
