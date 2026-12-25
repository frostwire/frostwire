/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Adapted from I2PSnark DHT by zzz (GPLv2, NodeInfo from zzzot, relicensed to GPLv2).
 *     I2PSnark Copyright (C) 2003 Mark J. Wielaard. GPLv2 or any later version
 *     per I2P LICENSE.txt. FrostWire modifications by Angel Leon.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p.dht;

import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Single worker, driven by tick() with a monotonic millisecond clock. One lookup at a time, no
 * backlog. Only directly heard contacts are shared. Referrals stay local to the search until a
 * matching reply arrives. Discard the node and transport when I2P is disabled.
 */
final class DhtNode {
  static final int MAX_CONTACTS = 256;
  private static final int MAX_QUERIES = 24;
  private static final int PARALLEL = 3;
  private static final int MAX_GRANTS = 512;
  private static final int MAX_ADVERTISEMENTS = 1024;
  private static final int MAX_PACKETS_PER_TICK = 32;
  private static final long TIMEOUT = 30_000;
  private static final long TOKEN_LIFETIME = 10 * 60_000;
  private static final long PEER_LIFETIME = 30 * 60_000;
  private static final int ANNOUNCE_PEERS = 4; // I2PSnark TrackerClient
  private final boolean shared;
  private final SecureRandom random = new SecureRandom();
  private final Contact self;
  private final Datagrams wire;
  private final LongSupplier clock;
  private final Map<ByteBuffer, Contact> known = new LinkedHashMap<>();
  private final Map<ByteBuffer, Grant> tokens = new LinkedHashMap<>();
  private final Map<PeerKey, Advertisement> tracker = new LinkedHashMap<>();
  private final Map<ByteBuffer, Request> requests = new HashMap<>();
  private Search search;

  private record Request(ByteBuffer hash, int port, Contact expected, long expires) {}

  private record Grant(Contact sender, ByteBuffer target, long expires) {}

  private record PeerKey(ByteBuffer target, ByteBuffer hash) {}

  private record Advertisement(Contact sender, boolean seed, long expires) {}

  private record Offer(Contact contact, byte[] token, long expires) {}

  private static final class Search {
    final byte[] target;
    final BooleanSupplier allowed;
    final Consumer<byte[]> result;
    final Supplier<I2pDht.State> announce;
    final List<Offer> offers = new ArrayList<>();
    final Map<ByteBuffer, Contact> candidates = new HashMap<>();
    final Set<ByteBuffer> tried = new HashSet<>();
    final Set<ByteBuffer> found = new HashSet<>();

    Search(
        byte[] target,
        BooleanSupplier allowed,
        Consumer<byte[]> result,
        Supplier<I2pDht.State> announce) {
      this.announce = announce;
      this.target = Krpc.bytes(target, 20).clone();
      this.allowed = allowed;
      this.result = result;
    }
  }

  DhtNode(byte[] destination, int port, Datagrams wire, LongSupplier clock, boolean shared) {
    this.shared = shared;
    self = Contact.local(destination, port, random);
    this.wire = wire;
    this.clock = clock;
  }

  /** Bootstrap from a peer PORT message. A destination hash alone lacks the query port. */
  boolean ping(byte[] destination, int port) {
    ByteBuffer hash = Contact.key(Krpc.bytes(destination, 32));
    if (hash.equals(self.hash) || port < 1 || port > 65534 || requests.size() >= PARALLEL)
      return false;
    send(hash, port, null);
    return true;
  }

  boolean searching() {
    return search != null;
  }

  boolean hasContacts() {
    return !known.isEmpty();
  }

  /** Recheck I2P, torrent policy and metadata before each send and result. */
  boolean lookup(byte[] infoHash, BooleanSupplier allowed, Consumer<byte[]> result) {
    return lookup(infoHash, allowed, result, null);
  }

  boolean lookup(
      byte[] infoHash,
      BooleanSupplier allowed,
      Consumer<byte[]> result,
      Supplier<I2pDht.State> announce) {
    if (search != null || known.isEmpty() || !allowed.getAsBoolean()) return false;
    search = new Search(infoHash, allowed, result, shared ? announce : null);
    search.candidates.putAll(known);
    advance();
    return true;
  }

  void tick() {
    long now = clock.getAsLong();
    // Stop sharing unreachable nodes. A signed query may have refreshed the same
    // destination since this request went out, in which case retain that newer contact.
    requests
        .values()
        .removeIf(
            r -> {
              if (now < r.expires) return false;
              if (r.expected != null) known.remove(r.hash, r.expected);
              return true;
            });
    tokens.values().removeIf(g -> now >= g.expires);
    tracker.values().removeIf(a -> now >= a.expires);
    for (int i = 0; i < MAX_PACKETS_PER_TICK; i++) {
      if (!wire.poll(this::receive)) break;
    }
    advance();
  }

  private void advance() {
    if (search == null) return;
    while (requests.size() < PARALLEL
        && search.tried.size() < MAX_QUERIES
        && search.found.size() < Krpc.MAX_PEERS) {
      Contact next = null;
      for (Contact c : search.candidates.values()) {
        if (!search.tried.contains(c.hash)
            && (next == null || c.compareDistance(next, search.target) < 0)) next = c;
      }
      if (next == null) break;
      if (!search.allowed.getAsBoolean()) {
        cancel();
        return;
      }
      search.tried.add(next.hash);
      send(next.hash, next.port, next);
    }
    if (!search.allowed.getAsBoolean()) {
      cancel();
    } else if (requests.isEmpty() || search.found.size() >= Krpc.MAX_PEERS) {
      Search completed = search;
      cancel();
      announce(completed);
    }
  }

  // Offers belong only to this search and destination. Raw acknowledgments need no retries.
  private void announce(Search completed) {
    completed.offers.sort((a, b) -> a.contact.compareDistance(b.contact, completed.target));
    int sent = 0;
    for (Offer offer : completed.offers) {
      if (clock.getAsLong() >= offer.expires) continue;
      if (!completed.allowed.getAsBoolean()) return;
      I2pDht.State state = completed.announce.get();
      if (!state.canAnnounce()) return;
      wire.send(
          offer.contact.destination(),
          offer.contact.port + 1,
          false,
          Krpc.announce(
              self.id, nonce(), completed.target, offer.token, state == I2pDht.State.SEED),
          () -> completed.allowed.getAsBoolean() && completed.announce.get() == state);
      if (++sent == ANNOUNCE_PEERS) return;
    }
  }

  void cancel() {
    requests.values().removeIf(r -> r.expected != null);
    search = null;
  }

  private void send(ByteBuffer hash, int port, Contact expected) {
    byte[] tx = nonce();
    requests.put(Contact.key(tx), new Request(hash, port, expected, clock.getAsLong() + TIMEOUT));
    byte[] destination = new byte[32];
    hash.duplicate().get(destination);
    wire.send(
        destination,
        port,
        true,
        Krpc.query(self.id, tx, expected == null ? null : search.target),
        expected == null ? () -> true : search.allowed);
  }

  private byte[] nonce() {
    byte[] bytes = new byte[8];
    random.nextBytes(bytes);
    return bytes;
  }

  private void receive(byte[] sender, int from, int to, byte[] payload) {
    boolean signed = sender != null;
    if (to != (signed ? self.port : self.port + 1) || from < 1 || from > 65534) return;
    Krpc packet;
    Contact contact;
    try {
      packet = new Krpc(payload, signed);
      contact = signed ? new Contact(packet.id, sender, from) : null;
    } catch (IllegalArgumentException malformed) {
      return;
    }
    if (contact != null) {
      if (contact.hash.equals(self.hash)) return;
      remember(contact);
      answer(packet, contact);
    } else if ("reply".equals(packet.method)) {
      reply(packet, from);
    } else {
      acceptAnnouncement(packet, from);
    }
  }

  private void reply(Krpc packet, int from) {
    ByteBuffer tx = Contact.key(packet.transaction);
    Request r = requests.get(tx);
    if (r == null
        || r.port != from
        || clock.getAsLong() >= r.expires
        || packet.hasResults != (r.expected != null)) return;
    Contact source;
    if (r.expected == null) {
      byte[] hash = new byte[32];
      r.hash.duplicate().get(hash);
      try {
        source = new Contact(packet.id, hash, from);
      } catch (IllegalArgumentException invalid) {
        return;
      }
    } else {
      source = r.expected;
      if (!Arrays.equals(packet.id, source.id)) return;
    }
    requests.remove(tx);
    remember(source);
    if (r.expected == null) return;
    Search active = search;
    if (active.announce != null && packet.token != null) {
      active.offers.add(new Offer(source, packet.token, clock.getAsLong() + TOKEN_LIFETIME));
    }
    // At most MAX_CONTACTS initial contacts and K referrals per query.
    for (Contact c : packet.nodes) {
      if (!c.hash.equals(self.hash)) active.candidates.putIfAbsent(c.hash, c);
    }
    for (byte[] peer : packet.peers) {
      if (search != active
          || !active.allowed.getAsBoolean()
          || active.found.size() >= Krpc.MAX_PEERS) break;
      ByteBuffer key = Contact.key(peer);
      if (!key.equals(self.hash) && active.found.add(key)) active.result.accept(peer);
    }
  }

  private void answer(Krpc q, Contact sender) {
    Map<String, Object> response = new HashMap<>();
    if ("get_peers".equals(q.method)) {
      byte[] token = nonce();
      ByteBuffer target = Contact.key(q.target);
      long now = clock.getAsLong();
      put(tokens, Contact.key(token), new Grant(sender, target, now + TOKEN_LIFETIME), MAX_GRANTS);
      response.put("token", token);
      List<byte[]> values = new ArrayList<>();
      boolean hasEligiblePeer = false;
      for (Map.Entry<PeerKey, Advertisement> entry : tracker.entrySet()) {
        Advertisement a = entry.getValue();
        if (a.expires > now && entry.getKey().target.equals(target) && !(q.noSeed && a.seed)) {
          // Snark chooses values before excluding the requester, even for a lone peer.
          hasEligiblePeer = true;
          if (sender.hash.equals(a.sender.hash)) continue;
          values.add(a.sender.destination());
          if (values.size() == Krpc.MAX_PEERS) break;
        }
      }
      if (hasEligiblePeer) response.put("values", values);
    }
    if (q.target != null && !response.containsKey("values")) {
      List<Contact> nearest = new ArrayList<>(known.values());
      nearest.sort((a, b) -> a.compareDistance(b, q.target));
      if ("find_node".equals(q.method)
          && !nearest.isEmpty()
          && Arrays.equals(nearest.get(0).id, q.target)) {
        nearest = nearest.subList(0, 1);
      } else {
        nearest.removeIf(c -> c.hash.equals(sender.hash));
      }
      int count = Math.min(Krpc.K, nearest.size());
      ByteBuffer out = ByteBuffer.allocate(count * Contact.SIZE);
      for (int i = 0; i < count; i++) nearest.get(i).write(out);
      response.put("nodes", out.array());
    }
    respond(sender, q.transaction, response);
  }

  // Raw announces have no authenticated sender. Only store the original signed requester's
  // destination, for the same torrent, once. Never use an address supplied in the announce.
  private void acceptAnnouncement(Krpc q, int from) {
    ByteBuffer token = Contact.key(q.token);
    Grant grant = tokens.get(token);
    long now = clock.getAsLong();
    if (grant == null
        || grant.expires <= now
        || grant.sender.port != from
        || !Arrays.equals(grant.sender.id, q.id)
        || !grant.target.equals(Contact.key(q.target))) return;
    tokens.remove(token);
    put(
        tracker,
        new PeerKey(grant.target, grant.sender.hash),
        new Advertisement(grant.sender, q.seed, now + PEER_LIFETIME),
        MAX_ADVERTISEMENTS);
    respond(grant.sender, q.transaction, new HashMap<>());
  }

  private void respond(Contact sender, byte[] tx, Map<String, Object> args) {
    wire.send(
        sender.destination(), sender.port + 1, false, Krpc.reply(self.id, tx, args), () -> true);
  }

  private static <K, V> void put(Map<K, V> table, K key, V value, int limit) {
    table.remove(key);
    if (table.size() >= limit) table.remove(table.keySet().iterator().next());
    table.put(key, value);
  }

  private void remember(Contact contact) {
    if (!contact.hash.equals(self.hash)) put(known, contact.hash, contact, MAX_CONTACTS);
  }

  byte[] snapshot() {
    ByteBuffer out = ByteBuffer.allocate(known.size() * Contact.SIZE);
    for (Contact c : known.values()) c.write(out);
    return out.array();
  }

  void restore(byte[] data) {
    if (data == null
        || data.length > MAX_CONTACTS * Contact.SIZE
        || data.length % Contact.SIZE != 0) return;
    ByteBuffer in = ByteBuffer.wrap(data);
    List<Contact> contacts = new ArrayList<>();
    try {
      while (in.hasRemaining()) contacts.add(Contact.read(in));
    } catch (IllegalArgumentException invalid) {
      return;
    }
    for (Contact contact : contacts) remember(contact);
  }
}
