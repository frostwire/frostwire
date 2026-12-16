/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.i2p.FakeRouterSwitch;
import com.frostwire.i2p.I2pRouterLifecycle.State;
import com.frostwire.i2p.I2pRouterView;
import java.awt.Color;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * The status bar's I2P badge: it says "I2P", a click opens a menu and never changes the router, the
 * menu offers what the state allows, and its items use the shared start and stop in the background.
 */
class I2PStatusButtonTest {
  private final FakeRouterSwitch router = new FakeRouterSwitch();
  private final List<Runnable> queue = new ArrayList<>();
  private final AtomicInteger optionsOpened = new AtomicInteger();
  private I2PStatusButton button;

  private void build() throws Exception {
    SwingUtilities.invokeAndWait(
        () ->
            button = new I2PStatusButton(() -> router, queue::add, optionsOpened::incrementAndGet));
  }

  private void drain() throws Exception {
    while (!queue.isEmpty()) {
      queue.remove(0).run();
    }
    SwingUtilities.invokeAndWait(() -> {});
  }

  private JMenuItem item(JPopupMenu menu, int index) {
    return (JMenuItem) menu.getComponent(index);
  }

  private JPopupMenu menu() throws Exception {
    JPopupMenu[] menu = new JPopupMenu[1];
    SwingUtilities.invokeAndWait(() -> menu[0] = button.buildMenu());
    return menu[0];
  }

  @Test
  void statusBarMeasurementAndLayoutShareTheBadgeFontUntilTheFontChanges() throws Exception {
    build();
    SwingUtilities.invokeAndWait(
        () -> {
          AtomicInteger derivations = new AtomicInteger();
          button.badge.setFont(
              new Font(Font.DIALOG, Font.PLAIN, 14) {
                @Override
                public Font deriveFont(int style, float size) {
                  derivations.incrementAndGet();
                  return super.deriveFont(style, size);
                }
              });
          // StatusLine checks the minimum width before validating the bar.
          button.setSize(button.badge.getMinimumSize());
          button.doLayout();
          assertEquals(button.badge.getPreferredSize(), button.badge.getSize());
          int height = button.badge.getHeight();
          assertTrue(height > 0);
          assertEquals(1, derivations.get());
          button.badge.setFont(new Font(Font.DIALOG, Font.PLAIN, 32));
          assertTrue(button.badge.getPreferredSize().height > height);
        });
  }

  @Test
  void theBadgeSaysI2PAndIsOffByDefault() throws Exception {
    build();
    assertEquals("I2P", button.badge.getText());
    assertEquals(State.OFF, button.shownState());
    assertTrue(button.badge.getToolTipText().contains("off"));
    assertTrue(button.badge.getPreferredSize().width > 16, "wide enough for three letters");
  }

  @Test
  void aClickDoesNotTouchTheRouter() throws Exception {
    build();
    drain();
    router.calls.clear();
    SwingUtilities.invokeAndWait(() -> button.badge.doClick());
    drain();
    assertTrue(router.calls.isEmpty(), "a click only shows the menu: " + router.calls);
    assertTrue(queue.isEmpty());
  }

  @Test
  void theMenuOffersWhatEachStateAllows() throws Exception {
    build();
    drain();
    JPopupMenu off = menu();
    assertFalse(item(off, 0).isEnabled(), "the header is only a line of text");
    assertTrue(item(off, 0).getText().contains("off"));
    assertTrue(item(off, 1).isEnabled() && !item(off, 2).isEnabled());
    assertEquals("Start I2P router", item(off, 1).getText());
    assertEquals("Stop I2P router", item(off, 2).getText());
    assertEquals("I2P options...", item(off, 4).getText());
    assertTrue(item(off, 4).isEnabled());

    router.change(State.STARTING, null);
    drain();
    JPopupMenu starting = menu();
    assertTrue(!item(starting, 1).isEnabled() && item(starting, 2).isEnabled());

    router.change(State.STARTED, null);
    drain();
    JPopupMenu started = menu();
    assertTrue(item(started, 0).getText().contains("running"));
    assertTrue(!item(started, 1).isEnabled() && item(started, 2).isEnabled());

    router.change(State.STOPPING, null);
    drain();
    JPopupMenu stopping = menu();
    assertTrue(!item(stopping, 1).isEnabled() && !item(stopping, 2).isEnabled());

    router.change(State.OFF, "port in use");
    drain();
    JPopupMenu failed = menu();
    assertTrue(item(failed, 0).getText().contains("port in use"));
    assertTrue(item(failed, 1).isEnabled() && !item(failed, 2).isEnabled());
  }

  @Test
  void startAndStopItemsUseTheSharedPathInTheBackground() throws Exception {
    build();
    drain();
    JPopupMenu off = menu();
    SwingUtilities.invokeAndWait(() -> item(off, 1).doClick());
    assertTrue(router.calls.isEmpty(), "the EDT must not start the router");
    drain();
    assertEquals(List.of("on"), router.calls);
    assertFalse(router.callThreads.contains(null));

    router.change(State.STARTED, null);
    drain();
    JPopupMenu started = menu();
    SwingUtilities.invokeAndWait(() -> item(started, 2).doClick());
    drain();
    assertEquals(List.of("on", "off"), router.calls);
  }

  @Test
  void theOptionsItemOpensTheI2PPane() throws Exception {
    build();
    drain();
    JPopupMenu m = menu();
    SwingUtilities.invokeAndWait(() -> item(m, 4).doClick());
    assertEquals(1, optionsOpened.get());
    assertTrue(router.calls.isEmpty());
  }

  @Test
  void theBadgeFollowsAStartDoneInOptionsAndEachStateHasItsOwnColor() throws Exception {
    build();
    drain();
    router.change(State.STARTED, null); // started from the Options pane
    drain();
    assertEquals(State.STARTED, button.shownState());
    assertTrue(button.badge.getToolTipText().contains("running"));

    List<Color> colors = new ArrayList<>();
    for (I2pRouterView v :
        List.of(
            new I2pRouterView(State.OFF, null),
            new I2pRouterView(State.STARTING, null),
            new I2pRouterView(State.STARTED, null),
            new I2pRouterView(State.OFF, "failed"))) {
      colors.add(I2PStatusButton.Badge.colorFor(v));
    }
    assertEquals(4, colors.stream().distinct().count());
    assertEquals(
        I2PStatusButton.Badge.colorFor(new I2pRouterView(State.STARTING, null)),
        I2PStatusButton.Badge.colorFor(new I2pRouterView(State.STOPPING, null)));
  }

  @Test
  void theBadgePaintsItsWordInsideItsBounds() throws Exception {
    build();
    SwingUtilities.invokeAndWait(
        () -> {
          button.badge.setSize(button.badge.getPreferredSize());
          java.awt.image.BufferedImage img =
              new java.awt.image.BufferedImage(
                  button.badge.getWidth(),
                  button.badge.getHeight(),
                  java.awt.image.BufferedImage.TYPE_INT_ARGB);
          java.awt.Graphics2D g = img.createGraphics();
          button.badge.paint(g);
          g.dispose();
          int mid = img.getHeight() / 2;
          assertTrue((img.getRGB(img.getWidth() / 2, 1) >>> 24) != 0, "the badge is filled");
          assertEquals(0, img.getRGB(0, 0) >>> 24, "rounded corner stays transparent");
          assertTrue(mid > 0);
        });
  }
}
