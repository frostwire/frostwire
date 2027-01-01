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

package com.frostwire.android.core;

import java.io.IOException;

/** Fixed JNI entry points for the optional in-process Rust relay. */
public final class IceBridgeNative {
  private IceBridgeNative() {}

  static {
    System.loadLibrary("icebridge_jni");
  }

  /**
   * Starts a relay and returns its handle. Roles are CLIENT (0), FORWARDER (1) and BOTH (2). A zero
   * control port asks the relay to bind a free loopback port.
   */
  public static native long start(
      String identityFile,
      int role,
      String host,
      int udpPort,
      int controlPort,
      String authToken,
      boolean shared)
      throws IOException;

  /** Returns the bound UDP port. */
  public static native int udpPort(long handle);

  /** Returns the bound loopback control port. */
  public static native int controlPort(long handle);

  /** Returns the number of connections to other nodes, or zero for a stopped handle. */
  public static native int sessionCount(long handle);

  /** Waits for both ports to be released. Unknown or stopped handles are harmless. */
  public static native void stop(long handle);

  /** Returns the native relay version. */
  public static native String version();
}
