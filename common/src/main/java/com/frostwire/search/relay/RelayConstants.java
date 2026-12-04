/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Constants shared by distributed search, relayd, and desktop UI glue. */
public final class RelayConstants {
  /**
   * Intended lifetime, in seconds, of a relay registry entry (30 minutes); only a unit test reads
   * it in this repository.
   */
  public static final int RELAY_REGISTRY_TTL_SEC = 30 * 60;

  /**
   * Minimum seconds (5 minutes) between two publications of our identity record to the DHT; see
   * {@link IdentityRecordPublisher#publishIfNeeded}.
   */
  public static final int IDENTITY_REPUBLISH_INTERVAL_SEC = 5 * 60;

  /**
   * Seconds (5 minutes) after which a local index row is announced to the DHT again; see {@link
   * LocalIndex#needsRepublish}.
   */
  public static final int RELAY_REPUBLISH_INTERVAL_SEC = 5 * 60;

  /**
   * Seconds (30 minutes) between ticks of the karma chain commit scheduler, which commits the epoch
   * and publishes the chain.
   */
  public static final int KARMA_COMMIT_INTERVAL_SEC = 30 * 60;

  /**
   * Intended interval in seconds (30 minutes) for publishing the karma chain; the scheduler
   * currently publishes on {@link #KARMA_COMMIT_INTERVAL_SEC} instead and nothing reads this
   * constant.
   */
  public static final int KARMA_PUBLISH_INTERVAL_SEC = 30 * 60;

  /**
   * Default request rate per peer, in queries per second, enforced by the {@link RateLimiter}s of
   * {@link RelaySearchService}; the same number is the burst size.
   */
  public static final int DEFAULT_MAX_QPS = 5;

  /** Maximum number of hops followed when walking the web of trust for karma and trust scores. */
  public static final int WOT_MAX_DEPTH = 3;

  /** Intended size in bytes of a challenge nonce (32); nothing in this repository reads it. */
  public static final int CHALLENGE_NONCE_BYTES = 32;

  /**
   * Intended size in bytes of a transport-encryption nonce (12); nothing in this repository reads
   * it.
   */
  public static final int TRANSPORT_NONCE_BYTES = 12;

  /**
   * Intended size in bytes of a payload-encryption nonce (12); nothing in this repository reads it.
   */
  public static final int PAYLOAD_NONCE_BYTES = 12;

  /** BEP 5 topic every FrostWire peer announces under; see {@link DhtRendezvous#peerTopic()}. */
  public static final String TOPIC_PEERS = "frostwire-peers-v1";

  /** BEP 5 topic forwarder nodes announce under; see {@link DhtRendezvous#relayTopic()}. */
  public static final String TOPIC_RELAYS = "frostwire-relays-v1";

  /**
   * BEP 5 topic dedicated bootstrap servers announce under; see {@link
   * DhtRendezvous#bootstrapTopic()}.
   */
  public static final String TOPIC_BOOTSTRAP = "frostwire-bootstrap-v1";

  /**
   * Time-bucketed rendezvous topic nodes announce under so an observer can estimate how many peers
   * are online in a window without ever dialing any of them. See {@link #heartbeatTopic(long)}.
   */
  public static final String TOPIC_HEARTBEAT_PREFIX = "frostwire-heartbeat-v1";

  /**
   * Bucket width for {@link #heartbeatTopic(long)}; one hour balances resolution and topic count.
   */
  public static final long HEARTBEAT_BUCKET_MS = 60L * 60L * 1000L;

  /**
   * Salt of the BEP 46 item that carries the identity record; the same value as {@link
   * IdentityRecord#BEP46_SALT}.
   */
  public static final String BEP46_SALT_IDENTITY = "frostwire-identity-v1";

  /**
   * Salt of the BEP 46 item that carries the shared-torrent index manifest; see {@link
   * IndexAnnouncementPublisher}.
   */
  public static final String BEP46_SALT_INDEX = "frostwire-index-v1";

  /**
   * Intended key-derivation label for relay transport encryption; nothing in this repository reads
   * it.
   */
  public static final String TRANSPORT_KDF_LABEL = "frostwire-relay-transport-v1";

  /**
   * Intended key-derivation label for search payload encryption; nothing in this repository reads
   * it.
   */
  public static final String PAYLOAD_KDF_LABEL = "frostwire-search-v1";

  /**
   * Intended cap on the rows a local index query returns (50); only a unit test reads it in this
   * repository.
   */
  public static final int LOCAL_INDEX_MAX_RESULTS = 50;

  /**
   * Intended cap on the index rows kept per remote peer (10,000); nothing in this repository reads
   * it.
   */
  public static final int LOCAL_INDEX_PEER_LRU_PER_PEER = 10_000;

  /**
   * Intended period in seconds (10 minutes) for sweeping stale remote index rows; nothing in this
   * repository reads it.
   */
  public static final int PEER_INDEX_SWEEP_INTERVAL_SEC = 600;

  /**
   * Intended row cap (10,000) of the distributed search event log; nothing in this repository reads
   * it.
   */
  public static final int EVENT_LOG_MAX_ROWS = 10_000;

  /**
   * Intended file name of the distributed search event log (JSON lines); nothing in this repository
   * reads it.
   */
  public static final String EVENT_LOG_PATH = "distributed_search_log.jsonl";

  /**
   * File name of the persisted node identity inside {@link #relayHomeDir(File)}; see {@link
   * #identityFile(File)}.
   */
  public static final String IDENTITY_FILE = "identity.dat";

  /**
   * Subdirectory under the platform user settings dir for identity, local index DB, and related
   * relay state (desktop: FrostWire5 settings; Android: app files dir when callers pass that root).
   */
  public static final String RELAY_HOME_DIR = "libtorrent";

  /**
   * Name of the directory, inside the relay home, where {@link HttpBlockHeaderFetcher} keeps its
   * block header cache.
   */
  public static final String BITCOIN_HEADER_CACHE_DIR = "bitcoin-headers";

  /** When this node first saw each endorser's karma chain ({@link ReceivedKarma#persistTo}). */
  public static final String KARMA_FIRST_SEEN_FILE = "karma_first_seen.txt";

  /**
   * Legacy default of the removed TCP identity/search port. Peers are verified over rUDP now;
   * {@code IceBridgeConfig} keeps it only as the "standalone forwarder" marker.
   */
  public static final int RELAY_LISTEN_PORT = 6888;

  /**
   * Last-resort IceBridge servers every client tries even when the DHT, the host cache and the LAN
   * all come back empty, so a fresh install can always find the network. They are only candidates:
   * each one must still pass the rUDP identity handshake (the port is the rUDP port). Override with
   * the {@code frostwire.icebridge.seeds} system property (comma separated {@code host:port}; empty
   * disables the built-in seeds).
   */
  public static final String[] DEFAULT_SEED_HOSTS = {"virginia1.frostwire.com:6889"};

  /**
   * Returns the built-in seed servers as {@code host:port} strings: {@link #DEFAULT_SEED_HOSTS}, or
   * the comma-separated list of the {@code frostwire.icebridge.seeds} system property when set (an
   * empty value yields no seeds).
   */
  public static java.util.List<String> seedHosts() {
    String override = System.getProperty("frostwire.icebridge.seeds");
    if (override == null) {
      return java.util.Arrays.asList(DEFAULT_SEED_HOSTS);
    }
    java.util.List<String> seeds = new java.util.ArrayList<>();
    for (String seed : override.split(",")) {
      if (!seed.trim().isEmpty()) {
        seeds.add(seed.trim());
      }
    }
    return seeds;
  }

  private RelayConstants() {}

  /**
   * {@code userSettingsDir/libtorrent} — shared home for identity + index.
   *
   * @param userSettingsDir platform settings root (must not be null)
   */
  public static File relayHomeDir(File userSettingsDir) {
    if (userSettingsDir == null) {
      throw new IllegalArgumentException("userSettingsDir is null");
    }
    return new File(userSettingsDir, RELAY_HOME_DIR);
  }

  /**
   * Canonical identity path used by desktop Initializer, Identity settings, and IceBridge child
   * launch: {@code userSettingsDir/libtorrent/identity.dat}.
   */
  public static File identityFile(File userSettingsDir) {
    return new File(relayHomeDir(userSettingsDir), IDENTITY_FILE);
  }

  /** Bucket index for a wall-clock time; stable within an hour. */
  public static long heartbeatBucketIndex(long epochMs) {
    return Math.floorDiv(epochMs, HEARTBEAT_BUCKET_MS);
  }

  /** Topic a peer announces under for the bucket containing {@code epochMs}. */
  public static String heartbeatTopic(long epochMs) {
    return TOPIC_HEARTBEAT_PREFIX + "-" + heartbeatBucketIndex(epochMs);
  }

  /**
   * Returns the SHA-1 of the topic name in US-ASCII, the 20-byte info-hash used for DHT announces
   * and lookups.
   *
   * @param topic topic name
   * @throws IllegalStateException if SHA-1 is unavailable
   */
  public static byte[] topicHash(String topic) {
    try {
      MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
      return sha1.digest(topic.getBytes(StandardCharsets.US_ASCII));
    } catch (Exception e) {
      throw new IllegalStateException("SHA-1 unavailable", e);
    }
  }
}
