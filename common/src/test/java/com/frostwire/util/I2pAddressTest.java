/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** The b32 address of an I2P destination hash, checked against RFC 4648 and Python's base64. */
class I2pAddressTest {

  @Test
  void base32MatchesTheRfc4648VectorsInLowercaseWithoutPadding() {
    String[][] vectors = {
      {"", ""},
      {"f", "my"},
      {"fo", "mzxq"},
      {"foo", "mzxw6"},
      {"foob", "mzxw6yq"},
      {"fooba", "mzxw6ytb"},
      {"foobar", "mzxw6ytboi"}
    };
    for (String[] v : vectors) {
      assertEquals(v[1], I2pAddress.base32(v[0].getBytes(StandardCharsets.US_ASCII)), v[0]);
    }
  }

  @Test
  void aHashBecomesFiftyTwoCharactersAndTheB32Suffix() {
    byte[] hash = new byte[32];
    for (int i = 0; i < 32; i++) {
      hash[i] = (byte) i;
    }
    assertEquals(
        "aaaqeayeaudaocajbifqydiob4ibceqtcqkrmfyydenbwha5dypq.b32.i2p",
        I2pAddress.fromDestinationHash(hash));

    byte[] ones = new byte[32];
    java.util.Arrays.fill(ones, (byte) 0xFF);
    String address = I2pAddress.fromDestinationHash(ones);
    assertEquals("777777777777777777777777777777777777777777777777777q.b32.i2p", address);
    assertEquals(52 + ".b32.i2p".length(), address.length());
  }

  @Test
  void noAddressForAnAllZeroMissingOrWrongSizedHash() {
    assertNull(
        I2pAddress.fromDestinationHash(new byte[32]),
        "libtorrent answers zeros for a non-I2P peer");
    assertNull(I2pAddress.fromDestinationHash(null));
    assertNull(I2pAddress.fromDestinationHash(new byte[0]));
    assertNull(I2pAddress.fromDestinationHash(new byte[31]));
    assertNull(I2pAddress.fromDestinationHash(new byte[33]));
  }

  @Test
  void anAddressUsesOnlyTheBase32AlphabetInLowercase() {
    byte[] hash = new byte[32];
    new java.util.Random(7).nextBytes(hash);
    hash[0] = 1;
    String address = I2pAddress.fromDestinationHash(hash);
    assertTrue(address.matches("[a-z2-7]{52}\\.b32\\.i2p"), address);
  }
}
