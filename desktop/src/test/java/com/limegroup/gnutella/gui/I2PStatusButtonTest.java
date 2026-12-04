/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.i2p.I2pRouterLifecycle.State;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * The status bar's I2P router switch: off by default, never starts by itself, ignores clicks
 * mid-change.
 */
class I2PStatusButtonTest {

  private static final class FakeSwitch implements I2PStatusButton.Switch {
    volatile State state = State.OFF;
    volatile String error;
    final List<String> calls = new ArrayList<>();
    Runnable listener;

    public State state() {
      return state;
    }

    public String lastError() {
      return error;
    }

    public void turnOn() {
      calls.add("on");
    }

    public void turnOff() {
      calls.add("off");
    }

    public void onChange(Runnable l) {
      listener = l;
    }
  }

  private final FakeSwitch fake = new FakeSwitch();
  private final AtomicInteger created = new AtomicInteger();
  private I2PStatusButton button;

  private void build() throws Exception {
    SwingUtilities.invokeAndWait(
        () ->
            button =
                new I2PStatusButton(
                    () -> {
                      created.incrementAndGet();
                      return fake;
                    },
                    Runnable::run));
  }

  private void click() throws Exception {
    SwingUtilities.invokeAndWait(() -> button.iconButton.doClick());
  }

  @Test
  void itIsOffAndTheRouterIsNotEvenCreatedUntilTheFirstClick() throws Exception {
    build();
    assertEquals(State.OFF, button.shownState());
    assertEquals(0, created.get(), "building the button must not create or start the router");
    assertTrue(button.iconButton.getToolTipText().contains("off"));
  }

  @Test
  void clickingWhenOffTurnsItOnAndWhenStartedTurnsItOff() throws Exception {
    build();
    click();
    assertEquals(List.of("on"), fake.calls);

    fake.state = State.STARTED;
    click();
    assertEquals(List.of("on", "off"), fake.calls);
  }

  @Test
  void clicksWhileStartingOrStoppingAreIgnored() throws Exception {
    build();
    click(); // creates the router
    fake.calls.clear();
    fake.state = State.STARTING;
    click();
    fake.state = State.STOPPING;
    click();
    assertTrue(fake.calls.isEmpty());
  }

  @Test
  void eachStateHasItsOwnIconAndTooltipAndAFailedStartShowsWhy() throws Exception {
    build();
    List<String> tips = new ArrayList<>();
    for (State s : State.values()) {
      SwingUtilities.invokeAndWait(() -> button.show(s, null));
      assertEquals(s, button.shownState());
      tips.add(button.iconButton.getToolTipText());
    }
    assertEquals(4, tips.stream().distinct().count(), "four states, four different tooltips");

    SwingUtilities.invokeAndWait(() -> button.show(State.OFF, "port 17656 is in use"));
    assertTrue(button.iconButton.getToolTipText().contains("port 17656 is in use"));
    assertNotEquals(tips.get(State.OFF.ordinal()), button.iconButton.getToolTipText());
  }

  @Test
  void aStateChangeFromTheRouterReachesTheButtonOnTheEdt() throws Exception {
    build();
    click(); // creates the router and registers the listener
    fake.state = State.STARTED;
    fake.listener.run();
    SwingUtilities.invokeAndWait(() -> {});
    assertEquals(State.STARTED, button.shownState());
  }
}
