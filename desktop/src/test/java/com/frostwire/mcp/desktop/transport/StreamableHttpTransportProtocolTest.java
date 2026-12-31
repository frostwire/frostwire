/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.frostwire.mcp.MCPServer;
import com.frostwire.mcp.transport.MCPTransportHandler;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The parts of the streamable HTTP transport the handshake tests don't reach: CORS, sessions,
 * batches, answers streamed as server-sent events, notifications pushed to an open stream, TLS and
 * start-up failures.
 */
class StreamableHttpTransportProtocolTest {

  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  /** Answers every request that has an id with its method name; notifications get no answer. */
  private final MCPTransportHandler echoHandler =
      request -> {
        if (!request.has("id")) {
          return null;
        }
        JsonObject result = new JsonObject();
        result.addProperty("method", request.get("method").getAsString());
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("id", request.get("id"));
        response.add("result", result);
        return response;
      };

  private StreamableHttpTransport transport;
  private int port;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

  @AfterEach
  void stopTransport() {
    if (transport != null) {
      transport.stop();
    }
  }

  @Test
  void startAndStopReportTheRunningStateHostAndPort() throws Exception {
    transport = new StreamableHttpTransport("127.0.0.1", 0);
    assertFalse(transport.isRunning());
    assertEquals("127.0.0.1", transport.getHost());
    assertEquals(0, transport.getPort(), "the configured port before it starts");

    transport.start(echoHandler);
    assertTrue(transport.isRunning());
    port = transport.getPort();
    assertTrue(port > 0, "the port the system picked");
    assertEquals(200, send(request().method("OPTIONS", none())).statusCode());

    transport.stop();
    assertFalse(transport.isRunning());
  }

  @Test
  void startFailsWhenThePortIsTaken() throws IOException {
    start();
    StreamableHttpTransport second =
        new StreamableHttpTransport("127.0.0.1", port, new TlsConfig());
    RuntimeException e = assertThrows(RuntimeException.class, () -> second.start(echoHandler));
    assertTrue(e.getMessage().startsWith("Failed to start MCP HTTP server"), e.getMessage());
    assertFalse(second.isRunning());
    assertTrue(transport.isRunning(), "the server already on the port keeps running");
  }

  @Test
  void corsAllowsOnlyLoopbackOrigins() throws Exception {
    start();
    for (String origin :
        new String[] {
          "http://127.0.0.1:3000",
          "http://localhost",
          "https://127.0.0.1",
          "https://localhost:1",
          "http://[::1]:3000"
        }) {
      HttpResponse<String> preflight =
          send(request().header("Origin", origin).method("OPTIONS", none()));
      assertEquals(200, preflight.statusCode());
      assertEquals(
          origin, preflight.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
      assertEquals(
          "GET, POST, DELETE, OPTIONS",
          preflight.headers().firstValue("Access-Control-Allow-Methods").orElse(""));
      assertTrue(
          preflight
              .headers()
              .firstValue("Access-Control-Allow-Headers")
              .orElse("")
              .contains("Mcp-Session-Id"));
    }

    HttpResponse<String> foreign =
        send(request().header("Origin", "https://evil.example").method("OPTIONS", none()));
    assertEquals(403, foreign.statusCode());
    assertTrue(
        foreign.headers().firstValue("Access-Control-Allow-Origin").isEmpty(),
        "a web page from another origin must not be allowed to call the local MCP server");
  }

  @Test
  void requestsFromOtherOriginsNeverReachTheServer() throws Exception {
    AtomicBoolean dispatched = new AtomicBoolean();
    transport = new StreamableHttpTransport("127.0.0.1", 0);
    transport.start(
        request -> {
          dispatched.set(true);
          return echoHandler.handleRequest(request);
        });
    port = transport.getPort();
    for (String origin :
        new String[] {
          "https://evil.example",
          "http://localhost.evil.example",
          "http://127.0.0.1.evil.example",
          "http://localhost@evil.example",
          "ftp://localhost",
          "null",
          "not an origin"
        }) {
      HttpResponse<String> answer =
          send(
              request()
                  .header("Origin", origin)
                  .header("Content-Type", "text/plain")
                  .POST(HttpRequest.BodyPublishers.ofString(rpc(1, "ping"))));
      assertEquals(403, answer.statusCode(), origin);
      assertTrue(answer.headers().firstValue("Access-Control-Allow-Origin").isEmpty(), origin);
      assertFalse(dispatched.get(), origin);
    }

    HttpResponse<String> local =
        send(
            request()
                .header("Origin", "http://localhost:3000")
                .POST(HttpRequest.BodyPublishers.ofString(rpc(1, "ping"))));
    assertEquals(200, local.statusCode());
    assertTrue(dispatched.get());
  }

  @Test
  void unsupportedMethodsAreRejected() throws Exception {
    start();
    HttpResponse<String> put = send(request().PUT(HttpRequest.BodyPublishers.ofString("{}")));
    assertEquals(405, put.statusCode());
    assertEquals("Method Not Allowed", put.body());
  }

  @Test
  void postWithoutASessionGetsANewSessionId() throws Exception {
    start();
    HttpResponse<String> first = post(null, "application/json", rpc(1, "ping"));
    HttpResponse<String> second = post(null, "application/json", rpc(2, "ping"));

    String firstId = first.headers().firstValue("Mcp-Session-Id").orElse("");
    assertTrue(firstId.startsWith("mcp-session-"), firstId);
    assertNotEquals(firstId, second.headers().firstValue("Mcp-Session-Id").orElse(""));
    assertEquals("ping", json(first.body()).getAsJsonObject("result").get("method").getAsString());
  }

  @Test
  void streamableHttpClientCanListToolsAfterInitializingOverPost() throws Exception {
    transport = new StreamableHttpTransport("127.0.0.1", 0, new TlsConfig());
    transport.start(new MCPServer("test")::handleRequest);
    port = transport.getPort();

    String accept = "application/json, text/event-stream";
    HttpResponse<String> init =
        post(
            null,
            accept,
            """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{
              "protocolVersion":"2025-03-26","capabilities":{},
              "clientInfo":{"name":"OpenCode","version":"test"}}}
            """);
    assertEquals(200, init.statusCode());
    String session = init.headers().firstValue("Mcp-Session-Id").orElseThrow();

    HttpResponse<String> ready =
        post(session, accept, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
    HttpResponse<String> tools = post(session, accept, rpc(2, "tools/list"));
    assertEquals(200, tools.statusCode(), "the answer must come back on this POST");
    assertEquals(2, json(tools.body()).get("id").getAsInt());
    assertTrue(json(tools.body()).getAsJsonObject("result").get("tools").isJsonArray());
    assertEquals(202, ready.statusCode());
    assertEquals("", ready.body());

    var stream =
        http.send(
            request().header("Accept", "text/event-stream").GET().build(),
            HttpResponse.BodyHandlers.ofInputStream());
    String streamSession = stream.headers().firstValue("Mcp-Session-Id").orElseThrow();
    try (InputStream events = stream.body()) {
      tools =
          send(
              request()
                  .header("Mcp-Session-Id", streamSession)
                  .header("Accept", "text/event-stream")
                  .header("Accept", "application/json")
                  .header("Content-Type", "application/json")
                  .POST(HttpRequest.BodyPublishers.ofString(rpc(3, "tools/list"))));
      assertEquals(200, tools.statusCode(), "an open GET stream must not steal the POST response");
      assertEquals(3, json(tools.body()).get("id").getAsInt());
      assertEquals(0, events.available(), "GET need not carry a reply to the POST");
    }

    var sseOnly = post(null, "text/event-stream, application/json;q=0", rpc(4, "tools/list"));
    assertEquals("text/event-stream", sseOnly.headers().firstValue("Content-Type").orElse(""));
    assertTrue(sseOnly.body().contains("\"id\":4"));
  }

  @Test
  void postNamingAForeignSessionIsNotFound() throws Exception {
    start();
    HttpResponse<String> response =
        post("someone-elses-session", "application/json", rpc(1, "ping"));
    assertEquals(404, response.statusCode());
    assertEquals("Session not found", json(response.body()).get("error").getAsString());
  }

  @Test
  void batchesAreAnsweredInOrderWithoutAnswersForNotifications() throws Exception {
    start();
    String batch =
        "["
            + rpc(1, "tools/list")
            + ",{\"jsonrpc\":\"2.0\",\"method\":\"note\"},"
            + rpc(2, "ping")
            + "]";

    HttpResponse<String> response = post(null, "application/json", batch);

    JsonArray answers = JsonParser.parseString(response.body()).getAsJsonArray();
    assertEquals(2, answers.size());
    assertEquals(1, answers.get(0).getAsJsonObject().get("id").getAsInt());
    assertEquals(2, answers.get(1).getAsJsonObject().get("id").getAsInt());
  }

  @Test
  void requestsWithoutAnAnswerGetAnEmptyObject() throws Exception {
    start();
    assertEquals(
        "{}", post(null, "application/json", "{\"jsonrpc\":\"2.0\",\"method\":\"note\"}").body());
    assertEquals("{}", post(null, "application/json", "42").body(), "not a JSON-RPC message");
  }

  @Test
  void errorsForRequestsWithoutAnIdCarryANullId() throws Exception {
    transport = new StreamableHttpTransport("127.0.0.1", 0, new TlsConfig());
    transport.start(new MCPServer("test")::handleRequest);
    port = transport.getPort();

    JsonObject error = json(post(null, "application/json", "{\"jsonrpc\":\"2.0\"}").body());

    assertEquals(-32600, error.getAsJsonObject("error").get("code").getAsInt());
    assertTrue(error.has("id"), "JSON-RPC requires the id, null when the request has none");
    assertTrue(error.get("id").isJsonNull());
  }

  @Test
  void malformedJsonGetsAParseError() throws Exception {
    start();

    HttpResponse<String> response = post(null, "application/json", "{not json");

    // MCP: input the server can't accept gets an HTTP error status and a JSON-RPC error.
    assertEquals(400, response.statusCode());
    JsonObject error = json(response.body());
    assertEquals(-32700, error.getAsJsonObject("error").get("code").getAsInt());
    assertTrue(error.get("id").isJsonNull());
    assertTrue(
        error.getAsJsonObject("error").get("message").getAsString().startsWith("Parse error"));

    assertEquals(
        1,
        json(post(null, "application/json", rpc(1, "ping")).body()).get("id").getAsInt(),
        "the server keeps answering");
  }

  @Test
  void postAskingForEventsWithoutAStreamGetsTheAnswerAsAOneShotStream() throws Exception {
    start();
    HttpResponse<String> single = post(null, "text/event-stream", rpc(5, "tools/list"));

    assertEquals(200, single.statusCode());
    assertEquals("text/event-stream", single.headers().firstValue("Content-Type").orElse(""));
    assertTrue(single.headers().firstValue("Mcp-Session-Id").orElse("").startsWith("mcp-session-"));
    JsonObject answer = json(dataOf(single.body()));
    assertEquals(5, answer.get("id").getAsInt());

    HttpResponse<String> batch =
        post(null, "text/event-stream", "[" + rpc(6, "a") + "," + rpc(7, "b") + "]");
    String[] events = batch.body().split("\n\n");
    assertEquals(2, events.length, batch.body());
    assertEquals(6, json(dataOf(events[0])).get("id").getAsInt());
    assertEquals(7, json(dataOf(events[1])).get("id").getAsInt());

    HttpResponse<String> unanswered =
        post(null, "text/event-stream", "{\"jsonrpc\":\"2.0\",\"method\":\"note\"}");
    assertEquals("", unanswered.body(), "nothing to stream for a notification");
  }

  @Test
  void answersAndNotificationsGoToTheOpenStreamOfTheSession() throws Exception {
    start();
    HttpResponse<InputStream> stream =
        http.send(
            request().header("Accept", "text/event-stream").GET().build(),
            HttpResponse.BodyHandlers.ofInputStream());
    String session = stream.headers().firstValue("Mcp-Session-Id").orElseThrow();
    try (BufferedReader events =
        new BufferedReader(new InputStreamReader(stream.body(), StandardCharsets.UTF_8))) {

      HttpResponse<String> accepted = post(session, "text/event-stream", rpc(9, "tools/list"));
      assertEquals(202, accepted.statusCode(), "the answer comes on the open stream");
      assertEquals(session, accepted.headers().firstValue("Mcp-Session-Id").orElse(""));
      assertEquals(9, json(nextData(events)).get("id").getAsInt());

      JsonObject notification = new JsonObject();
      notification.addProperty("jsonrpc", "2.0");
      notification.addProperty("method", "notifications/transfer_progress");
      transport.sendNotification(notification);
      assertEquals(
          "notifications/transfer_progress", json(nextData(events)).get("method").getAsString());

      HttpResponse<String> closed = send(request().header("Mcp-Session-Id", session).DELETE());
      assertEquals(200, closed.statusCode());
      assertEquals("{}", closed.body());
      assertTimeoutPreemptively(
          TIMEOUT,
          () -> {
            while (events.readLine() != null) {
              // drain until the server ends the stream it closed
            }
          });
    }
  }

  @Test
  void failedPostFlushStillDispatchesTheRestOfTheBatch() {
    JsonArray batch =
        JsonParser.parseString("[" + rpc(1, "a") + "," + rpc(2, "b") + "]").getAsJsonArray();
    JsonArray handled = new JsonArray();
    var post =
        new OutputStream() {
          int flushes;

          @Override
          public void write(int b) {}

          @Override
          public void flush() throws IOException {
            flushes++;
            throw new IOException("disconnected");
          }
        };

    StreamableHttpTransport.sendSseResponses(
        batch,
        request -> {
          handled.add(request);
          return echoHandler.handleRequest(request);
        },
        null,
        post);

    assertEquals(batch, handled);
    assertEquals(1, post.flushes);
  }

  private static void awaitWaiting(Thread writer) throws InterruptedException {
    while (writer.getState() != Thread.State.WAITING) {
      Thread.sleep(1);
    }
  }

  @Test
  void idleWriterIsInterruptedBeforeClosingTheResponseBody() {
    transport = new StreamableHttpTransport("127.0.0.1", 0);
    var writing = new CompletableFuture<Thread>();
    var interruptedAtClose = new CompletableFuture<Boolean>();
    assertTimeoutPreemptively(
        Duration.ofSeconds(4),
        () -> {
          var stream =
              transport.openStream(
                  "idle",
                  new OutputStream() {
                    @Override
                    public void write(int b) {
                      writing.complete(Thread.currentThread());
                    }

                    @Override
                    public void close() {
                      interruptedAtClose.complete(Thread.currentThread().isInterrupted());
                    }
                  });
          stream.send(new byte[] {1});
          awaitWaiting(writing.get());
          stream.close();
          assertTrue(interruptedAtClose.get());
        });
  }

  private static final class BlockedOutput extends OutputStream {
    final CountDownLatch writing = new CountDownLatch(1);
    final CountDownLatch closed = new CountDownLatch(1);

    @Override
    public void write(int b) throws IOException {
      writing.countDown();
      try {
        new CountDownLatch(1).await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IOException(e);
      }
    }

    @Override
    public void close() {
      closed.countDown();
    }
  }

  @Test
  void deletingASessionInterruptsAStalledFinalChunk() throws Exception {
    start();
    var interrupted = new CountDownLatch(1);
    transport.openStream(
        "stalled",
        new OutputStream() {
          @Override
          public void write(int b) {}

          @Override
          public void close() {
            try {
              new CountDownLatch(1).await();
            } catch (InterruptedException e) {
              interrupted.countDown();
            }
          }
        });

    assertEquals(200, send(request().header("Mcp-Session-Id", "stalled").DELETE()).statusCode());
    assertTimeoutPreemptively(Duration.ofSeconds(4), () -> interrupted.await());
  }

  @Test
  void aBlockedStreamCannotHoldUpOtherStreamsOrShutdown() {
    transport = new StreamableHttpTransport("127.0.0.1", 0);
    assertTimeoutPreemptively(
        Duration.ofSeconds(4),
        () -> {
          BlockedOutput blocked = new BlockedOutput();
          transport.openStream("slow", blocked);
          var received = new LinkedBlockingQueue<String>();
          transport.openStream(
              "fast",
              new OutputStream() {
                @Override
                public void write(int b) {
                  throw new AssertionError("Expected an event");
                }

                @Override
                public void write(byte[] data, int offset, int length) {
                  received.add(new String(data, offset, length, StandardCharsets.UTF_8));
                }
              });

          JsonObject message = new JsonObject();
          message.addProperty("id", 1);
          transport.sendNotification(message);
          blocked.writing.await();
          for (int id = 2; id <= 10; id++) {
            message.addProperty("id", id);
            transport.sendNotification(message);
          }
          for (int id = 1; id <= 10; id++) {
            assertEquals(id, json(dataOf(received.take())).get("id").getAsInt());
          }

          // Each event fits alone. Together their UTF-8 bytes exceed 1 MiB.
          for (int id = 11; id <= 12; id++) {
            message.addProperty("id", id);
            message.addProperty("text", "é".repeat(256 * 1024));
            transport.sendNotification(message);
            assertEquals(message, json(dataOf(received.take())));
            assertEquals(id == 11, transport.hasOpenStream("slow"));
          }
          blocked.closed.await();

          // An oversized answer still goes through an empty queue.
          message.addProperty("text", "x".repeat(1024 * 1024));
          transport.sendNotification(message);
          assertEquals(message, json(dataOf(received.take())));

          BlockedOutput reconnected = new BlockedOutput();
          transport.openStream("slow", reconnected);
          transport.sendNotification(new JsonObject());
          reconnected.writing.await();
          assertEquals("{}", dataOf(received.take()));
          transport.stop();
          reconnected.closed.await();
        });
  }

  @Test
  void overflowReleasesTheSocketWriterEvenIfTheClientNeverReads() throws IOException {
    var session = new CompletableFuture<String>();
    var writing = new CompletableFuture<Thread>();
    var writeReturned = new AtomicBoolean();
    transport =
        new StreamableHttpTransport("127.0.0.1", 0) {
          @Override
          SSEConnection openStream(String sessionId, OutputStream os) throws IOException {
            SSEConnection stream =
                super.openStream(
                    sessionId,
                    new FilterOutputStream(os) {
                      @Override
                      public void write(byte[] data, int offset, int length) throws IOException {
                        writing.complete(Thread.currentThread());
                        out.write(data, offset, length);
                        writeReturned.set(true);
                      }
                    });
            session.complete(sessionId);
            return stream;
          }
        };
    transport.start(echoHandler);
    try (Socket client = new Socket()) {
      client.setReceiveBufferSize(1024);
      client.connect(new InetSocketAddress("127.0.0.1", transport.getPort()), 2000);
      assertTimeoutPreemptively(
          Duration.ofSeconds(5),
          () -> {
            client
                .getOutputStream()
                .write(
                    "GET /mcp HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
            String id = session.get();
            JsonObject message = new JsonObject();
            message.addProperty("text", "x".repeat(8 * 1024 * 1024));
            transport.sendNotification(message);
            Thread writer = writing.get();
            awaitWaiting(writer);
            assertFalse(writeReturned.get(), "writer must still be inside the socket write");
            message.addProperty("text", "x".repeat(512 * 1024));
            for (int i = 0; i < 32 && transport.hasOpenStream(id); i++) {
              transport.sendNotification(message);
            }
            assertFalse(transport.hasOpenStream(id));
            // Removing the session alone doesn't prove the socket write was interrupted.
            writer.join();
            transport.stop();
            transport = null;
          });
    }
  }

  @Test
  void aStreamIsOpenBeforeItsHeadersAreSent() throws Exception {
    transport = new StreamableHttpTransport("127.0.0.1", 0);
    // A client may POST the moment it has the stream's headers, which the flush sends. The stream
    // must be registered by then, or the answer comes back on the POST (200) instead of on the
    // stream (CI saw that race).
    AtomicBoolean openWhenHeadersSent = new AtomicBoolean();
    OutputStream headers =
        new OutputStream() {
          @Override
          public void write(int b) {}

          @Override
          public void flush() {
            openWhenHeadersSent.set(transport.hasOpenStream("mcp-session-race"));
          }
        };
    transport.openStream("mcp-session-race", headers);
    assertTrue(openWhenHeadersSent.get(), "the stream was registered after its headers went out");
  }

  @Test
  void anEventStreamAnswersWithItsSessionRightAway() throws Exception {
    start();
    // The request times out long before the first 30-second keep-alive could push the headers out.
    HttpResponse<InputStream> stream =
        http.send(
            request()
                .timeout(Duration.ofSeconds(5))
                .header("Accept", "text/event-stream")
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofInputStream());
    try {
      assertEquals(200, stream.statusCode());
      assertEquals("text/event-stream", stream.headers().firstValue("Content-Type").orElse(""));
      assertTrue(
          stream.headers().firstValue("Mcp-Session-Id").orElse("").startsWith("mcp-session-"));
    } finally {
      stream.body().close();
    }
  }

  @Test
  void deletingAnUnknownOrMissingSessionSucceeds() throws Exception {
    start();
    assertEquals(200, send(request().DELETE()).statusCode());
    assertEquals(
        200, send(request().header("Mcp-Session-Id", "mcp-session-999").DELETE()).statusCode());
  }

  @Test
  void tlsWithAGeneratedCertificateServesLocalhost() throws Exception {
    transport = new StreamableHttpTransport("127.0.0.1", 0, new TlsConfig(true, null, null, true));
    transport.start(echoHandler);
    port = transport.getPort();
    HttpClient tls = HttpClient.newBuilder().sslContext(trustAll()).connectTimeout(TIMEOUT).build();

    HttpResponse<String> response =
        tls.send(
            HttpRequest.newBuilder(URI.create("https://127.0.0.1:" + port + "/mcp"))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(rpc(1, "initialize")))
                .build(),
            HttpResponse.BodyHandlers.ofString());

    assertEquals(200, response.statusCode());
    assertEquals(1, json(response.body()).get("id").getAsInt());
    X509Certificate certificate =
        (X509Certificate) response.sslSession().orElseThrow().getPeerCertificates()[0];
    String subject = certificate.getSubjectX500Principal().getName();
    assertTrue(subject.contains("CN=localhost") && subject.contains("O=FrostWire"), subject);
    certificate.checkValidity();
  }

  @Test
  void tlsUsesTheConfiguredKeystore(@TempDir Path dir) throws Exception {
    Path keystore = dir.resolve("mcp.jks");
    Process keytool =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", keytoolName()).toString(),
                "-genkeypair",
                "-keystore",
                keystore.toString(),
                "-storetype",
                "JKS",
                "-storepass",
                "changeit",
                "-keypass",
                "changeit",
                "-alias",
                "mcp",
                "-keyalg",
                "RSA",
                "-dname",
                "CN=frostwire-test",
                "-validity",
                "2")
            .redirectErrorStream(true)
            .start();
    keytool.getInputStream().readAllBytes();
    assertEquals(0, keytool.waitFor(), "keytool made the keystore");
    transport =
        new StreamableHttpTransport(
            "127.0.0.1", 0, new TlsConfig(true, keystore.toString(), "changeit", false));
    transport.start(echoHandler);
    port = transport.getPort();

    HttpResponse<String> response =
        HttpClient.newBuilder()
            .sslContext(trustAll())
            .connectTimeout(TIMEOUT)
            .build()
            .send(
                HttpRequest.newBuilder(URI.create("https://127.0.0.1:" + port + "/mcp"))
                    .timeout(TIMEOUT)
                    .POST(HttpRequest.BodyPublishers.ofString(rpc(3, "ping")))
                    .build(),
                HttpResponse.BodyHandlers.ofString());

    assertEquals(3, json(response.body()).get("id").getAsInt());
    X509Certificate certificate =
        (X509Certificate) response.sslSession().orElseThrow().getPeerCertificates()[0];
    assertEquals("CN=frostwire-test", certificate.getSubjectX500Principal().getName());
  }

  @Test
  void tlsWithoutAKeystoreOrGeneratedCertificateFailsToStart() throws IOException {
    port = freePort();
    StreamableHttpTransport noCert =
        new StreamableHttpTransport("127.0.0.1", port, new TlsConfig(true, "", null, false));
    RuntimeException e = assertThrows(RuntimeException.class, () -> noCert.start(echoHandler));
    assertEquals(
        "Failed to configure SSL: TLS enabled but no keystore and auto-generation disabled",
        e.getMessage());

    StreamableHttpTransport missingKeystore =
        new StreamableHttpTransport(
            "127.0.0.1", port, new TlsConfig(true, "/no/such/keystore.jks", "pw", false));
    RuntimeException missing =
        assertThrows(RuntimeException.class, () -> missingKeystore.start(echoHandler));
    assertTrue(missing.getMessage().startsWith("Failed to configure SSL: "), missing.getMessage());

    // A failed start must let go of the port, so the server can start once TLS is fixed.
    transport = new StreamableHttpTransport("127.0.0.1", port, new TlsConfig());
    transport.start(echoHandler);
    assertTrue(transport.isRunning());
  }

  @Test
  void tlsConfigKeepsItsSettings() {
    TlsConfig defaults = new TlsConfig();
    assertFalse(defaults.isEnabled());
    assertTrue(defaults.isAutoGenerateCert());

    defaults.setEnabled(true);
    defaults.setKeystorePath("/k.jks");
    defaults.setKeystorePassword("secret");
    defaults.setAutoGenerateCert(false);
    assertTrue(defaults.isEnabled());
    assertEquals("/k.jks", defaults.getKeystorePath());
    assertEquals("secret", defaults.getKeystorePassword());
    assertFalse(defaults.isAutoGenerateCert());
  }

  @Test
  void selfSignedContextsNameTheHost() {
    SSLContext any = SelfSignedCertGenerator.createSSLContext("0.0.0.0");
    assertEquals("TLS", any.getProtocol());
    SSLContext named = SelfSignedCertGenerator.createSSLContext("frostwire.local");
    assertEquals("TLS", named.getProtocol());
  }

  /**
   * A page whose own domain name points at 127.0.0.1 is of the same origin for the browser, so its
   * GET has no Origin. It could listen to the searches and transfers in the notifications.
   */
  @Test
  void aServerOnThisComputerRefusesOtherHostNames() throws Exception {
    start();
    for (String name :
        new String[] {
          "rebind.example", "localhost.evil.example", "127.0.0.1.evil.example", "evil.example:1", ""
        }) {
      for (String method : new String[] {"GET", "POST", "DELETE", "OPTIONS"}) {
        assertEquals(403, statusFor(method, name), method + " " + name);
      }
    }
    for (String name :
        new String[] {"127.0.0.1", "localhost:" + port, "LOCALHOST", "[::1]:" + port}) {
      assertEquals(200, statusFor("GET", name), name);
    }
  }

  @Test
  void anIpv6LoopbackServerIsProtectedToo() throws Exception {
    assumeTrue(NetworkInterface.getByInetAddress(InetAddress.getByName("::1")) != null, "no IPv6");
    start("::1");
    assertEquals(200, statusFor("GET", "[::1]:" + port));
    assertEquals(403, statusFor("GET", "rebind.example"));
  }

  @Test
  void aServerOpenToTheNetworkAcceptsAnyHostName() throws Exception {
    start("0.0.0.0");
    assertEquals(200, statusFor("GET", "my-computer.lan:" + port));
  }

  /** The status of a request with this Host, which Java's HTTP client doesn't let us set. */
  private int statusFor(String method, String hostName) throws IOException {
    String address = transport.getHost().equals("0.0.0.0") ? "127.0.0.1" : transport.getHost();
    try (Socket socket = new Socket(address, port)) {
      socket.setSoTimeout((int) TIMEOUT.toMillis());
      String head =
          method + " /mcp HTTP/1.1\r\nHost: " + hostName + "\r\nContent-Length: 0\r\n\r\n";
      socket.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));
      BufferedReader answer =
          new BufferedReader(
              new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
      return Integer.parseInt(answer.readLine().split(" ")[1]);
    }
  }

  /** Starts on a port the system picks, so parallel test JVMs can't take it in between. */
  private void start() throws IOException {
    start("127.0.0.1");
  }

  private void start(String host) throws IOException {
    transport = new StreamableHttpTransport(host, 0, new TlsConfig());
    transport.start(echoHandler);
    port = transport.getPort();
  }

  private HttpRequest.Builder request() {
    return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/mcp")).timeout(TIMEOUT);
  }

  private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> post(String session, String accept, String body) throws Exception {
    HttpRequest.Builder request =
        request()
            .header("Content-Type", "application/json")
            .header("Accept", accept)
            .POST(HttpRequest.BodyPublishers.ofString(body));
    if (session != null) {
      request.header("Mcp-Session-Id", session);
    }
    return send(request);
  }

  private static HttpRequest.BodyPublisher none() {
    return HttpRequest.BodyPublishers.noBody();
  }

  private static String rpc(int id, String method) {
    return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"" + method + "\"}";
  }

  private static JsonObject json(String text) {
    return JsonParser.parseString(text).getAsJsonObject();
  }

  /** The data line of one server-sent event. */
  private static String dataOf(String event) {
    assertTrue(event.startsWith("event: message\ndata: "), event);
    return event.substring("event: message\ndata: ".length()).trim();
  }

  private static String nextData(BufferedReader events) {
    return assertTimeoutPreemptively(
        TIMEOUT,
        () -> {
          String line;
          while ((line = events.readLine()) != null) {
            if (line.startsWith("data: ")) {
              return line.substring("data: ".length());
            }
          }
          throw new AssertionError("stream ended without an event");
        });
  }

  private static String keytoolName() {
    return System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")
        ? "keytool.exe"
        : "keytool";
  }

  private static int freePort() throws IOException {
    try (ServerSocket s = new ServerSocket(0)) {
      return s.getLocalPort();
    }
  }

  private static SSLContext trustAll() throws Exception {
    // Extended, so the JDK doesn't wrap it with a host name check: the certificate names localhost.
    TrustManager trustAll =
        new X509ExtendedTrustManager() {
          @Override
          public void checkClientTrusted(X509Certificate[] chain, String authType) {}

          @Override
          public void checkServerTrusted(X509Certificate[] chain, String authType) {}

          @Override
          public void checkClientTrusted(X509Certificate[] chain, String authType, Socket s) {}

          @Override
          public void checkServerTrusted(X509Certificate[] chain, String authType, Socket s) {}

          @Override
          public void checkClientTrusted(
              X509Certificate[] chain, String authType, SSLEngine engine) {}

          @Override
          public void checkServerTrusted(
              X509Certificate[] chain, String authType, SSLEngine engine) {}

          @Override
          public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
          }
        };
    SSLContext context = SSLContext.getInstance("TLS");
    context.init(null, new TrustManager[] {trustAll}, null);
    return context;
  }
}
