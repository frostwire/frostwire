/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import static com.frostwire.ipfs.IpfsCidTest.V0;
import static com.frostwire.ipfs.IpfsCidTest.V1_BASE32;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class IpfsUrlTest {
  private static final IpfsAddress LOCAL = IpfsAddress.parse("http://127.0.0.1:8080");

  private static String local(String url) {
    IpfsUrl parsed = IpfsUrl.parse(url);
    return parsed == null ? null : parsed.at(LOCAL);
  }

  @Test
  void theThreeFormsBecomeTheLocalGatewaysPathForm() {
    String base = "http://127.0.0.1:8080/ipfs/";
    assertEquals(base + V0, local("https://gateway.example/ipfs/" + V0));
    assertEquals(base + V0 + "/", local("https://gateway.example/ipfs/" + V0 + "/"));
    assertEquals(
        base + V0 + "/a%20b/c.iso", local("http://gateway.example:81/ipfs/" + V0 + "/a%20b/c.iso"));
    assertEquals(base + V1_BASE32, local("https://" + V1_BASE32 + ".ipfs.dweb.example"));
    assertEquals(base + V1_BASE32 + "/x/", local("https://" + V1_BASE32 + ".IPFS.dweb.example/x/"));
    assertEquals(base + V0 + "/dir/f", local("ipfs://" + V0 + "/dir/f"));
    assertEquals(base + V1_BASE32, local("IPFS://" + V1_BASE32));
    assertTrue(IpfsUrl.parse("ipfs://" + V0).isNative());
    assertFalse(IpfsUrl.parse("https://gateway.example/ipfs/" + V0).isNative());
  }

  @Test
  void aQueryThatOnlyNamesTheFileIsDropped() {
    // libtorrent's SSRF mitigation refuses a local web seed with a query
    String bare = "http://127.0.0.1:8080/ipfs/" + V0;
    assertEquals(bare, local("https://g.example/ipfs/" + V0 + "?filename=a%20b.iso&download=true"));
    assertEquals(bare, local("https://g.example/ipfs/" + V0 + "#part"));
    assertNull(local("https://g.example/ipfs/" + V0 + "?format=car"));
    assertNull(local("https://g.example/ipfs/" + V0 + "?"));
  }

  @Test
  void otherUrlsAreNotIpfs() {
    for (String url :
        new String[] {
          null,
          "",
          "not a url",
          "https://mirror.example/file.iso",
          "https://mirror.example/ipfs/",
          "https://mirror.example/ipfs/readme.html",
          "https://mirror.example/files/ipfs/" + V0,
          "https://notacid.ipfs.example/file",
          "https://ipfs.example/file",
          "https://localhost/ipns/" + V0,
          "ftp://mirror.example/ipfs/" + V0,
          "https://user@mirror.example/ipfs/" + V0,
          "ipfs:" + V0,
          "ipfs:///" + V0,
          "mailto:a@b.example",
          "https://mirror.example/ipfs/" + V0 + "/" + "a".repeat(5000)
        }) {
      assertNull(IpfsUrl.parse(url), url);
    }
  }

  @Test
  void aPathCannotLeaveTheContent() {
    // It would ask whatever listens on the user's computer for a path the torrent's author chose
    for (String path :
        new String[] {
          "/../../api/v0/shutdown",
          "/a/%2e%2e/%2E%2E/%2e%2e/admin",
          "/./x",
          "/a%2f..%2fb",
          "/a%5cb",
          "/a%0d%0aHost:%20x",
          "/a%00"
        }) {
      assertNull(IpfsUrl.parse("https://g.example/ipfs/" + V0 + path), path);
      assertNull(IpfsUrl.parse("ipfs://" + V0 + path), path);
    }
    assertNull(IpfsUrl.parse("https://g.example/ipfs/" + V0 + "/a\r\nHost: x"));
    assertNull(IpfsUrl.parse("https://g.example/ipfs/" + V0).resolve("a/../../x"));
  }

  @Test
  void namesOutsideAsciiAreEscaped() {
    assertEquals(
        "http://127.0.0.1:8080/ipfs/" + V0 + "/%C3%B1.txt",
        local("https://g.example/ipfs/" + V0 + "/\u00f1.txt"));
    assertEquals(
        "http://127.0.0.1:8080/ipfs/" + V0 + "/a%20%C3%B1/b%23.txt",
        IpfsUrl.parse("ipfs://" + V0).resolve("a \u00f1/b#.txt").at(LOCAL));
    assertEquals(
        "http://127.0.0.1:8080/ipfs/" + V0 + "/b",
        IpfsUrl.parse("ipfs://" + V0 + "/").resolve("b").at(LOCAL));
  }

  @Test
  void theLengthLimitIsOnWhatIsSent() {
    String url = "https://g.example/ipfs/" + V0 + "/";
    assertEquals(
        url.length() + 4095,
        IpfsUrl.parse(url + "a".repeat(4095))
            .at(IpfsAddress.parse("https://g.example"))
            .replace(":443", "")
            .length());
    assertNull(IpfsUrl.parse(url + "a".repeat(4096)));
    assertNull(IpfsUrl.parse(url + "\u00f1".repeat(1000)), "6000 characters once escaped");
  }

  @Test
  void theSameContentIsEqualWhateverTheGateway() {
    IpfsUrl a = IpfsUrl.parse("https://one.example/ipfs/" + V1_BASE32 + "/x");
    IpfsUrl b = IpfsUrl.parse("https://" + V1_BASE32 + ".ipfs.two.example/x/");
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
    assertEquals("ipfs://" + V1_BASE32 + "/x", a.toString());
    assertNotEquals(a, IpfsUrl.parse("ipfs://" + V1_BASE32 + "/y"));
    assertNotEquals(a, (Object) "x");
  }
}
