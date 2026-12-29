/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.bittorrent.PaymentOptions;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Only the addresses of web pages may be opened when a stranger wrote them. */
class UrlUtilsWebAddressTest {
  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://example.org",
        "HTTPS://Example.org/a?b=c#d",
        "https://my_host.example.org:8080/x|y",
        "http://[::1]/",
        "https://例え.jp/支払い"
      })
  void webPages(String address) {
    assertTrue(UrlUtils.isWebAddress(address));
    assertTrue(new PaymentOptions(null, address).hasPaypalPage());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        " ",
        "file:///C:/Windows/notepad.exe",
        "file://host/share/a.exe",
        "smb://host/share",
        "\\\\host\\share",
        "calc.exe",
        "ms-settings:",
        "javascript:alert(1)//http://example.org",
        "intent://example.org#Intent;scheme=http;end",
        "http:",
        "http://",
        "http:///path",
        "http://?a",
        "http:/example.org",
        "https:\\\\host\\share",
        "https://\\host",
        "https://example.org/a b",
        "httpsx://example.org"
      })
  void anythingElse(String address) {
    assertFalse(UrlUtils.isWebAddress(address));
    assertFalse(new PaymentOptions(null, address).hasPaypalPage());
  }

  @Test
  void magnetsAreAddressesToOpenButNotWebPages() {
    assertTrue(UrlUtils.isWebOrMagnetAddress("Magnet:?xt=urn:btih:x"));
    assertTrue(UrlUtils.isWebOrMagnetAddress("https://example.org"));
    assertFalse(UrlUtils.isWebAddress("magnet:?xt=urn:btih:x"));
    assertFalse(UrlUtils.isWebOrMagnetAddress("file:///magnet:?xt=urn:btih:x"));
    assertFalse(UrlUtils.isWebOrMagnetAddress(null));
  }

  @Test
  void spacesAroundThePaypalAddressAreDropped() {
    PaymentOptions typed = new PaymentOptions(null, " https://paypal.me/x\n");
    assertEquals("https://paypal.me/x", typed.paypalUrl);
    Map<String, Object> torrent =
        Map.of("paymentOptions", Map.of("paypalUrl", "https://paypal.me/x "));
    assertTrue(new PaymentOptions(torrent).hasPaypalPage());
  }

  @Test
  void nothing() {
    assertFalse(UrlUtils.isWebAddress(" https://example.org"));
    assertFalse(UrlUtils.isWebAddress("https://example.org\n"));
    assertFalse(UrlUtils.isWebAddress(null));
    assertFalse(new PaymentOptions().hasPaypalPage());
  }
}
