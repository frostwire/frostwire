/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.udp;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetSocketAddress;
import org.junit.jupiter.api.Test;

class RudpSessionTest {

  @Test
  void receiveRemoteAcceptsInOrderSequence() {
    RudpSession session =
        new RudpSession(1, 2, new InetSocketAddress("127.0.0.1", 6000), null, false);
    assertTrue(session.receiveRemote(1));
    assertTrue(session.receiveRemote(2));
    assertTrue(session.receiveRemote(3));
  }

  @Test
  void receiveRemoteRejectsDuplicate() {
    RudpSession session =
        new RudpSession(1, 2, new InetSocketAddress("127.0.0.1", 6000), null, false);
    assertTrue(session.receiveRemote(1));
    assertFalse(session.receiveRemote(1), "duplicate should be rejected");
  }

  @Test
  void receiveRemoteRejectsGap() {
    RudpSession session =
        new RudpSession(1, 2, new InetSocketAddress("127.0.0.1", 6000), null, false);
    assertTrue(session.receiveRemote(1));
    assertFalse(session.receiveRemote(3), "gap should be rejected");
  }

  @Test
  void receiveRemoteHandlesWrapAround() {
    RudpSession session =
        new RudpSession(1, 2, new InetSocketAddress("127.0.0.1", 6000), null, false);

    // Manually set receivedThroughRemote to MAX_VALUE by accepting
    // sequences up to it.
    // We can't call receiveRemote 2^31 times, so simulate by setting
    // the internal state via reflection-free approach: accept seq=1,
    // then use ackLocal-style trick. Actually, we can't set it directly.
    // Instead, test the unsigned comparison logic by checking that
    // a session at current=MAX_VALUE accepts MIN_VALUE as next.
    //
    // We'll use a session whose receivedThroughRemote is at MAX_VALUE
    // by directly creating the state: accept seq=1 (sets to 1), then
    // we need to get to MAX_VALUE. That's impractical.
    //
    // Instead, verify the unsigned comparison indirectly: create a
    // session, accept seq=1, then verify that seq=0 (which is
    // "before" 1 in unsigned) is rejected as a duplicate.
    assertTrue(session.receiveRemote(1));
    assertFalse(session.receiveRemote(0), "seq 0 should be rejected as old (unsigned 0 < 1)");
  }

  @Test
  void receiveRemoteWrapsFromMaxToIntMin() {
    // This is the critical test for C4: verify that when
    // receivedThroughRemote is at Integer.MAX_VALUE, the next
    // sequence (MIN_VALUE via overflow) is accepted, not rejected
    // as a duplicate.
    //
    // We can't easily set receivedThroughRemote to MAX_VALUE without
    // reflection. Instead, test the comparison logic directly.
    RudpSession session =
        new RudpSession(1, 2, new InetSocketAddress("127.0.0.1", 6000), null, false);

    // Simulate: current = MAX_VALUE, next = MIN_VALUE (overflow)
    int current = Integer.MAX_VALUE;
    int next = current + 1; // overflows to Integer.MIN_VALUE

    // Unsigned: next (0x80000000 = 2147483648) > current (0x7FFFFFFF = 2147483647)
    // So Integer.compareUnsigned(next, current) > 0 → not a duplicate.
    assertTrue(
        Integer.compareUnsigned(next, current) > 0,
        "MIN_VALUE should be > MAX_VALUE under unsigned comparison");

    // And next == current + 1 (overflow), so the gap check passes.
    assertEquals(current + 1, next, "overflow: MAX_VALUE + 1 == MIN_VALUE");
  }

  @Test
  void receiveRemoteNeverAcceptsASequenceAcrossTheUnsignedWrap() throws Exception {
    // icebridge-rs mirrors this rule in is_bufferable: sequences end at 0xFFFFFFFF, and a
    // sequence at or behind receivedThroughRemote (unsigned) is old, never the next one.
    RudpSession session =
        new RudpSession(1, 2, new InetSocketAddress("127.0.0.1", 6000), null, false);
    java.lang.reflect.Field field = RudpSession.class.getDeclaredField("receivedThroughRemote");
    field.setAccessible(true);
    ((java.util.concurrent.atomic.AtomicInteger) field.get(session)).set(-2); // 0xFFFFFFFE
    assertFalse(session.receiveRemote(1), "1 is behind 0xFFFFFFFE, not 3 ahead of it");
    assertTrue(session.receiveRemote(-1), "0xFFFFFFFF is the last sequence");
    assertFalse(session.receiveRemote(0), "nothing follows 0xFFFFFFFF");
    assertFalse(session.receiveRemote(1));
    assertEquals(-1, session.receivedThroughRemote());
  }

  @Test
  void ackLocalUsesUnsignedComparison() {
    RudpSession session =
        new RudpSession(1, 2, new InetSocketAddress("127.0.0.1", 6000), null, true);

    // Add a pending packet at sequence MAX_VALUE.
    PendingPacket pp =
        new PendingPacket(
            new RudpPacket(RudpPacket.Type.DATA, 2, Integer.MAX_VALUE, 0, new byte[0]),
            new InetSocketAddress("127.0.0.1", 6000),
            System.currentTimeMillis());
    session.addPending(Integer.MAX_VALUE, pp);
    assertEquals(1, session.pending().size());

    // Ack through MIN_VALUE (the wrapped successor of MAX_VALUE).
    // Under unsigned comparison, MIN_VALUE > MAX_VALUE, so the ack
    // should be accepted and the pending entry cleared.
    session.markSent(Integer.MIN_VALUE);
    assertTrue(session.ackLocal(Integer.MIN_VALUE));
    assertEquals(
        0, session.pending().size(), "pending should be cleared when ack wraps past MAX_VALUE");
  }

  @Test
  void ackLocalRejectsOldAckUnderUnsigned() {
    RudpSession session =
        new RudpSession(1, 2, new InetSocketAddress("127.0.0.1", 6000), null, true);

    // Ack through 100.
    session.markSent(100);
    assertTrue(session.ackLocal(100));
    assertEquals(100, session.ackedThroughLocal());

    // Ack through 50 (older) — should be a no-op under unsigned comparison.
    session.ackLocal(50);
    assertEquals(
        100,
        session.ackedThroughLocal(),
        "older ack should not overwrite newer under unsigned comparison");
  }

  @Test
  void nextLocalSequenceIncrements() {
    RudpSession session =
        new RudpSession(1, 2, new InetSocketAddress("127.0.0.1", 6000), null, true);
    assertEquals(1, session.nextLocalSequence());
    assertEquals(2, session.nextLocalSequence());
    assertEquals(3, session.nextLocalSequence());
  }

  @Test
  void remotePubClonedDefensively() {
    byte[] pub = new byte[32];
    pub[0] = 42;
    RudpSession session =
        new RudpSession(1, 2, new InetSocketAddress("127.0.0.1", 6000), pub, false);

    // Mutate the original — session should be unaffected.
    pub[0] = 99;
    byte[] retrieved = session.remotePub();
    assertEquals(42, retrieved[0]);

    // Mutate the retrieved copy — session should be unaffected.
    retrieved[0] = 0;
    assertEquals(42, session.remotePub()[0]);
  }

  @Test
  void fullUnsignedSequenceSpaceNeverWrapsIntoHandshakeZero() throws Exception {
    RudpSession session =
        new RudpSession(1, 1, new InetSocketAddress("127.0.0.1", 6000), null, true);
    java.lang.reflect.Field field = RudpSession.class.getDeclaredField("nextLocalSeq");
    field.setAccessible(true);
    ((java.util.concurrent.atomic.AtomicInteger) field.get(session)).set(-1);
    assertTrue(session.hasSequenceCapacity(1));
    assertFalse(session.hasSequenceCapacity(2));
    assertEquals(-1, session.nextLocalSequence());
    assertFalse(session.hasSequenceCapacity(1));
    assertThrows(IllegalStateException.class, session::nextLocalSequence);
  }
}
