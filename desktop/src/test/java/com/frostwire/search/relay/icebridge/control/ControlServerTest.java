/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.control;

import static org.junit.jupiter.api.Assertions.*;

import com.frostwire.search.relay.IdentityKeys;
import com.frostwire.search.relay.PowTestIdentities;
import com.frostwire.search.relay.icebridge.IceBridgeConfig;
import com.frostwire.search.relay.icebridge.IceBridgeMetrics;
import com.frostwire.search.relay.icebridge.IceBridgeTokens;
import com.frostwire.search.relay.icebridge.peer.PeerRegistry;
import com.frostwire.search.relay.icebridge.udp.RudpSessionManager;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpVersion;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.Signature;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ControlServerTest {

  private static final Gson GSON = new Gson();
  private static final HttpClient HTTP = HttpClient.newHttpClient();

  private PeerRegistry registry;
  private IceBridgeMetrics metrics;
  private ControlServer server;
  private IdentityKeys identity;
  private InboundMessageQueue inboundQueue;
  private RudpSessionManager rudpSessionManager;
  private String authToken;
  private java.io.File tmpTokens;

  @BeforeEach
  void startServer() throws Exception {
    identity = PowTestIdentities.next();
    IceBridgeConfig config =
        IceBridgeConfig.newBuilder()
            // 0: the server binds a free port itself (GitHub #1424).
            .controlHttpPort(0)
            .rudpPort(0)
            .role(IceBridgeConfig.Role.BOTH)
            .maxPeers(100)
            .peerTtlSec(120)
            .maxQpsPerKey(100.0)
            .build();
    registry = new PeerRegistry(config);
    metrics = new IceBridgeMetrics();
    inboundQueue = new InboundMessageQueue();
    rudpSessionManager = new RudpSessionManager(identity, registry, metrics, inboundQueue);
    byte[] tokenBytes = new byte[32];
    new java.security.SecureRandom().nextBytes(tokenBytes);
    authToken = com.frostwire.util.Hex.encode(tokenBytes);
    tmpTokens = java.io.File.createTempFile("control-server-test-tokens-", ".txt");
    IceBridgeTokens tokens = new IceBridgeTokens(tmpTokens);
    tokens.addRuntimeToken(authToken);
    server = new ControlServer(registry, metrics, config, rudpSessionManager, inboundQueue, tokens);
    server.start();
  }

  @AfterEach
  void stopServer() {
    if (server != null) {
      server.close();
    }
    if (rudpSessionManager != null) {
      rudpSessionManager.shutdown();
    }
    if (tmpTokens != null) {
      assertTrue(tmpTokens.delete() || !tmpTokens.exists());
    }
  }

  private CompletableFuture<HttpResponse<String>> poll(String query, String token) {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create(baseUrl() + "/poll?" + query))
            .header("X-IceBridge-Token", token)
            .GET()
            .build();
    return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString());
  }

  private static void assertEmptyPoll(CompletableFuture<HttpResponse<String>> poll)
      throws Exception {
    HttpResponse<String> response = poll.get(5, TimeUnit.SECONDS);
    assertEquals(200, response.statusCode());
    assertEquals(List.of(), GSON.fromJson(response.body(), ApiResponse.class).data);
  }

  private void awaitWaiters(int count) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (inboundQueue.waiterCount() != count && System.nanoTime() < deadline) Thread.sleep(10);
    assertEquals(count, inboundQueue.waiterCount());
  }

  @Test
  void onlyAuthorizedPollCanReplaceWaiterAndUnregisterEndsWait() throws Exception {
    byte[] pub = identity.ed25519PubRaw();
    String target = "pub=" + Base64.getUrlEncoder().withoutPadding().encodeToString(pub);
    String query = target + "&waitMs=25000";
    assertEmptyPoll(poll(query, authToken));
    assertTrue(inboundQueue.registerConsumer(pub));
    var first = poll(query, authToken);
    awaitWaiters(1);
    assertEquals(401, poll(query, "invalid").get(5, TimeUnit.SECONDS).statusCode());
    assertEquals(400, poll(query + "&pub=", authToken).get(5, TimeUnit.SECONDS).statusCode());
    assertFalse(first.isDone());
    var second = poll(query, authToken);
    assertEmptyPoll(first);
    assertFalse(second.isDone());
    assertTrue(inboundQueue.unregisterConsumer(pub));
    assertEmptyPoll(second);
    awaitWaiters(0);
    assertTrue(inboundQueue.registerConsumer(pub));
    var third = poll(query, authToken);
    awaitWaiters(1);
    assertEmptyPoll(poll(target, authToken));
    assertEmptyPoll(third);
  }

  @Test
  void disconnectedWaiterLeavesNextMessageForImmediatePoll() throws Exception {
    try (var socket = new java.net.Socket("127.0.0.1", server.port())) {
      socket
          .getOutputStream()
          .write(
              ("GET /poll?waitMs=25000 HTTP/1.1\r\nHost: 127.0.0.1\r\nX-IceBridge-Token: "
                      + authToken
                      + "\r\n\r\n")
                  .getBytes(StandardCharsets.US_ASCII));
      awaitWaiters(1);
    }
    awaitWaiters(0);
    inboundQueue.onMessage(null, new byte[] {7});
    assertTrue(poll("count=1", authToken).get(5, TimeUnit.SECONDS).body().contains("\"Bw\""));
    assertEmptyPoll(poll("count=1", authToken));
  }

  @Test
  void shutdownEndsAWait() throws Exception {
    var waiting = poll("waitMs=25000", authToken);
    awaitWaiters(1);
    server.close();
    server = null;
    waiting.handle((response, error) -> true).get(5, TimeUnit.SECONDS);
    awaitWaiters(0);
  }

  private ControlHandler handler() {
    return new ControlHandler(
        registry, metrics, null, null, inboundQueue, server.authTokens(), null, null);
  }

  private void startPoll(EmbeddedChannel channel, String wait) {
    var request =
        new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/poll?waitMs=" + wait);
    request.headers().set("X-IceBridge-Token", authToken);
    channel.writeInbound(request);
    assertEquals(0, request.refCnt());
    assertEquals(1, inboundQueue.waiterCount());
  }

  private void assertEmptyPoll(EmbeddedChannel channel) {
    FullHttpResponse response = channel.readOutbound();
    assertNotNull(response);
    try {
      assertEquals(
          List.of(),
          GSON.fromJson(response.content().toString(StandardCharsets.UTF_8), ApiResponse.class)
              .data);
      assertEquals(0, inboundQueue.waiterCount());
      assertNull(channel.readOutbound());
    } finally {
      response.release();
    }
  }

  @Test
  void pollTimeoutUsesMillisecondsAndCapsAt25Seconds() {
    EmbeddedChannel channel = new EmbeddedChannel(handler());
    try {
      channel.freezeTime();
      for (int wait : new int[] {123, 999999}) {
        startPoll(channel, Integer.toString(wait));
        channel.advanceTimeBy(Math.min(wait, 25000) - 1, TimeUnit.MILLISECONDS);
        channel.runScheduledPendingTasks();
        assertNull(channel.readOutbound());
        channel.advanceTimeBy(1, TimeUnit.MILLISECONDS);
        channel.runScheduledPendingTasks();
        assertEmptyPoll(channel);
      }
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void aPollOfAConsumerThatLeftDoesNotTakeWhatArrivesForTheNextOne() {
    EmbeddedChannel channel = new EmbeddedChannel(handler());
    try {
      startPoll(channel, "25000");
      assertTrue(inboundQueue.setSharedConsumerEnabled(false));
      assertTrue(inboundQueue.setSharedConsumerEnabled(true));
      inboundQueue.onMessage(null, new byte[] {1});
      channel.runPendingTasks();
      assertEmptyPoll(channel);
      assertEquals(1, inboundQueue.size());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void newerPollOwnsBatchWhenOfferPrecedesOldWaiterCallback() {
    EmbeddedChannel channel = new EmbeddedChannel(handler());
    try {
      startPoll(channel, "25000");
      inboundQueue.onMessage(null, new byte[] {1});
      // The message callback is queued. A different connection wins the queue lock first.
      var batch = inboundQueue.pollOrWait(InboundMessageQueue.SHARED_KEY, 1, null);
      assertEquals(1, batch.size());
      channel.runPendingTasks();
      assertEmptyPoll(channel);
      assertEquals(0, inboundQueue.size());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void healthReturnsOk() throws Exception {
    HttpResponse<String> response = get("/health");
    assertEquals(200, response.statusCode());
    ApiResponse<?> body = GSON.fromJson(response.body(), ApiResponse.class);
    assertTrue(body.ok);
    assertEquals("ok", body.data);
  }

  @Test
  void registerAndLookupForwarder() throws Exception {
    String pubB64 =
        Base64.getUrlEncoder().withoutPadding().encodeToString(identity.ed25519PubRaw());
    RegisterRequest req = new RegisterRequest();
    req.pub = pubB64;
    req.host = "198.51.100.1";
    req.rudpPort = 6888;
    req.role = IceBridgeConfig.Role.FORWARDER;
    req.timestamp = System.currentTimeMillis() / 1000;
    req.signature = signRegister(req);

    HttpResponse<String> registerResponse = post("/register", req);
    assertEquals(200, registerResponse.statusCode(), registerResponse.body());
    ApiResponse<?> registerBody = GSON.fromJson(registerResponse.body(), ApiResponse.class);
    assertTrue(registerBody.ok, registerResponse.body());
    assertEquals(1, registry.size());

    HttpResponse<String> lookupResponse = get("/lookup?count=10");
    assertEquals(200, lookupResponse.statusCode());
    java.lang.reflect.Type type = new TypeToken<ApiResponse<List<PeerInfo>>>() {}.getType();
    ApiResponse<List<PeerInfo>> lookupBody = GSON.fromJson(lookupResponse.body(), type);
    assertTrue(lookupBody.ok, lookupResponse.body());
    assertNotNull(lookupBody.data);
    assertEquals(1, lookupBody.data.size());
    assertEquals("198.51.100.1", lookupBody.data.get(0).host);
  }

  @Test
  void registerRejectsBadSignature() throws Exception {
    String pubB64 =
        Base64.getUrlEncoder().withoutPadding().encodeToString(identity.ed25519PubRaw());
    RegisterRequest req = new RegisterRequest();
    req.pub = pubB64;
    req.host = "198.51.100.1";
    req.rudpPort = 6888;
    req.role = IceBridgeConfig.Role.FORWARDER;
    req.timestamp = System.currentTimeMillis() / 1000;
    req.signature = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[64]);

    HttpResponse<String> response = post("/register", req);
    assertEquals(400, response.statusCode());
    ApiResponse<?> body = GSON.fromJson(response.body(), ApiResponse.class);
    assertFalse(body.ok);
    assertEquals("invalid signature", body.error);
  }

  @Test
  void registerRefusesIdentityBelowDifficulty() throws Exception {
    do {
      identity = IdentityKeys.generate();
    } while (IdentityKeys.meetsIdentityDifficulty(identity.ed25519PubRaw()));
    RegisterRequest req = new RegisterRequest();
    req.pub = Base64.getUrlEncoder().withoutPadding().encodeToString(identity.ed25519PubRaw());
    req.host = "198.51.100.1";
    req.rudpPort = 6888;
    req.role = IceBridgeConfig.Role.FORWARDER;
    req.timestamp = System.currentTimeMillis() / 1000;
    req.signature = signRegister(req);

    HttpResponse<String> response = post("/register", req);
    assertEquals(400, response.statusCode());
    ApiResponse<?> body = GSON.fromJson(response.body(), ApiResponse.class);
    assertFalse(body.ok);
    assertTrue(body.error.contains("proof of work"), body.error);
    assertEquals(0, registry.size());
  }

  @Test
  void routeAddsPeerWithoutSignature() throws Exception {
    RouteRequest req = new RouteRequest();
    req.pub = Base64.getUrlEncoder().withoutPadding().encodeToString(identity.ed25519PubRaw());
    req.host = "198.51.100.2";
    req.rudpPort = 6889;
    req.role = IceBridgeConfig.Role.BOTH;

    HttpResponse<String> response = post("/route", req);
    assertEquals(200, response.statusCode(), response.body());
    ApiResponse<?> body = GSON.fromJson(response.body(), ApiResponse.class);
    assertTrue(body.ok, response.body());
    assertEquals(1, registry.size());
  }

  @Test
  void pollRetrievesInboundMessages() throws Exception {
    String pubB64 =
        Base64.getUrlEncoder().withoutPadding().encodeToString(identity.ed25519PubRaw());
    byte[] appPayload = "hello".getBytes(StandardCharsets.UTF_8);
    String payloadB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(appPayload);
    inboundQueue.onMessage(
        identity.ed25519PubRaw(),
        com.frostwire.search.relay.icebridge.MeshEnvelope.encodeForWire(
            com.frostwire.search.relay.icebridge.MeshProtocolId.SEARCH, appPayload));

    HttpResponse<String> response = get("/poll?count=10");
    assertEquals(200, response.statusCode());
    com.google.gson.JsonObject body =
        com.google.gson.JsonParser.parseString(response.body()).getAsJsonObject();
    assertTrue(body.get("ok").getAsBoolean(), response.body());
    com.google.gson.JsonArray messages = body.getAsJsonArray("data");
    assertEquals(1, messages.size());
    assertEquals(pubB64, messages.get(0).getAsJsonObject().get("sourcePub").getAsString());
    assertEquals(payloadB64, messages.get(0).getAsJsonObject().get("payload").getAsString());
  }

  @Test
  void sendAcceptsTargetAndPayload() throws Exception {
    byte[] targetPub = identity.ed25519PubRaw();
    String targetB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(targetPub);
    String payloadB64 =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString("query".getBytes(StandardCharsets.UTF_8));

    SendRequest req = new SendRequest();
    req.targetPub = targetB64;
    req.payload = payloadB64;

    HttpResponse<String> response = post("/send", req);
    assertEquals(200, response.statusCode());
    ApiResponse<?> body = GSON.fromJson(response.body(), ApiResponse.class);
    assertTrue(body.ok, response.body());
    assertEquals("queued", body.data);
  }

  @Test
  void probeStartsAnIdentityDiscoveryHandshakeAndKeepsReportingPending() throws Exception {
    ProbeRequest req = new ProbeRequest();
    req.host = "198.51.100.9";
    req.port = 6889;

    for (int i = 0; i < 2; i++) {
      HttpResponse<String> response = post("/probe", req);
      assertEquals(200, response.statusCode(), response.body());
      com.google.gson.JsonObject body =
          com.google.gson.JsonParser.parseString(response.body()).getAsJsonObject();
      assertTrue(body.get("ok").getAsBoolean(), response.body());
      assertEquals("pending", body.getAsJsonObject("data").get("state").getAsString());
      assertFalse(body.getAsJsonObject("data").has("pub"));
    }
    assertEquals(1, rudpSessionManager.sessionCount(), "polling must not open more handshakes");
  }

  @Test
  void probeCancelDropsTheUnansweredHandshake() throws Exception {
    ProbeRequest req = new ProbeRequest();
    req.host = "198.51.100.9";
    req.port = 6889;
    assertEquals(200, post("/probe", req).statusCode());
    assertEquals(1, rudpSessionManager.sessionCount());

    req.cancel = true;
    HttpResponse<String> response = post("/probe", req);

    assertEquals(200, response.statusCode(), response.body());
    assertTrue(response.body().contains("\"state\":\"none\""), response.body());
    assertEquals(0, rudpSessionManager.sessionCount());
  }

  @Test
  void probeRejectsMalformedRequestsAndNames() throws Exception {
    ProbeRequest noHost = new ProbeRequest();
    noHost.port = 6889;
    assertEquals(400, post("/probe", noHost).statusCode());

    ProbeRequest badPort = new ProbeRequest();
    badPort.host = "198.51.100.9";
    badPort.port = 70000;
    assertEquals(400, post("/probe", badPort).statusCode());

    ProbeRequest dnsName = new ProbeRequest();
    dnsName.host = "example.com";
    dnsName.port = 6889;
    HttpResponse<String> response = post("/probe", dnsName);
    assertEquals(200, response.statusCode(), "a name is simply not probed");
    assertTrue(response.body().contains("\"state\":\"none\""), response.body());
    assertEquals(0, rudpSessionManager.sessionCount());
  }

  @Test
  void probeRequiresTheControlToken() throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create(baseUrl() + "/probe"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"host\":\"198.51.100.9\",\"port\":6889}"))
            .build();
    assertEquals(401, HTTP.send(request, HttpResponse.BodyHandlers.ofString()).statusCode());
    assertEquals(0, rudpSessionManager.sessionCount());
  }

  private String signRegister(RegisterRequest req) throws Exception {
    Signature signer = IdentityKeys.softwareSignature("Ed25519");
    signer.initSign(identity.ed25519().getPrivate());
    signer.update(req.canonicalString().getBytes(StandardCharsets.UTF_8));
    byte[] sig = signer.sign();
    return Base64.getUrlEncoder().withoutPadding().encodeToString(sig);
  }

  private HttpResponse<String> get(String path) throws Exception {
    HttpRequest.Builder builder = HttpRequest.newBuilder().uri(URI.create(baseUrl() + path)).GET();
    addAuthHeader(builder, path);
    return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> post(String path, Object body) throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder()
            .uri(URI.create(baseUrl() + path))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body)));
    addAuthHeader(builder, path);
    return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  private void addAuthHeader(HttpRequest.Builder builder, String path) {
    if (!path.startsWith("/health")) {
      builder.header("X-IceBridge-Token", authToken);
    }
  }

  private String baseUrl() {
    return "http://127.0.0.1:" + server.port();
  }

  /**
   * Picking a free port, closing it and handing the number to the server raced any other process
   * for that port (GitHub #1424). Port 0 makes the server bind a free port and report it.
   */
  @Test
  void controlPortZeroBindsAFreePortAndReportsIt() throws Exception {
    assertTrue(server.port() > 0, "the bound port, not 0");
    HttpResponse<String> health =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(URI.create(baseUrl() + "/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    assertEquals(200, health.statusCode());
  }

  @Test
  void consumerRouteMatchesProductionIdentityPollingLifecycle() throws Exception {
    assertTrue(inboundQueue.setSharedConsumerEnabled(false));
    String pub = Base64.getUrlEncoder().withoutPadding().encodeToString(identity.ed25519PubRaw());
    SendRequest send = new SendRequest();
    send.targetPub = pub;
    send.payload = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[] {1});
    RegisterRequest registration = new RegisterRequest();
    registration.pub = pub;
    registration.host = "127.0.0.1";
    registration.rudpPort = 6889;
    registration.role = IceBridgeConfig.Role.CLIENT;
    registration.timestamp = System.currentTimeMillis() / 1000;
    registration.signature = signRegister(registration);
    assertEquals(200, post("/register", registration).statusCode());
    assertEquals(
        400, post("/send", send).statusCode(), "metadata registration is not subscription");
    java.util.Map<String, Object> consumer = new java.util.HashMap<>();
    consumer.put("pub", pub);
    consumer.put("enabled", true);
    assertEquals(200, post("/consumer", consumer).statusCode());
    assertEquals(
        200, post("/consumer", consumer).statusCode(), "reconnect subscription is idempotent");
    assertEquals(200, post("/send", send).statusCode());
    assertEquals(1, inboundQueue.size());
    get("/poll");
    assertEquals(1, inboundQueue.size(), "shared polling cannot steal identity work");
    assertEquals(400, get("/poll?pub=").statusCode());
    assertEquals(1, inboundQueue.size());
    consumer.put("enabled", false);
    assertEquals(400, post("/consumer", consumer).statusCode(), "cannot orphan pending work");
    HttpResponse<String> response = get("/poll?pub=" + pub);
    assertEquals(200, response.statusCode());
    assertTrue(response.body().contains(send.payload));
    assertEquals(0, inboundQueue.size());
    assertEquals(200, post("/consumer", consumer).statusCode());
    assertEquals(400, post("/send", send).statusCode());
  }

  @Test
  void consumerRequiresAdministratorAuthenticationAndCompleteShape() throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create(baseUrl() + "/consumer"))
            .POST(HttpRequest.BodyPublishers.ofString("{}"))
            .build();
    assertEquals(401, HTTP.send(request, HttpResponse.BodyHandlers.ofString()).statusCode());
    assertEquals(400, post("/consumer", java.util.Collections.emptyMap()).statusCode());
    assertEquals(0, inboundQueue.size());
  }
}
