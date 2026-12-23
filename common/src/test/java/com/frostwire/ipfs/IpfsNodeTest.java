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
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The upload to a node's RPC interface, against servers that answer as Kubo does. */
@Timeout(60)
class IpfsNodeTest {
  @TempDir Path dir;

  private IpfsNode.Source source(String path, String content) throws IOException {
    return source(path, path, content);
  }

  /** For a name in IPFS that not every system can give to a file. */
  private IpfsNode.Source source(String path, String onDisk, String content) throws IOException {
    Path file = dir.resolve(onDisk);
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
    return new IpfsNode.Source(path, file.toRealPath().toFile(), Files.size(file));
  }

  private static IpfsNode node(IpfsAddress address, long stallMs) {
    return new IpfsNode(address, stallMs, 0);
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
              IOException.class, () -> node(server.address(), 2_000).add(List.of(file), () -> true))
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
              source("Album/disc 1/a\u00f1\".txt", "Album/disc 1/a.txt", "a"),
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
    int files = 8_000;
    String line = added("x".repeat(1000), V0);
    try (FakeNodes.Raw server =
        new FakeNodes.Raw(
            socket -> {
              OutputStream out = socket.getOutputStream();
              out.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n".getBytes());
              for (int i = 0; i < files; i++) {
                out.write(line.getBytes());
              }
              FakeNodes.Raw.readRequest(socket.getInputStream());
              out.write(added("folder", V0).getBytes());
            })) {
      IpfsNode.Source file = source("a.txt", "y".repeat(400));
      List<IpfsNode.Source> folder = new ArrayList<>();
      for (int i = 0; i < files; i++) {
        folder.add(new IpfsNode.Source("folder/" + i, file.file(), file.size()));
      }
      assertEquals(V0, node(server.address(), 20_000).add(folder, () -> true));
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
            .contains("failed to add"));
    assertTrue(
        failure(
                FakeNodes.Raw.answering(
                    chunked("{\"Message\":\"no space\",\"Code\":0,\"Type\":\"error\"}\n", "")))
            .contains("failed to add"));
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
  void aRefusalIsReportedWithItsStatusOnly() throws Exception {
    assertTrue(
        failure(
                FakeNodes.Raw.answering(
                    "HTTP/1.1 403 Forbidden\r\nContent-Length: 9\r\n\r\nForbidden"))
            .endsWith("answered 403"));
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
              () -> node(server.address(), 10_000).add(List.of(big), () -> true));
      assertEquals("the IPFS node answered 403", e.getMessage());
    }
  }

  @Test
  void aNodeThatHangsUpEndsTheUpload() throws Exception {
    IpfsNode.Source big = source("a.txt", "y".repeat(20_000_000));
    try (FakeNodes.Raw server = new FakeNodes.Raw(socket -> socket.getInputStream().read())) {
      assertThrows(
          IOException.class, () -> node(server.address(), 10_000).add(List.of(big), () -> true));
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
            IOException.class, () -> node(server.address(), 700).add(List.of(file), () -> true));
      }
    }
  }

  @Test
  void nobodyListeningFails() throws Exception {
    IpfsNode.Source file = source("a.txt", "hello");
    IpfsNode node = new IpfsNode(FakeNodes.refused());
    assertThrows(IOException.class, () -> node.add(List.of(file), () -> true));
  }

  /** An upload to a node that must fail, and what the node got of it. */
  private String received(IpfsNode.Source source, BooleanSupplier allowed) throws Exception {
    CompletableFuture<String> received = new CompletableFuture<>();
    try (FakeNodes.Raw server =
        new FakeNodes.Raw(
            socket -> {
              ByteArrayOutputStream bytes = new ByteArrayOutputStream();
              try {
                socket.getInputStream().transferTo(bytes);
              } finally {
                received.complete(bytes.toString(StandardCharsets.ISO_8859_1));
              }
            })) {
      assertThrows(
          IOException.class, () -> node(server.address(), 20_000).add(List.of(source), allowed));
      return received.get(30, TimeUnit.SECONDS);
    }
  }

  /** An upload that must fail before connecting: nobody listens, which would be another error. */
  private static void refusedAtOnce(IpfsNode.Source source, BooleanSupplier allowed, String reason)
      throws Exception {
    IpfsAddress nobody;
    try (FakeNodes.Http closed = new FakeNodes.Http(exchange -> {})) {
      nobody = closed.address();
    }
    IOException e =
        assertThrows(IOException.class, () -> node(nobody, 20_000).add(List.of(source), allowed));
    assertTrue(e.toString().contains(reason), e.toString());
  }

  @Test
  void whatIsNotTheTorrentsFileIsNeverMentionedToTheNode() throws Exception {
    IpfsNode.Source file = source("a.txt", "hello");
    refusedAtOnce(new IpfsNode.Source("a.txt", file.file(), 6), () -> true, "has 5 bytes, not 6");
    refusedAtOnce(new IpfsNode.Source("a.txt", file.file(), 4), () -> true, "has 5 bytes, not 4");
    refusedAtOnce(
        new IpfsNode.Source("a.txt", dir.resolve("gone").toFile(), 6), () -> true, "NoSuchFile");
    refusedAtOnce(file, () -> false, "no longer allowed");
  }

  @Test
  void aFileReplacedByAnotherSizeAfterTheFirstLookIsNotSent() throws Exception {
    IpfsNode.Source file = source("a.txt", "hello");
    // Asked right before connecting: the file's size was already looked at by then
    String got =
        received(
            file,
            () -> {
              try {
                Files.writeString(file.file().toPath(), "SECRET and longer");
              } catch (IOException e) {
                throw new UncheckedIOException(e);
              }
              return true;
            });
    assertFalse(got.contains("SECRE"), "not even its first bytes: " + got);
  }

  @Test
  void aFileThatGrowsWhileItIsSentIsCutAtItsSize() throws Exception {
    IpfsNode.Source file = source("a.txt", "y".repeat(100_000));
    AtomicReference<String> body = new AtomicReference<>();
    AtomicInteger asked = new AtomicInteger();
    try (FakeNodes.Http server =
        new FakeNodes.Http(
            exchange -> {
              body.set(
                  new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
              answer(exchange, 200, added("a.txt", V0));
            })) {
      node(server.address(), 20_000)
          .add(
              List.of(file),
              () -> {
                if (asked.incrementAndGet() == 3) { // the first read was done
                  try {
                    Files.writeString(file.file().toPath(), "SECRET", StandardOpenOption.APPEND);
                  } catch (IOException e) {
                    throw new UncheckedIOException(e);
                  }
                }
                return true;
              });
    }
    assertTrue(body.get().contains("y".repeat(100_000) + "\r\n--"));
    assertFalse(body.get().contains("SECRET"));
  }

  @Test
  void anUploadNoLongerAllowedIsCutShortSoTheNodeAddsNothing() throws Exception {
    IpfsNode.Source file = source("a.txt", "y".repeat(1_000_000));
    for (int answers : new int[] {2, 4}) {
      AtomicInteger left = new AtomicInteger(answers);
      String got = received(file, () -> left.decrementAndGet() >= 0);
      assertFalse(got.endsWith("--\r\n\r\n0\r\n\r\n"), "the body did not end");
    }
  }

  @Test
  void nothingIsSentWhenItIsNoLongerAllowedOnceConnected() throws Exception {
    AtomicInteger left = new AtomicInteger(1);
    assertEquals("", received(source("a.txt", "hello"), () -> left.decrementAndGet() >= 0));
  }

  @Test
  @Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
  void anAnswerThatNeverEndsIsGivenUp() throws Exception {
    IpfsNode.Source file = source("a.txt", "hello");
    for (int pause : new int[] {50, 0}) { // a line now and then, or as many as fit
      try (FakeNodes.Raw server =
          new FakeNodes.Raw(
              socket -> {
                FakeNodes.Raw.readRequest(socket.getInputStream());
                OutputStream out = socket.getOutputStream();
                out.write("HTTP/1.1 200 OK\r\n\r\n".getBytes());
                byte[] lines = "\n".repeat(pause == 0 ? 10_000 : 1).getBytes();
                while (true) {
                  out.write(lines);
                  Thread.sleep(pause);
                }
              })) {
        IOException e =
            assertThrows(
                IOException.class,
                () ->
                    node(server.address(), pause == 0 ? 600_000 : 1_000)
                        .add(List.of(file), () -> true));
        assertEquals(
            pause == 0 ? "the answer is too long" : "the server stopped answering", e.getMessage());
      }
    }
  }

  @Test
  @Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
  void aTlsHandshakeThatNeverEndsIsGivenUp() throws Exception {
    IpfsNode.Source file = source("a.txt", "hello");
    CompletableFuture<Boolean> closed = new CompletableFuture<>();
    try (FakeNodes.Raw server =
        new FakeNodes.Raw(
            socket -> {
              OutputStream out = socket.getOutputStream();
              out.write(new byte[] {22, 3, 3, 64, 0, 2, 0, 63, (byte) 252, 3, 3});
              try {
                while (true) { // the server hello's random bytes and more, one by one
                  out.write(1);
                  Thread.sleep(200);
                }
              } catch (IOException e) {
                closed.complete(true);
              }
            })) {
      IpfsAddress tls = IpfsAddress.parse("https" + server.address().toString().substring(4));
      assertThrows(IOException.class, () -> node(tls, 600_000).add(List.of(file), () -> true));
      assertTrue(closed.get(30, TimeUnit.SECONDS));
    }
  }

  @Test
  @Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
  void aTlsAnswerThatComesByteByByteIsGivenUp() throws Exception {
    IpfsNode.Source file = source("a.txt", "hello");
    try (FakeNodes.SlowTls server = new FakeNodes.SlowTls(dir)) {
      IOException e =
          assertThrows(
              IOException.class,
              () -> node(server.address(), 1_000).add(List.of(file), () -> true));
      assertEquals("the server stopped answering", e.getMessage());
      assertTrue(server.closed.get(30, TimeUnit.SECONDS));
    }
  }

  @Test
  @Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
  void aTlsGatewayThatAnswersByteByByteIsGivenUp() throws Exception {
    try (FakeNodes.SlowTls server = new FakeNodes.SlowTls(dir)) {
      IpfsUrl file = IpfsUrl.parse("ipfs://QmdfTbBqBPQ7VNxZEYEj14VmRuZBkqFbiwReogJgS1zR1n");
      assertFalse(new IpfsGateway(server.address(), 2_000).has(file, 5));
      assertTrue(server.closed.get(30, TimeUnit.SECONDS));
    }
  }

  @Test
  void aSmallUploadIsAskedAboutAgainBeforeItEnds() throws Exception {
    IpfsNode.Source file = source("a.txt", "hello");
    AtomicInteger left = new AtomicInteger(2);
    CompletableFuture<Boolean> whole = new CompletableFuture<>();
    try (FakeNodes.Raw server =
        new FakeNodes.Raw(
            socket -> {
              try {
                FakeNodes.Raw.readRequest(socket.getInputStream());
                whole.complete(true);
              } finally {
                whole.complete(false);
              }
            })) {
      // With the usual few seconds between looks, which this upload never takes
      IpfsNode node = new IpfsNode(server.address());
      IOException e =
          assertThrows(
              IOException.class, () -> node.add(List.of(file), () -> left.decrementAndGet() >= 0));
      assertEquals("no longer allowed", e.getMessage());
      assertFalse(whole.get(30, TimeUnit.SECONDS));
    }
  }

  @Test
  void aFileReachedThroughALinkIsNotRead() throws Exception {
    IpfsNode.Source secret = source("private/secret.txt", "hello");
    Path root = dir.toRealPath();
    try {
      Files.createSymbolicLink(root.resolve("link.txt"), secret.file().toPath());
      Files.createSymbolicLink(root.resolve("folder"), root.resolve("private"));
    } catch (IOException | UnsupportedOperationException e) {
      org.junit.jupiter.api.Assumptions.abort("no symbolic links here");
    }
    for (String path : new String[] {"link.txt", "folder/secret.txt"}) {
      String got = received(new IpfsNode.Source(path, root.resolve(path).toFile(), 5), () -> true);
      assertFalse(got.contains("hello"), got);
    }
  }

  @Test
  @Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
  void aNodeThatStopsReadingEndsTheUploadWhateverItSays() throws Exception {
    IpfsNode.Source big = source("a.txt", "y".repeat(20_000_000));
    // An answer that isn't one, after which nobody listens and nobody would time out
    try (FakeNodes.Raw server =
        new FakeNodes.Raw(
            socket -> {
              socket.getOutputStream().write("nonsense\n".getBytes());
              Thread.sleep(120_000);
            })) {
      assertThrows(
          IOException.class, () -> node(server.address(), 600_000).add(List.of(big), () -> true));
    }
    // One that goes on and on, so something always moves
    try (FakeNodes.Raw server =
        new FakeNodes.Raw(
            socket -> {
              OutputStream out = socket.getOutputStream();
              out.write("HTTP/1.1 200 OK\r\n\r\n".getBytes());
              while (true) {
                out.write("{}\n".getBytes());
                Thread.sleep(50);
              }
            })) {
      assertThrows(
          IOException.class, () -> node(server.address(), 1_000).add(List.of(big), () -> true));
    }
  }

  @Test
  void anAnswerSentBeforeTheLastEmptyChunkCounts() throws Exception {
    IpfsNode.Source file = source("a.txt", "hello");
    try (FakeNodes.Raw server =
        new FakeNodes.Raw(
            socket -> {
              FakeNodes.Raw.readUntil(socket.getInputStream(), "--\r\n");
              socket.getOutputStream().write(chunked(added("a.txt", V0), "").getBytes());
            })) {
      assertEquals(V0, node(server.address(), 20_000).add(List.of(file), () -> true));
    }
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
              .add(
                  List.of(new IpfsNode.Source("big.bin", file.toRealPath().toFile(), size)),
                  () -> true));
    }
  }
}
