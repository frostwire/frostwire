/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import com.frostwire.i2p.I2pRouterLifecycle.State;
import com.limegroup.gnutella.gui.I18n;

/**
 * How the built-in router's state reads in the status bar and in Options > I2P: the text, and which
 * of Start and Stop make sense. The router has four states; a failed start or stop is the OFF state
 * with an error. No Swing, no router: only text and booleans, so the EDT may build it.
 *
 * @param state the router's state
 * @param error why the last start or stop failed, or null
 */
public record I2pRouterView(State state, String error) {

  /** A view of {@code state}; null means off. */
  public I2pRouterView {
    state = state == null ? State.OFF : state;
    error = state == State.OFF && error != null && !error.isEmpty() ? error : null;
  }

  /** The off router, before anything is known. */
  public static I2pRouterView off() {
    return new I2pRouterView(State.OFF, null);
  }

  /** One line saying what the router is doing; also the badge's tooltip. */
  public String statusText() {
    switch (state) {
      case STARTING:
        return I18n.tr("I2P router: starting...");
      case STARTED:
        return I18n.tr("I2P router: running");
      case STOPPING:
        return I18n.tr("I2P router: stopping...");
      default:
        return error != null
            ? I18n.tr("I2P router could not start: {0}", error)
            : I18n.tr("I2P router: off");
    }
  }

  /** Start is offered only when the router is off (or its last start failed). */
  public boolean canStart() {
    return state == State.OFF;
  }

  /** Stop is offered while the router is running or starting (a start can be called off). */
  public boolean canStop() {
    return state == State.STARTING || state == State.STARTED;
  }

  /** The label of the one Start/Stop button: it names what a click does. */
  public String buttonText() {
    return canStart() ? I18n.tr("Start I2P router") : I18n.tr("Stop I2P router");
  }

  /** The one Start/Stop button is enabled unless the router is stopping. */
  public boolean buttonEnabled() {
    return canStart() || canStop();
  }

  /** Does what the button says, from the router's own state. Background threads only. */
  public static void toggle(I2pRouterSwitch router) {
    I2pRouterView now = new I2pRouterView(router.state(), router.lastError());
    if (now.canStart()) {
      router.turnOn();
    } else if (now.canStop()) {
      router.turnOff();
    }
  }
}
