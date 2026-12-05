/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.fragments;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.frostwire.android.R;
import com.frostwire.i2p.I2pRouterLifecycle.State;
import org.junit.Test;

public class I2pStatusIndicatorTest {

  @Test
  public void anOffRouterTheUserNeverTurnedOnIsNotShown() {
    I2pStatusIndicator i = I2pStatusIndicator.of(State.OFF, null, false);
    assertFalse(i.visible);
    assertEquals(I2pStatusIndicator.GREY, i.color);
    assertEquals(R.string.i2p_status_off, i.descriptionResId);
  }

  @Test
  public void anOffRouterTheUserTurnedOnIsShownGreySoItsStopIsNotSilent() {
    I2pStatusIndicator i = I2pStatusIndicator.of(State.OFF, null, true);
    assertTrue(i.visible);
    assertEquals(I2pStatusIndicator.GREY, i.color);
    assertNull(I2pStatusIndicator.of(null, null, true).error);
    assertTrue(I2pStatusIndicator.of(null, null, true).visible);
  }

  @Test
  public void runningIsGreenStartingAndStoppingAreAmber() {
    I2pStatusIndicator running = I2pStatusIndicator.of(State.STARTED, null, false);
    assertTrue(running.visible);
    assertEquals(I2pStatusIndicator.GREEN, running.color);
    assertEquals(R.string.i2p_status_running, running.descriptionResId);
    for (State s : new State[] {State.STARTING, State.STOPPING}) {
      I2pStatusIndicator i = I2pStatusIndicator.of(s, null, false);
      assertTrue(s.name(), i.visible);
      assertEquals(s.name(), I2pStatusIndicator.AMBER, i.color);
    }
    assertEquals(
        R.string.i2p_status_starting,
        I2pStatusIndicator.of(State.STARTING, null, false).descriptionResId);
    assertEquals(
        R.string.i2p_status_stopping,
        I2pStatusIndicator.of(State.STOPPING, null, false).descriptionResId);
  }

  @Test
  public void aFailedStartIsRedWithTheReasonEvenIfTheUserDidNotAskForIt() {
    I2pStatusIndicator i = I2pStatusIndicator.of(State.OFF, "port in use", false);
    assertTrue(i.visible);
    assertEquals(I2pStatusIndicator.RED, i.color);
    assertEquals(R.string.i2p_status_failed, i.descriptionResId);
    assertEquals("port in use", i.error);
  }
}
