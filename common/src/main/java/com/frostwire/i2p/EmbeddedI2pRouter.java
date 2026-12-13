/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import com.frostwire.i2p.I2pRouterLifecycle.State;
import com.frostwire.jlibtorrent.SettingsPack;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * FrostWire's own I2P router, the way the phone uses it: the user turns it on and off (it never
 * starts by itself), and while it runs libtorrent talks to its SAM bridge. When it has started the
 * engine is pointed at the embedded bridge (loopback, its own port); when it stops, or is about to,
 * the engine goes back to what the user saved (an external router, or no I2P).
 *
 * <p>The engine calls go through {@code engine}, which hands them to a background thread; this
 * class never touches libtorrent on the caller's thread. Desktop has its own binding with the same
 * rules ({@code BuiltinI2pRouter}).
 */
public final class EmbeddedI2pRouter {

  private final I2pRouterLifecycle lifecycle;
  private final Consumer<Consumer<SettingsPack>> engine;
  private final IntSupplier samPort;
  private final EmbeddedSettings embeddedSettings;
  private final Consumer<SettingsPack> savedSettings;
  private final Consumer<BooleanSupplier> readinessSink;
  private final BooleanSupplier readiness;

  /** True while the engine points at the embedded bridge. */
  private boolean engineUsesEmbedded;

  /**
   * Creates a router controller around a {@code runner}; nothing is started.
   *
   * @param runner starts and stops the actual router threads
   * @param engine hands a settings change to the libtorrent engine, which applies it off the
   *     caller's thread
   * @param samPort supplies the port of the embedded SAM bridge, read when the router has started
   * @param embeddedSettings fills a pack with the I2P settings for the embedded bridge, given its
   *     port
   * @param savedSettings fills a pack with the I2P settings the user saved (external router or
   *     none)
   */
  public EmbeddedI2pRouter(
      I2pRouterLifecycle.Runner runner,
      Consumer<Consumer<SettingsPack>> engine,
      IntSupplier samPort,
      EmbeddedSettings embeddedSettings,
      Consumer<SettingsPack> savedSettings) {
    this(runner, engine, samPort, embeddedSettings, savedSettings, () -> false, r -> {});
  }

  /**
   * Like {@link #EmbeddedI2pRouter(I2pRouterLifecycle.Runner, Consumer, IntSupplier,
   * EmbeddedSettings, Consumer)}, telling the engine when the router can carry traffic.
   *
   * @param readiness true while the router's client tunnels are up ({@link
   *     EmbeddedI2pRunner#clientTunnelsReady()})
   * @param readinessSink receives {@code readiness} while the engine uses this router, and null
   *     when it stops using it ({@code BTEngine::setBuiltinI2pReadiness})
   */
  public EmbeddedI2pRouter(
      I2pRouterLifecycle.Runner runner,
      Consumer<Consumer<SettingsPack>> engine,
      IntSupplier samPort,
      EmbeddedSettings embeddedSettings,
      Consumer<SettingsPack> savedSettings,
      BooleanSupplier readiness,
      Consumer<BooleanSupplier> readinessSink) {
    this.readiness = readiness;
    this.readinessSink = readinessSink;
    this.engine = engine;
    this.samPort = samPort;
    this.embeddedSettings = embeddedSettings;
    this.savedSettings = savedSettings;
    this.lifecycle = new I2pRouterLifecycle(runner);
    lifecycle.addListener(
        (state, error) -> {
          logState(state, error);
          onState(state);
        });
  }

  /** Tells the I2P log (Settings > I2P log on the phone) what the router is doing. */
  private static void logState(State state, String error) {
    I2pEventLog log = I2pEventLog.instance();
    switch (state) {
      case STARTING:
        log.info(I2pEventLog.Source.BUILT_IN, "Starting the built-in I2P router...");
        break;
      case STARTED:
        log.info(
            I2pEventLog.Source.BUILT_IN,
            "The built-in I2P router is running; it builds its tunnels before torrents can use"
                + " it.");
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

  /** Fills a settings pack with the I2P settings of the embedded bridge on {@code port}. */
  public interface EmbeddedSettings {
    /**
     * Fills {@code settings} with the I2P settings that point libtorrent at the embedded bridge.
     *
     * @param settings the pack to fill
     * @param port the embedded SAM bridge's port on 127.0.0.1
     */
    void fill(SettingsPack settings, int port);
  }

  /** The state machine (off, starting, started, stopping), for listeners and status display. */
  public I2pRouterLifecycle lifecycle() {
    return lifecycle;
  }

  /** True while the engine points at the embedded router. */
  public synchronized boolean isEngineOnEmbedded() {
    return engineUsesEmbedded;
  }

  /** Turns the router on if it is off; returns false if it was not off. */
  public boolean turnOn() {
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
          engineUsesEmbedded = true;
        }
        // Before the engine is pointed here: STARTED is not ready, the tunnels say when it is.
        readinessSink.accept(readiness);
        engine.accept(settings -> embeddedSettings.fill(settings, samPort.getAsInt()));
        break;
      case STOPPING:
      case OFF:
        // STOPPING restores before the bridge goes away; OFF covers a start that failed after
        // the engine was never pointed here (then there is nothing to restore)
        restoreSavedSettings();
        break;
      default:
        break;
    }
  }

  private void restoreSavedSettings() {
    synchronized (this) {
      if (!engineUsesEmbedded) {
        return;
      }
      engineUsesEmbedded = false;
    }
    readinessSink.accept(null);
    engine.accept(savedSettings);
  }
}
