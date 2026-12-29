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

package com.frostwire.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class UrlUtilsTest {
  @Test
  void encodesUtf8AndDistinguishesSpacesFromPlusSigns() {
    assertEquals("C%2B%2B%20%20Caf%C3%A9", UrlUtils.encode("C++  Café"));
    assertEquals("a%26b%3Dc", UrlUtils.encode("a&b=c"));
    assertEquals("", UrlUtils.encode(""));
    assertEquals("", UrlUtils.encode(null));
  }

  @Test
  void magnetEncodesOnlyTheDisplayName() {
    String hash = "1234567890abcdef1234567890abcdef12345678";
    String trackers = "tr=udp://tracker.example.com:80&tr=udp://tracker.example.org:80";
    assertEquals(
        "magnet:?xt=urn:btih:"
            + hash
            + "&dn=C%2B%2B%20%282024%29%20%5B1080p%5D%20%26%20More.mkv&"
            + trackers,
        UrlUtils.buildMagnetUrl(hash, "C++ (2024) [1080p] & More.mkv", trackers));
  }
}
