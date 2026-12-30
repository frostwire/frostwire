/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import static org.junit.jupiter.api.Assertions.*;

import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.CrawlableSearchResult;
import com.frostwire.search.SearchError;
import com.frostwire.search.SearchListener;
import com.frostwire.search.SearchResult;
import com.frostwire.util.Hex;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class DistributedSearchPerformerTest {

  @Test
  void constructorRejectsNullKeywords() throws Exception {
    IdentityKeys id = PowTestIdentities.next();
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new DistributedSearchPerformer(
                0L, null, new InMemoryLocalIndex(), emptyDirectory(), id, new FakeTransport()));
  }

  @Test
  void constructorRejectsNegativeToken() throws Exception {
    IdentityKeys id = PowTestIdentities.next();
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new DistributedSearchPerformer(
                -1L,
                "ubuntu",
                new InMemoryLocalIndex(),
                emptyDirectory(),
                id,
                new FakeTransport()));
  }

  @Test
  void constructorRejectsNullDependencies() throws Exception {
    IdentityKeys id = PowTestIdentities.next();
    LocalIndex index = new InMemoryLocalIndex();
    PeerDirectory dir = emptyDirectory();
    FakeTransport transport = new FakeTransport();
    assertThrows(
        IllegalArgumentException.class,
        () -> new DistributedSearchPerformer(0L, "ubuntu", null, dir, id, transport));
    assertThrows(
        IllegalArgumentException.class,
        () -> new DistributedSearchPerformer(0L, "ubuntu", index, null, id, transport));
    assertThrows(
        IllegalArgumentException.class,
        () -> new DistributedSearchPerformer(0L, "ubuntu", index, dir, null, transport));
    assertThrows(
        IllegalArgumentException.class,
        () -> new DistributedSearchPerformer(0L, "ubuntu", index, dir, id, null));
  }

  @Test
  void constructorRejectsBadLimits() throws Exception {
    IdentityKeys id = PowTestIdentities.next();
    LocalIndex index = new InMemoryLocalIndex();
    PeerDirectory dir = emptyDirectory();
    FakeTransport transport = new FakeTransport();
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new DistributedSearchPerformer(0L, "ubuntu", index, dir, id, transport, 0, 50, 25, 10));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new DistributedSearchPerformer(0L, "ubuntu", index, dir, id, transport, 5, 0, 25, 10));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new DistributedSearchPerformer(0L, "ubuntu", index, dir, id, transport, 5, 50, 0, 10));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new DistributedSearchPerformer(
                0L,
                "ubuntu",
                index,
                dir,
                id,
                transport,
                5,
                50,
                RemoteSearchRequest.MAX_LIMIT + 1,
                10));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new DistributedSearchPerformer(0L, "ubuntu", index, dir, id, transport, 5, 50, 25, 0));
  }

  @Test
  void flagsAreNonCrawlerAndNoDdos() throws Exception {
    DistributedSearchPerformer p =
        new DistributedSearchPerformer(
            0L,
            "ubuntu",
            new InMemoryLocalIndex(),
            emptyDirectory(),
            PowTestIdentities.next(),
            new FakeTransport());
    assertFalse(p.isCrawler());
    assertFalse(p.isDDOSProtectionActive());
  }

  @Test
  void getKeywordsReturnsConstructorValue() throws Exception {
    DistributedSearchPerformer p =
        new DistributedSearchPerformer(
            0L,
            "ubuntu",
            new InMemoryLocalIndex(),
            emptyDirectory(),
            PowTestIdentities.next(),
            new FakeTransport());
    assertEquals("ubuntu", p.getKeywords());
  }

  @Test
  void performReturnsLocalResultsWhenNoPeers() throws Exception {
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    index.upsert(torrent("ubuntu desktop", 1_000L, 1));
    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer p =
        new DistributedSearchPerformer(
            1L, "ubuntu", index, emptyDirectory(), PowTestIdentities.next(), new FakeTransport());
    p.setListener(listener);

    p.perform();

    List<SearchResult> out = listener.all();
    assertEquals(1, out.size());
    assertEquals("ubuntu desktop", out.get(0).getDisplayName());
    assertEquals(
        DistributedSearchPerformer.SOURCE_NAME,
        ((CompositeFileSearchResult) out.get(0)).getSource());
  }

  @Test
  void performMergesPeerResults() throws Exception {
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    index.upsert(torrent("local ubuntu", 100L, 1));

    IdentityKeys peerKeys = PowTestIdentities.next();
    IdentityKeys requesterKeys = PowTestIdentities.next();
    PeerDirectory directory = directoryWithVerifiedPeer(peerKeys, "127.0.0.1", 6888);

    FakeTransport transport = new FakeTransport();
    transport.addResponse(peerKeys.ed25519PubRaw(), peerKeys, "peer ubuntu", 200L, 1);

    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer p =
        new DistributedSearchPerformer(
            2L, "ubuntu", index, directory, requesterKeys, transport, 5, 50, 25, 10);
    p.setListener(listener);

    p.perform();

    List<SearchResult> out = listener.all();
    assertEquals(2, out.size(), "local + peer results merged");
    assertEquals("local ubuntu", out.get(0).getDisplayName());
    assertEquals("peer ubuntu", out.get(1).getDisplayName());
    assertArrayEquals(
        peerKeys.ed25519PubRaw(),
        ((CompositeFileSearchResult) out.get(1)).getDistributedSourcePeerPub().orElseThrow());
    assertEquals(
        DistributedSearchPerformer.SOURCE_NAME,
        ((CompositeFileSearchResult) out.get(1)).getSource());
  }

  @Test
  void aVerifiedResponseRecordsTheTorrentsThePeerAnnounced() throws Exception {
    IdentityKeys peerKeys = PowTestIdentities.next();
    IdentityKeys requesterKeys = PowTestIdentities.next();
    NoOpKarmaCache karma = new NoOpKarmaCache();
    PeerDirectory directory = new PeerDirectory(karma);
    directory.upsertVerified(peerKeys.ed25519PubRaw(), "127.0.0.1", 6888);
    FakeTransport transport = new FakeTransport();
    transport.addResponse(peerKeys.ed25519PubRaw(), peerKeys, "peer ubuntu", 200L, 1);
    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer p =
        new DistributedSearchPerformer(
            2L,
            "ubuntu",
            new InMemoryLocalIndex(),
            directory,
            requesterKeys,
            transport,
            5,
            50,
            25,
            10);
    p.setListener(listener);
    p.perform();
    String infoHash =
        ((CompositeFileSearchResult) listener.all().get(0)).getTorrentHash().orElseThrow();

    // This node endorses the peer for that torrent: it counts, since the peer announced it.
    karma.received().setSelf(requesterKeys.ed25519PubRaw(), ih -> false);
    KarmaChain own = new KarmaChain(requesterKeys.ed25519PubRaw());
    long height = 6700L * KarmaConstants.BLOCKS_PER_EPOCH;
    own.commitEpoch(
        new BitcoinBlockReference(height, new byte[32]), requesterKeys.ed25519().getPrivate());
    own.endorse(
        peerKeys.ed25519PubRaw(),
        com.frostwire.util.Hex.decode(infoHash),
        new BitcoinBlockReference(height + 1, new byte[32]),
        requesterKeys.ed25519().getPrivate());
    karma.received().indexChain(requesterKeys.ed25519PubRaw(), own.entries());

    assertEquals(1.0, karma.receivedKarma(peerKeys.ed25519PubRaw()), 1e-9);
  }

  @Test
  void searchesPureForwarderAlongsideSearchPeersEvenAtPeerCap() throws Exception {
    PeerDirectory directory = emptyDirectory();
    for (int i = 0; i < 3; i++) {
      IdentityKeys searchable = PowTestIdentities.next();
      directory.upsertVerified(
          searchable.ed25519PubRaw(),
          "127.0.0.1",
          6800 + i,
          6800 + i,
          NodeCapabilities.DEFAULT_PEER);
    }
    IdentityKeys forwarder = PowTestIdentities.next();
    directory.upsertVerified(
        forwarder.ed25519PubRaw(), "127.0.0.1", 6889, 6889, NodeCapabilities.DEFAULT_FORWARDER);
    FakeTransport transport = new FakeTransport();
    transport.addResponse(forwarder.ed25519PubRaw(), forwarder, "shielded bitcoin", 200L, 1);
    transport.deliverResponsesSynchronously();
    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer performer =
        new DistributedSearchPerformer(
            24L,
            "shielded bitcoin",
            new InMemoryLocalIndex(),
            directory,
            PowTestIdentities.next(),
            transport,
            2,
            10,
            10,
            1);
    performer.setListener(listener);

    performer.perform();

    assertEquals(2, performer.getPeersContacted());
    assertEquals(1, listener.all().size(), "the relay must be queried within the fanout cap");
    assertEquals("shielded bitcoin", listener.all().get(0).getDisplayName());
  }

  @Test
  void routesEachSelectedPeerBeforeSendingSearch() throws Exception {
    // Right after startup a relay is verified in the directory before the registry sync has
    // routed it into IceBridge; the search itself must supply the route or it is dropped.
    PeerDirectory directory = emptyDirectory();
    IdentityKeys relay = PowTestIdentities.next();
    directory.upsertVerified(
        relay.ed25519PubRaw(), "203.0.113.7", 6888, 6889, NodeCapabilities.DEFAULT_FORWARDER);
    FakeTransport transport = new FakeTransport();
    transport.addResponse(relay.ed25519PubRaw(), relay, "recordando salsa", 200L, 1);
    transport.deliverResponsesSynchronously();
    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer performer =
        new DistributedSearchPerformer(
            25L,
            "recordando",
            new InMemoryLocalIndex(),
            directory,
            PowTestIdentities.next(),
            transport,
            4,
            10,
            10,
            1);
    performer.setListener(listener);

    performer.perform();

    String hex = Hex.encode(relay.ed25519PubRaw());
    assertEquals(List.of("route:" + hex + "@203.0.113.7:6889", "send:" + hex), transport.events);
    assertEquals(1, listener.all().size());
  }

  @Test
  void performAcceptsResponseDeliveredDuringSend() throws Exception {
    IdentityKeys peerKeys = PowTestIdentities.next();
    PeerDirectory directory = directoryWithVerifiedPeer(peerKeys, "127.0.0.1", 6888);
    FakeTransport transport = new FakeTransport();
    transport.addResponse(peerKeys.ed25519PubRaw(), peerKeys, "peer ubuntu", 200L, 1);
    transport.deliverResponsesSynchronously();

    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer performer =
        new DistributedSearchPerformer(
            2L,
            "ubuntu",
            new InMemoryLocalIndex(),
            directory,
            PowTestIdentities.next(),
            transport,
            5,
            50,
            25,
            1);
    performer.setListener(listener);

    performer.perform();

    assertEquals(1, listener.all().size());
    assertEquals("peer ubuntu", listener.all().get(0).getDisplayName());
  }

  @Test
  void performDeduplicatesByInfoHash() throws Exception {
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    LocalSharedTorrent local = torrent("local ubuntu", 100L, 1);
    index.upsert(local);

    IdentityKeys peerKeys = PowTestIdentities.next();
    IdentityKeys requesterKeys = PowTestIdentities.next();
    PeerDirectory directory = directoryWithVerifiedPeer(peerKeys, "127.0.0.1", 6888);

    FakeTransport transport = new FakeTransport();
    transport.addResponse(
        peerKeys.ed25519PubRaw(), peerKeys, local.infoHash(), "peer ubuntu", 200L, 1);

    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer p =
        new DistributedSearchPerformer(
            3L, "ubuntu", index, directory, requesterKeys, transport, 5, 50, 25, 10);
    p.setListener(listener);

    p.perform();

    List<SearchResult> out = listener.all();
    assertEquals(1, out.size(), "duplicate infohash collapsed; local result wins");
    assertEquals("local ubuntu", out.get(0).getDisplayName());
  }

  @Test
  void performSkipsUnverifiedPeers() throws Exception {
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    IdentityKeys peerKeys = PowTestIdentities.next();
    PeerDirectory directory = new PeerDirectory(new NoOpKarmaCache());
    directory.upsert(peerKeys.ed25519PubRaw(), "127.0.0.1", 6888); // unverified

    FakeTransport transport = new FakeTransport();
    transport.addResponse(peerKeys.ed25519PubRaw(), peerKeys, "peer ubuntu", 100L, 1);

    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer p =
        new DistributedSearchPerformer(
            4L, "ubuntu", index, directory, PowTestIdentities.next(), transport, 5, 50, 25, 10);
    p.setListener(listener);

    p.perform();

    assertTrue(listener.all().isEmpty(), "unverified peer contributes nothing");
  }

  @Test
  void performFailsClosedOnPeerError() throws Exception {
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    IdentityKeys peerKeys = PowTestIdentities.next();
    PeerDirectory directory = directoryWithVerifiedPeer(peerKeys, "127.0.0.1", 6888);
    FakeTransport transport = new FakeTransport(); // no response registered -> empty

    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer p =
        new DistributedSearchPerformer(
            5L, "ubuntu", index, directory, PowTestIdentities.next(), transport, 5, 50, 25, 3);
    p.setListener(listener);

    p.perform();

    assertTrue(listener.all().isEmpty(), "peer failure returns empty, not error");
  }

  @Test
  void stopBeforePerformSkipsSearch() throws Exception {
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    index.upsert(torrent("ubuntu", 100L, 1));
    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer p =
        new DistributedSearchPerformer(
            6L, "ubuntu", index, emptyDirectory(), PowTestIdentities.next(), new FakeTransport());
    p.setListener(listener);
    p.stop();

    p.perform();

    assertTrue(p.isStopped());
    assertTrue(listener.results.isEmpty(), "stopped performer reports nothing");
    assertEquals(1, listener.stoppedTokens.size());
    assertEquals(6L, listener.stoppedTokens.get(0).longValue());
  }

  @Test
  void endToEndWithFakeTransportAndRelayService() throws Exception {
    IdentityKeys responderKeys = PowTestIdentities.next();
    IdentityKeys requesterKeys = PowTestIdentities.next();

    InMemoryLocalIndex responderIndex = new InMemoryLocalIndex();
    responderIndex.upsert(torrent("ubuntu server", 500L, 1));

    RelaySearchService service =
        new RelaySearchService(
            responderIndex, responderKeys, hash -> responderIndex.get(hash).isPresent());

    PeerDirectory directory = directoryWithVerifiedPeer(responderKeys, "127.0.0.1", 6888);

    FakeTransport transport = new FakeTransport();
    transport.setSearchService(responderKeys.ed25519PubRaw(), service);

    InMemoryLocalIndex requesterIndex = new InMemoryLocalIndex();

    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer p =
        new DistributedSearchPerformer(
            7L, "ubuntu", requesterIndex, directory, requesterKeys, transport, 5, 50, 25, 10);
    p.setListener(listener);

    p.perform();

    List<SearchResult> out = listener.all();
    assertEquals(1, out.size());
    assertEquals("ubuntu server", out.get(0).getDisplayName());
    assertEquals(
        DistributedSearchPerformer.SOURCE_NAME,
        ((CompositeFileSearchResult) out.get(0)).getSource());
  }

  @Test
  void crawlIsNoOp() throws Exception {
    DistributedSearchPerformer p =
        new DistributedSearchPerformer(
            0L,
            "ubuntu",
            new InMemoryLocalIndex(),
            emptyDirectory(),
            PowTestIdentities.next(),
            new FakeTransport());
    p.crawl((CrawlableSearchResult) null);
  }

  @Test
  void performSurfacesMatchedFileFromPeerResponse() throws Exception {
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    IdentityKeys peerKeys = PowTestIdentities.next();
    IdentityKeys requesterKeys = PowTestIdentities.next();
    PeerDirectory directory = directoryWithVerifiedPeer(peerKeys, "127.0.0.1", 6888);

    FakeTransport transport = new FakeTransport();
    transport.addResponseWithMatchedFile(
        peerKeys.ed25519PubRaw(), peerKeys, "Peer Project", 200L, 1, "docs/readme.txt");

    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer p =
        new DistributedSearchPerformer(
            10L, "readme", index, directory, requesterKeys, transport, 5, 50, 25, 10);
    p.setListener(listener);

    p.perform();

    List<SearchResult> out = listener.all();
    assertEquals(1, out.size());
    CompositeFileSearchResult cfsr = (CompositeFileSearchResult) out.get(0);
    assertEquals("Peer Project", cfsr.getDisplayName());
    assertEquals(
        "docs/readme.txt",
        cfsr.getFilename(),
        "matchedFile from remote response should be used as filename");
  }

  @Test
  void performRejectsOversizedMatchedFileFromPeer() throws Exception {
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    IdentityKeys peerKeys = PowTestIdentities.next();
    IdentityKeys requesterKeys = PowTestIdentities.next();
    PeerDirectory directory = directoryWithVerifiedPeer(peerKeys, "127.0.0.1", 6888);

    String huge = "a".repeat(5000);
    FakeTransport transport = new FakeTransport();
    transport.addResponseWithMatchedFile(
        peerKeys.ed25519PubRaw(), peerKeys, "Peer Project", 200L, 1, huge);

    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer p =
        new DistributedSearchPerformer(
            11L, "readme", index, directory, requesterKeys, transport, 5, 50, 25, 10);
    p.setListener(listener);

    p.perform();

    List<SearchResult> out = listener.all();
    assertEquals(1, out.size());
    CompositeFileSearchResult cfsr = (CompositeFileSearchResult) out.get(0);
    assertEquals(
        "Peer Project.torrent",
        cfsr.getFilename(),
        "oversized matchedFile should be rejected, fall back to default");
  }

  @Test
  void performSetsDualEnvelopeTtlAndIncludesOwnPubkeyInPath() throws Exception {
    IdentityKeys peerKeys = PowTestIdentities.next();
    IdentityKeys requesterKeys = PowTestIdentities.next();
    PeerDirectory directory = directoryWithVerifiedPeer(peerKeys, "127.0.0.1", 6888);

    FakeTransport transport = new FakeTransport();
    transport.addResponse(peerKeys.ed25519PubRaw(), peerKeys, "peer ubuntu", 200L, 1);

    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer p =
        new DistributedSearchPerformer(
            12L,
            "ubuntu",
            new InMemoryLocalIndex(),
            directory,
            requesterKeys,
            transport,
            5,
            50,
            25,
            10);
    p.setListener(listener);

    p.perform();

    assertFalse(transport.sentRequests.isEmpty(), "at least one request must have been sent");
    RemoteSearchRequest sent = transport.sentRequests.get(0);
    assertEquals(
        RemoteSearchRequest.DEFAULT_TTL,
        sent.ttl(),
        "ttl must be DEFAULT_TTL for dual-envelope multi-hop");
    assertEquals(1, sent.pathLength(), "path must contain the requester's own pubkey");
    assertArrayEquals(
        requesterKeys.ed25519PubRaw(),
        sent.path()[0],
        "path[0] must be this node's own Ed25519 pubkey");
    assertEquals(sent.ttl() + sent.pathLength(), sent.maxTtl());
  }

  @Test
  void originBudgetIncludesItsOwnPathEntryAtMaximumTtl() throws Exception {
    IdentityKeys identity = PowTestIdentities.next();
    DistributedSearchPerformer performer =
        new DistributedSearchPerformer(
            15, "row", new InMemoryLocalIndex(), emptyDirectory(), identity, new FakeTransport());
    java.lang.reflect.Method build =
        DistributedSearchPerformer.class.getDeclaredMethod(
            "buildSignedRequest", String.class, int.class, int.class);
    build.setAccessible(true);
    RemoteSearchRequest request =
        (RemoteSearchRequest)
            build.invoke(performer, "row", 10, RemoteSearchRequest.MAX_PATH_LENGTH);
    assertTrue(request.maxTtl() <= RemoteSearchRequest.MAX_PATH_LENGTH);
    assertEquals(request.ttl() + 1, request.maxTtl());
    Signature verifier = IdentityKeys.softwareSignature("Ed25519");
    verifier.initVerify(identity.ed25519().getPublic());
    verifier.update(request.queryCanonicalBytes());
    assertTrue(verifier.verify(request.signature()));
  }

  // --- helpers ---

  @Test
  void emptyForwarderFinalDoesNotDiscardMultipleHolderStreams() throws Exception {
    IdentityKeys hub = PowTestIdentities.next();
    IdentityKeys first = PowTestIdentities.next();
    IdentityKeys second = PowTestIdentities.next();
    FakeTransport transport = new FakeTransport();
    transport.stream =
        request ->
            List.of(
                signedChunk(request, hub, 0, true, null),
                signedChunk(request, first, 0, true, "first holder"),
                signedChunk(request, second, 1, true, "second suffix"),
                signedChunk(request, second, 0, false, "second prefix"));
    RecordingListener listener = new RecordingListener();
    DistributedSearchPerformer performer =
        new DistributedSearchPerformer(
            20,
            "holder",
            new InMemoryLocalIndex(),
            directoryWithVerifiedPeer(hub, "127.0.0.1", 6888),
            PowTestIdentities.next(),
            transport,
            1,
            10,
            10,
            1);
    performer.setListener(listener);
    performer.perform();
    assertEquals(3, listener.all().size());
    assertTrue(transport.listeners.isEmpty());
  }

  @Test
  void eachAnswerIsDeliveredAtOnceWhileTheSearchWaitsForMore() throws Exception {
    IdentityKeys hub = PowTestIdentities.next();
    IdentityKeys holder = PowTestIdentities.next();
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    index.upsert(torrent("local answer", 100L, 1));
    FakeTransport transport = new FakeTransport();
    transport.stream =
        request ->
            List.of(
                signedChunk(request, hub, 0, true, "direct answer"),
                signedChunk(request, holder, 0, true, "forwarded answer"));
    java.util.concurrent.CountDownLatch delivered = new java.util.concurrent.CountDownLatch(3);
    RecordingListener listener =
        new RecordingListener() {
          @Override
          public void onResults(long token, List<? extends SearchResult> rs) {
            super.onResults(token, rs);
            rs.forEach(r -> delivered.countDown());
          }
        };
    DistributedSearchPerformer performer =
        new DistributedSearchPerformer(
            24,
            "answer",
            index,
            directoryWithVerifiedPeer(hub, "127.0.0.1", 6888),
            PowTestIdentities.next(),
            transport,
            1,
            10,
            10,
            30);
    performer.setListener(listener);
    Thread search = new Thread(performer::perform);
    search.start();
    try {
      assertTrue(
          delivered.await(5, java.util.concurrent.TimeUnit.SECONDS),
          "results wait for the end of the search: " + listener.all());
      assertTrue(search.isAlive(), "other holders may still answer");
      assertEquals("local answer", listener.all().get(0).getDisplayName());
    } finally {
      performer.stop();
      search.join(5_000);
    }
    assertFalse(search.isAlive());
    assertTrue(transport.listeners.isEmpty());
  }

  @Test
  void directCompleteStreamReturnsWithoutWaitingForOverallDeadline() throws Exception {
    IdentityKeys holder = PowTestIdentities.next();
    FakeTransport transport = new FakeTransport();
    transport.stream = request -> List.of(signedChunk(request, holder, 0, true, "direct"));
    DistributedSearchPerformer performer =
        new DistributedSearchPerformer(
            21,
            "direct",
            new InMemoryLocalIndex(),
            directoryWithVerifiedPeer(holder, "127.0.0.1", 6888),
            PowTestIdentities.next(),
            transport,
            1,
            10,
            10,
            10,
            DynamicQueryConfig.withDesiredResults(1));
    RecordingListener listener = new RecordingListener();
    performer.setListener(listener);
    assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), performer::perform);
    assertEquals(1, listener.all().size());
    assertEquals(1, transport.sentRequests.get(0).ttl());
  }

  @Test
  void gapAndConflictingDuplicateNeverPublishPartialRows() throws Exception {
    IdentityKeys holder = PowTestIdentities.next();
    FakeTransport transport = new FakeTransport();
    transport.stream =
        request ->
            List.of(
                signedChunk(request, holder, 0, false, "first"),
                signedChunk(request, holder, 0, false, "conflict"),
                signedChunk(request, holder, 2, true, "last with gap"));
    DistributedSearchPerformer performer =
        new DistributedSearchPerformer(
            22,
            "row",
            new InMemoryLocalIndex(),
            directoryWithVerifiedPeer(holder, "127.0.0.1", 6888),
            PowTestIdentities.next(),
            transport,
            1,
            10,
            10,
            1);
    RecordingListener listener = new RecordingListener();
    performer.setListener(listener);
    performer.perform();
    assertTrue(listener.all().isEmpty());
  }

  @Test
  void anAnswerContradictedBeforeItsTurnIsNotDelivered() throws Exception {
    IdentityKeys hub = PowTestIdentities.next();
    IdentityKeys liar = PowTestIdentities.next();
    FakeTransport transport = new FakeTransport();
    transport.stream =
        request ->
            List.of(
                signedChunk(request, hub, 0, true, "honest row"),
                signedChunk(request, liar, 0, true, "one row"),
                signedChunk(request, liar, 0, true, "another row"));
    RecordingListener listener =
        new RecordingListener() {
          @Override
          public void onResults(long token, List<? extends SearchResult> rs) {
            super.onResults(token, rs);
            try { // the other answers arrive while the first one is shown
              transport.streamSent.await(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          }
        };
    DistributedSearchPerformer performer =
        new DistributedSearchPerformer(
            25,
            "row",
            new InMemoryLocalIndex(),
            directoryWithVerifiedPeer(hub, "127.0.0.1", 6888),
            PowTestIdentities.next(),
            transport,
            1,
            10,
            10,
            1);
    performer.setListener(listener);
    performer.perform();
    assertEquals(
        List.of("honest row"), listener.all().stream().map(SearchResult::getDisplayName).toList());
  }

  @Test
  void stopCancelsOwnedSendAndWakesSearchWait() throws Exception {
    IdentityKeys holder = PowTestIdentities.next();
    java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.CountDownLatch cancelled = new java.util.concurrent.CountDownLatch(1);
    DistributedSearchTransport transport =
        new DistributedSearchTransport() {
          @Override
          public boolean send(byte[] pub, int protocol, byte[] payload) {
            return false;
          }

          @Override
          public SendOperation createSend(byte[] pub, int protocol, byte[] payload, long deadline) {
            return new SendOperation() {
              public boolean execute() {
                entered.countDown();
                try {
                  cancelled.await();
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
                return false;
              }

              public void cancel() {
                cancelled.countDown();
              }
            };
          }

          public void addListener(PayloadListener listener) {}

          public void removeListener(PayloadListener listener) {}
        };
    DistributedSearchPerformer performer =
        new DistributedSearchPerformer(
            23,
            "row",
            new InMemoryLocalIndex(),
            directoryWithVerifiedPeer(holder, "127.0.0.1", 6888),
            PowTestIdentities.next(),
            transport,
            1,
            10,
            10,
            10);
    RecordingListener listener = new RecordingListener();
    performer.setListener(listener);
    Thread worker = new Thread(performer::perform);
    worker.start();
    try {
      assertTrue(entered.await(2, java.util.concurrent.TimeUnit.SECONDS));
      performer.stop();
      worker.join(1000);
      assertFalse(worker.isAlive());
      assertEquals(0, cancelled.getCount());
      assertTrue(listener.results.isEmpty());
    } finally {
      performer.stop();
      worker.interrupt();
      worker.join(1000);
    }
  }

  private static RemoteSearchResponse signedChunk(
      RemoteSearchRequest request, IdentityKeys identity, int index, boolean last, String name)
      throws Exception {
    RemoteSearchResponse.Builder builder =
        RemoteSearchResponse.builder()
            .nonce(request.nonce())
            .timestamp(System.currentTimeMillis() / 1000)
            .chunkIndex(index)
            .finalChunk(last)
            .signature(new byte[64]);
    if (name != null) {
      byte[] hash =
          java.security.MessageDigest.getInstance("SHA-1")
              .digest(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
      builder.addRow(hash, name, 1, 1, identity.ed25519PubRaw());
    }
    Signature signature = IdentityKeys.softwareSignature("Ed25519");
    signature.initSign(identity.ed25519().getPrivate());
    signature.update(builder.build().canonicalBytes());
    return builder.signature(signature.sign()).build();
  }

  private interface StreamResponses {
    List<RemoteSearchResponse> responses(RemoteSearchRequest request) throws Exception;
  }

  private static PeerDirectory emptyDirectory() {
    return new PeerDirectory(new NoOpKarmaCache());
  }

  private static PeerDirectory directoryWithVerifiedPeer(IdentityKeys peer, String host, int port) {
    PeerDirectory d = new PeerDirectory(new NoOpKarmaCache());
    d.upsertVerified(peer.ed25519PubRaw(), host, port);
    return d;
  }

  private static final AtomicInteger HASH_COUNTER = new AtomicInteger();

  private static LocalSharedTorrent torrent(String name, long size, int fileCount) {
    byte[] hash = new byte[20];
    int n = HASH_COUNTER.incrementAndGet();
    hash[0] = (byte) (n >>> 24);
    hash[1] = (byte) (n >>> 16);
    hash[2] = (byte) (n >>> 8);
    hash[3] = (byte) n;
    byte[] nodeId = new byte[20];
    byte[] pub = new byte[32];
    pub[31] = (byte) n;
    long now = System.currentTimeMillis() / 1000L;
    return new LocalSharedTorrent.Builder()
        .infoHash(hash)
        .name(name)
        .sizeBytes(size)
        .fileCount(fileCount)
        .filesJson("[]")
        .publisherNodeId(nodeId)
        .publisherEd25519Pub(pub)
        .publisherUtpPort(0)
        .addedAt(now)
        .lastSeenAt(now)
        .build();
  }

  private static class RecordingListener implements SearchListener {
    final List<List<SearchResult>> results = new CopyOnWriteArrayList<>();
    final List<Long> stoppedTokens = new CopyOnWriteArrayList<>();
    final List<SearchError> errors = new CopyOnWriteArrayList<>();
    final List<Long> errorTokens = new CopyOnWriteArrayList<>();

    /** Everything delivered so far, in the order it came. */
    List<SearchResult> all() {
      List<SearchResult> all = new ArrayList<>();
      results.forEach(all::addAll);
      return all;
    }

    @Override
    public void onResults(long token, List<? extends SearchResult> rs) {
      results.add(new ArrayList<>(rs));
    }

    @Override
    public void onStopped(long token) {
      stoppedTokens.add(token);
    }

    @Override
    public void onError(long token, SearchError error) {
      errors.add(error);
      errorTokens.add(token);
    }
  }

  private static final class InMemoryLocalIndex implements LocalIndex {
    private final List<LocalSharedTorrent> rows = Collections.synchronizedList(new ArrayList<>());

    @Override
    public void upsert(LocalSharedTorrent torrent) {
      rows.removeIf(r -> r.infoHashHex().equals(torrent.infoHashHex()));
      rows.add(torrent);
    }

    @Override
    public void delete(String infoHashHex) {
      rows.removeIf(r -> r.infoHashHex().equalsIgnoreCase(infoHashHex));
    }

    @Override
    public Optional<LocalSharedTorrent> get(String infoHashHex) {
      for (LocalSharedTorrent r : rows) {
        if (r.infoHashHex().equalsIgnoreCase(infoHashHex)) {
          return Optional.of(r);
        }
      }
      return Optional.empty();
    }

    @Override
    public List<LocalSharedTorrent> search(String query, int limit) {
      if (query == null || query.isEmpty()) {
        return Collections.emptyList();
      }
      String q = query.toLowerCase();
      List<LocalSharedTorrent> out = new ArrayList<>();
      for (LocalSharedTorrent r : rows) {
        if (r.name().toLowerCase().contains(q)) {
          out.add(r);
          if (out.size() >= limit) break;
        }
      }
      return out;
    }

    @Override
    public void markPublished(String infoHashHex, long timestamp) {}

    @Override
    public List<String> needsRepublish(long nowSec, long thresholdSec) {
      return Collections.emptyList();
    }

    @Override
    public void updateLastSeen(String infoHashHex, long ts) {}

    @Override
    public int size() {
      return rows.size();
    }
  }

  private static final class NoOpKarmaCache extends PeerKarmaCache {
    NoOpKarmaCache() {
      super(new RemoteKarmaChainFetcher(new NoOpKarmaSource()));
    }

    @Override
    public long participation(byte[] peerPub) {
      return 0;
    }
  }

  private static final class NoOpKarmaSource implements KarmaChainSource {
    @Override
    public com.frostwire.jlibtorrent.Entry fetchManifest(byte[] peerPub) {
      return null;
    }
  }

  /**
   * Fake transport that delivers mock responses asynchronously via a background thread. Two modes:
   *
   * <ul>
   *   <li>{@code addResponse}: delivers a pre-built signed response.
   *   <li>{@code setSearchService}: routes the request through a real {@link RelaySearchService}
   *       for end-to-end testing.
   * </ul>
   */
  private static final class FakeTransport implements DistributedSearchTransport {
    private final Map<String, PeerResponse> responses = new ConcurrentHashMap<>();
    private final Map<String, RelaySearchService> services = new ConcurrentHashMap<>();
    private final List<PayloadListener> listeners = new CopyOnWriteArrayList<>();
    final List<RemoteSearchRequest> sentRequests = new CopyOnWriteArrayList<>();
    final List<String> events = new CopyOnWriteArrayList<>();
    private boolean deliverResponsesSynchronously;
    private StreamResponses stream;
    final java.util.concurrent.CountDownLatch streamSent =
        new java.util.concurrent.CountDownLatch(1);

    void deliverResponsesSynchronously() {
      deliverResponsesSynchronously = true;
    }

    void addResponse(byte[] peerPub, IdentityKeys signer, String name, long size, int fileCount) {
      responses.put(
          Hex.encode(peerPub), new PeerResponse(signer, name, size, fileCount, null, null));
    }

    void addResponse(
        byte[] peerPub,
        IdentityKeys signer,
        byte[] infoHash,
        String name,
        long size,
        int fileCount) {
      responses.put(
          Hex.encode(peerPub), new PeerResponse(signer, name, size, fileCount, infoHash, null));
    }

    void addResponseWithMatchedFile(
        byte[] peerPub,
        IdentityKeys signer,
        String name,
        long size,
        int fileCount,
        String matchedFile) {
      responses.put(
          Hex.encode(peerPub), new PeerResponse(signer, name, size, fileCount, null, matchedFile));
    }

    void setSearchService(byte[] peerPub, RelaySearchService service) {
      services.put(Hex.encode(peerPub), service);
    }

    @Override
    public void ensureRoute(byte[] peerPub, String host, int rudpPort, long capabilities) {
      events.add("route:" + Hex.encode(peerPub) + "@" + host + ":" + rudpPort);
    }

    @Override
    public boolean send(byte[] targetPub, int protocolId, byte[] payload) {
      events.add("send:" + Hex.encode(targetPub));
      RemoteSearchRequest request = SearchPayloadCodec.decodeRequest(payload);
      if (request != null) {
        sentRequests.add(request);
      }
      if (stream != null && request != null) {
        try {
          for (RemoteSearchResponse response : stream.responses(request)) {
            for (PayloadListener listener : listeners) {
              listener.onPayload(
                  targetPub,
                  SearchPayloadCodec.encodeResponse(response),
                  System.currentTimeMillis());
            }
          }
          streamSent.countDown();
          return true;
        } catch (Exception e) {
          throw new RuntimeException(e);
        }
      }
      String key = Hex.encode(targetPub);
      PeerResponse pr = responses.get(key);
      RelaySearchService svc = services.get(key);
      if (pr == null && svc == null) {
        return true; // accepted but no response will come
      }
      if (request == null) {
        return false;
      }
      Runnable deliverResponse =
          () -> {
            try {
              byte[] responseBytes;
              if (svc != null) {
                Optional<RemoteSearchResponse> response = svc.handle(request);
                if (response.isEmpty()) {
                  return;
                }
                responseBytes = SearchPayloadCodec.encodeResponse(response.get());
              } else {
                RemoteSearchResponse response = pr.signFor(request);
                responseBytes = SearchPayloadCodec.encodeResponse(response);
              }
              for (PayloadListener l : listeners) {
                l.onPayload(targetPub, responseBytes, System.currentTimeMillis());
              }
            } catch (Exception e) {
              // swallow — fail-closed
            }
          };
      if (deliverResponsesSynchronously) {
        deliverResponse.run();
        return true;
      }
      Thread t = new Thread(deliverResponse, "fake-transport-" + key.substring(0, 8));
      t.setDaemon(true);
      t.start();
      return true;
    }

    @Override
    public void addListener(PayloadListener listener) {
      listeners.add(listener);
    }

    @Override
    public void removeListener(PayloadListener listener) {
      listeners.remove(listener);
    }
  }

  private static final class PeerResponse {
    final IdentityKeys signer;
    final String name;
    final long size;
    final int fileCount;
    final byte[] fixedInfoHash;
    final String matchedFile;

    PeerResponse(
        IdentityKeys signer,
        String name,
        long size,
        int fileCount,
        byte[] fixedInfoHash,
        String matchedFile) {
      this.signer = signer;
      this.name = name;
      this.size = size;
      this.fileCount = fileCount;
      this.fixedInfoHash = fixedInfoHash;
      this.matchedFile = matchedFile;
    }

    RemoteSearchResponse signFor(RemoteSearchRequest request) throws Exception {
      byte[] infoHash = fixedInfoHash != null ? fixedInfoHash.clone() : newInfoHash();
      RemoteSearchResponse unsigned =
          RemoteSearchResponse.builder()
              .nonce(request.nonce())
              .timestamp(System.currentTimeMillis() / 1000L)
              .addRow(infoHash, name, size, fileCount, signer.ed25519PubRaw(), null, matchedFile)
              .signature(new byte[64])
              .build();
      Signature sig = Signature.getInstance("Ed25519");
      sig.initSign(signer.ed25519().getPrivate());
      sig.update(unsigned.canonicalBytes());
      return RemoteSearchResponse.builder()
          .nonce(request.nonce())
          .timestamp(unsigned.timestamp())
          .addRow(infoHash, name, size, fileCount, signer.ed25519PubRaw(), null, matchedFile)
          .signature(sig.sign())
          .build();
    }

    private static byte[] newInfoHash() {
      byte[] h = new byte[20];
      int n = HASH_COUNTER.incrementAndGet();
      h[0] = (byte) (n >>> 24);
      h[1] = (byte) (n >>> 16);
      h[2] = (byte) (n >>> 8);
      h[3] = (byte) n;
      return h;
    }
  }
}
