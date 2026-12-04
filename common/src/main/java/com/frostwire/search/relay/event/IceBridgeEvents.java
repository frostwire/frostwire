/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.event;

/**
 * Thin static facade over {@link IceBridgeEventLog} so relay/distributed-search code can emit
 * observable events without depending on the log's storage details.
 *
 * <p>Every method short-circuits when the log is disabled, so emitters can call these
 * unconditionally on hot paths without paying for message formatting. Callers must still avoid
 * concatenating expensive strings before the call; pass cheap parts.
 */
public final class IceBridgeEvents {

  private IceBridgeEvents() {}

  /** Returns true when the process-wide log is recording. */
  public static boolean enabled() {
    return IceBridgeEventLog.instance().isEnabled();
  }

  /**
   * Records an INFO event in the SEARCH category.
   *
   * @param peerPub full hex key of the peer concerned, or an empty string
   * @param message text of the event
   */
  public static void search(String peerPub, String message) {
    emit(IceBridgeEvent.Level.INFO, IceBridgeEvent.Category.SEARCH, peerPub, message);
  }

  /**
   * Records an INFO event in the FORWARD category.
   *
   * @param peerPub full hex key of the peer concerned, or an empty string
   * @param message text of the event
   */
  public static void forward(String peerPub, String message) {
    emit(IceBridgeEvent.Level.INFO, IceBridgeEvent.Category.FORWARD, peerPub, message);
  }

  /**
   * Records an INFO event in the DIGEST category.
   *
   * @param peerPub full hex key of the peer concerned, or an empty string
   * @param message text of the event
   */
  public static void digest(String peerPub, String message) {
    emit(IceBridgeEvent.Level.INFO, IceBridgeEvent.Category.DIGEST, peerPub, message);
  }

  /**
   * Records an INFO event in the PEER category.
   *
   * @param peerPub full hex key of the peer concerned, or an empty string
   * @param message text of the event
   */
  public static void peer(String peerPub, String message) {
    emit(IceBridgeEvent.Level.INFO, IceBridgeEvent.Category.PEER, peerPub, message);
  }

  /**
   * Records an INFO event in the REGISTRY category.
   *
   * @param peerPub full hex key of the peer concerned, or an empty string
   * @param message text of the event
   */
  public static void registry(String peerPub, String message) {
    emit(IceBridgeEvent.Level.INFO, IceBridgeEvent.Category.REGISTRY, peerPub, message);
  }

  /**
   * Records an INFO event in the RELAY category.
   *
   * @param peerPub full hex key of the peer concerned, or an empty string
   * @param message text of the event
   */
  public static void relay(String peerPub, String message) {
    emit(IceBridgeEvent.Level.INFO, IceBridgeEvent.Category.RELAY, peerPub, message);
  }

  /** Records an INFO event in the METRICS category, not tied to a peer. */
  public static void metrics(String message) {
    emit(IceBridgeEvent.Level.INFO, IceBridgeEvent.Category.METRICS, "", message);
  }

  /** Records an INFO event in the GENERAL category, not tied to a peer. */
  public static void general(String message) {
    emit(IceBridgeEvent.Level.INFO, IceBridgeEvent.Category.GENERAL, "", message);
  }

  /**
   * Records a WARN event.
   *
   * @param category subsystem the warning belongs to
   * @param peerPub full hex key of the peer concerned, or an empty string
   * @param message text of the event
   */
  public static void warn(IceBridgeEvent.Category category, String peerPub, String message) {
    emit(IceBridgeEvent.Level.WARN, category, peerPub, message);
  }

  /** Records a failure. Never includes a stack trace; the message carries class + reason only. */
  public static void error(String message, Throwable t) {
    if (!enabled()) {
      return;
    }
    String detail =
        t == null
            ? message
            : message + " (" + t.getClass().getSimpleName() + ": " + t.getMessage() + ")";
    emit(IceBridgeEvent.Level.ERROR, IceBridgeEvent.Category.ERROR, "", detail);
  }

  private static void emit(
      IceBridgeEvent.Level level,
      IceBridgeEvent.Category category,
      String peerPub,
      String message) {
    IceBridgeEventLog log = IceBridgeEventLog.instance();
    if (!log.isEnabled()) {
      return;
    }
    log.record(IceBridgeEvent.of(level, category, peerPub, message));
  }
}
