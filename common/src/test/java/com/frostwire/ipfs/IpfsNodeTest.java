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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The upload to a node's RPC interface, against servers that answer as Kubo does. */
@Timeout(60)
class IpfsNodeTest {
  @TempDir Path dir;

  private IpfsNode.Source source(String path, String content) throws IOException {
    Path file = dir.resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
    return new IpfsNode.Source(path, file.toFile(), Files.size(file));
  }

  private static String added(String name, String cid) {
    return "{\"Name\":\"" + name + "\",\"Hash\":\"" + cid + "\",\"Size\":\"9\"}\n";
  }

  private static void answer(HttpExchange exchange, int status, String body) throws IOException {
    exchange.sendResponseHeaders(status, 0);
    exchange.getResponseBody().write(body.getBytes(StandardCharsets.UTF_8));
  }

  /** {@code answer} as a chunked answer with a trailer, which is how Kubo reports a failure. */
  private static String chunked(String body, String trailer) {
    return "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nTrailer: X-Stream-Error\r\n\r\n"
        + Integer.toHexString(body.length())
        + "\r\n"
        + body
        + "\r\n0\r\n"
        + trailer
        + "\r\n";
  }

  private String failure(FakeNodes.Raw server) throws IOException {
    IpfsNode.Source file = source("a.txt", "hello");
    try (server) {
      return assertThrows(
              IOException.class,
              () -> new IpfsNode(server.address(), 2_000).add(List.of(file), () -> true))
          .getMessage();
    }
  }

  @Test
  void aFileIsStreamedAsMultipartAndPinned() throws Exception {
    AtomicReference<String> body = new AtomicReference<>();
    AtomicReference<String> type = new AtomicReference<>();
    try (FakeNodes.Http server =
        new FakeNodes.Http(
            exchange -> {
              type.set(exchange.getRequestHeaders().getFirst("Content-Type"));
              body.set(
                  new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
              answer(exchange, 200, added("a b.txt", V0));
            })) {
      IpfsNode.Source file = source("a b.txt", "hello");

      assertEquals(V0, new IpfsNode(server.address()).add(List.of(file), () -> true));

      assertEquals(List.of("POST /api/v0/add?pin=true&progress=false"), server.requests);
      String boundary = type.get().substring("multipart/form-data; boundary=".length());
      assertEquals(
          "--"
              + boundary
              + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a%20b.txt\"\r\n"
              + "Content-Type: application/octet-stream\r\n\r\nhello\r\n--"
              + boundary
              + "--\r\n",
          body.get());
    }
  }

  @Test
  void aFolderKeepsItsStructureWithEachFolderOnceBeforeItsFiles() throws Exception {
    AtomicReference<String> body = new AtomicReference<>();
    try (FakeNodes.Http server =
        new FakeNodes.Http(
            exchange -> {
              body.set(
                  new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
              answer(exchange, 200, added("Album/z.txt", V0) + added("Album", V1_BASE32));
            })) {
      // The order of a torrent, where a folder's files need not be together
      List<IpfsNode.Source> sources =
          List.of(
              source("Album/disc 1/b.txt", "b"),
              source("Album/z.txt", "z"),
              source("Album/disc 1/a\u00f1\".txt", "a"),
              source("Album/disc 1 bonus/c.txt", ""));

      assertEquals(V1_BASE32, new IpfsNode(server.address()).add(sources, () -> true));

      List<String> parts = new ArrayList<>();
      for (String line : body.get().split("\r\n")) {
        if (line.startsWith("Content-Disposition")) {
          parts.add(line.substring(line.indexOf("filename=") + 10, line.length() - 1));
        } else if (line.equals("Content-Type: application/x-directory")) {
          parts.add("^folder");
        }
      }
      assertEquals(
          List.of(
              "Album",
              "^folder",
              "Album%2Fdisc%201",
              "^folder",
              "Album%2Fdisc%201%2Fa%C3%B1%22.txt",
              "Album%2Fdisc%201%2Fb.txt",
              "Album%2Fdisc%201%20bonus",
              "^folder",
              "Album%2Fdisc%201%20bonus%2Fc.txt",
              "Album%2Fz.txt"),
          parts);
    }
  }

  @Test
  void aNodeThatAnswersWhileItReadsDoesNotBlockTheUpload() throws Exception {
    // More answer than the sockets can hold: a client that reads it only at the end stops here
    String line = added("x".repeat(1000), V0);
    try (FakeNodes.Raw server =
        new FakeNodes.Raw(
            socket -> {
              OutputStream out = socket.getOutputStream();
              out.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n".getBytes());
              for (int i = 0; i < 20_000; i++) {
                out.write(line.getBytes());
              }
              FakeNodes.Raw.readRequest(socket.getInputStream());
              out.write(added("a.txt", V0).getBytes());
            })) {
      IpfsNode.Source file = source("a.txt", "y".repeat(3_000_000));
      assertEquals(V0, new IpfsNode(server.address(), 20_000).add(List.of(file), () -> true));
    }
  }

  @Test
  void aFailureReportedAfterTheStatusIsAFailure() throws Exception {
    String line = added("a.txt", V0);
    try (FakeNodes.Raw good = FakeNodes.Raw.answering(chunked(line, ""))) {
      assertEquals(
          V0, new IpfsNode(good.address()).add(List.of(source("a.txt", "hello")), () -> true));
    }
    assertTrue(
        failure(FakeNodes.Raw.answering(chunked(line, "X-Stream-Error: disk full\r\n")))
            .contains("disk full"));
    assertTrue(
        failure(
                FakeNodes.Raw.answering(
                    chunked("{\"Message\":\"no space\",\"Code\":0,\"Type\":\"error\"}\n", "")))
            .contains("no space"));
  }

  @Test
  void anAnswerThatDoesNotNameTheCidIsAFailure() throws Exception {
    for (String body :
        new String[] {
          "",
          "\n",
          added("other.txt", V0),
          added("a.txt", "QmNotACid"),
          "{\"Name\":\"a.txt\"}\n",
          "[1]\n",
          "<html>\n"
        }) {
      failure(FakeNodes.Raw.answering(chunked(body, "")));
    }
    String cut = chunked(added("a.txt", V0), "");
    failure(FakeNodes.Raw.answering(cut.substring(0, cut.length() - 6)));
    failure(FakeNodes.Raw.answering(cut.substring(0, cut.length() - 40)));
    failure(FakeNodes.Raw.answering("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\n"));
    failure(FakeNodes.Raw.answering("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n"));
    failure(FakeNodes.Raw.answering("HTTP/1.1 200 OK\r\nContent-Length: 500\r\n\r\n{}"));
    failure(FakeNodes.Raw.answering("no"));
  }

  @Test
  void arefusalIsReportedWithTheNodesReason() throws Exception {
    assertTrue(
        failure(
                FakeNodes.Raw.answering(
                    "HTTP/1.1 403 Forbidden\r\nContent-Length: 9\r\n\r\nForbidden"))
            .contains("403: Forbidden"));
    assertTrue(failure(FakeNodes.Raw.answering("HTTP/1.1 404 Not Found\r\n\r\n")).contains("404"));
  }

  @Test
  void aNodeThatRefusesBeforeTheUploadEndsIsHeard() throws Exception {
    IpfsNode.Source big = source("a.txt", "y".repeat(20_000_000));
    try (FakeNodes.Raw server =
        new FakeNodes.Raw(
            socket -> {
              socket.getInputStream().read();
              socket
                  .getOutputStream()
                  .write("HTTP/1.1 403 Forbidden\r\nContent-Length: 2\r\n\r\nno".getBytes());
              Thread.sleep(2_000); // without reading the rest
            })) {
      IOException e =
          assertThrows(
              IOException.class,
              () -> new IpfsNode(server.address(), 10_000).add(List.of(big), () -> true));
      assertTrue(e.getMessage().contains("403: no"), e.getMessage());
    }
  }

  @Test
  void aNodeThatHangsUpEndsTheUpload() throws Exception {
    IpfsNode.Source big = source("a.txt", "y".repeat(20_000_000));
    try (FakeNodes.Raw server = new FakeNodes.Raw(socket -> socket.getInputStream().read())) {
      assertThrows(
          IOException.class,
          () -> new IpfsNode(server.address(), 10_000).add(List.of(big), () -> true));
    }
  }

  @Test
  void aRedirectIsNotFollowed() throws Exception {
    try (FakeNodes.Http elsewhere = new FakeNodes.Http(exchange -> answer(exchange, 200, ""));
        FakeNodes.Http server =
            new FakeNodes.Http(
                exchange -> {
                  exchange.getRequestBody().readAllBytes();
                  exchange
                      .getResponseHeaders()
                      .set("Location", elsewhere.address() + "/api/v0/add");
                  exchange.sendResponseHeaders(307, -1);
                })) {
      IpfsNode.Source file = source("a.txt", "hello");
      IOException e =
          assertThrows(
              IOException.class,
              () -> new IpfsNode(server.address()).add(List.of(file), () -> true));
      assertTrue(e.getMessage().contains("307"));
      assertEquals(List.of(), elsewhere.requests);
    }
  }

  @Test
  void aNodeThatStopsMovingTimesOutWhetherItReadsOrNot() throws Exception {
    IpfsNode.Source small = source("a.txt", "hello");
    IpfsNode.Source big = source("b.txt", "y".repeat(20_000_000));
    for (IpfsNode.Source file : List.of(small, big)) {
      try (FakeNodes.Raw server = new FakeNodes.Raw(socket -> Thread.sleep(60_000))) {
        assertThrows(
            IOException.class,
            () -> new IpfsNode(server.address(), 700).add(List.of(file), () -> true));
      }
    }
  }

  @Test
  void nobodyListeningFails() throws Exception {
    IpfsNode.Source file = source("a.txt", "hello");
    IpfsNode node = new IpfsNode(FakeNodes.refused());
    assertThrows(IOException.class, () -> node.add(List.of(file), () -> true));
  }

  /** Runs an upload that must fail and returns whether the server saw its body end. */
  private boolean completedFor(IpfsNode.Source source, AtomicInteger reads) throws Exception {
    AtomicBoolean complete = new AtomicBoolean();
    Object done = new Object();
    AtomicBoolean ended = new AtomicBoolean();
    try (FakeNodes.Raw server =
        new FakeNodes.Raw(
            (Socket socket) -> {
              try {
                FakeNodes.Raw.readRequest(socket.getInputStream());
                complete.set(true);
              } finally {
                synchronized (done) {
                  ended.set(true);
                  done.notifyAll();
                }
              }
            })) {
      assertThrows(
          IOException.class,
          () ->
              new IpfsNode(server.address())
                  .add(List.of(source), () -> reads == null || reads.decrementAndGet() >= 0));
      synchronized (done) {
        while (!ended.get()) {
          done.wait(1_000);
        }
      }
    }
    return complete.get();
  }

  @Test
  void anUploadThatCannotGoOnIsCutShortSoTheNodeAddsNothing() throws Exception {
    IpfsNode.Source file = source("a.txt", "hello");
    assertFalse(completedFor(new IpfsNode.Source("a.txt", file.file(), 6), null), "wrong size");
    assertFalse(
        completedFor(new IpfsNode.Source("a.txt", dir.resolve("gone").toFile(), 6), null),
        "missing");
    assertFalse(
        completedFor(source("b.txt", "y".repeat(1_000_000)), new AtomicInteger(2)),
        "no longer allowed");
  }

  @Test
  void aLinkIsNotRead() throws Exception {
    IpfsNode.Source secret = source("secret.txt", "hello");
    Path link = dir.resolve("link.txt");
    try {
      Files.createSymbolicLink(link, secret.file().toPath());
    } catch (IOException | UnsupportedOperationException e) {
      org.junit.jupiter.api.Assumptions.abort("no symbolic links here");
    }
    assertFalse(completedFor(new IpfsNode.Source("link.txt", link.toFile(), 5), null));
  }

  @Test
  void onlyOneFileOrOneFolderCanBeAdded() throws Exception {
    IpfsNode node = new IpfsNode(FakeNodes.refused());
    List<IpfsNode.Source> two = List.of(source("a.txt", "a"), source("b.txt", "b"));
    List<IpfsNode.Source> folders = List.of(source("x/a.txt", "a"), source("y/b.txt", "b"));
    assertThrows(IllegalArgumentException.class, () -> node.add(two, () -> true));
    assertThrows(IllegalArgumentException.class, () -> node.add(folders, () -> true));
    assertThrows(IllegalArgumentException.class, () -> node.add(List.of(), () -> true));
  }

  @Test
  void theUploadIsNotHeldInMemory() throws Exception {
    // A sparse file larger than the test JVM's heap
    long size = Runtime.getRuntime().maxMemory() + (64L << 20);
    org.junit.jupiter.api.Assumptions.assumeTrue(size < (8L << 30));
    Path file = dir.resolve("big.bin");
    try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file.toFile(), "rw")) {
      raf.setLength(size);
    }
    try (FakeNodes.Http server =
        new FakeNodes.Http(
            exchange -> {
              InputStream in = exchange.getRequestBody();
              byte[] buffer = new byte[1 << 16];
              while (in.read(buffer) >= 0) {
                // discard
              }
              answer(exchange, 200, added("big.bin", V0));
            })) {
      assertEquals(
          V0,
          new IpfsNode(server.address())
              .add(List.of(new IpfsNode.Source("big.bin", file.toFile(), size)), () -> true));
    }
  }
}
