/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class IpfsAddressTest {

  @Test
  void aPlainAddressIsNormalized() {
    assertEquals("http://127.0.0.1:8080", String.valueOf(IpfsAddress.parse("127.0.0.1:8080")));
    assertEquals(
        "http://127.0.0.1:8080", String.valueOf(IpfsAddress.parse(" http://LOCALHOST:8080/ ")));
    assertEquals("http://nas.lan:80", String.valueOf(IpfsAddress.parse("http://nas.lan")));
    assertEquals("https://nas.lan:443", String.valueOf(IpfsAddress.parse("HTTPS://nas.lan")));
    IpfsAddress six = IpfsAddress.parse("http://[::1]:8080");
    assertEquals("http://[::1]:8080", String.valueOf(six));
    assertEquals("::1", six.connectHost());
    assertNotNull(IpfsAddress.parse(IpfsAddress.DEFAULT_GATEWAY));
    assertNotNull(IpfsAddress.parse(IpfsAddress.DEFAULT_RPC));
  }

  @Test
  void anythingElseIsRefused() {
    for (String text :
        new String[] {
          null,
          "",
          "   ",
          "http://",
          "ftp://127.0.0.1:8080",
          "file:///etc/passwd",
          "ipfs://127.0.0.1",
          "http://user:secret@127.0.0.1:5001",
          "http://127.0.0.1:5001/api/v0",
          "http://127.0.0.1:5001?x=1",
          "http://127.0.0.1:5001#x",
          "http://127.0.0.1:0",
          "http://127.0.0.1:65536",
          "http://127.0.0.1:port",
          "http://a b:80",
          "/ip4/127.0.0.1/tcp/5001"
        }) {
      assertNull(IpfsAddress.parse(text), text);
    }
  }
}
