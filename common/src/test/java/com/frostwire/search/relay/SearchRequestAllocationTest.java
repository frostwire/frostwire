/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import static org.junit.jupiter.api.Assertions.*;

import com.frostwire.search.relay.icebridge.MeshProtocolId;
import com.frostwire.search.relay.icebridge.client.IncomingSearchRequestHandler;
import com.frostwire.util.Hex;
import java.lang.management.ManagementFactory;
import java.security.Signature;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SearchRequestAllocationTest {
  private static long allocatedBytes() {
    return ((com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean())
        .getThreadAllocatedBytes(Thread.currentThread().threadId());
  }

  private static PeerDirectory directory() {
    return new PeerDirectory(new PeerKarmaCache(new RemoteKarmaChainFetcher(k -> null)));
  }

  @Test
  void routingUsesOwnedDigestsAndRanksByNormalizedHits() throws Exception {
    PeerDirectory peers = directory();
    byte[] full = PowTestIdentities.get(0).ed25519PubRaw();
    byte[] partial = PowTestIdentities.get(1).ed25519PubRaw();
    byte[] miss = PowTestIdentities.get(2).ed25519PubRaw();
    byte[] frame = IndexDigest.build(List.of("live concert cafe")).toBytes();
    peers.setIndexDigest(full, frame);
    peers.setClusterDigest(full, frame);
    Arrays.fill(frame, (byte) 0);
    peers.setIndexDigest(partial, IndexDigest.build(List.of("live concert")).toBytes());
    peers.setIndexDigest(miss, IndexDigest.build(List.of("live")).toBytes());
    for (byte[] exported : peers.leafIndexDigests()) {
      Arrays.fill(exported, (byte) 0);
    }
    String query = "Live concert Café";
    assertTrue(peers.clusterAllows(full, IndexDigest.tokenize(query)));
    List<PeerDirectory.PeerInfo> holders = peers.matchingHolders(query, 3, Set.of());
    assertEquals(2, holders.size());
    assertArrayEquals(full, holders.get(0).peerPub());
    assertArrayEquals(partial, holders.get(1).peerPub());
  }

  @Test
  void forwardDoesNotCopyEveryDigestWhileRankingHolders() throws Exception {
    IdentityKeys requester = IdentityKeys.generate(0);
    IdentityKeys relay = IdentityKeys.generate(0);
    byte[] pub = requester.ed25519PubRaw();
    PeerDirectory peers = directory();
    byte[] digest = IndexDigest.build(List.of("concert live")).toBytes();
    for (int i = 0; i < 32; i++) {
      peers.setIndexDigest(PowTestIdentities.get(i).ed25519PubRaw(), digest);
    }
    assertEquals(32, peers.digestCount());
    EmptyLocalIndex index = new EmptyLocalIndex();
    Capture transport = new Capture();
    IncomingSearchRequestHandler handler =
        new IncomingSearchRequestHandler(
            transport,
            new RelaySearchService(index, relay, new RateLimiter(50, 50)),
            peers,
            relay,
            index);
    handler.setMaxForwardTargets(1);
    // Warm up the codec, provider and handler. Each request must pass replay admission.
    for (int i = 0; i < 10; i++) {
      byte[] nonce = new byte[32];
      nonce[0] = (byte) i;
      RemoteSearchRequest.Builder request =
          RemoteSearchRequest.builder()
              .keywords("concert live")
              .nonce(nonce)
              .requesterPub(pub)
              .ttl(2)
              .path(new byte[][] {pub})
              .timestamp(System.currentTimeMillis() / 1000L)
              .signature(new byte[64]);
      Signature signer = IdentityKeys.softwareSignature("Ed25519");
      signer.initSign(requester.ed25519().getPrivate());
      signer.update(request.build().canonicalBytes());
      byte[] payload = SearchPayloadCodec.encodeRequest(request.signature(signer.sign()).build());
      long before = allocatedBytes();
      handler.onPayload(pub, payload, 0, MeshProtocolId.SEARCH);
      long allocated = allocatedBytes() - before;
      assertEquals(i + 1, transport.sends);
      assertEquals(1, SearchPayloadCodec.decodeRequest(transport.last).ttl());
      if (i == 9) {
        assertTrue(allocated < 512 * 1024, "bytes per forwarded search: " + allocated);
        handler.onPayload(pub, payload, 0, MeshProtocolId.SEARCH);
        assertEquals(i + 1, transport.sends);
      }
    }
  }

  @Test
  void signingDoesNotReencodeEachFieldSeveralTimes() {
    RemoteSearchResponse.Builder builder =
        RemoteSearchResponse.builder().nonce(new byte[32]).signature(new byte[64]);
    for (int i = 0; i < 25; i++) {
      builder.addRow(
          new byte[20], "Concert Live Recording " + i, 617283900, 50, new byte[32], new byte[20]);
    }
    RemoteSearchResponse response = builder.build();
    byte[] expected = response.canonicalBytes();
    long before = allocatedBytes();
    byte[] actual = response.canonicalBytes();
    long allocated = allocatedBytes() - before;
    assertArrayEquals(expected, actual);
    assertTrue(allocated < 64 * 1024, "bytes per 25-row signing input: " + allocated);
  }

  @Test
  void signedBytesMatchPreChangeResponses() {
    for (int version = 2; version <= 4; version++) {
      RemoteSearchResponse response =
          RemoteSearchResponse.builder()
              .nonce(new byte[] {1, 2})
              .timestamp(123)
              .signature(new byte[64])
              .version(version)
              .chunkIndex(2)
              .finalChunk(false)
              .addRow(
                  new byte[20],
                  "café 🎵",
                  12345678901L,
                  42,
                  new byte[32],
                  new byte[20],
                  "音/曲",
                  List.of("host:1", "host:2"),
                  true)
              .addRow(new byte[20], "abc", 0, 1, new byte[32])
              .build();
      String hash =
          version == 4
              ? "577a3017a5d7a7e1e62bdfe593e637123e93a1edcd7e9c76e6017076b847cebc"
              : "11a9d12f6d6169a7cb4fb55e0e4fe68ef396a676694110315b9b0209b328f7ad";
      assertEquals(
          "0000000" + version + "000000020102000000000000007b" + hash + "0000000200",
          Hex.encode(response.canonicalBytes()));
    }
  }

  private static final class Capture implements DistributedSearchTransport {
    int sends;
    byte[] last;

    @Override
    public boolean send(byte[] target, int protocol, byte[] payload) {
      sends++;
      last = payload;
      return true;
    }

    @Override
    public void addListener(PayloadListener listener) {}

    @Override
    public void removeListener(PayloadListener listener) {}
  }
}
