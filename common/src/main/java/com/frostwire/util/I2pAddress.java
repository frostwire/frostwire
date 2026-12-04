/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

/**
 * The text of an I2P destination's address: the "b32" form, {@code <52 lowercase base32
 * characters>.b32.i2p}. It is the base32 (RFC 4648, no padding) of the SHA-256 hash of the
 * destination, which is what libtorrent keeps for an I2P peer ({@code
 * peer_info.i2p_destination()}).
 *
 * <pre>{@code
 * // peer_info is the SWIG peer_info of a peer whose flags contain peer_info.i2p_socket
 * byte[] hash = Vectors.byte_vector2bytes(peer_info.get_i2p_destination().to_bytes()); // 32 bytes
 * String address = I2pAddress.fromDestinationHash(hash); // "<52 characters>.b32.i2p"
 * }</pre>
 */
public final class I2pAddress {

  /** The length of a SHA-256 hash, which is what an address is made of. */
  public static final int HASH_LENGTH = 32;

  private static final char[] ALPHABET = "abcdefghijklmnopqrstuvwxyz234567".toCharArray();

  private I2pAddress() {}

  /**
   * The b32 address of the destination with this SHA-256 hash.
   *
   * @param hash the 32 bytes of the destination hash
   * @return {@code <base32>.b32.i2p}, or {@code null} when {@code hash} is missing, is not 32 bytes
   *     or is all zeros (libtorrent answers zeros for a peer that is not on I2P)
   */
  public static String fromDestinationHash(byte[] hash) {
    if (hash == null || hash.length != HASH_LENGTH || isAllZeros(hash)) {
      return null;
    }
    return base32(hash) + ".b32.i2p";
  }

  /** RFC 4648 base32 in lowercase, without padding. */
  static String base32(byte[] data) {
    StringBuilder sb = new StringBuilder((data.length * 8 + 4) / 5);
    int buffer = 0;
    int bits = 0;
    for (byte b : data) {
      buffer = (buffer << 8) | (b & 0xFF);
      bits += 8;
      while (bits >= 5) {
        sb.append(ALPHABET[(buffer >> (bits - 5)) & 31]);
        bits -= 5;
      }
      buffer &= (1 << bits) - 1;
    }
    if (bits > 0) {
      sb.append(ALPHABET[(buffer << (5 - bits)) & 31]);
    }
    return sb.toString();
  }

  private static boolean isAllZeros(byte[] data) {
    for (byte b : data) {
      if (b != 0) {
        return false;
      }
    }
    return true;
  }
}
