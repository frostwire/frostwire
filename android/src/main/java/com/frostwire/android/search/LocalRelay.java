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

package com.frostwire.android.search;

import com.frostwire.search.relay.icebridge.IceBridgeMetrics;

/** The running IceBridge endpoint owned by this app. */
public interface LocalRelay extends AutoCloseable {
  /** The language it is written in, "Rust" or "Java", for the log and the settings screen. */
  String implementation();

  /** Bound mesh UDP port. */
  int rudpPort();

  /** Bound loopback HTTP port. */
  int controlPort();

  /** Token for authenticated control requests. */
  String authToken();

  /** Connections to other nodes of the mesh, which decide whether a leaf may become a forwarder. */
  int sessionCount();

  /** Local counters for the transport to update, if available. */
  default IceBridgeMetrics metrics() {
    return null;
  }

  /** Releases the relay's listeners. */
  @Override
  void close();
}
