/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p.dht;

import java.util.function.BooleanSupplier;

/** I2P only. Both kinds of packet carry the sender's query port as their source port. */
interface Datagrams {
  /**
   * Worker only. Recheck permission after destination resolution. Never call back into the node
   * inline.
   */
  void send(
      byte[] destination, int toPort, boolean signed, byte[] payload, BooleanSupplier allowed);

  /** Deliver at most one packet on the node's worker. False means the inbox is empty. */
  boolean poll(Receiver receiver);

  interface Receiver {
    /** Sender is the verified destination hash for signed packets and null for raw packets. */
    void receive(byte[] sender, int fromPort, int toPort, byte[] payload);
  }
}
