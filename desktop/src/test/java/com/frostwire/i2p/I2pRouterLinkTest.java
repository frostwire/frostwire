/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.i2p.I2pRouterLifecycle.State;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class I2pRouterLinkTest {
  private final FakeRouterSwitch router = new FakeRouterSwitch();
  private final List<I2pRouterView> shown = new ArrayList<>();
  private final List<Boolean> onEdt = new ArrayList<>();
  private final List<Runnable> queue = new ArrayList<>();
  private final AtomicInteger created = new AtomicInteger();

  private I2pRouterLink link() {
    return new I2pRouterLink(
        () -> {
          created.incrementAndGet();
          return router;
        },
        queue::add,
        v -> {
          shown.add(v);
          onEdt.add(SwingUtilities.isEventDispatchThread());
        });
  }

  private void drain() throws Exception {
    while (!queue.isEmpty()) {
      queue.remove(0).run();
    }
    SwingUtilities.invokeAndWait(() -> {});
  }

  @Test
  void attachingNeverStartsTheRouterAndDoesItsWorkInTheBackground() throws Exception {
    I2pRouterLink link = link();
    link.attach();
    assertEquals(0, created.get(), "nothing runs on the caller's thread");
    drain();
    assertEquals(1, created.get());
    assertTrue(router.calls.isEmpty(), "attaching must not start the router");
    assertEquals(State.OFF, shown.get(0).state());
  }

  @Test
  void aChangeFromAnywhereIsShownOnTheEdt() throws Exception {
    I2pRouterLink link = link();
    link.attach();
    drain();
    router.change(State.STARTED, null); // started from the other control
    SwingUtilities.invokeAndWait(() -> {});
    assertEquals(State.STARTED, shown.get(shown.size() - 1).state());
    assertEquals(State.STARTED, link.view().state());
    assertFalse(onEdt.contains(false));
  }

  @Test
  void detachRemovesTheListener() throws Exception {
    I2pRouterLink link = link();
    link.attach();
    drain();
    assertEquals(1, router.listeners.size());
    link.detach();
    assertTrue(router.listeners.isEmpty(), "a closed pane must not stay subscribed");
    assertFalse(link.isAttached());
  }

  @Test
  void detachingBeforeTheBackgroundLookupFinishesLeavesNoListener() throws Exception {
    I2pRouterLink link = link();
    link.attach();
    link.detach(); // before the queued lookup runs
    drain();
    assertTrue(router.listeners.isEmpty());
  }

  @Test
  void startStopAndToggleRunInTheBackgroundOnlyWhenTheStateAllowsIt() throws Exception {
    I2pRouterLink link = link();
    link.start();
    link.stop();
    assertTrue(router.calls.isEmpty(), "the caller (EDT) must not touch the router");
    drain();
    assertEquals(List.of("on"), router.calls, "stop of an off router does nothing");

    router.state = State.STARTING;
    link.stop(); // calls off a start
    drain();
    router.state = State.STARTED;
    link.toggle();
    drain();
    router.state = State.STOPPING;
    link.toggle();
    link.start();
    link.stop();
    drain();
    assertEquals(List.of("on", "off", "off"), router.calls);
  }
}
