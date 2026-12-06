/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.i2p;

import com.frostwire.i2p.I2pRouterLifecycle.State;
import com.limegroup.gnutella.settings.ConnectionSettings;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.limewire.util.CommonUtils;

/**
 * What FrostWire knows about I2P right now, for the I2P console, the MCP tools and support
 * requests: which router is in use and whether it answers, plus the settings that matter. While
 * something watches (the console is open, or an MCP client asked) a background check probes the
 * router in use every few seconds and copies the built-in router's own log into the {@link
 * I2pEventLog}; when nothing watches, nothing runs.
 */
public final class I2pDiagnostics {
  /** Seconds between two checks while watched. */
  static final int PERIOD_SECONDS = 10;

  private static final int PROBE_TIMEOUT_MS = 3000;
  private static final I2pDiagnostics INSTANCE = new I2pDiagnostics();

  /** Which router carries the torrents. */
  public enum Mode {
    /** FrostWire's own router is running and in use. */
    BUILT_IN,
    /** The router the user runs. */
    EXTERNAL,
    /** I2P is not in use. */
    OFF
  }

  private final I2pEventLog log = I2pEventLog.instance();
  private I2pRouterProbe.Outcome lastOutcome;
  private String lastTarget = "";
  private I2pRouterProbe.Result lastResult;
  private long lastProbeMillis;
  private int watchers;
  private boolean watchingForRestOfRun;
  private ScheduledExecutorService timer;
  private I2pRouterLogTail tail;

  private I2pDiagnostics() {}

  /** The one instance. */
  public static I2pDiagnostics instance() {
    return INSTANCE;
  }

  /** The router in use right now. */
  public Mode mode() {
    if (BuiltinI2pRouter.instance().lifecycle().getState() == State.STARTED) {
      return Mode.BUILT_IN;
    }
    return ConnectionSettings.I2P_ENABLED.getValue() ? Mode.EXTERNAL : Mode.OFF;
  }

  /** The address and port of the SAM bridge of the router in use, or null when I2P is off. */
  public String samTarget() {
    switch (mode()) {
      case BUILT_IN:
        return "127.0.0.1:" + ConnectionSettings.I2P_BUILTIN_SAM_PORT.getValue();
      case EXTERNAL:
        return ConnectionSettings.I2P_HOSTNAME.getValue()
            + ":"
            + ConnectionSettings.I2P_PORT.getValue();
      default:
        return null;
    }
  }

  /**
   * Probes the SAM bridge of the router in use now, logs a change of answer, and remembers it.
   * Blocking: not for the EDT.
   *
   * @return the result, or null when I2P is off
   */
  public I2pRouterProbe.Result probeNow() {
    Mode mode = mode();
    if (mode == Mode.OFF) {
      return null;
    }
    String host;
    int port;
    if (mode == Mode.BUILT_IN) {
      host = "127.0.0.1";
      port = ConnectionSettings.I2P_BUILTIN_SAM_PORT.getValue();
    } else {
      host = ConnectionSettings.I2P_HOSTNAME.getValue();
      port = ConnectionSettings.I2P_PORT.getValue();
    }
    I2pRouterProbe.Result result = I2pRouterProbe.probe(host, port, PROBE_TIMEOUT_MS);
    record(mode, host + ":" + port, result);
    return result;
  }

  /** Remembers a probe result and logs it when the answer or the router changed. */
  void record(Mode mode, String target, I2pRouterProbe.Result result) {
    I2pEventLog.Source source =
        mode == Mode.BUILT_IN ? I2pEventLog.Source.BUILT_IN : I2pEventLog.Source.EXTERNAL;
    boolean changed;
    synchronized (this) {
      changed = lastOutcome != result.outcome() || !target.equals(lastTarget);
      lastOutcome = result.outcome();
      lastTarget = target;
      lastResult = result;
      lastProbeMillis = System.currentTimeMillis();
    }
    if (changed) {
      String text =
          "SAM bridge at "
              + target
              + ": "
              + result.outcome()
              + (result.ok() && !result.samVersion().isEmpty()
                  ? " (SAM " + result.samVersion() + ")"
                  : "");
      if (result.ok()) {
        log.info(source, text);
      } else {
        log.error(source, text + ". " + I2pRouterProbe.describe(result, target, 0));
      }
    }
  }

  /** The state of everything I2P, as name and value pairs in a stable order. */
  public Map<String, Object> snapshot() {
    Map<String, Object> m = new LinkedHashMap<>();
    BuiltinI2pRouter router = BuiltinI2pRouter.instance();
    m.put("mode", mode().name());
    m.put("builtInState", router.lifecycle().getState().name());
    m.put("builtInLastError", router.lifecycle().getLastError());
    m.put("builtInSamPort", ConnectionSettings.I2P_BUILTIN_SAM_PORT.getValue());
    m.put("externalSelected", ConnectionSettings.I2P_ENABLED.getValue());
    m.put("externalHost", ConnectionSettings.I2P_HOSTNAME.getValue());
    m.put("externalPort", ConnectionSettings.I2P_PORT.getValue());
    m.put("allowMixedMode", ConnectionSettings.I2P_ALLOW_MIXED.getValue());
    m.put("defaultNetworkForNewTorrents", ConnectionSettings.I2P_DEFAULT_NETWORK_MODE.getValue());
    m.put("inboundTunnels", ConnectionSettings.I2P_INBOUND_QUANTITY.getValue());
    m.put("outboundTunnels", ConnectionSettings.I2P_OUTBOUND_QUANTITY.getValue());
    m.put("inboundHops", ConnectionSettings.I2P_INBOUND_LENGTH.getValue());
    m.put("outboundHops", ConnectionSettings.I2P_OUTBOUND_LENGTH.getValue());
    synchronized (this) {
      m.put("samTarget", samTarget());
      m.put("lastProbeOutcome", lastOutcome == null ? null : lastOutcome.name());
      m.put("lastProbeTarget", lastResult == null ? null : lastTarget);
      m.put(
          "lastProbeAgoSeconds",
          lastResult == null ? null : (System.currentTimeMillis() - lastProbeMillis) / 1000);
    }
    return m;
  }

  /**
   * Everything a person (or an AI assistant) needs to understand an I2P problem, as plain text:
   * versions, the state and settings above, and the newest log lines.
   *
   * @param logLines how many of the newest log lines to include
   * @return the report
   */
  public String supportReport(int logLines) {
    StringBuilder sb = new StringBuilder();
    sb.append("FrostWire I2P report\n");
    sb.append("FrostWire: ")
        .append(com.limegroup.gnutella.util.FrostWireUtils.getFrostWireVersion())
        .append(" build ")
        .append(com.limegroup.gnutella.util.FrostWireUtils.getBuildNumber())
        .append('\n');
    sb.append("OS: ")
        .append(System.getProperty("os.name"))
        .append(' ')
        .append(System.getProperty("os.version"))
        .append(" (")
        .append(System.getProperty("os.arch"))
        .append(")\n");
    sb.append("Java: ").append(System.getProperty("java.version")).append('\n');
    sb.append("\nState\n");
    for (Map.Entry<String, Object> e : snapshot().entrySet()) {
      sb.append("  ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
    }
    sb.append("\nLog (oldest first)\n");
    List<I2pEventLog.Entry> lines = log.since(0, Math.max(1, logLines));
    if (lines.isEmpty()) {
      sb.append("  (no lines yet)\n");
    }
    for (I2pEventLog.Entry e : lines) {
      sb.append(e.format()).append('\n');
    }
    return sb.toString();
  }

  /**
   * Starts watching (probing and following the router log) until {@link #unwatch()} is called as
   * many times; the console window and the MCP tools use it.
   */
  public synchronized void watch() {
    watchers++;
    if (timer != null) {
      return;
    }
    tail = new I2pRouterLogTail(new File(CommonUtils.getUserSettingsDir(), "i2p"));
    tail.poll(); // from now on
    timer =
        Executors.newSingleThreadScheduledExecutor(
            r -> {
              Thread t = new Thread(r, "I2pDiagnostics");
              t.setDaemon(true);
              return t;
            });
    timer.scheduleWithFixedDelay(this::tick, 0, PERIOD_SECONDS, TimeUnit.SECONDS);
  }

  /**
   * Starts watching for the rest of the run, once: for the MCP tools, whose client asked for it and
   * never says when it is done.
   */
  public synchronized void watchForRestOfRun() {
    if (!watchingForRestOfRun) {
      watchingForRestOfRun = true;
      watch();
    }
  }

  /** Ends one {@link #watch()}; the last one stops the background check. */
  public synchronized void unwatch() {
    if (watchers > 0) {
      watchers--;
    }
    if (watchers == 0 && timer != null) {
      timer.shutdownNow();
      timer = null;
      tail = null;
    }
  }

  private void tick() {
    try {
      I2pRouterLogTail t;
      synchronized (this) {
        t = tail;
      }
      if (t != null) {
        for (String line : t.poll()) {
          log.log(I2pEventLog.Source.BUILT_IN, I2pRouterLogTail.levelOf(line), line);
        }
      }
      probeNow();
    } catch (RuntimeException e) {
      log.warn(I2pEventLog.Source.ENGINE, "I2P check failed: " + e);
    }
  }
}
