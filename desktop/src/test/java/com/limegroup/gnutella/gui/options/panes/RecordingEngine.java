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

package com.limegroup.gnutella.gui.options.panes;

import com.frostwire.jlibtorrent.SettingsPack;
import com.frostwire.jlibtorrent.swig.settings_pack;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * For tests outside this package: records what a settings change tells the engine and the built-in
 * I2P router, and keeps the real ones out of it. Close it to put them back.
 */
public final class RecordingEngine implements AutoCloseable {
  private final PaneSupport.FakeEngine engine = new PaneSupport.FakeEngine();
  private final BooleanSupplier savedRunning = I2PSettings.builtinRunning;
  private final Runnable savedStop = I2PSettings.stopBuiltin;
  private final BooleanSupplier savedStarting = I2PSettings.builtinStarting;
  private final Runnable savedStopFinished = LiveSettings.stopFinished;
  private int builtinStops;
  private int finishedStops;

  /** Whether FrostWire's own I2P router was asked to start and is not up yet. */
  public boolean builtinRouterStarting;

  /** Whether FrostWire's own I2P router carries the torrents. */
  public boolean builtinRouterRunning;

  public RecordingEngine() {
    I2PSettings.builtinRunning = () -> builtinRouterRunning;
    I2PSettings.stopBuiltin = () -> builtinStops++;
    I2PSettings.builtinStarting = () -> builtinRouterStarting;
    LiveSettings.stopFinished = () -> finishedStops++;
  }

  /** How many settings packs the engine was given. */
  public int packs() {
    return engine.applied.size();
  }

  private SettingsPack last() {
    return engine.applied.get(engine.applied.size() - 1);
  }

  public String lastI2pHost() {
    return last().getString(settings_pack.string_types.i2p_hostname.swigValue());
  }

  public int lastI2pPort() {
    return last().getInteger(settings_pack.int_types.i2p_port.swigValue());
  }

  public boolean lastI2pMixed() {
    return last().getBoolean(settings_pack.bool_types.allow_i2p_mixed.swigValue());
  }

  public List<Boolean> dht() {
    return engine.dht;
  }

  public List<Boolean> vpnDropProtection() {
    return engine.vpnDropProtection;
  }

  public int builtinStops() {
    return builtinStops;
  }

  /** How many times the finished transfers were told to stop. */
  public int finishedStops() {
    return finishedStops;
  }

  @Override
  public void close() {
    I2PSettings.builtinStarting = savedStarting;
    LiveSettings.stopFinished = savedStopFinished;
    engine.close();
    I2PSettings.builtinRunning = savedRunning;
    I2PSettings.stopBuiltin = savedStop;
  }
}
