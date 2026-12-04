/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.i2p.I2pRouterLifecycle.State;
import java.util.List;
import org.junit.jupiter.api.Test;

class I2pRouterViewTest {

  @Test
  void eachStateOffersTheRightControls() {
    I2pRouterView off = new I2pRouterView(State.OFF, null);
    assertTrue(off.canStart() && !off.canStop() && off.buttonEnabled());
    assertTrue(off.statusText().contains("off"), off.statusText());

    I2pRouterView starting = new I2pRouterView(State.STARTING, null);
    assertTrue(!starting.canStart() && starting.canStop() && starting.buttonEnabled());
    assertTrue(starting.statusText().contains("starting"));

    I2pRouterView started = new I2pRouterView(State.STARTED, null);
    assertTrue(!started.canStart() && started.canStop());
    assertTrue(started.statusText().contains("running"));

    I2pRouterView stopping = new I2pRouterView(State.STOPPING, null);
    assertTrue(!stopping.canStart() && !stopping.canStop() && !stopping.buttonEnabled());
    assertTrue(stopping.statusText().contains("stopping"));
  }

  @Test
  void theButtonNamesWhatAClickDoes() {
    assertEquals("Start I2P router", new I2pRouterView(State.OFF, null).buttonText());
    assertEquals("Stop I2P router", new I2pRouterView(State.STARTED, null).buttonText());
    assertEquals("Stop I2P router", new I2pRouterView(State.STARTING, null).buttonText());
  }

  @Test
  void aFailedStartShowsWhyAndCanBeRetried() {
    I2pRouterView failed = new I2pRouterView(State.OFF, "port 17656 is in use");
    assertTrue(failed.statusText().contains("port 17656 is in use"));
    assertTrue(failed.canStart());
    assertNull(
        new I2pRouterView(State.STARTED, "stale").error(), "only an off router has an error");
    assertEquals(
        4,
        List.of(State.values()).stream()
            .map(s -> new I2pRouterView(s, null).statusText())
            .distinct()
            .count());
  }

  @Test
  void toggleStartsAnOffRouterStopsARunningOneAndLeavesAStoppingOne() {
    FakeRouterSwitch r = new FakeRouterSwitch();
    I2pRouterView.toggle(r);
    r.state = State.STARTED;
    I2pRouterView.toggle(r);
    r.state = State.STOPPING;
    I2pRouterView.toggle(r);
    assertEquals(List.of("on", "off"), r.calls);
    assertFalse(r.calls.contains("stopping"));
  }
}
