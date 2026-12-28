/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import com.frostwire.i2p.I2pRouterLifecycle.State;
import com.frostwire.jlibtorrent.SettingsPack;
import com.limegroup.gnutella.gui.options.panes.EngineSettings;
import com.limegroup.gnutella.settings.ConnectionSettings;
import java.io.File;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import org.limewire.util.CommonUtils;

/**
 * FrostWire's own I2P router, as the desktop uses it: the user turns it on and off (it never starts
 * by itself), and while it runs libtorrent talks to its SAM bridge. When it is started the engine
 * is pointed at the built-in bridge (loopback, its own port); when it stops, or is about to, the
 * engine goes back to what the user saved in Options (an external router, or no I2P).
 *
 * <p>The engine calls go through {@code engine}, which hands them to the background queue; this
 * class never touches libtorrent on the caller's thread.
 */
public final class BuiltinI2pRouter {

  private static BuiltinI2pRouter instance;

  private final I2pRouterLifecycle lifecycle;
  private final java.util.function.Supplier<long[]> traffic;
  private final Consumer<Consumer<SettingsPack>> engine;
  private final IntSupplier samPort;
  private final java.util.function.BooleanSupplier readiness;
  private final Consumer<java.util.function.BooleanSupplier> readinessSink;

  /** True while the engine points at the built-in bridge. */
  private boolean engineUsesBuiltin;

  /**
   * Creates a router controller around a {@code runner}; nothing is started.
   *
   * @param runner starts and stops the actual router process or threads
   * @param engine hands a settings change to the libtorrent engine, which applies it off the
   *     caller's thread
   * @param samPort supplies the port of the built-in SAM bridge, read when the router has started
   */
  public BuiltinI2pRouter(
      I2pRouterLifecycle.Runner runner,
      Consumer<Consumer<SettingsPack>> engine,
      IntSupplier samPort) {
    this(runner, engine, samPort, () -> null);
  }

  /**
   * Like {@link #BuiltinI2pRouter(I2pRouterLifecycle.Runner, Consumer, IntSupplier)}, with the
   * source of the router's traffic counters.
   *
   * @param traffic returns {received, sent} bytes since the router started, or null when it is not
   *     running
   */
  public BuiltinI2pRouter(
      I2pRouterLifecycle.Runner runner,
      Consumer<Consumer<SettingsPack>> engine,
      IntSupplier samPort,
      java.util.function.Supplier<long[]> traffic) {
    this(runner, engine, samPort, traffic, () -> false, r -> {});
  }

  /**
   * Like {@link #BuiltinI2pRouter(I2pRouterLifecycle.Runner, Consumer, IntSupplier,
   * java.util.function.Supplier)}, telling the engine when the router can carry traffic.
   *
   * @param readiness true while the router's client tunnels are up
   * @param readinessSink receives {@code readiness} while the engine uses this router, and null
   *     when it stops using it ({@code BTEngine::setBuiltinI2pReadiness})
   */
  public BuiltinI2pRouter(
      I2pRouterLifecycle.Runner runner,
      Consumer<Consumer<SettingsPack>> engine,
      IntSupplier samPort,
      java.util.function.Supplier<long[]> traffic,
      java.util.function.BooleanSupplier readiness,
      Consumer<java.util.function.BooleanSupplier> readinessSink) {
    this.readiness = readiness;
    this.readinessSink = readinessSink;
    this.traffic = traffic;
    this.engine = engine;
    this.samPort = samPort;
    this.lifecycle = new I2pRouterLifecycle(runner);
    lifecycle.addListener(
        (state, error) -> {
          logState(state, error);
          onState(state);
        });
  }

  private static void logState(State state, String error) {
    I2pEventLog log = I2pEventLog.instance();
    switch (state) {
      case STARTING:
        log.info(I2pEventLog.Source.BUILT_IN, "Starting the built-in I2P router...");
        break;
      case STARTED:
        log.info(
            I2pEventLog.Source.BUILT_IN,
            "The built-in I2P router is running; torrents use it through its SAM bridge.");
        break;
      case STOPPING:
        log.info(I2pEventLog.Source.BUILT_IN, "Stopping the built-in I2P router...");
        break;
      default:
        if (error != null) {
          log.error(I2pEventLog.Source.BUILT_IN, "The built-in I2P router failed: " + error);
        } else {
          log.info(I2pEventLog.Source.BUILT_IN, "The built-in I2P router is off.");
        }
        break;
    }
  }

  /** The one built-in router of this FrostWire, created on first use (not started). */
  public static synchronized BuiltinI2pRouter instance() {
    if (instance == null) {
      File dir = new File(CommonUtils.getUserSettingsDir(), "i2p");
      instance = newWithRunner(dir);
    }
    return instance;
  }

  private static BuiltinI2pRouter newWithRunner(File dir) {
    EmbeddedI2pRunner runner =
        new EmbeddedI2pRunner(
            dir,
            ConnectionSettings.I2P_BUILTIN_SAM_PORT.getValue(),
            ConnectionSettings.I2P_BUILTIN_I2CP_PORT.getValue());
    return new BuiltinI2pRouter(
        runner,
        EngineSettings::apply,
        ConnectionSettings.I2P_BUILTIN_SAM_PORT::getValue,
        runner::trafficBytes,
        runner::clientTunnelsReady,
        com.frostwire.bittorrent.BTEngine::setBuiltinI2pReadiness);
  }

  /**
   * The bytes the built-in router has received and sent since it started, or null while it is not
   * running.
   *
   * @return {received, sent}, or null
   */
  public long[] trafficBytes() {
    return traffic.get();
  }

  /**
   * Returns the state machine of this router (off, starting, started, stopping), for listeners and
   * status display.
   */
  public I2pRouterLifecycle lifecycle() {
    return lifecycle;
  }

  /**
   * True while the engine points at the built-in router. Does not create the router. Options uses
   * it to keep the engine on the built-in router when the user applies the external settings.
   */
  public static boolean isEngineOnBuiltin() {
    BuiltinI2pRouter r;
    synchronized (BuiltinI2pRouter.class) {
      r = instance;
    }
    if (r == null) {
      return false;
    }
    synchronized (r) {
      return r.engineUsesBuiltin;
    }
  }

  /**
   * True from the moment the router is asked to start until the engine points at it. Does not
   * create the router. Choosing an external router in that time has to stop this one too.
   */
  public static boolean isStarting() {
    BuiltinI2pRouter r;
    synchronized (BuiltinI2pRouter.class) {
      r = instance;
    }
    return r != null && r.startingOrNotOnEngine();
  }

  boolean startingOrNotOnEngine() {
    State state = lifecycle.getState();
    synchronized (this) {
      return !engineUsesBuiltin && (state == State.STARTING || state == State.STARTED);
    }
  }

  /** Turns the router on if it is off. */
  public boolean turnOn() {
    if (ConnectionSettings.I2P_ENABLED.getValue()) {
      // Either FrostWire's router or the user's own, never both: starting this one gives up the
      // external choice (it stays configured, and comes back by choosing it in Options).
      ConnectionSettings.I2P_ENABLED.setValue(false);
      I2pEventLog.instance()
          .info(
              I2pEventLog.Source.BUILT_IN,
              "Switched to the built-in router: the external router choice was turned off.");
    }
    return lifecycle.start();
  }

  /** Turns the router off, and the engine back to the saved I2P settings. */
  public boolean turnOff() {
    return lifecycle.stop();
  }

  private void onState(State state) {
    switch (state) {
      case STARTED:
        synchronized (this) {
          engineUsesBuiltin = true;
        }
        // Before the engine is pointed here: STARTED is not ready, the tunnels say when it is.
        readinessSink.accept(readiness);
        engine.accept(
            settings ->
                EngineSettings.fillI2p(
                    settings,
                    true,
                    "127.0.0.1",
                    samPort.getAsInt(),
                    ConnectionSettings.I2P_ALLOW_MIXED.getValue(),
                    ConnectionSettings.I2P_INBOUND_QUANTITY.getValue(),
                    ConnectionSettings.I2P_OUTBOUND_QUANTITY.getValue(),
                    ConnectionSettings.I2P_INBOUND_LENGTH.getValue(),
                    ConnectionSettings.I2P_OUTBOUND_LENGTH.getValue()));
        break;
      case STOPPING:
        restoreSavedSettings();
        break;
      case OFF:
        // a stop already restored them; a start that failed never pointed the engine here
        restoreSavedSettings();
        break;
      default:
        break;
    }
  }

  private void restoreSavedSettings() {
    synchronized (this) {
      if (!engineUsesBuiltin) {
        return;
      }
      engineUsesBuiltin = false;
    }
    readinessSink.accept(null);
    engine.accept(EngineSettings::fillSavedI2p);
  }
}
