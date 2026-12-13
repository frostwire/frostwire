/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

/**
 * Whether the I2P router FrostWire uses right now (its own built-in router or a third-party one
 * reached through its SAM bridge) is usable for I2P only transfers. Shared by desktop and Android;
 * no I/O, no threads and no clock of its own: the engine feeds it what it sees, with the time, so
 * every rule is tested without a router.
 *
 * <p>Usable needs positive evidence that held for a while ({@link #check} reporting ready for the
 * confirm time), never merely a configured or started router: a started router still needs tens of
 * seconds to build its tunnels, and libtorrent reports only failures, never success. Evidence
 * against counts at once when libtorrent reports it ({@link #failure}, {@link #acceptFailure}) and
 * after {@link #FAILED_CHECKS_TO_DROP} misses in a row when a check reports it, so one slow answer
 * does not pause every transfer.
 *
 * <p>Flapping is damped: a router that drops again within {@link #FLAP_WINDOW_MS} of becoming
 * usable doubles the confirm time (up to {@link #MAX_CONFIRM_MS}), and the gap between reconnects
 * FrostWire asks of libtorrent grows the same way; a router that stays usable for the flap window
 * is forgiven. Thread-safe.
 */
public final class I2pAvailability {

  /** Where the router stands. */
  public enum Phase {
    /** No router is configured: I2P is off. */
    NOT_CONFIGURED,
    /** A router is configured but not usable (down, starting, or failing). */
    UNAVAILABLE,
    /** The router looks ready; it becomes usable if it stays so for the confirm time. */
    CONFIRMING,
    /** The router is usable: I2P only transfers may run. */
    AVAILABLE
  }

  /** How long a router must stay usable before an earlier drop no longer counts as flapping. */
  public static final long FLAP_WINDOW_MS = 120_000;

  /** The longest confirm time and reconnect gap, however much the router flaps. */
  public static final long MAX_CONFIRM_MS = 600_000;

  /** The shortest time between two reconnects FrostWire asks of libtorrent, before flapping. */
  public static final long RECONNECT_GAP_MS = 30_000;

  /**
   * How long after a bridge change or a reconnect a dropped SAM accept is ours, not the router's.
   */
  public static final long OWN_ACCEPT_DROP_MS = 15_000;

  /** Checks that must miss in a row before a usable router is dropped. */
  public static final int FAILED_CHECKS_TO_DROP = 2;

  /** The flap multiplier stops doubling here; the waits are capped well before anyway. */
  private static final int MAX_FLAP_MULTIPLIER = 1024;

  private Phase phase = Phase.NOT_CONFIGURED;
  private String bridge;
  private long confirmingSince;
  private long availableSince;
  private int missedChecks;
  private int flapMultiplier = 1;
  private boolean samAnswered;
  private String lastFailure;
  private boolean reconnectNeeded;
  private boolean reconnectRequested;
  private long lastReconnectAt = Long.MIN_VALUE;
  private long ownChangeAt = Long.MIN_VALUE;

  /** Creates an availability with no router configured. */
  public I2pAvailability() {}

  /** Where the router stands now. */
  public synchronized Phase phase() {
    return phase;
  }

  /** Whether I2P only transfers may run now. */
  public synchronized boolean isUsable() {
    return phase == Phase.AVAILABLE;
  }

  /**
   * Whether the router is on its way: configured, answering, and not failing, but not usable yet
   * (its tunnels are being built, or it is being confirmed).
   */
  public synchronized boolean isGettingReady() {
    return phase == Phase.CONFIRMING
        || (phase == Phase.UNAVAILABLE && samAnswered && lastFailure == null && !reconnectNeeded);
  }

  /** The last failure libtorrent reported since the router was last usable, or null. */
  public synchronized String lastFailure() {
    return lastFailure;
  }

  /**
   * The confirm time in effect: {@code confirmMs} times the flap multiplier, at most {@link
   * #MAX_CONFIRM_MS}.
   *
   * @param confirmMs the confirm time of this kind of router before any flapping
   */
  public synchronized long confirmDelayMs(long confirmMs) {
    return Math.min(MAX_CONFIRM_MS, confirmMs * flapMultiplier);
  }

  /**
   * The bridge libtorrent uses changed. Another bridge starts afresh (not usable until confirmed,
   * with no flapping held against it); the same one again changes nothing.
   *
   * @param bridge the bridge's address ({@code host:port}), or null when I2P is off
   * @param now the time, in milliseconds
   * @return whether {@link #isUsable()} changed
   */
  public synchronized boolean bridge(String bridge, long now) {
    boolean wasUsable = isUsable();
    if (bridge == null || bridge.isEmpty()) {
      if (this.bridge == null && phase == Phase.NOT_CONFIGURED) {
        return false;
      }
      this.bridge = null;
      resetTo(Phase.NOT_CONFIGURED);
      return wasUsable;
    }
    if (bridge.equals(this.bridge)) {
      return false;
    }
    this.bridge = bridge;
    resetTo(Phase.UNAVAILABLE);
    ownChangeAt = now;
    return wasUsable;
  }

  private void resetTo(Phase to) {
    phase = to;
    missedChecks = 0;
    flapMultiplier = 1;
    samAnswered = false;
    lastFailure = null;
    reconnectNeeded = false;
    reconnectRequested = false;
    lastReconnectAt = Long.MIN_VALUE;
  }

  /**
   * libtorrent reported that the bridge failed (its SAM session could not be opened). The router is
   * unusable at once, and libtorrent is asked to reconnect once it answers again.
   *
   * @param why libtorrent's message
   * @param now the time, in milliseconds
   * @return whether {@link #isUsable()} changed
   */
  public synchronized boolean failure(String why, long now) {
    if (phase == Phase.NOT_CONFIGURED) {
      return false;
    }
    boolean wasUsable = isUsable();
    lastFailure = why == null ? "unknown error" : why;
    reconnectNeeded = true;
    drop(now, phase == Phase.CONFIRMING);
    return wasUsable;
  }

  /**
   * libtorrent's SAM accept (how incoming I2P peers reach FrostWire) was dropped. Shortly after a
   * bridge change or a reconnect FrostWire caused that itself, and it is ignored; otherwise the
   * router went away, which libtorrent does not notice by itself, and it counts as a {@link
   * #failure}.
   *
   * @param why libtorrent's message
   * @param now the time, in milliseconds
   * @return whether {@link #isUsable()} changed
   */
  public synchronized boolean acceptFailure(String why, long now) {
    if (ownChangeAt != Long.MIN_VALUE && now - ownChangeAt < OWN_ACCEPT_DROP_MS) {
      return false;
    }
    return failure(why, now);
  }

  /**
   * One periodic check of the router.
   *
   * @param samAnswers the router's SAM bridge answered (a HELLO)
   * @param ready the router can carry traffic: for the built-in router, its client tunnels are up;
   *     for a third-party router, the same as {@code samAnswers}
   * @param confirmMs how long {@code ready} must hold before the router is usable, before flapping
   * @param now the time, in milliseconds
   * @return whether {@link #isUsable()} changed
   */
  public synchronized boolean check(boolean samAnswers, boolean ready, long confirmMs, long now) {
    if (phase == Phase.NOT_CONFIGURED) {
      return false;
    }
    samAnswered = samAnswers;
    if (reconnectNeeded) {
      // libtorrent gave up on (or never noticed it lost) its session: it must reconnect before
      // anything it says counts, and only when the router answers again
      if (samAnswers && reconnectGapOver(now)) {
        reconnectNeeded = false;
        reconnectRequested = true;
        lastReconnectAt = now;
        ownChangeAt = now;
        phase = Phase.CONFIRMING;
        confirmingSince = now;
        missedChecks = 0;
      }
      return false;
    }
    if (!ready) {
      missedChecks++;
      boolean wasUsable = isUsable();
      if (phase == Phase.CONFIRMING
          || (phase == Phase.AVAILABLE && missedChecks >= FAILED_CHECKS_TO_DROP)) {
        drop(now, false);
      }
      if (!samAnswers && phase == Phase.UNAVAILABLE) {
        // The router went silent: whatever session libtorrent had on it is gone, and libtorrent
        // may never notice (an idle SAM socket is not read). It reconnects when the router is back.
        reconnectNeeded = true;
      }
      return wasUsable && !isUsable();
    }
    missedChecks = 0;
    switch (phase) {
      case UNAVAILABLE:
        phase = Phase.CONFIRMING;
        confirmingSince = now;
        return false;
      case CONFIRMING:
        if (now - confirmingSince >= confirmDelayMs(confirmMs)) {
          phase = Phase.AVAILABLE;
          availableSince = now;
          lastFailure = null;
          return true;
        }
        return false;
      default:
        if (now - availableSince >= FLAP_WINDOW_MS) {
          flapMultiplier = 1;
        }
        return false;
    }
  }

  /**
   * Whether libtorrent must be told to reconnect to the bridge now (it does not reconnect by itself
   * to a router that went away and came back). True once per request.
   */
  public synchronized boolean takeReconnect() {
    boolean r = reconnectRequested;
    reconnectRequested = false;
    return r;
  }

  private boolean reconnectGapOver(long now) {
    return lastReconnectAt == Long.MIN_VALUE
        || now - lastReconnectAt >= Math.min(MAX_CONFIRM_MS, RECONNECT_GAP_MS * flapMultiplier);
  }

  /**
   * Makes the router unusable. A drop soon after it became usable is flapping, and so is a failure
   * while it was being confirmed (the reconnect did not work): both double the waits.
   */
  private void drop(long now, boolean failedWhileConfirming) {
    boolean flapped =
        failedWhileConfirming
            || (phase == Phase.AVAILABLE && now - availableSince < FLAP_WINDOW_MS);
    if (flapped && flapMultiplier < MAX_FLAP_MULTIPLIER) {
      flapMultiplier *= 2;
    }
    phase = Phase.UNAVAILABLE;
    missedChecks = 0;
  }
}
