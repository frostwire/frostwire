/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.udp;

import com.frostwire.search.relay.icebridge.IceBridgeAuth;
import java.net.InetSocketAddress;
import java.security.PublicKey;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.NavigableMap;
import java.util.concurrent.ConcurrentNavigableMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

/**
 * State for one rUDP association between two IceBridge servents.
 *
 * <p>Sequence numbers are treated as <em>unsigned</em> 32-bit integers (0..4294967295) for
 * comparison purposes, using {@link Integer#compareUnsigned}. This prevents a deadlock at the
 * {@code Integer.MAX_VALUE → Integer.MIN_VALUE} boundary where signed comparison would reject the
 * wrapped sequence as a duplicate.
 */
final class RudpSession {

  private final long localConnectionId;
  private final long remoteConnectionId;
  private volatile InetSocketAddress remoteAddress;

  /** Set on inbound HELLO or when HELLO_ACK proves the peer's pub. */
  private volatile byte[] remotePub;

  private final boolean weAreInitiator;
  private volatile boolean authenticated;
  byte[] helloPayload;
  byte[] ackPayload;
  byte[] transcript;
  String fragmentKey;
  int nextFragmentIndex;

  /** Place in the order the manager opened its sessions; a higher one is newer. */
  long openOrder;

  InetSocketAddress candidateAddress;
  byte[] pathChallenge;
  long pathChallengeNanos;
  private int highestSent;
  static final int MAX_PENDING_PACKETS = 512;
  static final int MAX_RETAINED_BYTES = 1024 * 1024;

  private volatile long lastActivityMs;
  private volatile long lastRegistryTouchMs;
  private final AtomicInteger nextLocalSeq = new AtomicInteger(1);
  private final AtomicInteger ackedThroughLocal = new AtomicInteger(0);
  private final AtomicInteger receivedThroughRemote = new AtomicInteger(0);

  /**
   * Pending packets keyed by sequence number, using unsigned comparison so that {@code
   * headMap(ackThrough, true)} correctly clears entries across the signed-int wrap boundary.
   */
  private final ConcurrentNavigableMap<Integer, PendingPacket> pending =
      new ConcurrentSkipListMap<>(Integer::compareUnsigned);

  /** Read-only view for the manager: every change goes through this session's own methods. */
  private final NavigableMap<Integer, PendingPacket> pendingView =
      Collections.unmodifiableNavigableMap(pending);

  /**
   * What {@link #pending} holds, in bytes and in packets, kept in step with it under this session's
   * lock. The relay's admission check ran for every outbound packet and summed both over the queue
   * (up to {@link #MAX_PENDING_PACKETS} entries, a skip list whose {@code size()} is a walk) of
   * every session: about 15 % of the relay's CPU in a profile with a few stuck peers. Reading these
   * is O(1).
   */
  private volatile long retainedBytes;

  private volatile int pendingCount;

  private final LongSupplier nanoClock;

  RudpSession(
      long localConnectionId,
      long remoteConnectionId,
      InetSocketAddress remoteAddress,
      byte[] remotePub,
      boolean weAreInitiator) {
    this(
        localConnectionId,
        remoteConnectionId,
        remoteAddress,
        remotePub,
        weAreInitiator,
        System::nanoTime);
  }

  /** With the session manager's nanosecond clock (#1397). */
  RudpSession(
      long localConnectionId,
      long remoteConnectionId,
      InetSocketAddress remoteAddress,
      byte[] remotePub,
      boolean weAreInitiator,
      LongSupplier nanoClock) {
    this.nanoClock = nanoClock;
    this.localConnectionId = localConnectionId;
    this.remoteConnectionId = remoteConnectionId;
    this.remoteAddress = remoteAddress;
    this.remotePub = remotePub == null ? null : remotePub.clone();
    this.weAreInitiator = weAreInitiator;
    this.lastActivityMs = nanoClock.getAsLong() / 1_000_000;
  }

  long localConnectionId() {
    return localConnectionId;
  }

  long remoteConnectionId() {
    return remoteConnectionId;
  }

  InetSocketAddress remoteAddress() {
    return remoteAddress;
  }

  void setRemoteAddress(InetSocketAddress remoteAddress) {
    if (remoteAddress != null) {
      this.remoteAddress = remoteAddress;
    }
  }

  byte[] remotePub() {
    byte[] p = remotePub;
    return p == null ? null : p.clone();
  }

  /**
   * Whether the peer's key is {@code pub}, without the copy {@link #remotePub()} makes: comparing
   * every session's key to find a peer's sessions copied (and discarded) one array per session for
   * each packet, a quarter of the relay's allocation in a profile.
   */
  boolean hasRemotePub(byte[] pub) {
    byte[] p = remotePub;
    return p != null && Arrays.equals(p, pub);
  }

  private volatile PublicKey remoteKey;

  /**
   * The peer's key as a JDK key, built on first use and kept: rebuilding it (a key factory and
   * X.509 parsing) for every packet verified was ~5 % of the relay's CPU in a profile. The key a
   * session is bound to never changes once set, so the cached one stays valid. Null when there is
   * no key yet or it cannot be parsed.
   */
  PublicKey remotePublicKey() {
    PublicKey key = remoteKey;
    byte[] pub = remotePub;
    if (key == null && pub != null) {
      try {
        key = IceBridgeAuth.publicKeyFromRaw(pub);
        remoteKey = key;
      } catch (Exception e) {
        return null;
      }
    }
    return key;
  }

  /**
   * Record the authenticated peer public key (inbound HELLO or HELLO_ACK). First non-null value
   * wins; subsequent mismatches are ignored.
   */
  void setRemotePub(byte[] pub) {
    if (pub == null || pub.length != 32) {
      return;
    }
    if (this.remotePub == null) {
      this.remotePub = pub.clone();
    }
  }

  boolean weAreInitiator() {
    return weAreInitiator;
  }

  boolean isAuthenticated() {
    return authenticated;
  }

  void authenticate() {
    if (remotePub == null || transcript == null) {
      throw new IllegalStateException("Incomplete transcript");
    }
    authenticated = true;
    markActivity();
  }

  void markActivity() {
    lastActivityMs = nanoClock.getAsLong() / 1_000_000;
  }

  long lastActivityMs() {
    return lastActivityMs;
  }

  /** Wall-clock of the last registry liveness refresh; throttles {@code touch} calls. */
  long lastRegistryTouchMs() {
    return lastRegistryTouchMs;
  }

  void markRegistryTouch(long wallClockMs) {
    lastRegistryTouchMs = wallClockMs;
  }

  int nextLocalSequence() {
    if (nextLocalSeq.get() == 0) {
      throw new IllegalStateException("Sequence space exhausted; reconnect required");
    }
    return nextLocalSeq.getAndIncrement();
  }

  boolean hasSequenceCapacity(int count) {
    long next = Integer.toUnsignedLong(nextLocalSeq.get());
    return count > 0 && next != 0 && count <= 0x1_0000_0000L - next;
  }

  int ackedThroughLocal() {
    return ackedThroughLocal.get();
  }

  /**
   * Mark local packets as acknowledged up to and including {@code ackThrough} (unsigned
   * comparison). Removes acknowledged entries from the pending map.
   */
  synchronized boolean ackLocal(int ackThrough) {
    if (Integer.compareUnsigned(ackThrough, highestSent) > 0) {
      return false;
    }
    int current;
    do {
      current = ackedThroughLocal.get();
      if (Integer.compareUnsigned(ackThrough, current) <= 0) {
        return true;
      }
    } while (!ackedThroughLocal.compareAndSet(current, ackThrough));
    for (Iterator<PendingPacket> it = pending.headMap(ackThrough, true).values().iterator();
        it.hasNext(); ) {
      PendingPacket acked = it.next();
      it.remove();
      retainedBytes -= retainedCost(acked);
      pendingCount--;
    }
    return true;
  }

  int receivedThroughRemote() {
    return receivedThroughRemote.get();
  }

  /**
   * Accept an inbound data packet's sequence number if it is the next expected one (in-order
   * delivery). Uses unsigned comparison so that the {@code MAX_VALUE → MIN_VALUE} wrap is handled
   * correctly.
   *
   * @return true if the packet is new and in-order, false if duplicate or gap
   */
  boolean receiveRemote(int sequence) {
    int current;
    do {
      current = receivedThroughRemote.get();
      if (Integer.compareUnsigned(sequence, current) <= 0) {
        return false; // duplicate or old
      }
      // Check for in-order: sequence must be exactly current + 1.
      // Integer overflow wraps MAX_VALUE+1 → MIN_VALUE, which is
      // the correct "next" value under unsigned semantics.
      if (sequence != current + 1) {
        return false; // gap; retry when the prefix has been admitted
      }
    } while (!receivedThroughRemote.compareAndSet(current, sequence));
    markActivity();
    return true;
  }

  synchronized boolean addPending(int sequence, PendingPacket packet) {
    if (pendingCount >= MAX_PENDING_PACKETS
        || retainedBytes > MAX_RETAINED_BYTES - retainedCost(packet)) {
      return false;
    }
    PendingPacket replaced = pending.put(sequence, packet);
    if (replaced == null) {
      pendingCount++;
    } else {
      retainedBytes -= retainedCost(replaced);
    }
    retainedBytes += retainedCost(packet);
    return true;
  }

  /** Drops the pending packet with this sequence, if any. */
  synchronized PendingPacket removePending(int sequence) {
    PendingPacket removed = pending.remove(sequence);
    if (removed != null) {
      retainedBytes -= retainedCost(removed);
      pendingCount--;
    }
    return removed;
  }

  /** Pending owns both the plaintext packet and its cached signed wire copy. */
  private static long retainedCost(PendingPacket packet) {
    return 2L * (packet.packet.size() + RudpAuth.SIGNATURE_LENGTH);
  }

  long retainedBytes() {
    return retainedBytes;
  }

  int pendingCount() {
    return pendingCount;
  }

  synchronized void markSent(int sequence) {
    if (Integer.compareUnsigned(sequence, highestSent) > 0) {
      highestSent = sequence;
    }
  }

  synchronized boolean validAck(int ackThrough) {
    return Integer.compareUnsigned(ackThrough, highestSent) <= 0;
  }

  synchronized void clear() {
    pending.clear();
    retainedBytes = 0;
    pendingCount = 0;
    authenticated = false;
    transcript = null;
    helloPayload = null;
    ackPayload = null;
    fragmentKey = null;
    candidateAddress = null;
    pathChallenge = null;
  }

  NavigableMap<Integer, PendingPacket> pending() {
    return pendingView;
  }

  /** Prepare an ack packet for the highest contiguous received sequence. */
  RudpPacket dataAck() {
    return new RudpPacket(
        RudpPacket.Type.DATA_ACK, remoteConnectionId, 0, receivedThroughRemote.get(), new byte[0]);
  }

  /** Prepare a data packet with the next local sequence. */
  RudpPacket data(byte[] payload) {
    return new RudpPacket(
        RudpPacket.Type.DATA,
        remoteConnectionId,
        nextLocalSequence(),
        receivedThroughRemote.get(),
        payload);
  }
}
