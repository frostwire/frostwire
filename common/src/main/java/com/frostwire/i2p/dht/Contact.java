/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Adapted from I2PSnark DHT by zzz (GPLv2, NodeInfo from zzzot, relicensed to GPLv2).
 *     I2PSnark Copyright (C) 2003 Mark J. Wielaard. GPLv2 or any later version
 *     per I2P LICENSE.txt. FrostWire modifications by Angel Leon.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p.dht;

import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Arrays;

/** I2PSnark NodeInfo. Keys are read-only buffers so equality and hashing use the bytes. */
final class Contact {
  static final int SIZE = 54;
  final byte[] id;
  final ByteBuffer hash;
  final int port;

  Contact(byte[] id, byte[] hash, int port) {
    this.id = Krpc.bytes(id, 20).clone();
    this.hash = key(Krpc.bytes(hash, 32));
    this.port = port;
    byte[] expected = prefix(hash, port);
    for (int i = 0; i < 6; i++) {
      if (id[i] != expected[i]) throw new IllegalArgumentException("Invalid I2P node ID");
    }
  }

  static Contact local(byte[] hash, int port, SecureRandom random) {
    byte[] id = new byte[20];
    random.nextBytes(id);
    System.arraycopy(prefix(Krpc.bytes(hash, 32), port), 0, id, 0, 6);
    return new Contact(id, hash, port);
  }

  private static byte[] prefix(byte[] hash, int port) {
    if (port < 1 || port > 65534) throw new IllegalArgumentException("Invalid query port");
    byte[] prefix = Arrays.copyOf(hash, 6);
    prefix[4] ^= (byte) (port >>> 8);
    prefix[5] ^= (byte) port;
    return prefix;
  }

  static ByteBuffer key(byte[] data) {
    return ByteBuffer.wrap(data.clone()).asReadOnlyBuffer();
  }

  byte[] destination() {
    byte[] result = new byte[32];
    hash.duplicate().get(result);
    return result;
  }

  void write(ByteBuffer out) {
    out.put(id).put(hash.duplicate()).putShort((short) port);
  }

  static Contact read(ByteBuffer in) {
    if (in.remaining() < SIZE) throw new IllegalArgumentException("Short contact");
    byte[] id = new byte[20];
    byte[] hash = new byte[32];
    in.get(id).get(hash);
    return new Contact(id, hash, in.getShort() & 0xffff);
  }

  int compareDistance(Contact other, byte[] target) {
    for (int i = 0; i < 20; i++) {
      int diff = ((id[i] ^ target[i]) & 255) - ((other.id[i] ^ target[i]) & 255);
      if (diff != 0) return diff;
    }
    return 0;
  }
}
