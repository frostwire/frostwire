/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p.dht;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.util.Bencode;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DhtNodeTest {
  private static final byte[] TARGET = new byte[20];
  private static final byte[] TX = {1, 2};
  private long now;
  private final Map<ByteBuffer, Endpoint> network = new HashMap<>();
  private final Endpoint a = new Endpoint(1);
  private final Endpoint b = new Endpoint(2);
  private final Endpoint c = new Endpoint(3);
  private final Endpoint peer = new Endpoint(4);
  private final List<byte[]> found = new ArrayList<>();

  private record Frame(byte[] sender, int from, int to, byte[] data) {}

  private final class Endpoint implements Datagrams {
    final byte[] hash = new byte[32];
    final int port;
    final DhtNode node;
    final Queue<Frame> inbox = new ArrayDeque<>();
    final List<String> sent = new ArrayList<>();

    Endpoint(int n) {
      hash[0] = (byte) n;
      hash[1] = (byte) (n >>> 8);
      port = 40000 + n;
      node = new DhtNode(hash, port, this, () -> now, true);
      network.put(Contact.key(hash), this);
    }

    @Override
    public void send(
        byte[] destination, int to, boolean signed, byte[] payload, BooleanSupplier allowed) {
      assertTrue(allowed.getAsBoolean());
      Endpoint recipient = network.get(Contact.key(destination));
      assertEquals(recipient.port + (signed ? 0 : 1), to);
      sent.add(new Krpc(payload, signed).method);
      recipient.inbox.add(new Frame(signed ? hash : null, port, to, payload));
    }

    @Override
    public boolean poll(Receiver receiver) {
      Frame f = inbox.poll();
      if (f == null) return false;
      receiver.receive(f.sender, f.from, f.to, f.data);
      return true;
    }

    void bootstrap(Endpoint other) {
      assertTrue(node.ping(other.hash, other.port));
      other.node.tick();
      node.tick();
      assertTrue(node.snapshot().length >= 54);
    }

    byte[] id() {
      byte[] id = Arrays.copyOf(hash, 20);
      id[4] = (byte) (port >>> 8);
      id[5] = (byte) port;
      return id;
    }

    Krpc request(Endpoint to, String method, Map<String, Object> fields) {
      byte[] reply = requestBytes(to, method, fields);
      if (reply == null) return null;
      Krpc response = new Krpc(reply, false);
      assertArrayEquals(TX, response.transaction);
      return response;
    }

    byte[] requestBytes(Endpoint to, String method, Map<String, Object> fields) {
      boolean signed = !"announce_peer".equals(method);
      byte[] data = Bencode.encode(Map.of("t", TX, "y", "q", "q", method, "a", fields));
      to.inbox.add(new Frame(signed ? hash : null, port, to.port + (signed ? 0 : 1), data));
      to.node.tick();
      Frame f = inbox.poll();
      if (f == null) return null;
      assertNull(f.sender);
      return f.data;
    }
  }

  private Krpc announce(byte[] token, byte[] target) {
    return peer.request(
        c,
        "announce_peer",
        Map.of("id", peer.id(), "info_hash", target, "token", token, "port", 6881, "seed", 1));
  }

  @Test
  void announcesOnlyToFourClosestTokenIssuersAfterSearch() {
    List<Endpoint> responders = new ArrayList<>();
    for (int i = 10; i >= 5; i--) {
      Endpoint endpoint = new Endpoint(i);
      responders.add(endpoint);
      a.bootstrap(endpoint);
    }
    byte[] target = TARGET.clone();
    target[0] = 11; // XOR order 10, 9, 8, 7, 6, 5
    assertTrue(a.node.lookup(target, () -> true, found::add, () -> I2pDht.State.DOWNLOAD));
    for (int round = 0; round < 2; round++) {
      assertFalse(a.sent.contains("announce_peer"));
      for (Endpoint endpoint : responders) endpoint.node.tick();
      a.node.tick();
    }
    assertFalse(a.node.searching());
    assertEquals(4, a.sent.stream().filter("announce_peer"::equals).count());
    for (Endpoint endpoint : responders) {
      assertEquals(endpoint.hash[0] >= 7, !endpoint.inbox.isEmpty());
      endpoint.node.tick();
      Krpc reply =
          peer.request(
              endpoint, "get_peers", Map.of("id", peer.id(), "info_hash", target, "noseed", 1));
      if (endpoint.hash[0] >= 7) assertArrayEquals(a.hash, reply.peers.get(0));
      else assertTrue(reply.peers.isEmpty());
    }
  }

  @Test
  void literalWireVectorsCheckOrderingAndBinaryPort() {
    byte[] id = "ABCDEFGHIJKLMNOPQRST".getBytes(StandardCharsets.US_ASCII);
    byte[] hash = "ABCDDGabcdefghijklmnopqrstuvwxyz".getBytes(StandardCharsets.US_ASCII);
    byte[] tx = "xx".getBytes(StandardCharsets.US_ASCII);
    assertArrayEquals(
        "d1:ad2:id20:ABCDEFGHIJKLMNOPQRSTe1:q4:ping1:t2:xx1:y1:qe"
            .getBytes(StandardCharsets.US_ASCII),
        Krpc.query(id, tx, null));
    String reply =
        "d1:rd2:id20:ABCDEFGHIJKLMNOPQRST5:nodes54:ABCDEFGHIJKLMNOPQRSTABCDDGabcdefghijklmnopqrstuvwxyz"
            + "\001\001e1:t2:xx1:y1:re";
    Krpc parsed = new Krpc(reply.getBytes(StandardCharsets.US_ASCII), false);
    Contact contact = parsed.nodes.get(0);
    assertArrayEquals(id, contact.id);
    assertArrayEquals(hash, contact.destination());
    assertEquals(257, contact.port);
  }

  @Test
  void expiredTokenCannotAdvertise() {
    Krpc grant = peer.request(c, "get_peers", Map.of("id", peer.id(), "info_hash", TARGET));
    now += 11 * 60_000;
    assertNull(announce(grant.token, TARGET));
    assertTrue(
        a.request(c, "get_peers", Map.of("id", a.id(), "info_hash", TARGET)).peers.isEmpty());
  }

  @Test
  void discoversPeerAcrossReferralAndNeverAnnounces() {
    assertFalse(a.node.lookup(TARGET, () -> true, found::add));
    a.bootstrap(b);
    b.bootstrap(c);
    Krpc grant = peer.request(c, "get_peers", Map.of("id", peer.id(), "info_hash", TARGET));
    byte[] wrong = TARGET.clone();
    wrong[0] = 1;
    assertNull(announce(grant.token, wrong));
    assertNotNull(announce(grant.token, TARGET));
    assertNull(announce(grant.token, TARGET));
    assertTrue(a.node.lookup(TARGET, () -> true, found::add));
    b.node.tick();
    a.node.tick();
    c.node.tick();
    a.node.tick();
    assertEquals(1, found.size());
    assertArrayEquals(peer.hash, found.get(0));
    assertEquals(List.of("ping", "get_peers", "get_peers"), a.sent);
    assertTrue(
        a.request(c, "get_peers", Map.of("id", a.id(), "info_hash", TARGET, "noseed", 1))
            .peers
            .isEmpty());
    now += 31 * 60_000;
    assertTrue(
        a.request(c, "get_peers", Map.of("id", a.id(), "info_hash", TARGET)).peers.isEmpty());
  }

  @Test
  void findNodeReturnsOnlyTheExactMatch() {
    b.bootstrap(c);
    b.bootstrap(peer);
    byte[] exact = Contact.read(ByteBuffer.wrap(b.node.snapshot())).id;
    Krpc response = a.request(b, "find_node", Map.of("id", a.id(), "target", exact));
    assertEquals(1, response.nodes.size());
    assertArrayEquals(exact, response.nodes.get(0).id);
  }

  @Test
  void onlyEligiblePeerReceivesEmptyValuesInsteadOfReferrals() {
    c.bootstrap(b);
    Map<String, Object> args = Map.of("id", peer.id(), "info_hash", TARGET);
    Krpc grant = peer.request(c, "get_peers", args);
    assertNotNull(announce(grant.token, TARGET));
    byte[] reply = peer.requestBytes(c, "get_peers", args);
    Map<String, Object> response = Bencode.asDictionary(Bencode.decodeDictionary(reply).get("r"));
    assertNotNull(response.get("token"));
    assertEquals(List.of(), response.get("values"));
    assertFalse(response.containsKey("nodes"));
    Krpc filtered =
        peer.request(c, "get_peers", Map.of("id", peer.id(), "info_hash", TARGET, "noseed", 1));
    assertEquals(1, filtered.nodes.size());
  }

  @Test
  void findNodeOrdersByUnsignedXorAndExcludesRequester() {
    b.bootstrap(c);
    b.bootstrap(peer);
    byte[] target = new byte[20];
    target[0] = 4;
    Krpc response = a.request(b, "find_node", Map.of("id", a.id(), "target", target));
    assertEquals(2, response.nodes.size());
    assertArrayEquals(peer.hash, response.nodes.get(0).destination());
    assertArrayEquals(c.hash, response.nodes.get(1).destination());
    assertNull(response.token);
  }

  @Test
  void permissionRevokedBeforeReferralOrResult() {
    a.bootstrap(b);
    b.bootstrap(c);
    AtomicBoolean allowed = new AtomicBoolean();
    assertFalse(a.node.lookup(TARGET, allowed::get, found::add));
    allowed.set(true);
    assertTrue(a.node.lookup(TARGET, allowed::get, found::add));
    b.node.tick();
    allowed.set(false);
    a.node.tick();
    assertTrue(c.inbox.isEmpty());
    allowed.set(true);
    assertTrue(a.node.lookup(TARGET, allowed::get, found::add));
    Krpc query = new Krpc(b.inbox.remove().data, true);
    inject(query.transaction, queryId(), List.of(peer.hash));
    allowed.set(false);
    a.node.tick();
    assertTrue(found.isEmpty());
    assertEquals(List.of("ping", "get_peers", "get_peers"), a.sent);
  }

  private byte[] queryId() {
    return Contact.read(ByteBuffer.wrap(a.node.snapshot())).id;
  }

  private void inject(byte[] tx, byte[] id, List<byte[]> values) {
    byte[] packet =
        Bencode.encode(Map.of("y", "r", "t", tx, "r", Map.of("id", id, "values", values)));
    a.inbox.add(new Frame(null, b.port, a.port + 1, packet));
  }

  @Test
  void rejectsUnmatchedMalformedAndReplayedRepliesWithoutLosingTransaction() {
    a.bootstrap(b);
    assertTrue(a.node.lookup(TARGET, () -> true, found::add));
    Krpc query = new Krpc(b.inbox.remove().data, true);
    byte[] id = queryId();
    inject(TX, id, List.of(peer.hash));
    inject(query.transaction, c.id(), List.of(peer.hash));
    inject(query.transaction, id, List.of(peer.hash, new byte[31]));
    a.node.tick();
    assertTrue(found.isEmpty());
    inject(query.transaction, id, List.of(peer.hash, peer.hash));
    inject(query.transaction, id, List.of(c.hash));
    a.node.tick();
    assertEquals(1, found.size());
    assertArrayEquals(peer.hash, found.get(0));
  }

  @Test
  void malformedPacketsCannotPopulateRoutingTableOrElicitReplies() {
    byte[] good = Krpc.query(a.id(), TX, TARGET);
    for (int n = 0; n < good.length; n++) {
      b.inbox.add(new Frame(a.hash, a.port, b.port, Arrays.copyOf(good, n)));
      b.node.tick();
    }
    for (byte[] invalid :
        List.of(
            new byte[4097],
            Krpc.query(a.id(), new byte[17], TARGET),
            Krpc.query(c.id(), TX, TARGET),
            Krpc.query(a.id(), TX, new byte[21]),
            Krpc.query(new byte[19], TX, TARGET))) {
      b.inbox.add(new Frame(a.hash, a.port, b.port, invalid));
    }
    b.inbox.add(new Frame(null, a.port, b.port + 1, good));
    b.inbox.add(new Frame(a.hash, a.port, b.port + 1, good));
    b.node.tick();
    assertEquals(0, b.node.snapshot().length);
    assertTrue(a.inbox.isEmpty());
    for (byte[] bad : List.of(new byte[53], new byte[54], new byte[54 * 9])) {
      byte[] data =
          Bencode.encode(Map.of("y", "r", "t", TX, "r", Map.of("id", a.id(), "nodes", bad)));
      assertThrows(IllegalArgumentException.class, () -> new Krpc(data, false));
    }
  }

  @Test
  void restartLoadsOnlyCompactContacts(@TempDir Path dir) throws IOException {
    ContactStore store = new ContactStore(dir);
    store.load(a.node);
    a.bootstrap(b);
    store.save(a.node);
    store.load(c.node);
    assertArrayEquals(a.node.snapshot(), c.node.snapshot());
    assertTrue(c.node.lookup(TARGET, () -> true, found::add));
    assertEquals(List.of("get_peers"), c.sent);
    store.save(c.node);
    Path file = dir.resolve("frostwire-i2p.dht");
    assertEquals(54, Files.size(file));
    Files.write(file, new byte[54 * 257]);
    store.load(peer.node);
    assertEquals(0, peer.node.snapshot().length);
  }

  @Test
  void boundedRoutingSnapshotAndTimeout() {
    for (int i = 5; i < 270; i++) {
      Endpoint e = new Endpoint(i);
      assertNotNull(e.request(b, "ping", Map.of("id", e.id())));
    }
    byte[] data = b.node.snapshot();
    assertEquals(256 * 54, data.length);
    a.node.restore(Arrays.copyOf(data, data.length - 1));
    assertEquals(0, a.node.snapshot().length);
    a.node.restore(data);
    assertArrayEquals(data, a.node.snapshot());
    assertTrue(a.node.lookup(TARGET, () -> true, found::add));
    assertFalse(a.node.lookup(TARGET, () -> true, found::add));
    assertEquals(3, a.sent.size());
    for (int i = 0; i < 10; i++) {
      now += 31_000;
      a.node.tick();
    }
    assertEquals(24, a.sent.size());
    assertEquals((256 - 24) * 54, a.node.snapshot().length);
    assertTrue(a.node.lookup(TARGET, () -> true, found::add));
  }
}
