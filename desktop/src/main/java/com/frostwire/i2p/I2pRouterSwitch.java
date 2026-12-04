/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import com.frostwire.i2p.I2pRouterLifecycle.Listener;
import com.frostwire.i2p.I2pRouterLifecycle.State;

/**
 * What the status bar's I2P badge and the Options > I2P pane need from FrostWire's own router. The
 * real one ({@link #builtin()}) is the one {@link BuiltinI2pRouter}, so starting it from either
 * place is seen by the other. Calls that turn the router on or off, and {@link #builtin()}, are for
 * background threads: never the EDT.
 */
public interface I2pRouterSwitch {

  /** The router's state. */
  State state();

  /** Why the last start or stop failed, or null. */
  String lastError();

  /** Starts the router when it is off; the same code the status bar always called. */
  void turnOn();

  /** Stops the router (and the engine goes back to the saved I2P settings, fail-closed). */
  void turnOff();

  /**
   * Calls {@code l}, on any thread, whenever the router changes state.
   *
   * @return what removes the listener again
   */
  Runnable onChange(Runnable l);

  /** The one built-in router of this FrostWire. Creates it (not started) on first use. */
  static I2pRouterSwitch builtin() {
    final BuiltinI2pRouter r = BuiltinI2pRouter.instance();
    return new I2pRouterSwitch() {
      @Override
      public State state() {
        return r.lifecycle().getState();
      }

      @Override
      public String lastError() {
        return r.lifecycle().getLastError();
      }

      @Override
      public void turnOn() {
        r.turnOn();
      }

      @Override
      public void turnOff() {
        r.turnOff();
      }

      @Override
      public Runnable onChange(Runnable l) {
        Listener listener = (s, e) -> l.run();
        r.lifecycle().addListener(listener);
        return () -> r.lifecycle().removeListener(listener);
      }
    };
  }
}
