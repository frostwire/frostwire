/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.udp;

import com.frostwire.search.relay.IdentityKeys;
import com.frostwire.search.relay.RateLimiter;
import com.frostwire.search.relay.icebridge.IceBridgeConfig;
import com.frostwire.search.relay.icebridge.IceBridgeMetrics;
import com.frostwire.search.relay.icebridge.IceBridgeTopology;
import com.frostwire.search.relay.icebridge.control.InboundMessageQueue;
import com.frostwire.search.relay.icebridge.peer.PeerRecord;
import com.frostwire.search.relay.icebridge.peer.PeerRegistry;
import com.frostwire.util.Logger;
import io.netty.channel.Channel;
import io.netty.util.NetUtil;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Bounded version-2 signed rUDP transport; see {@link RudpAuth} for the wire security contract and
 * limitations. All mutation is serialized by this manager. Listener callbacks MUST be
 * bounded/nonblocking; the built-in listener only reserves a queue slot. Netty writes are
 * nonblocking, never waited on here.
 *
 * <p>A transport ACK advances the sender's sequence even for an undeliverable relay frame. Accepted
 * duplicates are re-ACKed without delivery. Retry/assembly timeout terminates the entire
 * association, never just an ACKed prefix. End-to-end requests still need application deadlines and
 * retry policy.
 */
public final class RudpSessionManager {
  private static final Logger LOG = Logger.getLogger(RudpSessionManager.class);
  private static final long RETRANSMIT_INTERVAL_MS = 500;
  private static final long RETRANSMIT_TIMEOUT_MS = 15_000;
  private static final long SESSION_IDLE_MS = 120_000;

  /**
   * How often an authenticated peer's registry liveness is refreshed from inbound traffic. Keeps
   * stable sessions (no new HELLO) addressable without per-packet overhead.
   */
  private static final long REGISTRY_TOUCH_INTERVAL_MS = 30_000;

  private static final int MAX_RETRIES = 5;
  private static final int SEND_WINDOW = 32;
  private static final int MAX_SESSIONS_PER_SUBNET_24 = 256;
  private static final long MAX_PENDING_BYTES = 16L * 1024 * 1024;
  private static final int MAX_PENDING_PACKETS = 16_384;
  private static final int MAX_GLOBAL_SESSIONS = 4096;
  private static final int FRAG_HEADER_SIZE = 12;

  /** Of the packets a relay takes at once, those kept from an address over its own share. */
  private static final int PACKETS_FOR_OTHERS = 1000;

  /** Unfinished handshakes kept for a peer that already has a session; a newer one evicts. */
  static final int MAX_REPLACEMENTS_PER_PEER = 4;

  /** Sessions above the cap for peers that are replacing the one they have. */
  private static final int REPLACEMENT_HEADROOM = 32;

  private final IdentityKeys identity;
  private final PeerRegistry registry;
  private final IceBridgeMetrics metrics;
  private final RudpMessageListener messageListener;
  // One clock for every timer here, so tests and fuzz harnesses can move time (#1397).
  private final LongSupplier nanoClock;
  private final FragmentReassembler reassembler;
  private final RateLimiter helloPerIp;
  private final RateLimiter helloGlobal;
  private final RateLimiter packetPerIp;
  private final RateLimiter packetGlobal;
  // A CID has exactly one owner and exactly one map entry, including simultaneous open.
  private final Map<Long, RudpSession> sessionsByRemoteId = new HashMap<>();
  private final Map<InetSocketAddress, RudpSession> sessionsByAddress = new HashMap<>();
  private final SecureRandom random = new SecureRandom();
  private final ScheduledExecutorService scheduler;
  private Channel channel;
  private boolean closed;
  private long sessionsOpened;
  private int maxSessions = IceBridgeConfig.DEFAULT_MAX_SESSIONS;

  /**
   * Creates a manager that starts its own daemon thread ({@code icebridge-rudp-manager}) running
   * retransmission and idle eviction every 500 ms.
   *
   * @param identity this node's Ed25519 identity, used to sign packets
   * @param registry peer registry consulted for routing and refreshed for live peers
   * @param metrics counters updated per packet and per refused handshake
   * @param listener receives authenticated application payloads; must not block
   */
  public RudpSessionManager(
      IdentityKeys identity,
      PeerRegistry registry,
      IceBridgeMetrics metrics,
      RudpMessageListener listener) {
    this(identity, registry, metrics, listener, System::nanoTime, true);
  }

  /**
   * With a nanosecond clock. Without the scheduler, retransmission and eviction run only when
   * {@link #tick()} is called, so a test or fuzz harness owns time and runs single-threaded.
   */
  RudpSessionManager(
      IdentityKeys identity,
      PeerRegistry registry,
      IceBridgeMetrics metrics,
      RudpMessageListener listener,
      LongSupplier nanoClock,
      boolean startScheduler) {
    this.identity = identity;
    this.registry = registry;
    this.metrics = metrics;
    this.messageListener = listener;
    this.nanoClock = nanoClock;
    this.reassembler = new FragmentReassembler(nanoClock);
    this.helloPerIp = new RateLimiter(10, 2, 4096, 60_000, nanoClock);
    this.helloGlobal = new RateLimiter(200, 50, 2, 60_000, nanoClock);
    // Room for every session, and for those that came and went within the idle time.
    this.packetPerIp = new RateLimiter(1000, 500, 4 * MAX_GLOBAL_SESSIONS, 60_000, nanoClock);
    this.packetGlobal = new RateLimiter(2000, 2000, 1, 60_000, nanoClock);
    if (startScheduler) {
      scheduler =
          Executors.newSingleThreadScheduledExecutor(
              r -> {
                Thread t = new Thread(r, "icebridge-rudp-manager");
                t.setDaemon(true);
                return t;
              });
      scheduler.scheduleWithFixedDelay(
          this::retransmitAndEvict,
          RETRANSMIT_INTERVAL_MS,
          RETRANSMIT_INTERVAL_MS,
          TimeUnit.MILLISECONDS);
    } else {
      scheduler = null;
    }
  }

  /** One retransmit-and-evict pass, as the scheduler runs every RETRANSMIT_INTERVAL_MS. */
  void tick() {
    retransmitAndEvict();
  }

  /** Sets the Netty UDP channel used for all writes; until then nothing is sent. */
  public synchronized void setChannel(Channel channel) {
    this.channel = channel;
  }

  /** The bound UDP endpoint, not the configured zero used to request automatic binding. */
  public synchronized int boundPort() {
    if (channel == null
        || !channel.isOpen()
        || !(channel.localAddress() instanceof InetSocketAddress)) {
      return 0;
    }
    return ((InetSocketAddress) channel.localAddress()).getPort();
  }

  /** True reserves bounded next-hop ownership; false means no work was accepted. */
  public synchronized boolean deliver(byte[] targetPub, byte[] payload) {
    if (closed || targetPub == null || targetPub.length != 32 || !validPayload(payload)) {
      logDeliverFailure(
          targetPub,
          false,
          false,
          null,
          false,
          false,
          closed ? "closed" : "invalid-input",
          payload == null ? -1 : payload.length);
      return false;
    }
    if (Arrays.equals(targetPub, identity.ed25519PubRaw())) {
      if (notifyListener(identity.ed25519PubRaw(), payload)) {
        return true;
      }
      logDeliverFailure(
          targetPub, false, false, null, false, false, "self-delivery-rejected", payload.length);
      return false;
    }
    PeerRecord target = registry.lookup(targetPub);
    boolean targetKnown = target != null;
    InetSocketAddress address =
        targetKnown ? literalAddress(target.host(), target.rudpPort()) : null;
    boolean liveSession = false;
    boolean dialFailed = false;
    boolean queueFull = false;
    String reason;
    if (targetKnown) {
      if (isLocalRudpEndpoint(address)) {
        if (deliverToLocalPollClient(targetPub, new byte[0], payload)) {
          return true;
        }
        logDeliverFailure(
            targetPub, true, false, address, false, true, "local-poll-queue-full", payload.length);
        return false;
      }
      RudpSession live = findSessionByPub(targetPub);
      if (live != null) {
        liveSession = true;
        if (queueData(live, payload)) {
          return true;
        }
        queueFull = true;
        reason = "live-session-queue-full";
      } else if (address != null) {
        RudpSession session = connectSession(address, targetPub);
        if (session != null && queueData(session, payload)) {
          return true;
        }
        dialFailed = session == null;
        queueFull = session != null;
        reason = dialFailed ? "dial-failed" : "dial-queue-full";
      } else {
        reason = "no-literal-address";
      }
    } else {
      reason = "target-unknown";
    }
    if (payload.length > RelayFrame.MAX_APP_PAYLOAD) {
      logDeliverFailure(
          targetPub,
          targetKnown,
          liveSession,
          address,
          dialFailed,
          queueFull,
          reason + ":payload-over-relay-cap",
          payload.length);
      return false;
    }
    // Direct session path failed transiently (queue full or dial failed).
    // Fall back to the existing bounded mesh flood rather than a hard false.
    boolean forwarded = forward(targetPub, payload, IceBridgeTopology.get().meshHopTtl(), null);
    if (!forwarded) {
      logDeliverFailure(
          targetPub,
          targetKnown,
          liveSession,
          address,
          dialFailed,
          queueFull,
          reason + ":no-forwarder-accepted",
          payload.length);
    }
    return forwarded;
  }

  private static void logDeliverFailure(
      byte[] targetPub,
      boolean targetKnown,
      boolean liveSession,
      InetSocketAddress address,
      boolean dialFailed,
      boolean queueFull,
      String reason,
      int payloadBytes) {
    LOG.info(
        "deliver failed target="
            + hexPrefix(targetPub, 12)
            + " targetKnown="
            + targetKnown
            + " liveSession="
            + liveSession
            + " address="
            + formatAddress(address)
            + " dialFailed="
            + dialFailed
            + " queueFull="
            + queueFull
            + " payloadBytes="
            + payloadBytes
            + " reason="
            + reason);
  }

  private static String hexPrefix(byte[] bytes, int hexChars) {
    if (bytes == null) {
      return "null";
    }
    int count = Math.min(bytes.length, Math.max(0, hexChars / 2));
    StringBuilder sb = new StringBuilder(count * 2);
    for (int i = 0; i < count; i++) {
      int value = bytes[i] & 0xFF;
      sb.append(Character.forDigit(value >>> 4, 16)).append(Character.forDigit(value & 0xF, 16));
    }
    return sb.toString();
  }

  private static String formatAddress(InetSocketAddress address) {
    if (address == null || address.getAddress() == null) {
      return "null";
    }
    return address.getAddress().getHostAddress() + ":" + address.getPort();
  }

  /**
   * Explicit identity discovery when no expected peer is known. Callers with a known identity use
   * deliver(), which pins that identity in the transcript. Unresolved addresses are rejected: no
   * DNS executes on the receive loop.
   */
  public synchronized long connect(InetSocketAddress remoteAddress) {
    RudpSession session = connectSession(remoteAddress, expectedPeer(remoteAddress));
    return session == null ? -1 : session.localConnectionId();
  }

  /** Outcome of {@link #probe(String, int, boolean)}. */
  public enum ProbeState {
    /** No handshake exists (nothing started, the endpoint was invalid, or it was cancelled). */
    NONE,
    /** The HELLO was sent but the endpoint has not completed the handshake yet. */
    PENDING,
    /** The endpoint proved possession of an identity key; see {@link ProbeResult#pub()}. */
    ESTABLISHED
  }

  /** Result of an identity probe: a {@link ProbeState} and, once established, the peer's key. */
  public static final class ProbeResult {
    private final ProbeState state;
    private final byte[] pub;

    ProbeResult(ProbeState state, byte[] pub) {
      this.state = state;
      this.pub = pub == null ? null : pub.clone();
    }

    /** Returns how far the probed endpoint got in the handshake. */
    public ProbeState state() {
      return state;
    }

    /** The authenticated 32-byte Ed25519 key of the endpoint; only set when ESTABLISHED. */
    public byte[] pub() {
      return pub == null ? null : pub.clone();
    }
  }

  /**
   * Identity discovery over rUDP. A node that only knows {@code ip:udpPort} (DHT announce, LAN
   * beacon, seed list, host cache) calls this repeatedly: the first call opens a handshake that
   * pins no expected identity, later calls report whether the endpoint has finished proving
   * possession of its key. The session is the same one the mesh then uses to talk to that peer.
   * Only literal addresses are accepted: no DNS runs on a caller thread. {@code cancel} drops a
   * handshake that never completed so a dead endpoint does not hold a session until it times out.
   */
  public synchronized ProbeResult probe(String host, int port, boolean cancel) {
    InetSocketAddress address = literalAddress(host, port);
    if (closed || !validAddress(address) || isLocalRudpEndpoint(address)) {
      return new ProbeResult(ProbeState.NONE, null);
    }
    RudpSession session = sessionsByAddress.get(address);
    if (cancel) {
      if (session == null) {
        return new ProbeResult(ProbeState.NONE, null);
      }
      if (!session.isAuthenticated()) {
        dropSession(session);
        return new ProbeResult(ProbeState.NONE, null);
      }
    } else if (session == null) {
      session = connectSession(address, expectedPeer(address));
      if (session == null) {
        return new ProbeResult(ProbeState.NONE, null);
      }
    }
    byte[] pub = session.remotePub();
    return session.isAuthenticated() && pub != null
        ? new ProbeResult(ProbeState.ESTABLISHED, pub)
        : new ProbeResult(ProbeState.PENDING, null);
  }

  private RudpSession connectSession(InetSocketAddress address, byte[] expectedPub) {
    if (closed || !validAddress(address)) {
      return null;
    }
    RudpSession existing = sessionsByAddress.get(address);
    if (existing != null && !existing.hasSequenceCapacity(1) && existing.pendingCount() == 0) {
      dropSession(existing);
      existing = null;
    }
    if (existing != null) {
      byte[] peer = existing.remotePub();
      if (expectedPub != null && (peer == null || !Arrays.equals(peer, expectedPub))) {
        return null;
      }
      return existing;
    }
    if (!canCreate(address)
        || !canQueue(null, 1, 2L * (RudpAuth.HELLO_PAYLOAD_LENGTH + 128))
        || !helloGlobal.tryAcquire("outbound")) {
      return null;
    }
    long cid;
    do {
      cid = random.nextLong();
    } while (cid == 0 || cid == -1 || sessionsByRemoteId.containsKey(cid));
    RudpSession session = new RudpSession(cid, cid, address, expectedPub, true, nanoClock);
    session.openOrder = ++sessionsOpened;
    try {
      session.helloPayload = RudpAuth.createHelloPayload(identity, cid, expectedPub);
      sessionsByRemoteId.put(cid, session);
      sessionsByAddress.put(address, session);
      enqueue(session, new RudpPacket(RudpPacket.Type.HELLO, cid, 0, 0, session.helloPayload));
      flush(session);
      return session;
    } catch (Exception e) {
      dropSession(session);
      LOG.warn("Unable to create rUDP handshake", e);
      return null;
    }
  }

  /**
   * Sends an application payload to the peer at a literal address, opening a session when needed
   * and fragmenting payloads above {@link RudpPacket#MAX_FRAGMENT_PAYLOAD}. Reliable but
   * asynchronous: it only queues the packets.
   *
   * @param address literal (already resolved) peer endpoint
   * @param payload application bytes
   * @return true if the bytes were queued, false if the payload was invalid, a session could not be
   *     created or the send queues are full
   */
  public synchronized boolean sendData(InetSocketAddress address, byte[] payload) {
    if (!validPayload(payload)) {
      return false;
    }
    RudpSession session = connectSession(address, expectedPeer(address));
    return session != null && queueData(session, payload);
  }

  private boolean queueData(RudpSession session, byte[] payload) {
    int count =
        (payload.length + RudpPacket.MAX_FRAGMENT_PAYLOAD - 1) / RudpPacket.MAX_FRAGMENT_PAYLOAD;
    long bytes =
        2L
            * (payload.length
                + (long) count
                    * (RudpPacket.HEADER_SIZE + FRAG_HEADER_SIZE + RudpAuth.SIGNATURE_LENGTH));
    if (!canQueue(session, count, bytes)) {
      return false;
    }
    if (count == 1) {
      enqueue(session, session.data(payload));
    } else {
      int group = random.nextInt();
      for (int i = 0; i < count; i++) {
        int offset = i * RudpPacket.MAX_FRAGMENT_PAYLOAD;
        int length = Math.min(RudpPacket.MAX_FRAGMENT_PAYLOAD, payload.length - offset);
        byte[] part =
            ByteBuffer.allocate(FRAG_HEADER_SIZE + length)
                .putInt(group)
                .putInt(i)
                .putInt(count)
                .put(payload, offset, length)
                .array();
        enqueue(
            session,
            new RudpPacket(
                i == count - 1 ? RudpPacket.Type.DATA_END : RudpPacket.Type.DATA_FRAG,
                session.remoteConnectionId(),
                session.nextLocalSequence(),
                session.receivedThroughRemote(),
                part));
      }
    }
    flush(session);
    return true;
  }

  /**
   * Sends a RELAY frame through the peer at {@code address} with the current mesh hop TTL, see
   * {@link #sendRelay(InetSocketAddress, byte[], byte[], int)}.
   *
   * @param address the next hop, a literal endpoint
   * @param targetPub raw 32 byte key of the final destination
   * @param payload application bytes, at most {@link RelayFrame#MAX_APP_PAYLOAD}
   * @return true if the frame was queued
   */
  public boolean sendRelay(InetSocketAddress address, byte[] targetPub, byte[] payload) {
    return sendRelay(address, targetPub, payload, IceBridgeTopology.get().meshHopTtl());
  }

  /**
   * Queues a RELAY frame addressed to {@code targetPub} on the session with the next hop, opening
   * the session if needed. The frame carries this node's key as source.
   *
   * @param address the next hop, a literal endpoint
   * @param targetPub raw 32 byte key of the final destination
   * @param payload application bytes, 1 to {@link RelayFrame#MAX_APP_PAYLOAD} bytes
   * @param ttl further forwarding hops allowed, 0 to {@code IceBridgeTopology.MAX_MESH_HOP_TTL}
   * @return true if queued, false if an argument was out of range or no session could be created
   */
  public synchronized boolean sendRelay(
      InetSocketAddress address, byte[] targetPub, byte[] payload, int ttl) {
    if (targetPub == null
        || targetPub.length != 32
        || !validPayload(payload)
        || payload.length > RelayFrame.MAX_APP_PAYLOAD
        || ttl < 0
        || ttl > IceBridgeTopology.MAX_MESH_HOP_TTL) {
      return false;
    }
    byte[] frame;
    try {
      frame = RelayFrame.encode(identity.ed25519PubRaw(), targetPub, ttl, payload);
    } catch (IllegalArgumentException e) {
      return false;
    }
    RudpSession session = connectSession(address, expectedPeer(address));
    return session != null && queueReliable(session, RudpPacket.Type.RELAY, frame);
  }

  private static long reliableBytes(byte[] payload) {
    return 2L * (payload.length + RudpPacket.HEADER_SIZE + RudpAuth.SIGNATURE_LENGTH);
  }

  private boolean queueReliable(RudpSession session, RudpPacket.Type type, byte[] payload) {
    if (payload.length + RudpAuth.SIGNATURE_LENGTH > RudpPacket.MAX_WIRE_PAYLOAD
        || !canQueue(session, 1, reliableBytes(payload))) {
      return false;
    }
    enqueue(
        session,
        new RudpPacket(
            type,
            session.remoteConnectionId(),
            session.nextLocalSequence(),
            session.receivedThroughRemote(),
            payload));
    flush(session);
    return true;
  }

  private boolean canQueue(RudpSession session, int count, long bytes) {
    if (closed
        || (session != null
            && (!session.hasSequenceCapacity(count)
                || session.pendingCount() + count > RudpSession.MAX_PENDING_PACKETS
                || session.retainedBytes() > RudpSession.MAX_RETAINED_BYTES - bytes))) {
      return false;
    }
    long retained = 0;
    int packets = 0;
    for (RudpSession current : sessionsByRemoteId.values()) {
      retained += current.retainedBytes();
      packets += current.pendingCount();
    }
    return retained <= MAX_PENDING_BYTES - bytes && packets <= MAX_PENDING_PACKETS - count;
  }

  private void enqueue(RudpSession session, RudpPacket packet) {
    if (!session.addPending(
        packet.sequence(), new PendingPacket(packet, session.remoteAddress(), nowMs()))) {
      throw new IllegalStateException("rUDP reservation invariant");
    }
  }

  private void flush(RudpSession session) {
    if (channel == null || !channel.isOpen() || !channel.isWritable()) {
      return;
    }
    int window = 0;
    for (PendingPacket pending : session.pending().values()) {
      if (pending.packet.sequence() != 0 && !session.isAuthenticated()) {
        continue;
      }
      if (window++ >= SEND_WINDOW) {
        break;
      }
      if (!pending.sent) {
        try {
          pending.wirePacket =
              handshakeUnsigned(pending.packet.type())
                  ? pending.packet
                  : RudpAuth.protect(
                      identity, session.remotePub(), session.transcript, pending.packet);
          pending.sent = true;
          pending.lastSentMs = nowMs();
          session.markSent(pending.packet.sequence());
          write(session.remoteAddress(), pending.wirePacket);
        } catch (Exception e) {
          LOG.warn("Unable to sign rUDP packet", e);
          dropSession(session);
          return;
        }
      }
    }
  }

  /**
   * Processes one decoded datagram: drops invalid or rate-limited ones, runs the handshake,
   * verifies signatures, acknowledges data and delivers payloads to the listener. Ignores
   * HOLE_PUNCH packets and any packet of an unknown or unauthenticated session. Synchronized on the
   * manager; called from the rUDP ingest worker.
   *
   * @param envelope the packet and the address it came from
   */
  public synchronized void onPacket(RudpPacketEnvelope envelope) {
    if (closed
        || envelope == null
        || envelope.packet() == null
        || !validAddress(envelope.sender())) {
      return;
    }
    RudpPacket packet = envelope.packet();
    InetSocketAddress sender = envelope.sender();
    if (packet.size() > RudpPacket.HEADER_SIZE + RudpPacket.MAX_WIRE_PAYLOAD) {
      return;
    }
    metrics.rudpPacketIn(packet.size());
    // Introductions are disabled in v2. There is no authenticated request/
    // target-consent protocol yet; never resolve or dial an unsolicited hint.
    if (packet.type() == RudpPacket.Type.HOLE_PUNCH
        || packet.type() == RudpPacket.Type.HOLE_PUNCH_RESPONSE) {
      return;
    }
    if (handshakeUnsigned(packet.type())) {
      if (packet.sequence() != 0 || packet.ackThrough() != 0 || !allowHello(sender)) {
        return;
      }
      if (packet.type() == RudpPacket.Type.HELLO) {
        handleHello(packet, sender);
      } else {
        handleHelloAck(packet, sender);
      }
      return;
    }
    RudpSession session = sessionsByRemoteId.get(packet.connectionId());
    if (session == null
        || session.transcript == null
        || !session.validAck(packet.ackThrough())
        || !allowPacket(session)) {
      return;
    }
    packet =
        RudpAuth.unprotect(
            session.remotePublicKey(),
            session.remotePub(),
            identity.ed25519PubRaw(),
            session.transcript,
            packet);
    if (packet == null) {
      return;
    }
    if (packet.type() == RudpPacket.Type.HELLO_FINISH
        || packet.type() == RudpPacket.Type.HELLO_READY) {
      finishHandshake(session, packet, sender);
      return;
    }
    if (!session.isAuthenticated()) {
      return;
    }
    touchRegistryIfDue(session);
    if (packet.type() == RudpPacket.Type.PATH_RESPONSE) {
      if (packet.sequence() == 0
          && packet.ackThrough() == 0
          && sender.equals(session.candidateAddress)
          && Arrays.equals(packet.payload(), session.pathChallenge)
          && nanoClock.getAsLong() - session.pathChallengeNanos < TimeUnit.SECONDS.toNanos(5)) {
        rebindSessionAddress(session, sender);
        session.candidateAddress = null;
        session.pathChallenge = null;
      }
      return;
    }
    if (!sender.equals(session.remoteAddress())) {
      challengePath(session, sender);
      return;
    }
    if (packet.type() == RudpPacket.Type.PATH_CHALLENGE) {
      if (packet.sequence() == 0 && packet.ackThrough() == 0 && packet.payload().length == 32) {
        sendProtected(
            session,
            sender,
            new RudpPacket(
                RudpPacket.Type.PATH_RESPONSE, packet.connectionId(), 0, 0, packet.payload()));
      }
      return;
    }
    if (packet.type() == RudpPacket.Type.DATA_ACK) {
      int previous = session.ackedThroughLocal();
      if (packet.sequence() == 0
          && packet.payload().length == 0
          && session.ackLocal(packet.ackThrough())) {
        if (Integer.compareUnsigned(packet.ackThrough(), previous) > 0) {
          session.markActivity();
        }
        flush(session);
      }
      return;
    }
    if (packet.sequence() == 0) {
      return;
    }
    if (Integer.compareUnsigned(packet.sequence(), session.receivedThroughRemote()) <= 0) {
      sendProtected(session, sender, session.dataAck());
      return;
    }
    if (packet.sequence() != session.receivedThroughRemote() + 1) {
      return;
    }
    if (session.fragmentKey != null
        && packet.type() != RudpPacket.Type.DATA_FRAG
        && packet.type() != RudpPacket.Type.DATA_END) {
      return;
    }
    boolean accepted = false;
    switch (packet.type()) {
      case DATA:
        accepted =
            validPayload(packet.payload()) && notifyListener(session.remotePub(), packet.payload());
        break;
      case DATA_FRAG:
      case DATA_END:
        accepted = handleFragment(session, packet);
        break;
      case RELAY:
        accepted = handleRelay(session, packet.payload());
        break;
      case RELAY_RESPONSE:
        byte[] response = packet.payload();
        if (response.length > 32 && response.length - 32 <= RelayFrame.MAX_APP_PAYLOAD) {
          // Preserve authenticated hop attribution. Origin identity is
          // carried and verified independently by the application.
          accepted =
              notifyListener(
                  session.remotePub(), Arrays.copyOfRange(response, 32, response.length));
        }
        break;
      default:
        return;
    }
    if (accepted) {
      session.receiveRemote(packet.sequence());
      session.ackLocal(packet.ackThrough());
      sendProtected(session, sender, session.dataAck());
      flush(session);
    }
  }

  private void handleHello(RudpPacket packet, InetSocketAddress sender) {
    byte[] hello = packet.payload();
    RudpSession known = sessionsByRemoteId.get(packet.connectionId());
    if (known != null) {
      if (!known.weAreInitiator()
          && sender.equals(known.remoteAddress())
          && Arrays.equals(known.helloPayload, hello)) {
        write(
            sender,
            new RudpPacket(
                RudpPacket.Type.HELLO_ACK, packet.connectionId(), 0, 0, known.ackPayload));
      }
      return;
    }
    if (!RudpAuth.verifyHello(packet.connectionId(), hello)
        || !RudpAuth.intendedFor(hello, identity.ed25519PubRaw())) {
      return;
    }
    byte[] peer = Arrays.copyOf(hello, 32);
    if (Arrays.equals(peer, identity.ed25519PubRaw())) {
      return;
    }
    if (!acceptsIdentity(peer, "HELLO")) {
      return;
    }
    RudpSession outbound = sessionsByAddress.get(sender);
    if (outbound != null
        && outbound.remotePub() != null
        && !Arrays.equals(outbound.remotePub(), peer)) {
      return;
    }
    // A fresh signed HELLO means the peer lost the old CID. Replace an
    // authenticated association (once this handshake finishes), or an
    // initiator handshake that already failed to complete. Unauthenticated
    // simultaneous open still keeps the lower pub as initiator and
    // transfers queued work.
    boolean replaceStale =
        outbound != null && (outbound.isAuthenticated() || handshakeStalled(outbound));
    if (outbound != null
        && !replaceStale
        && (!outbound.weAreInitiator() || comparePub(identity.ed25519PubRaw(), peer) < 0)) {
      return;
    }
    List<RudpSession> samePub = sessionsForPub(peer);
    if (outbound == null && samePub.isEmpty() && !canCreate(sender)) {
      metrics.helloRejected();
      return;
    }
    // Whoever saw a HELLO can send it again, from anywhere. While the peer has
    // a working session, or one being opened at another address, a new handshake
    // waits beside it and takes over when HELLO_FINISH proves the peer is behind it.
    boolean waitForFinish = hasAuthenticated(samePub);
    for (RudpSession other : samePub) {
      waitForFinish |= other != outbound;
    }
    if (waitForFinish && !makeRoomForReplacement(samePub)) {
      metrics.helloRejected();
      return;
    }
    RudpSession session =
        new RudpSession(
            packet.connectionId(), packet.connectionId(), sender, peer, false, nanoClock);
    session.openOrder = ++sessionsOpened;
    try {
      session.helloPayload = hello;
      session.ackPayload = RudpAuth.createAckPayload(identity, packet.connectionId(), hello);
      session.transcript = RudpAuth.transcript(hello, session.ackPayload);
      if (!waitForFinish) {
        takeOver(session, outbound, samePub);
      }
      sessionsByRemoteId.put(packet.connectionId(), session);
      write(
          sender,
          new RudpPacket(
              RudpPacket.Type.HELLO_ACK, packet.connectionId(), 0, 0, session.ackPayload));
    } catch (Exception e) {
      dropSession(session);
      LOG.warn("Unable to sign rUDP response", e);
    }
  }

  private static boolean hasAuthenticated(List<RudpSession> sessions) {
    for (RudpSession session : sessions) {
      if (session.isAuthenticated()) {
        return true;
      }
    }
    return false;
  }

  /** An inbound handshake that has not proved its peer and does not own its address. */
  private boolean isWaiting(RudpSession session) {
    return !session.isAuthenticated()
        && !session.weAreInitiator()
        && sessionsByAddress.get(session.remoteAddress()) != session;
  }

  private RudpSession oldestWaiting(Collection<RudpSession> sessions) {
    RudpSession oldest = null;
    for (RudpSession session : sessions) {
      if (isWaiting(session) && (oldest == null || session.openOrder < oldest.openOrder)) {
        oldest = session;
      }
    }
    return oldest;
  }

  /**
   * Bounds the waiting handshakes, of one peer and in all. The oldest goes first, so replayed
   * HELLOs cannot hold every place against a peer that really reconnects.
   */
  private boolean makeRoomForReplacement(List<RudpSession> samePub) {
    int waiting = 0;
    for (RudpSession session : samePub) {
      if (isWaiting(session)) {
        waiting++;
      }
    }
    int cap = Math.min(maxSessions, MAX_GLOBAL_SESSIONS) + REPLACEMENT_HEADROOM;
    RudpSession oldest = null;
    if (waiting >= MAX_REPLACEMENTS_PER_PEER) {
      oldest = oldestWaiting(samePub);
    } else if (sessionsByRemoteId.size() >= cap) {
      oldest = oldestWaiting(sessionsByRemoteId.values());
    }
    if (oldest != null) {
      dropSession(oldest);
    }
    return sessionsByRemoteId.size() < cap;
  }

  /**
   * Makes {@code session} the peer's only association and the owner of its address, with the
   * messages the sessions it replaces had not delivered yet, oldest session first.
   *
   * @param atAddress the session that owned the address, for the same peer or for one whose key was
   *     not known yet; may be null
   */
  private void takeOver(RudpSession session, RudpSession atAddress, List<RudpSession> samePub) {
    List<RudpSession> replaced = new ArrayList<>(samePub);
    if (atAddress != null && !replaced.contains(atAddress)) {
      replaced.add(atAddress);
    }
    replaced.sort(Comparator.comparingLong(old -> old.openOrder));
    for (RudpSession old : replaced) {
      transferPending(old, session);
    }
    for (RudpSession old : replaced) {
      dropSession(old);
    }
    if (!replaced.isEmpty()) {
      LOG.info("rUDP association replaced");
    }
    sessionsByAddress.put(session.remoteAddress(), session);
  }

  private static void transferPending(RudpSession from, RudpSession to) {
    if (to.pendingCount() + from.pendingCount() > RudpSession.MAX_PENDING_PACKETS
        || to.retainedBytes() + from.retainedBytes() > RudpSession.MAX_RETAINED_BYTES) {
      // Part of a queue could end inside a message; the senders' own retries cover this.
      LOG.info("rUDP association replaced without its queue: no room");
      return;
    }
    boolean headless = true;
    for (PendingPacket pending : from.pending().values()) {
      RudpPacket old = pending.packet;
      if (old.sequence() == 0) {
        continue;
      }
      // The peer acknowledged the start of this message on the old association and
      // lost it with it. It would refuse the rest forever, and all that is behind it.
      headless = headless && isLaterFragment(old);
      if (headless) {
        continue;
      }
      RudpPacket transferred =
          new RudpPacket(
              old.type(), to.remoteConnectionId(), to.nextLocalSequence(), 0, old.payload());
      if (!to.addPending(
          transferred.sequence(),
          new PendingPacket(transferred, to.remoteAddress(), pending.firstSentMs))) {
        throw new IllegalStateException("rUDP transfer reservation invariant");
      }
    }
  }

  /** Whether this is a fragment other than the first of its message. */
  private static boolean isLaterFragment(RudpPacket packet) {
    return (packet.type() == RudpPacket.Type.DATA_FRAG || packet.type() == RudpPacket.Type.DATA_END)
        && ByteBuffer.wrap(packet.payload()).getInt(4) > 0;
  }

  /**
   * Lets a handshake that has just proved its peer take over from the peer's other sessions. False
   * means not now. It is dropped when a session opened after it already works or its address
   * belongs to another peer, and keeps waiting while the peer is due to answer our own dial.
   */
  private boolean replaceOtherSessions(RudpSession session) {
    RudpSession atAddress = sessionsByAddress.get(session.remoteAddress());
    if (atAddress == session) {
      return true;
    }
    boolean refused =
        atAddress != null
            && atAddress.remotePub() != null
            && !atAddress.hasRemotePub(session.remotePub());
    List<RudpSession> others = sessionsForPub(session.remotePub());
    others.remove(session);
    for (RudpSession other : others) {
      refused |= other.isAuthenticated() && other.openOrder > session.openOrder;
    }
    if (refused) {
      dropSession(session);
      return false;
    }
    if (comparePub(identity.ed25519PubRaw(), session.remotePub()) < 0) {
      // Simultaneous open: the peer, with the higher key, gives up this handshake when our
      // HELLO reaches it. If our dial fails, its repeated FINISH completes this one. A dial
      // to another address that got no answer is no reason to wait: the peer has moved.
      boolean ourDialWins = atAddress != null && isOpenDial(atAddress);
      for (RudpSession other : others) {
        ourDialWins |= isOpenDial(other) && !handshakeStalled(other);
      }
      if (ourDialWins) {
        return false;
      }
    }
    takeOver(session, atAddress, others);
    return true;
  }

  private static boolean isOpenDial(RudpSession session) {
    return session.weAreInitiator() && !session.isAuthenticated();
  }

  private void handleHelloAck(RudpPacket packet, InetSocketAddress sender) {
    RudpSession session = sessionsByRemoteId.get(packet.connectionId());
    byte[] ack = packet.payload();
    if (session == null
        || !session.weAreInitiator()
        || !sender.equals(session.remoteAddress())
        || session.isAuthenticated()
        || !RudpAuth.verifyAck(packet.connectionId(), session.helloPayload, ack)) {
      return;
    }
    byte[] peer = Arrays.copyOf(ack, 32);
    if (session.remotePub() != null && !Arrays.equals(session.remotePub(), peer)) {
      return;
    }
    if (!acceptsIdentity(peer, "HELLO_ACK")) {
      return;
    }
    if (session.ackPayload != null && !Arrays.equals(session.ackPayload, ack)) {
      return;
    }
    session.setRemotePub(peer);
    session.ackPayload = ack;
    session.transcript = RudpAuth.transcript(session.helloPayload, ack);
    if (session.pending().get(0) != null
        && session.pending().get(0).packet.type() == RudpPacket.Type.HELLO_FINISH) {
      return;
    }
    session.removePending(0);
    enqueue(
        session,
        new RudpPacket(RudpPacket.Type.HELLO_FINISH, packet.connectionId(), 0, 0, new byte[0]));
    flush(session);
  }

  private void finishHandshake(RudpSession session, RudpPacket packet, InetSocketAddress sender) {
    if (!sender.equals(session.remoteAddress())
        || packet.sequence() != 0
        || packet.ackThrough() != 0
        || packet.payload().length != 0) {
      return;
    }
    if (packet.type() == RudpPacket.Type.HELLO_FINISH && !session.weAreInitiator()) {
      if (!session.isAuthenticated()) {
        if (!replaceOtherSessions(session)) {
          return;
        }
        session.authenticate();
        learnEndpoint(session);
      }
      sendProtected(
          session,
          sender,
          new RudpPacket(RudpPacket.Type.HELLO_READY, packet.connectionId(), 0, 0, new byte[0]));
      flush(session);
    } else if (packet.type() == RudpPacket.Type.HELLO_READY && session.weAreInitiator()) {
      if (!session.isAuthenticated()) {
        session.authenticate();
        session.removePending(0);
        // The peer accepted our dial, so it no longer has the sessions it had with us
        // before: move what they had not delivered.
        List<RudpSession> older = sessionsForPub(session.remotePub());
        older.removeIf(old -> !old.isAuthenticated() || old.openOrder >= session.openOrder);
        takeOver(session, null, older);
        learnEndpoint(session);
      }
      flush(session);
    }
  }

  private boolean handleFragment(RudpSession session, RudpPacket packet) {
    byte[] raw = packet.payload();
    if (raw.length <= FRAG_HEADER_SIZE) {
      return false;
    }
    ByteBuffer header = ByteBuffer.wrap(raw);
    int groupId = header.getInt();
    int index = header.getInt();
    int total = header.getInt();
    String key = groupPrefix(session) + groupId;
    if ((session.fragmentKey != null && !session.fragmentKey.equals(key))
        || index != session.nextFragmentIndex) {
      return false;
    }
    FragmentReassembler.Result result =
        reassembler.accept(
            key,
            index,
            total,
            packet.type() == RudpPacket.Type.DATA_END,
            Arrays.copyOfRange(raw, FRAG_HEADER_SIZE, raw.length));
    if (result.state == FragmentReassembler.State.REJECTED) {
      return false;
    }
    session.fragmentKey = key;
    if (result.state == FragmentReassembler.State.RETAINED) {
      session.nextFragmentIndex++;
      return true;
    }
    // Final sequence remains unadvanced while blocked. Its ordinary retry
    // finds the retained COMPLETE result, not a new prefix-less assembly.
    if (!notifyListener(session.remotePub(), result.payload)) {
      return false;
    }
    reassembler.release(key);
    session.fragmentKey = null;
    session.nextFragmentIndex = 0;
    return true;
  }

  private boolean handleRelay(RudpSession sender, byte[] bytes) {
    RelayFrame frame;
    try {
      frame = RelayFrame.decode(bytes);
    } catch (IllegalArgumentException e) {
      return false;
    }
    // Each accessor of the frame copies its array: take each one once, not once per use.
    byte[] source = frame.sourcePub();
    if (!sender.hasRemotePub(source) || frame.hopTtl() > IceBridgeTopology.MAX_MESH_HOP_TTL) {
      return false;
    }
    byte[] target = frame.targetPub();
    byte[] app = frame.appPayload();
    if (Arrays.equals(target, identity.ed25519PubRaw())) {
      return notifyListener(sender.remotePub(), app);
    }
    PeerRecord targetRecord = registry.lookup(target);
    if (targetRecord != null) {
      InetSocketAddress address = literalAddress(targetRecord.host(), targetRecord.rudpPort());
      if (isLocalRudpEndpoint(address)) {
        return deliverToLocalPollClient(target, sender.remotePub(), app);
      }
      RudpSession next = findSessionByPub(target);
      if (next == null) {
        next = connectSession(address, target);
      }
      if (next != null) {
        byte[] response = ByteBuffer.allocate(32 + app.length).put(source).put(app).array();
        if (queueReliable(next, RudpPacket.Type.RELAY_RESPONSE, response)) {
          return true;
        }
        if (next.isAuthenticated() && canQueue(null, 1, reliableBytes(response))) {
          return false;
        }
      }
    } else if (frame.hopTtl() > 0) {
      forward(target, app, frame.hopTtl() - 1, source);
    }
    // ACK an undeliverable frame so retries don't block the sender's other targets.
    return true;
  }

  private boolean forward(byte[] target, byte[] payload, int ttl, byte[] exclude) {
    boolean accepted = false;
    int remaining = IceBridgeTopology.get().meshBroadcastFanout();
    byte[] local = identity.ed25519PubRaw();
    for (PeerRecord peer : registry.lookupForwarders(remaining + 2)) {
      byte[] pub = peer.ed25519Pub();
      if (Arrays.equals(pub, local) || Arrays.equals(pub, exclude)) {
        continue;
      }
      if (sendRelay(literalAddress(peer.host(), peer.rudpPort()), target, payload, ttl)) {
        accepted = true;
      }
      if (--remaining == 0) {
        break;
      }
    }
    return accepted;
  }

  private boolean notifyListener(byte[] source, byte[] payload) {
    if (messageListener == null) {
      return false;
    }
    try {
      if (messageListener instanceof InboundMessageQueue) {
        return ((InboundMessageQueue) messageListener)
            .offerFromRudp(identity.ed25519PubRaw(), source, payload);
      }
      messageListener.onMessage(source.clone(), payload.clone());
      return true;
    } catch (RuntimeException e) {
      LOG.warn("rUDP listener rejected delivery", e);
      return false;
    }
  }

  private boolean deliverToLocalPollClient(byte[] target, byte[] source, byte[] payload) {
    return messageListener instanceof InboundMessageQueue
        && ((InboundMessageQueue) messageListener).offerForTarget(target, source, payload);
  }

  /**
   * A signed handshake proves possession of a key, not that the key cost anything. Refuse a peer
   * whose identity lacks the proof of work every released FrostWire mints (IceBridge white paper
   * §10.5); without this check Sybil identities are free.
   */
  private boolean acceptsIdentity(byte[] peer, String step) {
    if (IdentityKeys.meetsIdentityDifficulty(peer)) {
      return true;
    }
    metrics.helloRejected();
    LOG.debug(
        "rUDP "
            + step
            + " refused: identity "
            + com.frostwire.util.Hex.encode(peer).substring(0, 16)
            + " is below the "
            + com.frostwire.search.relay.KarmaConstants.IDENTITY_DIFFICULTY
            + "-bit proof of work");
    return false;
  }

  private boolean allowHello(InetSocketAddress sender) {
    // Global budget before allocating an IP bucket, including known-peer
    // retries. Limiter exceptions fail closed rather than bypassing crypto admission.
    // A source over its own quota is refused before it can use up everyone's.
    try {
      String ip = sender.getAddress().getHostAddress();
      boolean allowed =
          !helloPerIp.isExhausted(ip)
              && helloGlobal.tryAcquire("inbound")
              && helloPerIp.tryAcquire(ip);
      if (!allowed) {
        metrics.helloRejected();
      }
      return allowed;
    } catch (RuntimeException e) {
      metrics.helloRejected();
      return false;
    }
  }

  /**
   * Whether the relay takes one more packet of this session. An address over its share may still
   * use what nobody else needs, but not the last {@link #PACKETS_FOR_OTHERS}, so that a flood from
   * one address doesn't cut off the rest. The address is that of the session: the sender of a
   * packet can be forged. An unfinished handshake can come from a forged address, so those have a
   * share of their own.
   */
  private boolean allowPacket(RudpSession session) {
    String ip = session.remoteAddress().getAddress().getHostAddress();
    return (packetPerIp.tryAcquire(session.isAuthenticated() ? ip : ip + " handshake")
            || packetGlobal.available("packets") > PACKETS_FOR_OTHERS)
        && packetGlobal.tryAcquire("packets");
  }

  private boolean canCreate(InetSocketAddress address) {
    if (sessionsByRemoteId.size() >= Math.min(maxSessions, MAX_GLOBAL_SESSIONS)) {
      return false;
    }
    return withinSubnetLimit(address, null);
  }

  private boolean withinSubnetLimit(InetSocketAddress address, RudpSession migrating) {
    byte[] ip = address.getAddress().getAddress();
    int count = 0;
    for (RudpSession session : sessionsByRemoteId.values()) {
      if (session == migrating) {
        continue;
      }
      byte[] other = session.remoteAddress().getAddress().getAddress();
      // IPv4 /24 or IPv6 /64, same cap on every creation path.
      int prefix = ip.length == 4 ? 3 : 8;
      if (ip.length == other.length
          && Arrays.equals(Arrays.copyOf(ip, prefix), Arrays.copyOf(other, prefix))) {
        count++;
      }
    }
    return count < MAX_SESSIONS_PER_SUBNET_24;
  }

  private void challengePath(RudpSession session, InetSocketAddress candidate) {
    long now = nanoClock.getAsLong();
    if (session.pathChallenge != null
        && now - session.pathChallengeNanos < TimeUnit.SECONDS.toNanos(5)) {
      return;
    }
    if (sessionsByAddress.containsKey(candidate) || !withinSubnetLimit(candidate, session)) {
      return;
    }
    session.pathChallenge = new byte[32];
    random.nextBytes(session.pathChallenge);
    session.candidateAddress = candidate;
    session.pathChallengeNanos = now;
    sendProtected(
        session,
        candidate,
        new RudpPacket(
            RudpPacket.Type.PATH_CHALLENGE,
            session.remoteConnectionId(),
            0,
            0,
            session.pathChallenge));
  }

  private void rebindSessionAddress(RudpSession session, InetSocketAddress address) {
    RudpSession owner = sessionsByAddress.get(address);
    if ((owner != null && owner != session) || !withinSubnetLimit(address, session)) {
      return;
    }
    sessionsByAddress.remove(session.remoteAddress(), session);
    session.setRemoteAddress(address);
    sessionsByAddress.put(address, session);
    learnEndpoint(session);
  }

  private void learnEndpoint(RudpSession session) {
    InetSocketAddress address = session.remoteAddress();
    if (!address.getAddress().isLoopbackAddress()) {
      registry.learnObservedEndpoint(
          session.remotePub(), address.getAddress().getHostAddress(), address.getPort());
    }
  }

  private void sendProtected(RudpSession session, InetSocketAddress recipient, RudpPacket packet) {
    try {
      write(recipient, RudpAuth.protect(identity, session.remotePub(), session.transcript, packet));
    } catch (Exception e) {
      LOG.warn("Unable to sign rUDP control packet", e);
    }
  }

  private void write(InetSocketAddress recipient, RudpPacket packet) {
    if (channel != null && channel.isOpen() && channel.isWritable()) {
      metrics.rudpPacketOut(packet.size());
      channel.writeAndFlush(new RudpPacketEnvelope(packet, null, recipient));
    }
  }

  private synchronized void retransmitAndEvict() {
    if (closed) {
      return;
    }
    long now = nowMs();
    for (RudpSession session : new ArrayList<>(sessionsByRemoteId.values())) {
      if (now - session.lastActivityMs()
              > (session.isAuthenticated() ? SESSION_IDLE_MS : RETRANSMIT_TIMEOUT_MS)
          || reassembler.hasExpired(groupPrefix(session))) {
        dropSession(session);
        continue;
      }
      boolean expired = false;
      for (PendingPacket pending : session.pending().values()) {
        if (now - pending.firstSentMs >= RETRANSMIT_TIMEOUT_MS || pending.retries >= MAX_RETRIES) {
          expired = true;
          break;
        }
        long backoff = RETRANSMIT_INTERVAL_MS << Math.min(pending.retries, 3);
        if (pending.sent
            && now - pending.lastSentMs >= backoff
            && channel != null
            && channel.isOpen()
            && channel.isWritable()) {
          pending.retries++;
          pending.lastSentMs = now;
          // Current path, never the stale tuple stored at enqueue time.
          write(session.remoteAddress(), pending.wirePacket);
        }
      }
      if (expired) {
        dropSession(session);
      } else {
        flush(session);
      }
    }
    helloPerIp.evictIdle(60_000);
    helloGlobal.evictIdle(60_000);
    packetPerIp.evictIdle(60_000);
    packetGlobal.evictIdle(60_000);
  }

  private void dropSession(RudpSession session) {
    sessionsByRemoteId.values().removeIf(value -> value == session);
    sessionsByAddress.values().removeIf(value -> value == session);
    reassembler.removeSession(groupPrefix(session));
    session.clear();
  }

  /**
   * Marks the manager closed, stops its scheduler and drops every session. Later packets and sends
   * are ignored.
   */
  public synchronized void shutdown() {
    closed = true;
    if (scheduler != null) {
      scheduler.shutdownNow();
    }
    for (RudpSession session : new ArrayList<>(sessionsByRemoteId.values())) {
      dropSession(session);
    }
  }

  /** Tells whether an authenticated session with this peer is open. */
  public synchronized boolean hasLiveSession(byte[] peerPub) {
    RudpSession session = findSessionByPub(peerPub);
    return session != null && session.isAuthenticated();
  }

  /** Returns the number of rUDP sessions currently held, authenticated or still handshaking. */
  public synchronized int sessionCount() {
    return sessionsByRemoteId.size();
  }

  /**
   * Sets the cap on concurrent sessions.
   *
   * @param maxSessions new cap, must be positive
   * @throws IllegalArgumentException if it is not positive
   */
  public synchronized void setMaxSessions(int maxSessions) {
    if (maxSessions <= 0) {
      throw new IllegalArgumentException("maxSessions must be > 0");
    }
    this.maxSessions = maxSessions;
  }

  /** Returns the current cap on concurrent sessions. */
  public synchronized int maxSessions() {
    return maxSessions;
  }

  /**
   * Refresh the registry entry for an authenticated peer at most every {@link
   * #REGISTRY_TOUCH_INTERVAL_MS}. Only for peers already known to the registry.
   */
  private void touchRegistryIfDue(RudpSession session) {
    byte[] peer = session.remotePub();
    if (peer == null) {
      return;
    }
    long now = System.currentTimeMillis();
    if (now - session.lastRegistryTouchMs() < REGISTRY_TOUCH_INTERVAL_MS) {
      return;
    }
    session.markRegistryTouch(now);
    registry.touch(peer);
  }

  private RudpSession findSessionByPub(byte[] pub) {
    List<RudpSession> usable = sessionsForPub(pub);
    // Possibly a replayed HELLO, at an address the peer never had.
    usable.removeIf(this::isWaiting);
    return newest(usable);
  }

  private List<RudpSession> sessionsForPub(byte[] pub) {
    List<RudpSession> found = new ArrayList<>();
    if (pub == null) {
      return found;
    }
    for (RudpSession session : sessionsByRemoteId.values()) {
      if (session.hasRemotePub(pub)) {
        found.add(session);
      }
    }
    return found;
  }

  private static RudpSession newest(List<RudpSession> sessions) {
    RudpSession best = null;
    for (RudpSession session : sessions) {
      if (best == null || betterSession(session, best)) {
        best = session;
      }
    }
    return best;
  }

  /** Authenticated associations beat a newer unauthenticated dial. */
  private static boolean betterSession(RudpSession candidate, RudpSession current) {
    if (candidate.isAuthenticated() != current.isAuthenticated()) {
      return candidate.isAuthenticated();
    }
    return candidate.lastActivityMs() >= current.lastActivityMs();
  }

  /** True once our HELLO has been retransmitted and the peer still has not finished it. */
  private boolean handshakeStalled(RudpSession session) {
    PendingPacket hello = session.pending().get(0);
    return hello != null && hello.retries > 0;
  }

  private byte[] expectedPeer(InetSocketAddress address) {
    if (address != null) {
      for (PeerRecord peer : registry.lookupPeers(Integer.MAX_VALUE, false)) {
        if (address.equals(literalAddress(peer.host(), peer.rudpPort()))) {
          return peer.ed25519Pub();
        }
      }
    }
    return null;
  }

  private boolean isLocalRudpEndpoint(InetSocketAddress address) {
    if (address == null
        || channel == null
        || !(channel.localAddress() instanceof InetSocketAddress)) {
      return false;
    }
    InetSocketAddress local = (InetSocketAddress) channel.localAddress();
    return local.getPort() == address.getPort()
        && (address.getAddress().isLoopbackAddress()
            || address.getAddress().isAnyLocalAddress()
            || address.getAddress().equals(local.getAddress()));
  }

  private static InetSocketAddress literalAddress(String host, int port) {
    if (host == null || port <= 0 || port > 65535) {
      return null;
    }
    byte[] bytes = NetUtil.createByteArrayFromIpAddressString(host);
    if (bytes == null) {
      return null;
    }
    try {
      return new InetSocketAddress(InetAddress.getByAddress(bytes), port);
    } catch (Exception e) {
      return null;
    }
  }

  private static boolean validAddress(InetSocketAddress address) {
    return address != null
        && address.getAddress() != null
        && address.getPort() > 0
        && !address.getAddress().isAnyLocalAddress()
        && !address.getAddress().isMulticastAddress();
  }

  private static boolean validPayload(byte[] payload) {
    return payload != null
        && payload.length > 0
        && payload.length <= FragmentReassembler.MAX_ASSEMBLED_SIZE;
  }

  private static boolean handshakeUnsigned(RudpPacket.Type type) {
    return type == RudpPacket.Type.HELLO || type == RudpPacket.Type.HELLO_ACK;
  }

  private static String groupPrefix(RudpSession session) {
    return session.remoteConnectionId() + ":";
  }

  private static int comparePub(byte[] a, byte[] b) {
    for (int i = 0; i < a.length; i++) {
      int difference = (a[i] & 255) - (b[i] & 255);
      if (difference != 0) {
        return difference;
      }
    }
    return 0;
  }

  private long nowMs() {
    return nanoClock.getAsLong() / 1_000_000;
  }

  synchronized long createInitiatorSessionForTest(InetSocketAddress address) {
    RudpSession session = connectSession(address, null);
    return session == null ? -1 : session.remoteConnectionId();
  }

  synchronized boolean hasRemotePubForTest(InetSocketAddress address) {
    RudpSession session = sessionsByAddress.get(address);
    return session != null && session.isAuthenticated();
  }

  synchronized long remoteConnectionIdForTest(InetSocketAddress address) {
    RudpSession session = sessionsByAddress.get(address);
    return session == null ? -1 : session.remoteConnectionId();
  }

  synchronized int pendingCountForTest(InetSocketAddress address) {
    RudpSession session = sessionsByAddress.get(address);
    return session == null ? 0 : session.pendingCount();
  }

  synchronized InetSocketAddress remoteAddressForTest(long cid) {
    RudpSession session = sessionsByRemoteId.get(cid);
    return session == null ? null : session.remoteAddress();
  }
}
