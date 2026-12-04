/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.options.panes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.i2p.FakeRouterSwitch;
import com.frostwire.i2p.I2pRouterLifecycle.State;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** The Built-in I2P router controls of Options > I2P, without a display. */
class I2pRouterPanelTest {
  private final FakeRouterSwitch router = new FakeRouterSwitch();
  private final List<Runnable> queue = new ArrayList<>();
  private I2pRouterPanel panel;

  private void build() throws Exception {
    SwingUtilities.invokeAndWait(() -> panel = new I2pRouterPanel(() -> router, queue::add));
  }

  private void drain() throws Exception {
    while (!queue.isEmpty()) {
      queue.remove(0).run();
    }
    SwingUtilities.invokeAndWait(() -> {});
  }

  @Test
  void itStartsOffWithAStartButtonAndTouchesNothing() throws Exception {
    build();
    assertEquals("Start I2P router", panel.button().getText());
    assertTrue(panel.button().isEnabled());
    assertTrue(panel.statusText().contains("off"));
    assertTrue(queue.isEmpty(), "building the pane must not look the router up");
    assertTrue(router.calls.isEmpty());
  }

  @Test
  void theButtonStartsThenStopsThroughTheSharedPathInTheBackground() throws Exception {
    build();
    SwingUtilities.invokeAndWait(() -> panel.button().doClick());
    assertTrue(router.calls.isEmpty(), "the click itself must not call the router");
    drain();
    assertEquals(List.of("on"), router.calls);

    router.state = State.STARTED;
    SwingUtilities.invokeAndWait(() -> panel.button().doClick());
    drain();
    assertEquals(List.of("on", "off"), router.calls);
  }

  @Test
  void theStatusAndButtonFollowTheRouterWhoeverChangesIt() throws Exception {
    build();
    SwingUtilities.invokeAndWait(panel::addNotify);
    drain();
    router.change(State.STARTING, null);
    SwingUtilities.invokeAndWait(() -> {});
    assertTrue(panel.statusText().contains("starting"));
    assertEquals("Stop I2P router", panel.button().getText());

    router.change(State.STARTED, null);
    SwingUtilities.invokeAndWait(() -> {});
    assertTrue(panel.statusText().contains("running"));

    router.change(State.STOPPING, null);
    SwingUtilities.invokeAndWait(() -> {});
    assertFalse(panel.button().isEnabled());

    router.change(State.OFF, "port in use");
    SwingUtilities.invokeAndWait(() -> {});
    assertTrue(panel.statusText().contains("port in use"));
    assertEquals("Start I2P router", panel.button().getText());
    assertTrue(panel.button().isEnabled());
  }

  @Test
  void leavingTheWindowRemovesTheListener() throws Exception {
    build();
    SwingUtilities.invokeAndWait(panel::addNotify);
    drain();
    assertEquals(1, router.listeners.size());
    assertTrue(panel.isListening());

    SwingUtilities.invokeAndWait(panel::removeNotify);

    assertTrue(router.listeners.isEmpty(), "a disposed Options window must not leak the listener");
    assertFalse(panel.isListening());
  }
}
