/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.fragments;

import com.frostwire.android.R;
import com.frostwire.i2p.I2pRouterLifecycle.State;

/**
 * What the small "I2P" label in the transfers status bar shows for the embedded router: whether it
 * is visible, its colour (green running, amber starting or stopping, red failed, grey off) and the
 * string that describes it for the tooltip and screen readers. Pure, so it is tested without a
 * screen.
 */
final class I2pStatusIndicator {
  /** Grey: off. */
  static final int GREY = 0xFF8A8F98;

  /** Green: running. */
  static final int GREEN = 0xFF2EA44F;

  /** Amber: starting or stopping. */
  static final int AMBER = 0xFFE3A008;

  /** Red: the last start failed. */
  static final int RED = 0xFFD13438;

  /** Whether the label is shown at all. */
  final boolean visible;

  /** The label's text colour (ARGB). */
  final int color;

  /** String resource describing the state; takes {@link #error} when that is set. */
  final int descriptionResId;

  /** Why the last start failed, or null. */
  final String error;

  private I2pStatusIndicator(boolean visible, int color, int descriptionResId, String error) {
    this.visible = visible;
    this.color = color;
    this.descriptionResId = descriptionResId;
    this.error = error;
  }

  /**
   * The label for a router state.
   *
   * @param state the router's state; null means off
   * @param error why the last start failed, or null
   * @param userWantsItOn the user turned the router on and has not turned it off: an off router is
   *     still shown, so a stop by the app is not silent
   */
  static I2pStatusIndicator of(State state, String error, boolean userWantsItOn) {
    State s = state == null ? State.OFF : state;
    switch (s) {
      case STARTING:
        return new I2pStatusIndicator(true, AMBER, R.string.i2p_status_starting, null);
      case STARTED:
        return new I2pStatusIndicator(true, GREEN, R.string.i2p_status_running, null);
      case STOPPING:
        return new I2pStatusIndicator(true, AMBER, R.string.i2p_status_stopping, null);
      case OFF:
      default:
        if (error != null && !error.isEmpty()) {
          return new I2pStatusIndicator(true, RED, R.string.i2p_status_failed, error);
        }
        return new I2pStatusIndicator(userWantsItOn, GREY, R.string.i2p_status_off, null);
    }
  }
}
