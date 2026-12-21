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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.util.http.HttpClient;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The mirror probe must rank a mirror that cannot be reached behind one that answers: a refused
 * connection or a TLS failure ends in milliseconds, which used to look like the fastest mirror.
 */
class UrlUtilsMirrorProbeTest {

  /** A client whose HEAD fails at once for the hosts in {@code failing} and answers 200 later. */
  private static HttpClient client(Map<String, Long> answerDelays, String... failing) {
    java.util.Set<String> broken = java.util.Set.of(failing);
    return (HttpClient)
        Proxy.newProxyInstance(
            HttpClient.class.getClassLoader(),
            new Class<?>[] {HttpClient.class},
            (proxy, method, args) -> {
              if (!method.getName().equals("head")) {
                throw new UnsupportedOperationException(method.getName());
              }
              String host = java.net.URI.create((String) args[0]).getHost();
              if (broken.contains(host)) {
                throw new IOException("TLS handshake failed: " + host);
              }
              Thread.sleep(answerDelays.getOrDefault(host, 0L));
              return 200;
            });
  }

  @Test
  void aMirrorThatFailsAtOnceIsNotTheFastest() {
    HttpClient http = client(Map.of("works.example", 150L), "broken.example");

    assertEquals(
        "works.example",
        UrlUtils.getFastestMirrorDomain(
            http, new String[] {"broken.example", "works.example"}, 3000, 2));
  }

  @Test
  void noMirrorIsPickedWhenNoneAnswers() {
    HttpClient http = client(Map.of(), "a.example", "b.example");

    assertNull(
        UrlUtils.getFastestMirrorDomain(http, new String[] {"a.example", "b.example"}, 3000, 2));
  }

  @Test
  void aFailedProbeCountsAsSlowerThanTheLongestWait() {
    HttpClient http = client(Map.of(), "broken.example");

    assertTrue(UrlUtils.testHeadRequestDurationInMs(http, "broken.example", 3000) > 3000);
  }
}
