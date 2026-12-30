/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.client;

import static org.junit.jupiter.api.Assertions.*;

import com.frostwire.search.relay.DiscoveredEndpoint;
import com.frostwire.search.relay.HostCachePeerDiscoverySource;
import com.frostwire.search.relay.IdentityKeys;
import com.frostwire.search.relay.LocalIndex;
import com.frostwire.search.relay.LocalSharedTorrent;
import com.frostwire.search.relay.NodeCapabilities;
import com.frostwire.search.relay.PeerDirectory;
import com.frostwire.search.relay.PeerKarmaCache;
import com.frostwire.search.relay.PowTestIdentities;
import com.frostwire.search.relay.RemoteKarmaChainFetcher;
import com.frostwire.search.relay.icebridge.IceBridgeConfig;
import com.frostwire.search.relay.icebridge.IceBridgeHostCache;
import com.frostwire.search.relay.icebridge.IceBridgeMetrics;
import com.frostwire.search.relay.icebridge.IceBridgeTokens;
import com.frostwire.search.relay.icebridge.control.ControlServer;
import com.frostwire.search.relay.icebridge.control.InboundMessageQueue;
import com.frostwire.search.relay.icebridge.peer.PeerRecord;
import com.frostwire.search.relay.icebridge.peer.PeerRegistry;
import com.frostwire.search.relay.icebridge.udp.RudpSessionManager;
import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PeerRegistrySyncTest {

  private IdentityKeys identity;
  private PeerDirectory directory;
  private PeerRegistry registry;
  private ControlServer server;
  private IceBridgeClient client;
  private PeerRegistrySync sync;
  private String authToken;
  private IceBridgeMetrics metrics;

  @BeforeEach
  void setUp() throws Exception {
    identity = PowTestIdentities.next();
    IceBridgeConfig config =
        IceBridgeConfig.newBuilder()
            .controlHttpPort(0)
            .rudpPort(0)
            .role(IceBridgeConfig.Role.BOTH)
            .maxPeers(100)
            .peerTtlSec(120)
            .maxQpsPerKey(100.0)
            .build();
    registry = new PeerRegistry(config);
    metrics = new IceBridgeMetrics();
    InboundMessageQueue queue = new InboundMessageQueue();
    RudpSessionManager rudp = new RudpSessionManager(identity, registry, metrics, queue);
    byte[] tokenBytes = new byte[32];
    new java.security.SecureRandom().nextBytes(tokenBytes);
    authToken = com.frostwire.util.Hex.encode(tokenBytes);
    java.io.File tmpTokens = java.io.File.createTempFile("peer-registry-sync-tokens-", ".txt");
    tmpTokens.deleteOnExit();
    IceBridgeTokens tokens = new IceBridgeTokens(tmpTokens);
    tokens.addRuntimeToken(authToken);
    server = new ControlServer(registry, metrics, config, rudp, queue, tokens);
    server.start();
    client = new IceBridgeClient(server.port());
    client.setAuthToken(authToken);
    directory = new PeerDirectory(new PeerKarmaCache(new RemoteKarmaChainFetcher(pub -> null)));
  }

  @AfterEach
  void tearDown() {
    if (sync != null) {
      sync.close();
    }
    if (server != null) {
      server.close();
    }
  }

  @Test
  void syncRoutesVerifiedPeers() throws Exception {
    IdentityKeys other = PowTestIdentities.next();
    directory.upsertVerified(other.ed25519PubRaw(), "10.0.0.5", 6888, 6889);
    sync = new PeerRegistrySync(client, directory, "127.0.0.1");
    sync.sync();
    assertTrue(registry.size() >= 1, "verified peer should be routed to IceBridge");
  }

  @Test
  void syncNeverSubstitutesOurAutomaticPortForAnUnknownPeerEndpoint() throws Exception {
    IdentityKeys other = PowTestIdentities.next();
    directory.upsertVerified(other.ed25519PubRaw(), "10.0.0.5", 6888, 0);
    sync = new PeerRegistrySync(client, directory, "127.0.0.1", 52345);
    sync.sync();
    assertNull(
        registry.lookup(other.ed25519PubRaw()),
        "Unknown peer UDP port cannot become our local port");

    assertTrue(
        client.route(other.ed25519PubRaw(), "127.0.0.1", 40123, IceBridgeConfig.Role.CLIENT));
    directory.upsertVerified(other.ed25519PubRaw(), "10.0.0.5", 6888, 0);
    sync.sync();
    var routed = registry.lookup(other.ed25519PubRaw());
    assertEquals("127.0.0.1", routed.host());
    assertEquals(
        40123, routed.rudpPort(), "Missing discovery hints must not overwrite a known endpoint");
  }

  @Test
  void transportEnsureRouteRegistersDirectoryPeerWithoutWaitingForSync() throws Exception {
    IdentityKeys relay = PowTestIdentities.next();
    try (IceBridgeSearchTransport transport = new IceBridgeSearchTransport(client)) {
      assertNull(registry.lookup(relay.ed25519PubRaw()));
      transport.ensureRoute(
          relay.ed25519PubRaw(),
          "203.0.113.7",
          0,
          com.frostwire.search.relay.NodeCapabilities.DEFAULT_FORWARDER);
      assertNull(
          registry.lookup(relay.ed25519PubRaw()),
          "an unknown rUDP port must not become a guessed direct route");
      transport.ensureRoute(
          relay.ed25519PubRaw(),
          "203.0.113.7",
          6889,
          com.frostwire.search.relay.NodeCapabilities.DEFAULT_FORWARDER);
      com.frostwire.search.relay.icebridge.peer.PeerRecord routed =
          registry.lookup(relay.ed25519PubRaw());
      assertNotNull(routed, "a search target must be routable before the first sync");
      assertEquals(6889, routed.rudpPort());
      assertEquals(IceBridgeConfig.Role.FORWARDER, routed.role());
    }
  }

  @Test
  void transportEnsureRouteKeepsEndpointTheDaemonAlreadyKnows() throws Exception {
    IdentityKeys peer = PowTestIdentities.next();
    assertTrue(client.route(peer.ed25519PubRaw(), "127.0.0.1", 40123, IceBridgeConfig.Role.BOTH));
    try (IceBridgeSearchTransport transport = new IceBridgeSearchTransport(client)) {
      transport.ensureRoute(
          peer.ed25519PubRaw(),
          "10.9.9.9",
          6889,
          com.frostwire.search.relay.NodeCapabilities.DEFAULT_PEER);
    }
    com.frostwire.search.relay.icebridge.peer.PeerRecord routed =
        registry.lookup(peer.ed25519PubRaw());
    assertEquals("127.0.0.1", routed.host());
    assertEquals(40123, routed.rudpPort());
  }

  @Test
  void syncSkipsUnverifiedPeers() throws Exception {
    IdentityKeys other = PowTestIdentities.next();
    directory.upsert(other.ed25519PubRaw(), "10.0.0.5", 6888);
    sync = new PeerRegistrySync(client, directory, "127.0.0.1");
    sync.sync();
    assertEquals(0, registry.size(), "unverified peers should not be synced");
  }

  @Test
  void syncRoutesLeafWithItsRealRoleNotBoth() throws Exception {
    IdentityKeys leaf = PowTestIdentities.next();
    directory.upsertVerified(
        leaf.ed25519PubRaw(),
        "10.0.0.7",
        6888,
        6889,
        com.frostwire.search.relay.NodeCapabilities.fromRole("CLIENT"));
    sync = new PeerRegistrySync(client, directory, "127.0.0.1");
    sync.sync();
    com.frostwire.search.relay.icebridge.peer.PeerRecord routed =
        registry.lookup(leaf.ed25519PubRaw());
    assertNotNull(routed, "leaf must still be routed (deliverable)");
    assertEquals(
        IceBridgeConfig.Role.CLIENT,
        routed.role(),
        "a leaf peer must not be advertised as a forwarder");
    assertTrue(registry.lookupForwarders(10).isEmpty(), "leaf must not be floodable");
  }

  @Test
  void roleForCapsDerivesAdvertisedRole() {
    assertEquals(
        IceBridgeConfig.Role.CLIENT,
        PeerRegistrySync.roleForCaps(com.frostwire.search.relay.NodeCapabilities.DEFAULT_PEER));
    assertEquals(
        IceBridgeConfig.Role.FORWARDER,
        PeerRegistrySync.roleForCaps(
            com.frostwire.search.relay.NodeCapabilities.DEFAULT_FORWARDER));
    assertEquals(
        IceBridgeConfig.Role.BOTH,
        PeerRegistrySync.roleForCaps(com.frostwire.search.relay.NodeCapabilities.DEFAULT_BOTH));
  }

  @Test
  void syncHandlesEmptyDirectory() {
    sync = new PeerRegistrySync(client, directory, "127.0.0.1");
    sync.sync();
    assertEquals(0, registry.size());
  }

  @Test
  void localIndexChangeSchedulesImmediateDigestRebuild() throws Exception {
    LocalSharedTorrent torrent =
        new LocalSharedTorrent.Builder()
            .infoHash(new byte[20])
            .name("BACK 2 LIFE (audio).webm")
            .sizeBytes(1024)
            .fileCount(1)
            .filesJson("[]")
            .publisherNodeId(new byte[20])
            .publisherEd25519Pub(new byte[32])
            .publisherUtpPort(0)
            .addedAt(System.currentTimeMillis() / 1000L)
            .lastSeenAt(System.currentTimeMillis() / 1000L)
            .build();
    AtomicInteger listCalls = new AtomicInteger();
    LocalIndex index =
        new LocalIndex() {
          public void upsert(LocalSharedTorrent row) {}

          public void delete(String hash) {}

          public Optional<LocalSharedTorrent> get(String hash) {
            return Optional.empty();
          }

          public List<LocalSharedTorrent> search(String query, int limit) {
            return List.of();
          }

          public void markPublished(String hash, long timestamp) {}

          public List<String> needsRepublish(long now, long threshold) {
            return List.of();
          }

          public void updateLastSeen(String hash, long timestamp) {}

          public int size() {
            return 1;
          }

          public List<LocalSharedTorrent> listAll() {
            listCalls.incrementAndGet();
            return List.of(torrent);
          }
        };
    sync =
        new PeerRegistrySync(
            client, directory, "127.0.0.1", 6889, null, IceBridgeConfig.Role.BOTH, index);

    sync.sync();
    assertEquals(1, listCalls.get());

    sync.announceIndexDigestSoon();

    assertTimeoutPreemptively(
        Duration.ofSeconds(3),
        () -> {
          while (listCalls.get() < 2) {
            Thread.sleep(10);
          }
        });
    assertEquals(2, listCalls.get());
  }

  @Test
  void syncRegistersSelfAndPullsMeshPeers() throws Exception {
    IdentityKeys peer = PowTestIdentities.next();
    // Pre-seed registry as if peer registered on the forwarder.
    registry.register(
        new com.frostwire.search.relay.icebridge.peer.PeerRecord(
            peer.ed25519PubRaw(),
            "10.0.0.9",
            6889,
            IceBridgeConfig.Role.BOTH,
            System.currentTimeMillis()));
    IdentityKeys self = PowTestIdentities.next();
    directory = new PeerDirectory(new PeerKarmaCache(new RemoteKarmaChainFetcher(pub -> null)));
    sync =
        new PeerRegistrySync(client, directory, "127.0.0.1", 6889, self, IceBridgeConfig.Role.BOTH);
    sync.sync();
    assertTrue(
        directory.get(peer.ed25519PubRaw()).isPresent(), "mesh lookup peer must be imported");
  }

  /** IceBridge white paper §11.3: a /lookup row is an unauthenticated hint, not a verified peer. */
  @Test
  void lookupImportIsAnUnverifiedHintUntilThePeerProvesItsKey() throws Exception {
    IdentityKeys peer = PowTestIdentities.next();
    // Planted with the unsigned /route endpoint: nothing proves this host holds the key.
    assertTrue(client.route(peer.ed25519PubRaw(), "10.0.0.9", 6889, IceBridgeConfig.Role.BOTH));
    sync =
        new PeerRegistrySync(
            client,
            directory,
            "127.0.0.1",
            6889,
            PowTestIdentities.next(),
            IceBridgeConfig.Role.BOTH);

    withTempHostCache(sync::sync);

    PeerDirectory.PeerInfo imported = directory.get(peer.ed25519PubRaw()).orElseThrow();
    assertFalse(imported.isVerified(), "a /lookup row must not be marked verified");
    assertTrue(
        directory.topByTrustVerified(10).isEmpty(), "an unverified hint must not be queryable");
    assertTrue(
        directory.sampleVerified(10, Set.of(), NodeCapabilities.NONE, new Random(1)).isEmpty(),
        "an unverified hint must not be selected for search forwarding");
    // The advertised role is kept for capability-scoped selection once the peer is verified.
    assertTrue(NodeCapabilities.has(imported.capabilities(), NodeCapabilities.RELAY));

    // An authenticated frame from the key (here NODE_META) is what makes it queryable.
    directory.applyPeerMeta(peer.ed25519PubRaw(), imported.capabilities());
    assertTrue(directory.get(peer.ed25519PubRaw()).orElseThrow().isVerified());
    assertEquals(1, directory.topByTrustVerified(10).size());

    // A later /lookup of the same key must not downgrade the now-verified entry.
    withTempHostCache(sync::sync);
    assertTrue(directory.get(peer.ed25519PubRaw()).orElseThrow().isVerified());
  }

  /** An imported forwarder must still reach the rUDP handshake path, or it could never verify. */
  @Test
  void lookupImportSeedsForwardersIntoTheProbedHostCache() throws Exception {
    IdentityKeys peer = PowTestIdentities.next();
    assertTrue(
        client.route(peer.ed25519PubRaw(), "198.51.100.7", 6889, IceBridgeConfig.Role.FORWARDER));
    sync =
        new PeerRegistrySync(
            client,
            directory,
            "127.0.0.1",
            6889,
            PowTestIdentities.next(),
            IceBridgeConfig.Role.BOTH);
    List<DiscoveredEndpoint> candidates = new ArrayList<>();

    withTempHostCache(
        () -> {
          sync.sync();
          candidates.addAll(new HostCachePeerDiscoverySource().fetchEndpoints());
        });

    assertTrue(
        candidates.stream().anyMatch(ep -> "198.51.100.7".equals(ep.host) && ep.port == 6889),
        "an imported forwarder must be a PeerDiscovery handshake candidate");
  }

  /** The import used to send every peer back as just seen, so a relay that was gone never left. */
  @Test
  void aPeerNobodyHearsFromLeavesTheRegistryAlthoughItIsImported() throws Exception {
    byte[] gone = PowTestIdentities.next().ed25519PubRaw();
    long lastSeen = seenNinetySecondsAgo(gone);
    sync = new PeerRegistrySync(client, directory, "127.0.0.1");

    withTempHostCache(sync::sync);

    assertTrue(directory.get(gone).isPresent(), "imported");
    assertEquals(lastSeen, registry.lookup(gone).lastSeenMs(), "importing is no sign of life");
    assertEquals(1, registry.evictStale(60_000));
  }

  @Test
  void aVerifiedLivePeerStaysInTheRegistry() throws Exception {
    byte[] alive = PowTestIdentities.next().ed25519PubRaw();
    seenNinetySecondsAgo(alive);
    directory.upsertVerified(alive, "198.51.100.7", 6888, 6889);
    sync = new PeerRegistrySync(client, directory, "127.0.0.1");

    withTempHostCache(sync::sync);

    assertEquals(0, registry.evictStale(60_000));
  }

  private long seenNinetySecondsAgo(byte[] pub) {
    long lastSeen = System.currentTimeMillis() - 90_000;
    assertTrue(
        registry.register(
            new PeerRecord(pub, "198.51.100.7", 6889, IceBridgeConfig.Role.FORWARDER, lastSeen)));
    return lastSeen;
  }

  /** Point the shared host cache at a scratch file so the test leaves ~/.frostwire alone. */
  private static void withTempHostCache(Runnable body) throws Exception {
    File original = IceBridgeHostCache.getInstance().cacheFile();
    File scratch = File.createTempFile("peer-registry-sync-hosts-", ".txt");
    scratch.deleteOnExit();
    IceBridgeHostCache.configure(scratch);
    try {
      body.run();
    } finally {
      IceBridgeHostCache.configure(original);
      scratch.delete();
    }
  }

  @Test
  void startRegistersSelfWithoutLegacyThreeSecondDelay() throws Exception {
    IdentityKeys self = PowTestIdentities.next();
    sync =
        new PeerRegistrySync(client, directory, "127.0.0.1", 6889, self, IceBridgeConfig.Role.BOTH);

    sync.start();

    assertTimeoutPreemptively(
        Duration.ofSeconds(2),
        () -> {
          while (registry.lookup(self.ed25519PubRaw()) == null) {
            Thread.sleep(10);
          }
        });
  }

  @Test
  void syncWarmsRoutedPeersWithTelemetryPing() throws Exception {
    IdentityKeys other = PowTestIdentities.next();
    directory.upsertVerified(other.ed25519PubRaw(), "10.0.0.5", 6888, 6889);
    sync = new PeerRegistrySync(client, directory, "127.0.0.1");
    sync.sync();
    // push: /route + warm /send; pull: /lookup (an imported peer is neither routed nor warmed —
    // uplinks are a separate RELAY-only sample, and this peer has no RELAY cap); and one NODE_META
    // capability announcement.
    assertEquals(
        4,
        metrics.controlRequests(),
        "routing a verified peer must warm its rUDP session with a TELEMETRY ping");
  }
}
