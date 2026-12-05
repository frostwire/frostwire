/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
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

package com.frostwire.bittorrent;

import java.io.File;
import java.util.function.Supplier;

/**
 * Mutable bag of start-up settings that the host application (desktop {@code Initializer}, Android
 * {@code MainApplication}) fills in before handing it to {@link BTEngine}. The engine reads these
 * values when it builds the libtorrent session settings; later changes to most fields have no
 * effect on a running session.
 *
 * @author gubatron
 * @author aldenml
 */
public final class BTContext {
  /**
   * Application version as {@code {major, minor, patch, build}}. The engine uses it to build the
   * BitTorrent peer fingerprint ({@code FW} plus the first three numbers and {@code build % 10})
   * and the {@code FrostWire/major.minor.patch libtorrent/x} user agent.
   */
  public final int[] version = {0, 0, 0, 0};

  /**
   * Directory where the engine keeps its private state: {@code settings.dat}, the per-torrent
   * {@code .torrent} and {@code .resume} files and the torrent network policy file.
   */
  public File homeDir;

  /** Directory in which the engine writes torrent files, as {@code <name>.torrent}. */
  public File torrentsDir;

  /**
   * Default folder where downloaded data is saved when a download does not specify its own save
   * directory. {@link BTEngine#moveStorage(java.io.File)} updates it.
   */
  public File dataDir;

  /**
   * libtorrent {@code listen_interfaces} value, a comma separated list of {@code address:port}
   * entries (for example {@code 0.0.0.0:6881}) that the session binds to.
   */
  public String interfaces;

  /**
   * Number of consecutive ports libtorrent tries when the listen port is already bound ({@code
   * max_retry_port_bind}).
   */
  public int retries;

  /**
   * When {@code true} the engine applies a low-memory profile: smaller disk queue and send buffer,
   * 4 active downloads and seeds, a peer list of 200 entries and a 200 connection limit. Intended
   * for memory constrained devices such as Android.
   */
  public boolean optimizeMemory;

  /** Indicates if the engine starts with the DHT enable. */
  public boolean enableDht = true;

  /** I2P Configuration */
  public boolean i2pEnabled = false;

  /**
   * Host of the I2P router's SAM bridge that libtorrent connects to. Only used when I2P is enabled.
   */
  public String i2pHostname = "127.0.0.1";

  /**
   * TCP port of the I2P router's SAM bridge (the default {@code 7656} is the SAM standard port).
   */
  public int i2pPort = 7656;

  /**
   * Whether peers reached over I2P may be mixed with clearnet peers in the same swarm. Only used
   * when I2P is enabled; the engine may override it when applying the I2P settings.
   */
  public boolean i2pAllowMixed = false;

  /**
   * The network mode a torrent or magnet gets when it is added without a choice of its own, asked
   * at every add so a change in the options applies to the next torrent (never to the ones already
   * added). Never null; a null answer counts as {@link TorrentNetworkMode#DEFAULT}.
   */
  public Supplier<TorrentNetworkMode> newTorrentNetworkMode = () -> TorrentNetworkMode.DEFAULT;

  /** Number of inbound I2P tunnels the SAM session requests. */
  public int i2pInboundQuantity = 3;

  /** Number of outbound I2P tunnels the SAM session requests. */
  public int i2pOutboundQuantity = 3;

  /** Number of hops of each inbound I2P tunnel. */
  public int i2pInboundLength = 3;

  /** Number of hops of each outbound I2P tunnel. */
  public int i2pOutboundLength = 3;

  /**
   * Gateway address to use for NAT-PMP / PCP port mapping. An empty string (the default) lets
   * libtorrent auto-detect it.
   */
  public String natpmpGateway = "";

  /** Requested NAT-PMP / PCP mapping lifetime in seconds (default 3600). */
  public int natpmpLeaseDuration = 3600;

  /** Whether libtorrent accepts more than one connection from the same peer ID. */
  public boolean allowMultipleConnectionsPerPid = false;
}
