/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.jlibtorrent.SessionManager;
import com.frostwire.jlibtorrent.Sha1Hash;
import com.frostwire.jlibtorrent.TcpEndpoint;
import java.util.ArrayList;

/**
 * BEP 5 rendezvous helper for FrostWire peer and relay discovery.
 *
 * <p>This is intentionally a tiny wrapper around jlibtorrent's real DHT primitives. Many peers can
 * announce under one 20-byte topic hash; mutable DHT items are not used for multi-writer discovery.
 */
public final class DhtRendezvous {
  private DhtRendezvous() {}

  /**
   * Returns the BEP 5 info-hash under which every FrostWire peer announces ({@code
   * frostwire-peers-v1}).
   */
  public static Sha1Hash peerTopic() {
    return topic(RelayConstants.TOPIC_PEERS);
  }

  /**
   * Returns the info-hash under which forwarder (relay-capable) nodes announce ({@code
   * frostwire-relays-v1}).
   */
  public static Sha1Hash relayTopic() {
    return topic(RelayConstants.TOPIC_RELAYS);
  }

  /**
   * Returns the info-hash under which dedicated bootstrap servers announce ({@code
   * frostwire-bootstrap-v1}); it is far less crowded than the peer topic.
   */
  public static Sha1Hash bootstrapTopic() {
    return topic(RelayConstants.TOPIC_BOOTSTRAP);
  }

  /**
   * Maps a topic name to the 20-byte info-hash used for BEP 5 announces and lookups (see {@link
   * RelayConstants#topicHash(String)}).
   *
   * @param topic non-empty topic name
   * @throws IllegalArgumentException if the topic is null or empty
   */
  public static Sha1Hash topic(String topic) {
    if (topic == null || topic.isEmpty()) {
      throw new IllegalArgumentException("topic must be non-empty");
    }
    return new Sha1Hash(RelayConstants.topicHash(topic));
  }

  /**
   * Announces this node on the peer topic.
   *
   * @param session DHT session; must not be null
   * @param port port peers should connect to, 0 to 65535
   */
  public static void announcePeer(SessionManager session, int port) {
    announce(session, peerTopic(), port);
  }

  /**
   * Announces this node as a forwarder on the relay topic.
   *
   * @param session DHT session; must not be null
   * @param port port peers should connect to, 0 to 65535
   */
  public static void announceRelay(SessionManager session, int port) {
    announce(session, relayTopic(), port);
  }

  /**
   * Announces this node as a bootstrap server on the bootstrap topic.
   *
   * @param session DHT session; must not be null
   * @param port port peers should connect to, 0 to 65535
   */
  public static void announceBootstrap(SessionManager session, int port) {
    announce(session, bootstrapTopic(), port);
  }

  /**
   * Announces this node under an arbitrary topic hash by calling the session's DHT announce with
   * default flags.
   *
   * @param session DHT session; must not be null
   * @param topic info-hash to announce under; must not be null
   * @param port port to advertise, 0 to 65535
   * @throws IllegalArgumentException if an argument is null or the port is out of range
   */
  public static void announce(SessionManager session, Sha1Hash topic, int port) {
    if (session == null) {
      throw new IllegalArgumentException("session is null");
    }
    if (topic == null) {
      throw new IllegalArgumentException("topic is null");
    }
    if (port < 0 || port > 65535) {
      throw new IllegalArgumentException("port out of range: " + port);
    }
    session.dhtAnnounce(topic, port, 0);
  }

  /**
   * Looks up endpoints announced on the peer topic. Blocks up to the timeout; call from a
   * background thread.
   *
   * @param session DHT session; must not be null
   * @param timeoutSeconds maximum wait in seconds; must be positive
   * @return a snapshot of the endpoints found, empty when none
   */
  public static ArrayList<TcpEndpoint> findPeers(SessionManager session, int timeoutSeconds) {
    return find(session, peerTopic(), timeoutSeconds);
  }

  /**
   * Looks up forwarder endpoints announced on the relay topic. Blocks up to the timeout; call from
   * a background thread.
   *
   * @param session DHT session; must not be null
   * @param timeoutSeconds maximum wait in seconds; must be positive
   * @return a snapshot of the endpoints found, empty when none
   */
  public static ArrayList<TcpEndpoint> findRelays(SessionManager session, int timeoutSeconds) {
    return find(session, relayTopic(), timeoutSeconds);
  }

  /**
   * Looks up bootstrap servers announced on the bootstrap topic. Blocks up to the timeout; call
   * from a background thread.
   *
   * @param session DHT session; must not be null
   * @param timeoutSeconds maximum wait in seconds; must be positive
   * @return a snapshot of the endpoints found, empty when none
   */
  public static ArrayList<TcpEndpoint> findBootstrapNodes(
      SessionManager session, int timeoutSeconds) {
    return find(session, bootstrapTopic(), timeoutSeconds);
  }

  /**
   * Looks up the endpoints announced under a topic hash. Blocks up to the timeout; call from a
   * background thread. The returned list is a copy with null entries removed, safe to iterate while
   * jlibtorrent keeps working.
   *
   * @param session DHT session; must not be null
   * @param topic info-hash to look up; must not be null
   * @param timeoutSeconds maximum wait in seconds; must be positive
   * @return the endpoints found, empty when none
   * @throws IllegalArgumentException if an argument is null or the timeout is not positive
   */
  public static ArrayList<TcpEndpoint> find(
      SessionManager session, Sha1Hash topic, int timeoutSeconds) {
    if (session == null) {
      throw new IllegalArgumentException("session is null");
    }
    if (topic == null) {
      throw new IllegalArgumentException("topic is null");
    }
    if (timeoutSeconds <= 0) {
      throw new IllegalArgumentException("timeoutSeconds must be > 0");
    }
    ArrayList<TcpEndpoint> peers = session.dhtGetPeers(topic, timeoutSeconds);
    if (peers == null || peers.isEmpty()) {
      return new ArrayList<>();
    }
    // Snapshot: jlibtorrent alert threads may mutate a live list after return.
    // toArray() does not fail-fast on concurrent structural changes the way
    // an Iterator does (which surfaces ConcurrentModificationException).
    TcpEndpoint[] snapshot = peers.toArray(new TcpEndpoint[0]);
    ArrayList<TcpEndpoint> copy = new ArrayList<>(snapshot.length);
    for (TcpEndpoint ep : snapshot) {
      if (ep != null) {
        copy.add(ep);
      }
    }
    return copy;
  }
}
