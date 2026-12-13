/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.services;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.i2p.EmbeddedI2pRouter;
import com.frostwire.i2p.EmbeddedI2pRunner;
import com.frostwire.i2p.I2pEngineSettings;
import com.frostwire.i2p.I2pRouterLifecycle;
import com.frostwire.jlibtorrent.SettingsPack;
import java.io.File;
import java.util.function.Consumer;

/**
 * FrostWire's own I2P router on the phone. The user starts and stops it from Settings > Torrent (it
 * never starts by itself: it costs battery, data and CPU); while it runs, libtorrent talks to its
 * SAM bridge on a free loopback port, and when it stops the engine goes back to the external router
 * settings the user saved (or to no I2P). The router lives in this process, so it can only run
 * while {@link EngineForegroundService} keeps the process alive; the service stops it when it is
 * destroyed.
 */
public final class AndroidI2pRouter {

  private static AndroidI2pRouter instance;

  private final EmbeddedI2pRouter router;

  /** Wraps {@code router}; tests pass one around a fake runner. */
  public AndroidI2pRouter(EmbeddedI2pRouter router) {
    this.router = router;
  }

  /**
   * The one router of this process, created on first use (not started); its files live under the
   * app's no-backup directory.
   *
   * @param context any context of the app
   */
  public static synchronized AndroidI2pRouter instance(Context context) {
    if (instance == null) {
      File dir = new File(context.getApplicationContext().getNoBackupFilesDir(), "i2p");
      EmbeddedI2pRunner runner = new EmbeddedI2pRunner(dir, 0, 0, true);
      instance =
          new AndroidI2pRouter(
              new EmbeddedI2pRouter(
                  runner,
                  AndroidI2pRouter::applyToEngine,
                  runner::getSamPort,
                  AndroidI2pRouter::fillEmbedded,
                  AndroidI2pRouter::fillSaved,
                  runner::clientTunnelsReady,
                  BTEngine::setBuiltinI2pReadiness));
    }
    return instance;
  }

  /** The router if something already created it, else null. Never creates (or loads) it. */
  public static synchronized AndroidI2pRouter peek() {
    return instance;
  }

  /** The state machine (off, starting, started, stopping), for the settings screen. */
  public I2pRouterLifecycle lifecycle() {
    return router.lifecycle();
  }

  /** Turns the router on if it is off. Returns false if it was not off. */
  public boolean turnOn() {
    boolean started = router.turnOn();
    if (started) {
      ConfigurationManager.instance()
          .setBoolean(Constants.PREF_KEY_NETWORK_I2P_BUILTIN_WAS_ON, true);
    }
    return started;
  }

  /**
   * Turns the router off because the user asked (the engine goes back to the saved I2P settings);
   * the status indicator is no longer shown for an off router.
   */
  public boolean turnOff() {
    ConfigurationManager.instance()
        .setBoolean(Constants.PREF_KEY_NETWORK_I2P_BUILTIN_WAS_ON, false);
    return router.turnOff();
  }

  /**
   * True when the user turned the router on and has not turned it off since, so the transfers
   * screen shows its status even while it is off (the system or the service stopped it).
   */
  public static boolean userWantsItOn() {
    return ConfigurationManager.instance()
        .getBoolean(Constants.PREF_KEY_NETWORK_I2P_BUILTIN_WAS_ON);
  }

  /**
   * Stops the router because its process-keeping service is going away. If it was starting or
   * running, the user gets a short message so the stop is not silent, and the status indicator
   * keeps showing it as off. Never creates the router.
   *
   * @param context any context of the app, for the message
   */
  public static void onServiceDestroyed(Context context) {
    AndroidI2pRouter r = peek();
    if (r != null && r.stopKeepingUserChoice()) {
      new Handler(Looper.getMainLooper())
          .post(
              () ->
                  Toast.makeText(
                          context.getApplicationContext(),
                          R.string.i2p_router_stopped,
                          Toast.LENGTH_SHORT)
                      .show());
    }
  }

  /** Stops a starting or running router without clearing the user's choice; true if it did. */
  boolean stopKeepingUserChoice() {
    I2pRouterLifecycle.State state = router.lifecycle().getState();
    if (state != I2pRouterLifecycle.State.STARTING && state != I2pRouterLifecycle.State.STARTED) {
      return false;
    }
    return router.turnOff();
  }

  private static void applyToEngine(Consumer<SettingsPack> fill) {
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          SettingsPack settings = new SettingsPack();
          fill.accept(settings);
          BTEngine.getInstance().applySettings(settings);
        });
  }

  static void fillEmbedded(SettingsPack settings, int port) {
    ConfigurationManager cm = ConfigurationManager.instance();
    I2pEngineSettings.fill(
        settings,
        true,
        "127.0.0.1",
        port,
        cm.getBoolean(Constants.PREF_KEY_NETWORK_I2P_ALLOW_MIXED),
        tunnelSetting(cm, Constants.PREF_KEY_NETWORK_I2P_INBOUND_QUANTITY),
        tunnelSetting(cm, Constants.PREF_KEY_NETWORK_I2P_OUTBOUND_QUANTITY),
        tunnelSetting(cm, Constants.PREF_KEY_NETWORK_I2P_INBOUND_LENGTH),
        tunnelSetting(cm, Constants.PREF_KEY_NETWORK_I2P_OUTBOUND_LENGTH));
  }

  static void fillSaved(SettingsPack settings) {
    ConfigurationManager cm = ConfigurationManager.instance();
    I2pEngineSettings.fill(
        settings,
        cm.getBoolean(Constants.PREF_KEY_NETWORK_I2P_ENABLED),
        cm.getString(Constants.PREF_KEY_NETWORK_I2P_HOSTNAME),
        parseInt(cm.getString(Constants.PREF_KEY_NETWORK_I2P_PORT), 7656),
        cm.getBoolean(Constants.PREF_KEY_NETWORK_I2P_ALLOW_MIXED),
        tunnelSetting(cm, Constants.PREF_KEY_NETWORK_I2P_INBOUND_QUANTITY),
        tunnelSetting(cm, Constants.PREF_KEY_NETWORK_I2P_OUTBOUND_QUANTITY),
        tunnelSetting(cm, Constants.PREF_KEY_NETWORK_I2P_INBOUND_LENGTH),
        tunnelSetting(cm, Constants.PREF_KEY_NETWORK_I2P_OUTBOUND_LENGTH));
  }

  private static int tunnelSetting(ConfigurationManager cm, String key) {
    return parseInt(cm.getString(key), 3);
  }

  /**
   * Points the engine at the third-party router settings the user saved (or at no I2P), at once,
   * like the desktop's Options do. Not while the engine uses the built-in router: they apply when
   * it stops. Never creates the router.
   */
  public static void applySavedSettingsUnlessBuiltinInUse() {
    AndroidI2pRouter r = peek();
    if (r != null && r.router.isEngineOnEmbedded()) {
      return;
    }
    applyToEngine(AndroidI2pRouter::fillSaved);
  }

  /**
   * Parses a number stored as text (an EditTextPreference persists strings); {@code fallback} when
   * it is not one.
   *
   * @param value the stored text, or null
   * @param fallback what to return when it is not a number
   * @return the number, or {@code fallback}
   */
  public static int parseInt(String value, int fallback) {
    if (value == null) {
      return fallback;
    }
    try {
      return Integer.parseInt(value.trim());
    } catch (NumberFormatException e) {
      return fallback;
    }
  }
}
