/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.event;

/**
 * One IceBridge/distributed-search event, suitable for an in-app console and for MCP log queries.
 *
 * <p>Immutable; safe to hand to the EDT or serialize to JSON. {@code peerPub} is a full hex public
 * key when the event concerns a specific peer, otherwise the empty string. Messages are already
 * redacted by the emitters (never tokens, keys, or full payloads).
 */
public final class IceBridgeEvent {

  /**
   * Severity of an event; ordered from least to most severe, which is the order {@link
   * IceBridgeEventLog#query} uses for its minimum-level filter.
   */
  public enum Level {
    /** Diagnostic detail, normally only wanted while investigating a problem. */
    DEBUG,
    /**
     * Routine activity such as a search sent or a digest applied; the level the {@link
     * IceBridgeEvents} helpers use by default.
     */
    INFO,
    /** Something unexpected that the node recovered from. */
    WARN,
    /** A failure; recorded by {@link IceBridgeEvents#error}. */
    ERROR
  }

  /** Subsystem an event belongs to, used to filter the console and log queries. */
  public enum Category {
    /** Distributed search queries sent or answered. */
    SEARCH,
    /** Choice of peers a search is forwarded to. */
    FORWARD,
    /** Index and cluster digests exchanged with peers, and peer capability metadata applied. */
    DIGEST,
    /** Changes to the directory of known peers. */
    PEER,
    /** Exchanges with the IceBridge peer registry. */
    REGISTRY,
    /** Mesh relay traffic. */
    RELAY,
    /** Periodic transport metrics. */
    METRICS,
    /** Failures; see {@link IceBridgeEvents#error}. */
    ERROR,
    /** Events that fit no other category. */
    GENERAL
  }

  private final long timestampMs;
  private final Level level;
  private final Category category;
  private final String peerPub;
  private final String message;

  /**
   * Creates an event. Null arguments are replaced by defaults: level INFO, category GENERAL, empty
   * peer and message.
   *
   * @param timestampMs wall-clock time of the event, in epoch milliseconds
   * @param level severity
   * @param category subsystem
   * @param peerPub full hex public key of the peer the event is about, or null/empty when none
   * @param message already redacted, human-readable text
   */
  public IceBridgeEvent(
      long timestampMs, Level level, Category category, String peerPub, String message) {
    this.timestampMs = timestampMs;
    this.level = level != null ? level : Level.INFO;
    this.category = category != null ? category : Category.GENERAL;
    this.peerPub = peerPub != null ? peerPub : "";
    this.message = message != null ? message : "";
  }

  /**
   * Creates an event stamped with the current time.
   *
   * @param level severity
   * @param category subsystem
   * @param peerPub full hex public key of the peer concerned, or null/empty when none
   * @param message already redacted, human-readable text
   */
  public static IceBridgeEvent of(Level level, Category category, String peerPub, String message) {
    return new IceBridgeEvent(System.currentTimeMillis(), level, category, peerPub, message);
  }

  /** Returns the wall-clock time of the event, in epoch milliseconds. */
  public long timestampMs() {
    return timestampMs;
  }

  /** Returns the severity; never null. */
  public Level level() {
    return level;
  }

  /** Returns the subsystem; never null. */
  public Category category() {
    return category;
  }

  /**
   * Returns the full hex public key of the peer the event concerns, or the empty string when it
   * concerns none.
   */
  public String peerPub() {
    return peerPub;
  }

  /** Returns the human-readable message; never null. */
  public String message() {
    return message;
  }

  /** Short peer label for display (first 12 hex chars) or empty. */
  public String shortPeerPub() {
    return peerPub.length() > 12 ? peerPub.substring(0, 12) : peerPub;
  }
}
