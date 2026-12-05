/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.fragments.preference;

import com.frostwire.android.R;
import com.frostwire.i2p.I2pRouterLifecycle.State;

/**
 * What the "built-in I2P router" switch shows for each state of the router: whether it is on,
 * whether it can be tapped, and the summary text. Pure, so it is tested without a screen.
 */
final class I2pRouterPreferenceState {
  /** Whether the switch is on (the router is starting or running). */
  final boolean checked;

  /** Whether the switch can be tapped (not while the router is stopping). */
  final boolean enabled;

  /** String resource of the summary; takes {@link #error} as its argument when that is set. */
  final int summaryResId;

  /** Why the last start failed, shown in the summary of the off state; null otherwise. */
  final String error;

  private I2pRouterPreferenceState(
      boolean checked, boolean enabled, int summaryResId, String error) {
    this.checked = checked;
    this.enabled = enabled;
    this.summaryResId = summaryResId;
    this.error = error;
  }

  /**
   * The switch for a router state.
   *
   * @param state the router's state
   * @param error why the last start failed, or null; only used in {@link State#OFF}
   */
  static I2pRouterPreferenceState of(State state, String error) {
    switch (state) {
      case STARTING:
        return new I2pRouterPreferenceState(
            true, true, R.string.i2p_builtin_router_summary_starting, null);
      case STARTED:
        return new I2pRouterPreferenceState(
            true, true, R.string.i2p_builtin_router_summary_running, null);
      case STOPPING:
        return new I2pRouterPreferenceState(
            false, false, R.string.i2p_builtin_router_summary_stopping, null);
      case OFF:
      default:
        if (error != null && !error.isEmpty()) {
          return new I2pRouterPreferenceState(
              false, true, R.string.i2p_builtin_router_summary_failed, error);
        }
        return new I2pRouterPreferenceState(
            false, true, R.string.i2p_builtin_router_summary_off, null);
    }
  }
}
