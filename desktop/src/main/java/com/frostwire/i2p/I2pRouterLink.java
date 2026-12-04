/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;

/**
 * Connects a control (the status bar badge, the Options > I2P pane) to the built-in router: it
 * shows the router's state on the EDT as it changes, whoever changed it, and runs Start and Stop on
 * a background thread. Every control that shares the router through a link stays in sync with the
 * others, because they all listen to the same router.
 *
 * <p>Attaching creates the router object (it never starts it); the router only starts when {@link
 * #start()} or {@link #toggle()} says so. {@link #detach()} removes the listener, so a pane that is
 * closed leaks nothing.
 */
public final class I2pRouterLink {
  private final Supplier<I2pRouterSwitch> supplier;
  private final Consumer<Runnable> background;
  private final Consumer<I2pRouterView> display;

  private I2pRouterSwitch router;
  private Runnable unsubscribe;
  private boolean attached;
  private I2pRouterView shown = I2pRouterView.off();

  /**
   * Creates a link; nothing happens until {@link #attach()}.
   *
   * @param supplier gives the router; called on a background thread
   * @param background runs work off the EDT
   * @param display shows a view; always called on the EDT
   */
  public I2pRouterLink(
      Supplier<I2pRouterSwitch> supplier,
      Consumer<Runnable> background,
      Consumer<I2pRouterView> display) {
    this.supplier = supplier;
    this.background = background;
    this.display = display;
  }

  /** The link for the real built-in router. */
  public static I2pRouterLink builtin(
      Consumer<Runnable> background, Consumer<I2pRouterView> display) {
    return new I2pRouterLink(I2pRouterSwitch::builtin, background, display);
  }

  /** The last view shown. EDT. */
  public synchronized I2pRouterView view() {
    return shown;
  }

  /** Starts listening to the router and shows its state. Cheap on the caller's thread. */
  public void attach() {
    synchronized (this) {
      if (attached) {
        return;
      }
      attached = true;
    }
    background.accept(
        () -> {
          I2pRouterSwitch r = router();
          Runnable remove = r.onChange(this::publish);
          synchronized (this) {
            if (attached) {
              unsubscribe = remove;
            } else {
              remove.run(); // detached while the router was being looked up
              return;
            }
          }
          publish();
        });
  }

  /** Stops listening. */
  public void detach() {
    Runnable remove;
    synchronized (this) {
      attached = false;
      remove = unsubscribe;
      unsubscribe = null;
    }
    if (remove != null) {
      remove.run();
    }
  }

  /** Whether the link is listening to the router. */
  public synchronized boolean isAttached() {
    return attached;
  }

  /** Starts the router if it is off, in the background. */
  public void start() {
    background.accept(
        () -> {
          I2pRouterSwitch r = router();
          if (new I2pRouterView(r.state(), r.lastError()).canStart()) {
            r.turnOn();
          }
        });
  }

  /** Stops the router if it is running or starting, in the background. */
  public void stop() {
    background.accept(
        () -> {
          I2pRouterSwitch r = router();
          if (new I2pRouterView(r.state(), r.lastError()).canStop()) {
            r.turnOff();
          }
        });
  }

  /** Starts the router when it is off and stops it when it is running or starting. */
  public void toggle() {
    background.accept(() -> I2pRouterView.toggle(router()));
  }

  private synchronized I2pRouterSwitch router() {
    if (router == null) {
      router = supplier.get();
    }
    return router;
  }

  private void publish() {
    I2pRouterSwitch r;
    synchronized (this) {
      r = router;
    }
    if (r == null) {
      return;
    }
    final I2pRouterView view = new I2pRouterView(r.state(), r.lastError());
    SwingUtilities.invokeLater(
        () -> {
          synchronized (this) {
            shown = view;
          }
          display.accept(view);
        });
  }
}
