/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Locale;

/**
 * Checks IPFS content identifiers (CIDs): version 0 ({@code Qm...}, a base58 SHA2-256 multihash)
 * and version 1 in the bases gateways and nodes write (base16, base32, base36 and base58btc). The
 * whole identifier is decoded, so a string that only looks like a CID is refused.
 */
public final class IpfsCid {
  /** Longer than any CID in use (a 64 byte digest in base16 is 137 characters). */
  private static final int MAX_LENGTH = 200;

  private static final int MAX_DIGEST_LENGTH = 128;
  private static final int V0_LENGTH = 46;
  private static final int V0_BYTES = 34;
  private static final int SHA2_256 = 0x12;

  private static final String BASE58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
  private static final String BASE36 = "0123456789abcdefghijklmnopqrstuvwxyz";
  private static final String BASE32 = "abcdefghijklmnopqrstuvwxyz234567";
  private static final String BASE16 = "0123456789abcdef";

  private IpfsCid() {}

  /**
   * Returns whether {@code cid} is a complete, well-formed CID.
   *
   * @param cid the text to check, may be null
   */
  public static boolean isValid(String cid) {
    if (cid == null || cid.length() < 2 || cid.length() > MAX_LENGTH) {
      return false;
    }
    if (cid.startsWith("Qm") && cid.length() == V0_LENGTH) {
      byte[] hash = positional(cid, BASE58);
      return hash != null && hash.length == V0_BYTES && hash[0] == SHA2_256 && hash[1] == 32;
    }
    byte[] bytes = decodeMultibase(cid.charAt(0), cid.substring(1));
    return bytes != null && isVersion1(bytes);
  }

  private static byte[] decodeMultibase(char base, String digits) {
    switch (base) {
      case 'f':
        return bits(digits, BASE16, 4);
      case 'F':
        return isUpper(digits) ? bits(lower(digits), BASE16, 4) : null;
      case 'b':
        return bits(digits, BASE32, 5);
      case 'B':
        return isUpper(digits) ? bits(lower(digits), BASE32, 5) : null;
      case 'k':
        return positional(digits, BASE36);
      case 'K':
        return isUpper(digits) ? positional(lower(digits), BASE36) : null;
      case 'z':
        return positional(digits, BASE58);
      default:
        return null;
    }
  }

  private static boolean isUpper(String s) {
    return s.equals(s.toUpperCase(Locale.ROOT));
  }

  private static String lower(String s) {
    return s.toLowerCase(Locale.ROOT);
  }

  /** version, codec, hash function, digest length (all varints), and exactly that many bytes. */
  private static boolean isVersion1(byte[] bytes) {
    int[] at = {0};
    if (varint(bytes, at) != 1 || varint(bytes, at) < 0 || varint(bytes, at) < 0) {
      return false;
    }
    long digestLength = varint(bytes, at);
    return digestLength > 0
        && digestLength <= MAX_DIGEST_LENGTH
        && bytes.length - at[0] == digestLength;
  }

  /** The unsigned varint at {@code at[0]}, which moves past it; -1 when it is cut or too long. */
  private static long varint(byte[] bytes, int[] at) {
    long value = 0;
    for (int shift = 0; shift < 63 && at[0] < bytes.length; shift += 7) {
      byte b = bytes[at[0]++];
      value |= (long) (b & 0x7f) << shift;
      if (b >= 0) {
        return value;
      }
    }
    return -1;
  }

  /** Decodes a base whose digits are whole bits, without padding; the spare bits must be zero. */
  private static byte[] bits(String digits, String alphabet, int bitsPerDigit) {
    byte[] out = new byte[digits.length() * bitsPerDigit / 8];
    int buffer = 0;
    int available = 0;
    int n = 0;
    for (int i = 0; i < digits.length(); i++) {
      int digit = alphabet.indexOf(digits.charAt(i));
      if (digit < 0) {
        return null;
      }
      buffer = (buffer << bitsPerDigit) | digit;
      available += bitsPerDigit;
      if (available >= 8) {
        available -= 8;
        out[n++] = (byte) (buffer >> available);
        buffer &= (1 << available) - 1;
      }
    }
    return available < bitsPerDigit && buffer == 0 ? out : null;
  }

  /** Decodes a positional base, where each leading zero digit is a leading zero byte. */
  private static byte[] positional(String digits, String alphabet) {
    BigInteger value = BigInteger.ZERO;
    BigInteger base = BigInteger.valueOf(alphabet.length());
    int zeros = 0;
    for (int i = 0; i < digits.length(); i++) {
      int digit = alphabet.indexOf(digits.charAt(i));
      if (digit < 0) {
        return null;
      }
      if (digit == 0 && zeros == i) {
        zeros++;
      }
      value = value.multiply(base).add(BigInteger.valueOf(digit));
    }
    byte[] magnitude = value.signum() == 0 ? new byte[0] : value.toByteArray();
    int sign = magnitude.length > 0 && magnitude[0] == 0 ? 1 : 0;
    byte[] significant = Arrays.copyOfRange(magnitude, sign, magnitude.length);
    byte[] out = new byte[zeros + significant.length];
    System.arraycopy(significant, 0, out, zeros, significant.length);
    return out;
  }
}
