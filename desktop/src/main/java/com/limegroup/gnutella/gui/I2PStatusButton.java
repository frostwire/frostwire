/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import com.frostwire.i2p.BuiltinI2pRouter;
import com.frostwire.i2p.I2pRouterLifecycle.State;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * The status bar's switch for FrostWire's own I2P router: off (the default), starting, started,
 * stopping. A click turns it on or off. The router and its settings are only touched in the
 * background, never on the EDT, and the router is not even created until the first click: it never
 * starts by itself.
 */
public final class I2PStatusButton extends JPanel {

  /** What the button needs from the router; the real one is {@link BuiltinI2pRouter}. */
  interface Switch {
    State state();

    String lastError();

    void turnOn();

    void turnOff();

    /** Calls {@code l} (on any thread) whenever the router changes state. */
    void onChange(Runnable l);
  }

  final IconButton iconButton;
  private final Supplier<Switch> switchSupplier;
  private final Consumer<Runnable> background;
  private Switch router;
  private State shown;

  I2PStatusButton() {
    this(
        () -> {
          BuiltinI2pRouter r = BuiltinI2pRouter.instance();
          return new Switch() {
            public State state() {
              return r.lifecycle().getState();
            }

            public String lastError() {
              return r.lifecycle().getLastError();
            }

            public void turnOn() {
              r.turnOn();
            }

            public void turnOff() {
              r.turnOff();
            }

            public void onChange(Runnable l) {
              r.lifecycle().addListener((s, e) -> l.run());
            }
          };
        },
        BackgroundQueuedExecutorService::schedule);
  }

  I2PStatusButton(Supplier<Switch> switchSupplier, Consumer<Runnable> background) {
    super(new FlowLayout(FlowLayout.CENTER, 0, 0));
    this.switchSupplier = switchSupplier;
    this.background = background;
    setOpaque(false);

    iconButton = new IconButton("i2p_off", false);
    iconButton.setBorder(null);
    iconButton.setMargin(new Insets(0, 0, 0, 0));
    iconButton.setContentAreaFilled(false);
    iconButton.setBorderPainted(false);
    iconButton.setOpaque(false);
    iconButton.addActionListener(e -> onClicked());
    add(iconButton);
    show(State.OFF, null);

    Dimension size = new Dimension(20, 20);
    setMinimumSize(size);
    setPreferredSize(size);
    setMaximumSize(size);
  }

  /** The state the button shows. */
  State shownState() {
    return shown;
  }

  private void onClicked() {
    background.accept(
        () -> {
          Switch r = router();
          State s = r.state();
          if (s == State.OFF) {
            r.turnOn();
          } else if (s == State.STARTED) {
            r.turnOff();
          }
          // starting and stopping: the click is ignored until the router is settled
        });
  }

  private synchronized Switch router() {
    if (router == null) {
      router = switchSupplier.get();
      router.onChange(this::refreshFromRouter);
    }
    return router;
  }

  private void refreshFromRouter() {
    Switch r;
    synchronized (this) {
      r = router;
    }
    if (r == null) {
      return;
    }
    final State s = r.state();
    final String error = r.lastError();
    SwingUtilities.invokeLater(() -> show(s, error));
  }

  /** Updates the icon and tooltip in place, and only when the state changed (EDT). */
  void show(State state, String error) {
    if (state == shown && error == null) {
      return;
    }
    shown = state;
    String icon;
    String tip;
    switch (state) {
      case STARTING:
        icon = "i2p_starting";
        tip = I18n.tr("I2P router: starting...");
        break;
      case STARTED:
        icon = "i2p_on";
        tip = I18n.tr("I2P router: running. Click to turn off.");
        break;
      case STOPPING:
        icon = "i2p_stopping";
        tip = I18n.tr("I2P router: stopping...");
        break;
      default:
        icon = "i2p_off";
        tip =
            error != null
                ? I18n.tr("I2P router could not start: {0}", error)
                : I18n.tr("I2P router: off. Click to turn on.");
        break;
    }
    iconButton.setIcon(GUIMediator.getThemeImage(icon));
    iconButton.setToolTipText(tip);
  }
}
