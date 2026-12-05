/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.fragments.preference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.frostwire.android.R;
import com.frostwire.i2p.I2pRouterLifecycle.State;
import org.junit.Test;

public class I2pRouterPreferenceStateTest {

  @Test
  public void offIsAnUncheckedSwitchThatCanBeTapped() {
    I2pRouterPreferenceState s = I2pRouterPreferenceState.of(State.OFF, null);
    assertFalse(s.checked);
    assertTrue(s.enabled);
    assertEquals(R.string.i2p_builtin_router_summary_off, s.summaryResId);
    assertNull(s.error);
  }

  @Test
  public void aFailedStartShowsTheReasonInTheOffSwitch() {
    I2pRouterPreferenceState s = I2pRouterPreferenceState.of(State.OFF, "port in use");
    assertFalse(s.checked);
    assertTrue(s.enabled);
    assertEquals(R.string.i2p_builtin_router_summary_failed, s.summaryResId);
    assertEquals("port in use", s.error);
    assertEquals(
        R.string.i2p_builtin_router_summary_off,
        I2pRouterPreferenceState.of(State.OFF, "").summaryResId);
  }

  @Test
  public void startingAndStartedAreCheckedAndCanBeTappedToCancelOrStop() {
    for (State state : new State[] {State.STARTING, State.STARTED}) {
      I2pRouterPreferenceState s = I2pRouterPreferenceState.of(state, "ignored");
      assertTrue(state.name(), s.checked);
      assertTrue(state.name(), s.enabled);
      assertNull(state.name(), s.error);
    }
    assertEquals(
        R.string.i2p_builtin_router_summary_starting,
        I2pRouterPreferenceState.of(State.STARTING, null).summaryResId);
    assertEquals(
        R.string.i2p_builtin_router_summary_running,
        I2pRouterPreferenceState.of(State.STARTED, null).summaryResId);
  }

  @Test
  public void stoppingIsUncheckedAndLockedUntilItIsOff() {
    I2pRouterPreferenceState s = I2pRouterPreferenceState.of(State.STOPPING, null);
    assertFalse(s.checked);
    assertFalse(s.enabled);
    assertEquals(R.string.i2p_builtin_router_summary_stopping, s.summaryResId);
  }
}
