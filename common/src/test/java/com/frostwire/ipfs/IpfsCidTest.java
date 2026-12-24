/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class IpfsCidTest {
  /** The multiformats specification's own examples of one CID in several bases. */
  static final String V0 = "QmdfTbBqBPQ7VNxZEYEj14VmRuZBkqFbiwReogJgS1zR1n";

  static final String V1_BASE32 = "bafybeigdyrzt5sfp7udm7hu76uh7y26nf3efuylqabf3oclgtqy55fbzdi";
  static final String V1_BASE58 = "zdj7WWeQ43G6JJvLWQWZpyHuAMq6uYWRjkBXFad11vE2LHhQ7";
  static final String V1_BASE36 = "k2jmtxseiq9kvn7vcwpdxk1p9jyv9b8ey8nnzoicunyl3mn0hrkrsrlj";
  static final String V1_BASE16 =
      "f01701220c3c4733ec8affd06cf9e9ff50ffc6bcd2ec85a6170004bb709669c31de94391a";

  @Test
  void everyUsualFormIsAccepted() {
    for (String cid :
        new String[] {
          V0,
          V1_BASE32,
          V1_BASE58,
          V1_BASE16,
          "B" + V1_BASE32.substring(1).toUpperCase(),
          "F" + V1_BASE16.substring(1).toUpperCase(),
          // raw leaf
          "bafkreigh2akiscaildcqabsyg3dfr6chu3fgpregiymsck7e7aqa4s52zy"
        }) {
      assertTrue(IpfsCid.isValid(cid), cid);
    }
  }

  @Test
  void base36IsDecodedToo() {
    String base36 = "k" + new java.math.BigInteger(V1_BASE16.substring(1), 16).toString(36);
    assertTrue(IpfsCid.isValid(base36));
    assertTrue(IpfsCid.isValid(base36.toUpperCase()));
    assertFalse(IpfsCid.isValid(base36.substring(0, base36.length() - 1)));
  }

  @Test
  void whatOnlyLooksLikeACidIsRefused() {
    for (String text :
        new String[] {
          null,
          "",
          "b",
          "ipfs",
          "Qm",
          V0.substring(0, 45), // cut
          V0 + "1",
          V0.replace('Z', '0'), // not a base58 digit
          V0.replace('Z', 'l'),
          V1_BASE32.substring(0, 58),
          V1_BASE32 + "a",
          "b" + V1_BASE32.substring(1).toUpperCase(), // digits must match the prefix's case
          "B" + V1_BASE32.substring(1),
          "F" + V1_BASE16.substring(1),
          "K2jm",
          "x" + V1_BASE32.substring(1), // a base nobody uses
          "f0170", // no digest
          "f017012", // half a byte
          "f02701220" + "00".repeat(32), // version 2
          "f01701200", // an empty digest
          "f01ffffffffffffffffffff01", // a varint that doesn't end
          "f0170128101" + "00".repeat(89),
          "z1111",
          "b" + "a".repeat(300)
        }) {
      assertFalse(IpfsCid.isValid(text), text);
    }
  }
}
