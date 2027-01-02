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

import com.frostwire.android.core.IceBridgeNative;
import com.frostwire.search.relay.icebridge.IceBridgeConfig;
import com.frostwire.util.Hex;
import java.io.IOException;
import java.security.SecureRandom;

/** Owns one native relay from successful start until shutdown. */
final class RustRelay implements LocalRelay {
  private final long handle;
  private final String token;
  private final int udp;
  private final int control;

  RustRelay(IceBridgeConfig config) throws IOException {
    byte[] random = new byte[32];
    new SecureRandom().nextBytes(random);
    token = Hex.encode(random);
    int role =
        switch (config.role()) {
          case CLIENT -> 0;
          case FORWARDER -> 1;
          case BOTH -> 2;
        };
    handle =
        IceBridgeNative.start(
            config.identityFile().getAbsolutePath(),
            role,
            config.host(),
            config.rudpPort(),
            config.controlHttpPort(),
            token,
            false);
    // Settings can still hold a reference while another thread closes the handle.
    try {
      udp = IceBridgeNative.udpPort(handle);
      control = IceBridgeNative.controlPort(handle);
    } catch (Throwable failure) {
      IceBridgeNative.stop(handle);
      throw failure;
    }
  }

  @Override
  public String implementation() {
    return "Rust";
  }

  @Override
  public int rudpPort() {
    return udp;
  }

  @Override
  public int controlPort() {
    return control;
  }

  @Override
  public String authToken() {
    return token;
  }

  @Override
  public int sessionCount() {
    return IceBridgeNative.sessionCount(handle);
  }

  @Override
  public void close() {
    IceBridgeNative.stop(handle);
  }
}
