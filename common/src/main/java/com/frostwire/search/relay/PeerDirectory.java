/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.util.Logger;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory directory of known peers, each annotated with metadata and a karma-weighted trust
 * score. Supports web-of-trust queries up to {@link RelayConstants#WOT_MAX_DEPTH} hops.
 *
 * <p>Trust model (WOT depth-N traversal):
 *
 * <pre>
 *   directTrust(p)             = 1 if p is in the directory, else 0
 *   transitiveTrust(p, depth)  = directTrust(p)
 *                             + sum over endorsers e of p:
 *                                 transitiveTrust(e, depth-1) * DECAY
 *   finalScore(p)              = max(0, transitiveTrust(p, MAX_DEPTH)
 *                                 + karmaDelta(p))
 * </pre>
 *
 * <p>{@code DECAY} (typically 0.5) means trust decays by half per hop, so a peer trusted only by 4
 * strangers 3 hops away is less trusted than a peer trusted by 1 friend directly.
 *
 * <p>{@code karmaDelta} is the peer's received, trust-weighted karma from {@link
 * PeerKarmaCache#receivedKarma(byte[])} (frostwire/frostwire#1417), lowered locally by {@link
 * #markSpam(byte[])}. Karma is an additive offset to the structural trust. The endorsements a peer
 * gives ({@link PeerKarmaCache#participation(byte[])}) are not trust: anyone can give them.
 *
 * <p>The directory is bounded: when the entry count exceeds {@code maxEntries}, the oldest-stale
 * entries are evicted.
 *
 * <p><b>Thread-safety:</b> backed by a {@link ConcurrentHashMap}; the trust computation reads
 * snapshots of the map and is idempotent per snapshot.
 */
public final class PeerDirectory {

  private static final Logger LOG = Logger.getLogger(PeerDirectory.class);

  /** Per-hop decay for transitive trust. 0.5 is a common choice. */
  public static final double DECAY = 0.5;

  /** Bounded entry count; oldest-stale evicted when exceeded. */
  public static final int DEFAULT_MAX_ENTRIES = 1024;

  /**
   * Consecutive delivery failures after which a peer is treated as unreachable and dropped. A
   * reachable peer never accumulates strikes because any inbound frame or verified response resets
   * the counter.
   */
  public static final int MAX_FAILURES = 5;

  /**
   * How long an entry stays queryable after the last time we actually heard from the peer. Once
   * exceeded the entry is no longer selected for search forwarding and is pruned by {@link
   * #evictUnreachable(long)}.
   */
  public static final long CONTACT_TTL_MS = 10 * 60_000L;

  /**
   * How long an entry that has never been heard from stays queryable after it was last affirmed by
   * discovery/registry sync. Prevents a dead peer that keeps getting re-imported from being
   * selected forever.
   */
  public static final long AFFIRM_TTL_MS = 5 * 60_000L;

  private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
  private final PeerKarmaCache karmaCache;
  private final int maxEntries;
  private final AtomicLong version = new AtomicLong();

  /**
   * Creates a directory bounded to {@link #DEFAULT_MAX_ENTRIES} peers.
   *
   * @param karmaCache supplies the received karma used in trust scores; must not be null
   * @throws IllegalArgumentException if {@code karmaCache} is null
   */
  public PeerDirectory(PeerKarmaCache karmaCache) {
    this(karmaCache, DEFAULT_MAX_ENTRIES);
  }

  /**
   * Creates a directory with a custom size bound.
   *
   * @param karmaCache supplies the received karma used in trust scores; must not be null
   * @param maxEntries maximum number of peers kept; the stalest are evicted beyond it; must be
   *     positive
   * @throws IllegalArgumentException if the cache is null or the bound is not positive
   */
  public PeerDirectory(PeerKarmaCache karmaCache, int maxEntries) {
    if (karmaCache == null) {
      throw new IllegalArgumentException("karmaCache is null");
    }
    if (maxEntries <= 0) {
      throw new IllegalArgumentException("maxEntries must be > 0");
    }
    this.karmaCache = karmaCache;
    this.maxEntries = maxEntries;
  }

  /**
   * Add or update a peer in the directory. The entry is marked as unverified; it can be used for
   * trust-graph edges but is not considered queryable by distributed search until it has been
   * authenticated with {@link #upsertVerified(byte[], String, int)}.
   */
  public void upsert(byte[] peerPub, String hostname, int utpPort) {
    upsert(peerPub, hostname, utpPort, 0, false);
  }

  /**
   * Adds or updates an unverified peer, as {@link #upsert(byte[], String, int)} does, with a known
   * rUDP port. A zero port keeps the one already stored.
   *
   * @param peerPub raw 32-byte Ed25519 public key
   * @param hostname host or IP address of the peer; must not be null
   * @param utpPort uTP port, 0 to 65535
   * @param rudpPort rUDP port, or 0 when unknown
   * @throws IllegalArgumentException if the key is not 32 bytes, the host is null or the port is
   *     out of range
   */
  public void upsert(byte[] peerPub, String hostname, int utpPort, int rudpPort) {
    upsert(peerPub, hostname, utpPort, rudpPort, false);
  }

  /**
   * Adds or updates a peer whose key has been authenticated (for example by an rUDP handshake),
   * making it queryable by distributed search. The call is ignored when the key does not meet the
   * identity proof-of-work difficulty.
   *
   * @param peerPub raw 32-byte Ed25519 public key
   * @param hostname host or IP address of the peer; must not be null
   * @param utpPort uTP port, 0 to 65535
   * @throws IllegalArgumentException if the key is not 32 bytes, the host is null or the port is
   *     out of range
   */
  public void upsertVerified(byte[] peerPub, String hostname, int utpPort) {
    upsert(peerPub, hostname, utpPort, 0, true);
  }

  /**
   * Adds or updates an authenticated peer, as {@link #upsertVerified(byte[], String, int)} does,
   * with a known rUDP port. A zero port keeps the one already stored.
   *
   * @param peerPub raw 32-byte Ed25519 public key
   * @param hostname host or IP address of the peer; must not be null
   * @param utpPort uTP port, 0 to 65535
   * @param rudpPort rUDP port, or 0 when unknown
   * @throws IllegalArgumentException if the key is not 32 bytes, the host is null or the port is
   *     out of range
   */
  public void upsertVerified(byte[] peerPub, String hostname, int utpPort, int rudpPort) {
    upsert(peerPub, hostname, utpPort, rudpPort, true);
  }

  private void upsert(
      byte[] peerPub, String hostname, int utpPort, int rudpPort, boolean verified) {
    upsert(peerPub, hostname, utpPort, rudpPort, verified, null, null);
  }

  private synchronized void upsert(
      byte[] peerPub,
      String hostname,
      int utpPort,
      int rudpPort,
      boolean verified,
      Long capabilitiesOrNull,
      String icebridgeVersionOrNull) {
    if (peerPub == null || peerPub.length != 32) {
      throw new IllegalArgumentException("peerPub must be 32 bytes");
    }
    if (hostname == null) {
      throw new IllegalArgumentException("hostname is null");
    }
    if (utpPort < 0 || utpPort > 65535) {
      throw new IllegalArgumentException("utpPort out of range");
    }
    if (verified && !mayVerify(peerPub)) return;
    String key = com.frostwire.util.Hex.encode(peerPub);
    Entry existing = entries.get(key);
    // An unauthenticated hint must not replace a possession-verified route or metadata.
    if (existing != null && existing.verified && !verified) return;
    int effectiveRudpPort = rudpPort > 0 ? rudpPort : (existing != null ? existing.rudpPort : 0);
    long caps =
        capabilitiesOrNull != null
            ? capabilitiesOrNull
            : (existing != null ? existing.capabilities : NodeCapabilities.DEFAULT_PEER);
    String ibVer =
        coalesceIcebridgeVersion(
            icebridgeVersionOrNull, existing != null ? existing.icebridgeVersion : null);
    Entry refreshed =
        new Entry(
            peerPub,
            hostname,
            utpPort,
            effectiveRudpPort,
            System.currentTimeMillis(),
            existing != null ? existing.localKarmaDelta : 0L,
            existing != null && existing.spam,
            verified,
            caps,
            ibVer);
    if (existing != null) {
      refreshed.endorsers.addAll(existing.endorsers);
      refreshed.indexDigest = existing.indexDigest;
      refreshed.clusterDigest = existing.clusterDigest;
      refreshed.lastContactMs = existing.lastContactMs;
      refreshed.failures = existing.failures;
    }
    entries.put(key, refreshed);
    evictIfNeeded();
    version.incrementAndGet();
  }

  /**
   * Upsert an unverified hint (registry {@code /lookup}, DHT, LAN beacon) with the role and version
   * it advertises. Like {@link #upsert(byte[], String, int, int)}, the entry is not queryable and
   * never replaces a verified one: it becomes verified only through an rUDP handshake or an
   * authenticated frame from the key.
   */
  public void upsert(
      byte[] peerPub,
      String hostname,
      int utpPort,
      int rudpPort,
      long capabilities,
      String icebridgeVersion) {
    upsert(peerPub, hostname, utpPort, rudpPort, false, capabilities, icebridgeVersion);
  }

  /** Upsert a verified peer with explicit capability bitflags. */
  public void upsertVerified(
      byte[] peerPub, String hostname, int utpPort, int rudpPort, long capabilities) {
    upsertVerified(peerPub, hostname, utpPort, rudpPort, capabilities, null);
  }

  /** Upsert a verified peer with capabilities and IceBridge software version. */
  public void upsertVerified(
      byte[] peerPub,
      String hostname,
      int utpPort,
      int rudpPort,
      long capabilities,
      String icebridgeVersion) {
    upsert(peerPub, hostname, utpPort, rudpPort, true, capabilities, icebridgeVersion);
  }

  /**
   * Only an identity with the proof of work every released FrostWire mints may become (or create) a
   * verified, queryable entry; below it the key is a free Sybil identity (IceBridge white paper
   * §10.5). Unverified hints are unaffected.
   */
  private static boolean mayVerify(byte[] peerPub) {
    return IdentityKeys.meetsIdentityDifficulty(peerPub);
  }

  private static String coalesceIcebridgeVersion(String incoming, String existing) {
    if (incoming != null && !incoming.isBlank()) {
      return incoming.trim();
    }
    if (existing != null && !existing.isBlank()) {
      return existing;
    }
    return "";
  }

  /** Update only the capability bitflags for a known peer. */
  public synchronized void setCapabilities(byte[] peerPub, long capabilities) {
    if (peerPub == null || peerPub.length != 32) {
      return;
    }
    Entry e = entries.get(com.frostwire.util.Hex.encode(peerPub));
    if (e != null) {
      e.capabilities = capabilities;
      version.incrementAndGet();
    }
  }

  /**
   * Add an endorser trust edge: this peer trusts {@code target}. Used to build the web of trust
   * over time. If the target is not yet known, it is registered as an unverified peer.
   */
  public synchronized void addEndorser(byte[] targetPub, byte[] endorserPub) {
    if (targetPub == null || targetPub.length != 32) {
      throw new IllegalArgumentException("targetPub must be 32 bytes");
    }
    if (endorserPub == null || endorserPub.length != 32) {
      throw new IllegalArgumentException("endorserPub must be 32 bytes");
    }
    String key = com.frostwire.util.Hex.encode(targetPub);
    Entry e = entries.get(key);
    if (e == null) {
      // Implicit registration: target becomes a known peer with no hostname.
      e =
          new Entry(
              targetPub,
              "",
              0,
              0,
              System.currentTimeMillis(),
              0L,
              false,
              false,
              NodeCapabilities.NONE,
              "");
      entries.put(key, e);
    }
    e.addEndorser(endorserPub);
    evictIfNeeded();
    version.incrementAndGet();
  }

  /**
   * Mark a peer as a spammer. Subtracts from their karma via the karma cache and tags the entry so
   * future trust queries return a strongly negative score.
   */
  public synchronized void markSpam(byte[] peerPub) {
    if (peerPub == null || peerPub.length != 32) {
      return;
    }
    String key = com.frostwire.util.Hex.encode(peerPub);
    Entry e = entries.get(key);
    if (e == null) {
      e =
          new Entry(
              peerPub,
              "",
              0,
              0,
              System.currentTimeMillis(),
              0L,
              true,
              false,
              NodeCapabilities.NONE,
              "");
      entries.put(key, e);
    } else {
      e.spam = true;
    }
    // Decrement karma via the cache's local score; we don't have
    // a method to write back to the remote chain, so this is a
    // local-only signal. A future change could publish a
    // negative endorsement to the remote chain.
    e.localKarmaDelta -= 5;
    evictIfNeeded();
    version.incrementAndGet();
  }

  /**
   * Returns the trust score for {@code peerPub}. Computed as the WOT depth-N traversal plus the
   * peer's karma offset. Returns a negative value for marked spammers. Returns 0 for unknown peers
   * (and below 0 if the karma is very negative).
   */
  public double trustScore(byte[] peerPub) {
    if (peerPub == null || peerPub.length != 32) {
      return 0;
    }
    Entry e = entries.get(com.frostwire.util.Hex.encode(peerPub));
    return e == null ? 0 : trustScore(e);
  }

  private double trustScore(Entry e) {
    if (e.spam) {
      return -1.0;
    }
    // Karma offset: the karma the peer received, plus any local delta (e.g. from markSpam).
    double karma = karmaCache.receivedKarma(e.peerPub) + e.localKarmaDelta;
    // Structural WOT trust up to MAX_DEPTH
    double transitive = transitiveTrust(e, RelayConstants.WOT_MAX_DEPTH, new java.util.HashSet<>());
    return Math.max(-1.0, transitive + karma);
  }

  /**
   * The karma FrostWire shows for a peer: in search results, the Peer Directory and the identity
   * screens. Every karma indicator reads this one method, so a scoring change lands in one place.
   *
   * <p>The karma the peer received, trust-weighted ({@link PeerKarmaCache#receivedKarma(byte[])},
   * frostwire/frostwire#1417), for any peer, in the directory or not, this node included. It never
   * waits on the network, but a change in the endorsement index makes the next read rescore it, so
   * UI code reads it through {@link KarmaDisplayCache} or from a background thread. A peer the user
   * marked as spam shows -1, as its trust score does.
   */
  public double displayKarma(byte[] peerPub) {
    if (peerPub == null || peerPub.length != 32) {
      return 0;
    }
    Entry e = entries.get(com.frostwire.util.Hex.encode(peerPub));
    return e != null && e.spam ? -1.0 : karmaCache.receivedKarma(peerPub);
  }

  /**
   * Records that {@code peerPub} announced {@code infoHash} as its own, in a search response this
   * node verified it signed. Endorsements of a peer count only for torrents it announced
   * (frostwire/frostwire#1416, question 3).
   */
  public void recordAnnouncement(byte[] peerPub, byte[] infoHash) {
    karmaCache.received().noteAnnounced(peerPub, infoHash);
  }

  private double transitiveTrust(Entry target, int depth, java.util.Set<String> visited) {
    // BFS over the trust graph: each level contributes 1.0 per
    // newly-seen peer, weighted by DECAY^level. Cycles are
    // broken by the visited set.
    double score = 1.0; // direct trust for the target itself
    if (target.endorsers.isEmpty()) {
      return score;
    }
    java.util.List<byte[]> currentLevel = new java.util.ArrayList<>();
    for (String e : target.endorsers) {
      currentLevel.add(com.frostwire.util.Hex.decode(e));
    }
    int level = 1;
    while (level <= depth) {
      java.util.List<byte[]> nextLevel = new java.util.ArrayList<>();
      double levelSum = 0;
      for (byte[] e : currentLevel) {
        String key = com.frostwire.util.Hex.encode(e);
        if (visited.contains(key)) {
          continue;
        }
        visited.add(key);
        Entry ee = entries.get(key);
        if (ee == null) {
          continue;
        }
        levelSum += 1.0;
        for (String nested : ee.endorsers) {
          nextLevel.add(com.frostwire.util.Hex.decode(nested));
        }
      }
      score += levelSum * Math.pow(DECAY, level);
      currentLevel = nextLevel;
      level++;
    }
    return score;
  }

  /** Look up an entry by pubkey. */
  public Optional<PeerInfo> get(byte[] peerPub) {
    if (peerPub == null || peerPub.length != 32) {
      return Optional.empty();
    }
    Entry e = entries.get(com.frostwire.util.Hex.encode(peerPub));
    if (e == null) {
      return Optional.empty();
    }
    return Optional.of(toPeerInfo(e));
  }

  /**
   * Returns up to {@code limit} verified entries sorted by trust score descending. Unverified
   * placeholder entries are excluded.
   */
  public List<PeerInfo> topByTrustVerified(int limit) {
    return topByTrustVerified(limit, NodeCapabilities.NONE);
  }

  /**
   * Verified peers with at least {@code requiredCaps} capability flags set. Pass {@link
   * NodeCapabilities#NONE} to skip capability filtering.
   */
  public List<PeerInfo> topByTrustVerified(int limit, long requiredCaps) {
    if (limit <= 0) {
      throw new IllegalArgumentException("limit must be > 0");
    }
    List<Entry> snapshot = new ArrayList<>();
    long nowMs = System.currentTimeMillis();
    for (Entry e : entries.values()) {
      if (e.verified && NodeCapabilities.has(e.capabilities, requiredCaps) && isLive(e, nowMs)) {
        snapshot.add(e);
      }
    }
    List<ScoredEntry> scored = new ArrayList<>(snapshot.size());
    for (Entry e : snapshot) scored.add(new ScoredEntry(e, trustScore(e)));
    scored.sort((a, b) -> Double.compare(b.key, a.key));
    List<PeerInfo> out = new ArrayList<>(Math.min(limit, snapshot.size()));
    for (int i = 0; i < Math.min(limit, snapshot.size()); i++) {
      out.add(toPeerInfo(scored.get(i).entry));
    }
    return out;
  }

  /** Returns up to {@code limit} entries sorted by trust score descending. */
  public List<PeerInfo> topByTrust(int limit) {
    if (limit <= 0) {
      throw new IllegalArgumentException("limit must be > 0");
    }
    List<Entry> snapshot = new ArrayList<>(entries.values());
    List<ScoredEntry> scored = new ArrayList<>(snapshot.size());
    for (Entry e : snapshot) scored.add(new ScoredEntry(e, trustScore(e)));
    scored.sort((a, b) -> Double.compare(b.key, a.key));
    List<PeerInfo> out = new ArrayList<>(Math.min(limit, snapshot.size()));
    for (int i = 0; i < Math.min(limit, snapshot.size()); i++) {
      out.add(toPeerInfo(scored.get(i).entry));
    }
    return out;
  }

  /**
   * Trust-weighted random sample of verified peers for search forwarding (Efraimidis-Spirakis: key
   * = uniform()^(1/weight), weight = 1 + positive trust). High-trust peers are preferred, but every
   * verified non-spam peer keeps a baseline chance, so repeated forwards spread load across the
   * directory instead of hammering the same top-M peers, and newcomers still get explored. Spam
   * entries are never sampled.
   *
   * @param limit maximum peers to return
   * @param excludeHex hex-encoded pubs to skip (request path, sender, self)
   * @param requiredCaps capability flags, {@link NodeCapabilities#NONE} to skip
   * @param random source of randomness (pass a seed in tests)
   */
  public List<PeerInfo> sampleVerified(
      int limit, Set<String> excludeHex, long requiredCaps, Random random) {
    if (limit <= 0) {
      throw new IllegalArgumentException("limit must be > 0");
    }
    if (random == null) {
      throw new IllegalArgumentException("random is null");
    }
    return sampleEntries(liveEligible(excludeHex, requiredCaps), limit, random);
  }

  /** A peer and how many query tokens its digest holds. */
  private record RankedPeer(PeerInfo peer, int score) {}

  private static final class ScoredEntry {
    final Entry entry;
    final double key;

    /** NaN until {@link #trustOf} computes it. */
    double trust = Double.NaN;

    ScoredEntry(Entry entry, double key) {
      this.entry = entry;
      this.key = key;
    }
  }

  private static PeerInfo toPeerInfo(Entry e) {
    return new PeerInfo(
        e.peerPub.clone(),
        e.hostname,
        e.utpPort,
        e.rudpPort,
        e.lastUpdatedMs,
        e.endorsers.size(),
        e.spam,
        e.verified,
        e.capabilities,
        e.icebridgeVersion);
  }

  /** Returns the number of peers currently in the directory, verified or not. */
  public int size() {
    return entries.size();
  }

  /**
   * Drop an entry by pubkey. No-op if the entry is not present. Returns true if an entry was
   * removed.
   */
  public synchronized boolean evict(byte[] peerPub) {
    if (peerPub == null || peerPub.length != 32) {
      return false;
    }
    boolean removed = entries.remove(com.frostwire.util.Hex.encode(peerPub)) != null;
    if (removed) {
      karmaCache.evict(peerPub);
      version.incrementAndGet();
      com.frostwire.search.relay.event.IceBridgeEvents.peer(
          com.frostwire.util.Hex.encode(peerPub), "evicted from directory");
    }
    return removed;
  }

  /**
   * Record the content fingerprint a peer announced. Passing {@code null} clears it. Malformed
   * frames are rejected <b>before</b> any mutation so a bad announcement can neither create nor
   * verify an entry.
   *
   * <p>An INDEX_DIGEST frame is only ever delivered on an authenticated rUDP session, so the sender
   * is a live peer that holds content even when the mesh registry has not imported it as a
   * searchable entry. A valid digest therefore promotes an unknown sender (or an existing
   * unverified hint from DHT/discovery/endorsements) to <b>queryable</b>: without this, leaf
   * holders that {@code /lookup} ordering omits would never be ranked or routed to, and their
   * content would only be found by blind fan-out luck.
   */
  public synchronized void setIndexDigest(byte[] peerPub, byte[] digest) {
    if (!mayVerify(peerPub)) {
      return;
    }
    // fromBytes validates and owns a copy. Keep that immutable digest across searches.
    IndexDigest parsed = IndexDigest.fromBytes(digest);
    if (digest != null && parsed == null) {
      return;
    }
    String key = com.frostwire.util.Hex.encode(peerPub);
    Entry e = entries.get(key);
    if (e == null) {
      if (parsed == null) {
        return; // clearing an unknown peer's digest is a no-op
      }
      long now = System.currentTimeMillis();
      e = new Entry(peerPub, "", 0, 0, now, 0L, false, true, NodeCapabilities.NONE, "");
      e.lastContactMs = now;
      e.indexDigest = parsed;
      entries.put(key, e);
      evictIfNeeded();
      version.incrementAndGet();
      return;
    }
    if (parsed != null) {
      // Authenticated digest = proof the sender is reachable and holds content.
      e.verified = true;
      if (e.lastContactMs <= 0) {
        e.lastContactMs = System.currentTimeMillis();
      }
    }
    e.indexDigest = parsed;
    version.incrementAndGet();
  }

  /**
   * Record the OR of a peer's leaves. A missing or malformed frame is ignored. Unlike {@link
   * #setIndexDigest}, this is not proof the sender itself holds the query — only that some leaf
   * behind it might.
   */
  public synchronized void setClusterDigest(byte[] peerPub, byte[] digest) {
    if (!mayVerify(peerPub) || digest == null) {
      return;
    }
    IndexDigest parsed = IndexDigest.fromBytes(digest);
    if (parsed == null) {
      return;
    }
    String key = com.frostwire.util.Hex.encode(peerPub);
    long now = System.currentTimeMillis();
    Entry e = entries.get(key);
    if (e == null) {
      e = new Entry(peerPub, "", 0, 0, now, 0L, false, true, NodeCapabilities.NONE, "");
      e.lastContactMs = now;
      entries.put(key, e);
      evictIfNeeded();
    } else {
      e.verified = true;
      if (e.lastContactMs <= 0) {
        e.lastContactMs = now;
      }
    }
    e.clusterDigest = parsed;
    version.incrementAndGet();
  }

  /**
   * Own-library fingerprints of live leaves (no RELAY cap). An ultrapeer ORs these into the cluster
   * table it advertises to neighboring ultrapeers.
   */
  public synchronized List<byte[]> leafIndexDigests() {
    long nowMs = System.currentTimeMillis();
    List<byte[]> out = new ArrayList<>();
    for (Entry e : entries.values()) {
      if (e.indexDigest == null || !e.verified || !isLive(e, nowMs)) {
        continue;
      }
      if (NodeCapabilities.has(e.capabilities, NodeCapabilities.RELAY)) {
        continue;
      }
      out.add(e.indexDigest.toBytes());
    }
    return out;
  }

  /**
   * Whether a forward to this peer is allowed. No cluster table means unknown, so the forward is
   * allowed — a missing announcement must not black-hole a hop. A table that fails the query is a
   * skip.
   */
  public synchronized boolean clusterAllows(byte[] peerPub, List<String> queryTokens) {
    if (peerPub == null || peerPub.length != 32 || queryTokens == null || queryTokens.isEmpty()) {
      return true;
    }
    Entry e = entries.get(com.frostwire.util.Hex.encode(peerPub));
    if (e == null || e.clusterDigest == null) {
      return true;
    }
    return e.clusterDigest.routes(queryTokens);
  }

  /**
   * As {@link #clusterAllows(byte[], List)}, for a caller that asks about many peers with one query
   * and hashed its tokens once.
   *
   * @param peerPub the peer's raw 32-byte Ed25519 public key
   * @param tokenHashes the query's tokens from {@link IndexDigest#hashTokens}
   */
  public synchronized boolean clusterAllowsHashed(byte[] peerPub, long[] tokenHashes) {
    if (peerPub == null || peerPub.length != 32 || tokenHashes == null || tokenHashes.length == 0) {
      return true;
    }
    Entry e = entries.get(com.frostwire.util.Hex.encode(peerPub));
    if (e == null || e.clusterDigest == null) {
      return true;
    }
    return e.clusterDigest.exactMatchCountHashed(tokenHashes)
        >= IndexDigest.requiredHits(tokenHashes.length / IndexDigest.HASHES);
  }

  /**
   * Apply a peer's advertised capability bitmask (NODE_META announcement).
   *
   * <p>An authenticated announcement is proof the sender is live, so an unknown peer is registered
   * <b>queryable</b> and an existing entry — including one a relay only learned from an observed
   * session, recorded without capabilities — is upgraded to the advertised capabilities. Without
   * this, a peer observed as capability-less stays excluded from capability-scoped selection (e.g.
   * {@code RELAY}-capped digest targets) even though it advertises a role over the mesh.
   */
  public synchronized void applyPeerMeta(byte[] peerPub, long capabilities) {
    if (!mayVerify(peerPub)) {
      return;
    }
    String key = com.frostwire.util.Hex.encode(peerPub);
    long now = System.currentTimeMillis();
    Entry e = entries.get(key);
    if (e == null) {
      e = new Entry(peerPub, "", 0, 0, now, 0L, false, true, capabilities, "");
      e.lastContactMs = now;
      entries.put(key, e);
      evictIfNeeded();
    } else {
      e.capabilities = capabilities;
      e.verified = true;
      if (e.lastContactMs <= 0) {
        e.lastContactMs = now;
      }
    }
    version.incrementAndGet();
  }

  /**
   * Record positive proof of contact with a peer (an authenticated inbound frame or a verified
   * response). Resets the failure streak so a peer that came back is queryable again.
   */
  public synchronized void markContact(byte[] peerPub) {
    if (peerPub == null || peerPub.length != 32) {
      return;
    }
    Entry e = entries.get(com.frostwire.util.Hex.encode(peerPub));
    if (e == null) {
      return;
    }
    e.lastContactMs = System.currentTimeMillis();
    e.failures = 0;
  }

  /**
   * Record one consecutive delivery failure. The peer is dropped once it reaches {@link
   * #MAX_FAILURES} so searches stop being routed to an unreachable node. Returns true if the entry
   * was evicted.
   */
  public synchronized boolean markFailure(byte[] peerPub) {
    if (peerPub == null || peerPub.length != 32) {
      return false;
    }
    Entry e = entries.get(com.frostwire.util.Hex.encode(peerPub));
    if (e == null) {
      return false;
    }
    e.failures++;
    if (e.failures >= MAX_FAILURES) {
      return evict(peerPub);
    }
    return false;
  }

  /**
   * Drop peers proven unreachable: too many consecutive failures, silent past {@link
   * #CONTACT_TTL_MS}, or never heard from and no longer affirmed within {@link #AFFIRM_TTL_MS}.
   * Returns the number of entries removed.
   */
  public synchronized int evictUnreachable(long nowMs) {
    List<byte[]> doomed = new ArrayList<>();
    for (Entry e : entries.values()) {
      if (!isLive(e, nowMs)) {
        doomed.add(e.peerPub);
      }
    }
    int evicted = 0;
    for (byte[] pub : doomed) {
      if (evict(pub)) {
        evicted++;
      }
    }
    return evicted;
  }

  /** True while an entry is recent enough and has not failed repeatedly. */
  public boolean isLive(byte[] peerPub) {
    if (peerPub == null || peerPub.length != 32) {
      return false;
    }
    Entry e = entries.get(com.frostwire.util.Hex.encode(peerPub));
    return e != null && isLive(e, System.currentTimeMillis());
  }

  /** True when the peer has announced a content fingerprint. */
  public boolean hasIndexDigest(byte[] peerPub) {
    if (peerPub == null || peerPub.length != 32) {
      return false;
    }
    Entry e = entries.get(com.frostwire.util.Hex.encode(peerPub));
    return e != null && e.indexDigest != null;
  }

  /** Verified, live entries that announced a content fingerprint (diagnostics). */
  public int digestCount() {
    long nowMs = System.currentTimeMillis();
    int count = 0;
    for (Entry e : entries.values()) {
      if (e.verified && e.indexDigest != null && isLive(e, nowMs)) {
        count++;
      }
    }
    return count;
  }

  /** Verified, live entries (diagnostics). */
  public int liveCount() {
    long nowMs = System.currentTimeMillis();
    int count = 0;
    for (Entry e : entries.values()) {
      if (e.verified && isLive(e, nowMs)) {
        count++;
      }
    }
    return count;
  }

  private static boolean isLive(Entry e, long nowMs) {
    if (e.failures >= MAX_FAILURES) {
      return false;
    }
    if (e.lastContactMs > 0) {
      return nowMs - e.lastContactMs <= CONTACT_TTL_MS;
    }
    return nowMs - e.lastUpdatedMs <= AFFIRM_TTL_MS;
  }

  /**
   * Digest matches only, best match first. Empty when nothing matches — unlike {@link
   * #sampleHolders}, this does not fill the budget with random peers. Callers use the spare slots
   * to walk the ultrapeer mesh.
   */
  public synchronized List<PeerInfo> matchingHolders(
      String keywords, int limit, Set<String> excludeHex) {
    if (limit <= 0) {
      return List.of();
    }
    return matchingHoldersHashed(
        IndexDigest.hashTokens(IndexDigest.tokenize(keywords)), limit, excludeHex);
  }

  /**
   * As {@link #matchingHolders}, for a caller that hashed the query's tokens once and uses them
   * again, for example in {@link #clusterAllowsHashed}.
   *
   * @param tokenHashes the query's tokens from {@link IndexDigest#hashTokens}
   * @param limit how many peers to return at most
   * @param excludeHex public keys, in hex, of peers to leave out; may be null
   * @return the matching peers, best match first
   */
  public synchronized List<PeerInfo> matchingHoldersHashed(
      long[] tokenHashes, int limit, Set<String> excludeHex) {
    if (limit <= 0 || tokenHashes == null || tokenHashes.length == 0) {
      return List.of();
    }
    List<ScoredEntry> matched =
        rankedHolders(liveEligible(excludeHex, NodeCapabilities.NONE), tokenHashes, null);
    List<PeerInfo> out = new ArrayList<>(Math.min(limit, matched.size()));
    for (int i = 0; i < matched.size() && i < limit; i++) {
      out.add(toPeerInfo(matched.get(i).entry));
    }
    return out;
  }

  /**
   * Holder-aware sample: peers whose announced {@link IndexDigest} reports the query tokens come
   * first (ranked by match count, then trust). Remaining slots are filled from live peers so
   * content on peers with an unknown digest is still discoverable.
   *
   * <p>{@code exploreSlots} reserves slots for that exploration; when nothing matches, the whole
   * budget explores so recall never collapses.
   */
  public List<PeerInfo> sampleHolders(
      String keywords,
      int limit,
      Set<String> excludeHex,
      long requiredCaps,
      Random random,
      int exploreSlots) {
    if (limit <= 0) {
      throw new IllegalArgumentException("limit must be > 0");
    }
    if (random == null) {
      throw new IllegalArgumentException("random is null");
    }
    long[] tokenHashes = IndexDigest.hashTokens(IndexDigest.tokenize(keywords));
    List<Entry> live = liveEligible(excludeHex, requiredCaps);
    List<Entry> rest = new ArrayList<>();
    List<ScoredEntry> matched = rankedHolders(live, tokenHashes, rest);
    int explore = matched.isEmpty() ? limit : Math.max(0, Math.min(exploreSlots, limit - 1));
    int holderSlots = Math.max(1, limit - explore);
    List<PeerInfo> out = new ArrayList<>(limit);
    for (int i = 0; i < matched.size() && i < holderSlots; i++) {
      out.add(toPeerInfo(matched.get(i).entry));
    }
    if (out.size() < limit) {
      out.addAll(sampleEntries(rest, limit - out.size(), random));
    }
    return out;
  }

  /**
   * Stable reorder of an existing candidate list: peers whose announced digest may hold the query
   * tokens first (by match count, then incoming order), remaining peers keep their incoming (e.g.
   * keyspace/trust) order.
   */
  public List<PeerInfo> rankByHoldership(String keywords, List<PeerInfo> peers) {
    if (peers == null || peers.isEmpty()) {
      return peers == null ? List.of() : peers;
    }
    List<String> queryTokens = IndexDigest.tokenize(keywords);
    if (queryTokens.isEmpty()) {
      return peers;
    }
    long[] tokenHashes = IndexDigest.hashTokens(queryTokens);
    List<RankedPeer> matched = new ArrayList<>();
    List<PeerInfo> rest = new ArrayList<>();
    for (PeerInfo p : peers) {
      Entry e = entries.get(com.frostwire.util.Hex.encode(p.peerPub()));
      int score = e == null ? 0 : digestMatchScore(e, tokenHashes);
      if (score > 0) {
        matched.add(new RankedPeer(p, score));
      } else {
        rest.add(p);
      }
    }
    if (matched.isEmpty()) {
      return peers;
    }
    matched.sort((a, b) -> Integer.compare(b.score, a.score));
    List<PeerInfo> out = new ArrayList<>(peers.size());
    for (RankedPeer ranked : matched) {
      out.add(ranked.peer);
    }
    out.addAll(rest);
    return out;
  }

  private List<Entry> liveEligible(Set<String> excludeHex, long requiredCaps) {
    long nowMs = System.currentTimeMillis();
    List<Entry> eligible = new ArrayList<>();
    for (Entry e : entries.values()) {
      if (!e.verified || e.spam || !NodeCapabilities.has(e.capabilities, requiredCaps)) {
        continue;
      }
      if (!isLive(e, nowMs)) {
        continue;
      }
      if (excludeHex != null && excludeHex.contains(e.key)) {
        continue;
      }
      eligible.add(e);
    }
    return eligible;
  }

  private List<ScoredEntry> rankedHolders(List<Entry> live, long[] tokenHashes, List<Entry> rest) {
    int required = IndexDigest.requiredHits(tokenHashes.length / IndexDigest.HASHES);
    List<ScoredEntry> matched = new ArrayList<>();
    for (Entry e : live) {
      int hits = digestMatchScore(e, tokenHashes);
      if (hits >= required) {
        matched.add(new ScoredEntry(e, hits));
      } else if (rest != null) {
        rest.add(e);
      }
    }
    matched.sort(
        (a, b) -> {
          int byHits = Double.compare(b.key, a.key);
          return byHits != 0 ? byHits : Double.compare(trustOf(b), trustOf(a));
        });
    return matched;
  }

  /** Trust breaks ties only, so it is computed for the first tie and kept for the others. */
  private double trustOf(ScoredEntry scored) {
    if (Double.isNaN(scored.trust)) {
      scored.trust = trustScore(scored.entry);
    }
    return scored.trust;
  }

  private static int digestMatchScore(Entry e, long[] tokenHashes) {
    IndexDigest digest = e.indexDigest;
    return digest == null ? 0 : digest.exactMatchCountHashed(tokenHashes);
  }

  private List<PeerInfo> sampleEntries(List<Entry> candidates, int limit, Random random) {
    if (limit <= 0 || candidates.isEmpty()) {
      return new ArrayList<>();
    }
    List<ScoredEntry> keyed = new ArrayList<>(candidates.size());
    for (Entry e : candidates) {
      double weight = 1.0 + Math.max(0.0, trustScore(e));
      keyed.add(new ScoredEntry(e, Math.pow(random.nextDouble(), 1.0 / weight)));
    }
    keyed.sort((a, b) -> Double.compare(b.key, a.key));
    List<PeerInfo> out = new ArrayList<>(Math.min(limit, keyed.size()));
    for (int i = 0; i < Math.min(limit, keyed.size()); i++) {
      out.add(toPeerInfo(keyed.get(i).entry));
    }
    return out;
  }

  /** Monotonic version counter; bumps on any write. */
  public long version() {
    return version.get();
  }

  private void evictIfNeeded() {
    if (entries.size() <= maxEntries) {
      return;
    }
    // Find the entry with the oldest lastUpdatedMs
    Entry oldest = null;
    for (Entry e : entries.values()) {
      if (oldest == null || e.lastUpdatedMs < oldest.lastUpdatedMs) {
        oldest = e;
      }
    }
    if (oldest != null) {
      evict(oldest.peerPub);
    }
  }

  /** Internal entry. */
  private static final class Entry {
    final byte[] peerPub;

    /** The peer's key in {@link #entries}, kept so ranking all peers does not encode it again. */
    final String key;

    final String hostname;
    final int utpPort;
    final int rudpPort;
    final long lastUpdatedMs;
    volatile long localKarmaDelta;
    volatile boolean spam;
    volatile boolean verified;
    volatile long capabilities;
    final String icebridgeVersion;
    volatile IndexDigest indexDigest;
    volatile IndexDigest clusterDigest;
    volatile long lastContactMs;
    volatile int failures;
    final java.util.Set<String> endorsers = ConcurrentHashMap.newKeySet();

    Entry(
        byte[] peerPub,
        String hostname,
        int utpPort,
        int rudpPort,
        long lastUpdatedMs,
        long localKarmaDelta,
        boolean spam,
        boolean verified,
        long capabilities,
        String icebridgeVersion) {
      this.peerPub = peerPub.clone();
      this.key = com.frostwire.util.Hex.encode(peerPub);
      this.hostname = hostname;
      this.utpPort = utpPort;
      this.rudpPort = rudpPort;
      this.lastUpdatedMs = lastUpdatedMs;
      this.localKarmaDelta = localKarmaDelta;
      this.spam = spam;
      this.verified = verified;
      this.capabilities = capabilities;
      this.icebridgeVersion = icebridgeVersion != null ? icebridgeVersion : "";
    }

    void addEndorser(byte[] endorserPub) {
      if (endorsers.size() < DEFAULT_MAX_ENTRIES) {
        endorsers.add(com.frostwire.util.Hex.encode(endorserPub));
      }
    }
  }

  /** Read-only view of a directory entry. */
  public static final class PeerInfo {
    private final byte[] peerPub;
    private final String hostname;
    private final int utpPort;
    private final int rudpPort;
    private final long lastUpdatedMs;
    private final int endorserCount;
    private final boolean spam;
    private final boolean verified;
    private final long capabilities;
    private final String icebridgeVersion;

    PeerInfo(
        byte[] peerPub,
        String hostname,
        int utpPort,
        int rudpPort,
        long lastUpdatedMs,
        int endorserCount,
        boolean spam,
        boolean verified) {
      this(
          peerPub,
          hostname,
          utpPort,
          rudpPort,
          lastUpdatedMs,
          endorserCount,
          spam,
          verified,
          NodeCapabilities.DEFAULT_PEER,
          "");
    }

    PeerInfo(
        byte[] peerPub,
        String hostname,
        int utpPort,
        int rudpPort,
        long lastUpdatedMs,
        int endorserCount,
        boolean spam,
        boolean verified,
        long capabilities) {
      this(
          peerPub,
          hostname,
          utpPort,
          rudpPort,
          lastUpdatedMs,
          endorserCount,
          spam,
          verified,
          capabilities,
          "");
    }

    PeerInfo(
        byte[] peerPub,
        String hostname,
        int utpPort,
        int rudpPort,
        long lastUpdatedMs,
        int endorserCount,
        boolean spam,
        boolean verified,
        long capabilities,
        String icebridgeVersion) {
      this.peerPub = peerPub.clone();
      this.hostname = hostname;
      this.utpPort = utpPort;
      this.rudpPort = rudpPort;
      this.lastUpdatedMs = lastUpdatedMs;
      this.endorserCount = endorserCount;
      this.spam = spam;
      this.verified = verified;
      this.capabilities = capabilities;
      this.icebridgeVersion = icebridgeVersion != null ? icebridgeVersion : "";
    }

    /** Returns a copy of the peer's raw 32-byte Ed25519 public key. */
    public byte[] peerPub() {
      return peerPub.clone();
    }

    /** Returns the host or IP address the peer was last seen at. */
    public String hostname() {
      return hostname;
    }

    /** Returns the peer's uTP port. */
    public int utpPort() {
      return utpPort;
    }

    /** Returns the peer's rUDP port, 0 when unknown. */
    public int rudpPort() {
      return rudpPort;
    }

    /** Returns the time of the entry's last upsert, in epoch milliseconds. */
    public long lastUpdatedMs() {
      return lastUpdatedMs;
    }

    /** Returns how many peers are recorded as endorsing this one in the trust graph. */
    public int endorserCount() {
      return endorserCount;
    }

    /**
     * Returns true when this peer was marked as spam locally ({@link
     * PeerDirectory#markSpam(byte[])}).
     */
    public boolean isSpam() {
      return spam;
    }

    /**
     * Returns true when the peer's key was authenticated, which makes it queryable by distributed
     * search.
     */
    public boolean isVerified() {
      return verified;
    }

    /**
     * Returns the peer's advertised {@link NodeCapabilities} bitmask; {@link
     * NodeCapabilities#DEFAULT_PEER} until it announces one.
     */
    public long capabilities() {
      return capabilities;
    }

    /** IceBridge software version (empty if unknown / pre-announce peer). */
    public String icebridgeVersion() {
      return icebridgeVersion;
    }
  }
}
