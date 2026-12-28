/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import static com.frostwire.ipfs.IpfsCidTest.V0;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(60)
class IpfsGatewayTest {
  private static final IpfsUrl FILE =
      IpfsUrl.parse("https://gateway.example/ipfs/" + V0 + "/a%20b.iso?filename=x");
  private static final long SIZE = 5_000_000_000L;

  private static boolean answers(String answer) throws Exception {
    try (FakeNodes.Raw server = FakeNodes.Raw.answering(answer)) {
      return new IpfsGateway(server.address(), 2_000).has(FILE, SIZE);
    }
  }

  @Test
  void aRangedAnswerOfTheRightSizeCounts() throws Exception {
    AtomicReference<String> range = new AtomicReference<>();
    try (FakeNodes.Http server =
        new FakeNodes.Http(
            exchange -> {
              range.set(exchange.getRequestHeaders().getFirst("Range"));
              exchange.getResponseHeaders().set("Content-Range", "bytes 0-0/" + SIZE);
              exchange.sendResponseHeaders(206, 1);
              exchange.getResponseBody().write(7);
            })) {
      assertTrue(new IpfsGateway(server.address()).has(FILE, SIZE));
      assertEquals("bytes=0-0", range.get());
      assertEquals(List.of("GET /ipfs/" + V0 + "/a%20b.iso"), server.requests);
      assertFalse(new IpfsGateway(server.address()).has(FILE, SIZE + 1));
    }
  }

  @Test
  void aServerThatIgnoresRangesCountsWhenItSaysTheSize() throws Exception {
    // The body is never read: the answer ends here although the file is 5 GB
    assertTrue(answers("HTTP/1.1 200 OK\r\nContent-Length: " + SIZE + "\r\n\r\nabc"));
    assertFalse(answers("HTTP/1.1 200 OK\r\nContent-Length: 612\r\n\r\n<html>"));
    assertFalse(answers("HTTP/1.1 200 OK\r\n\r\n<html>"));
    assertFalse(answers("HTTP/1.1 200 OK\r\nContent-Length: many\r\n\r\n"));
  }

  @Test
  void everyOtherAnswerDoesNot() throws Exception {
    String size = "Content-Length: " + SIZE + "\r\nContent-Range: bytes 0-0/" + SIZE + "\r\n\r\n";
    for (String status : new String[] {"404 Not Found", "500 Oops", "504 Timeout", "204 Empty"}) {
      assertFalse(answers("HTTP/1.1 " + status + "\r\n" + size), status);
    }
    assertFalse(answers("HTTP/1.1 206 Partial Content\r\n\r\n"));
    assertFalse(answers("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-0/*\r\n\r\n"));
    assertFalse(answers("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 5-5/9\r\n\r\n"));
    assertFalse(answers("SSH-2.0-OpenSSH_9.9\r\n"));
    assertFalse(answers("HTTP/1.1 abc\r\n\r\n"));
    assertFalse(answers("HTTP/1.1 200 OK\r\nContent-Le"));
    assertFalse(answers(""));
    assertFalse(answers("HTTP/1.1 200 OK\r\n" + "A: b\r\n".repeat(200) + size));
    assertFalse(answers("HTTP/1.1 200 OK\r\nA: " + "b".repeat(100_000) + "\r\n" + size));
  }

  @Test
  void aRedirectIsNotFollowed() throws Exception {
    try (FakeNodes.Http elsewhere =
            new FakeNodes.Http(
                exchange -> {
                  exchange.getResponseHeaders().set("Content-Range", "bytes 0-0/" + SIZE);
                  exchange.sendResponseHeaders(206, 1);
                });
        FakeNodes.Http server =
            new FakeNodes.Http(
                exchange -> {
                  exchange.getResponseHeaders().set("Location", elsewhere.address() + "/x");
                  exchange.sendResponseHeaders(302, -1);
                })) {
      assertFalse(new IpfsGateway(server.address()).has(FILE, SIZE));
      assertEquals(List.of(), elsewhere.requests);
    }
  }

  @Test
  void aServerThatNeverEndsItsAnswerTimesOut() throws Exception {
    try (FakeNodes.Raw silent = new FakeNodes.Raw(socket -> Thread.sleep(60_000));
        FakeNodes.Raw dripping =
            new FakeNodes.Raw(
                socket -> {
                  for (int i = 0; i < 600; i++) {
                    socket.getOutputStream().write('H');
                    Thread.sleep(100);
                  }
                })) {
      long start = System.nanoTime();
      assertFalse(new IpfsGateway(silent.address(), 500).has(FILE, SIZE));
      assertFalse(new IpfsGateway(dripping.address(), 500).has(FILE, SIZE));
      assertTrue(System.nanoTime() - start < 20_000_000_000L);
    }
  }

  @Test
  void nobodyListeningIsNoGateway() throws Exception {
    assertFalse(new IpfsGateway(FakeNodes.refused()).has(FILE, SIZE));
  }

  @Test
  void anHttpsAddressIsNeverAskedInTheClear() throws Exception {
    AtomicReference<Integer> first = new AtomicReference<>();
    try (FakeNodes.Raw server =
        new FakeNodes.Raw(
            socket -> {
              first.set(socket.getInputStream().read());
              socket.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".getBytes());
            })) {
      IpfsAddress https = IpfsAddress.parse("https://127.0.0.1:" + server.address().port());
      assertFalse(new IpfsGateway(https, 2_000).has(FILE, SIZE));
      assertEquals(22, first.get(), "a TLS handshake record");
    }
  }
}
