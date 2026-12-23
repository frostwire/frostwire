/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.udp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.search.relay.IdentityKeys;
import com.frostwire.search.relay.PowTestIdentities;
import com.frostwire.search.relay.icebridge.IceBridgeConfig;
import com.frostwire.search.relay.icebridge.IceBridgeMetrics;
import com.frostwire.search.relay.icebridge.peer.PeerRegistry;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/**
 * When a new handshake may take over from a working association. Anyone who saw a HELLO can send it
 * again, so a HELLO alone proves nothing about who is sending it now: only the peer's HELLO_FINISH
 * does.
 */
class RudpHandshakeReplacementTest {

  private static final InetSocketAddress ELSEWHERE = new InetSocketAddress("127.0.0.2", 62002);

  private final AtomicLong nanos = new AtomicLong(1_000_000_000L);
  private final List<Byte> delivered = new ArrayList<>();

  private RudpFixture fixture() throws Exception {
    return new RudpFixture((pub, payload) -> delivered.add(payload[0]), nanos::get);
  }

  private static RudpPacket hello(RudpFixture f, long cid) throws Exception {
    return new RudpPacket(
        RudpPacket.Type.HELLO,
        cid,
        0,
        0,
        RudpAuth.createHelloPayload(f.peer, cid, f.local.ed25519PubRaw()));
  }

  /** Switches the fixture's peer to the association opened by {@code hello}, not finished yet. */
  private static void adopt(RudpFixture f, RudpPacket hello) {
    f.cid = hello.connectionId();
    f.transcript =
        RudpAuth.transcript(hello.payload(), f.take(RudpPacket.Type.HELLO_ACK).payload());
  }

  private static void finish(RudpFixture f) throws Exception {
    f.receive(f.signed(RudpPacket.Type.HELLO_FINISH, 0, 0, new byte[0]));
    f.take(RudpPacket.Type.HELLO_READY);
  }

  @Test
  void aReplayedHelloDoesNotEndAWorkingSession() throws Exception {
    try (RudpFixture f = fixture()) {
      f.handshake();
      f.receive(hello(f, 777001));
      f.receive(hello(f, 777002), ELSEWHERE);

      assertEquals(f.cid, f.manager.remoteConnectionIdForTest(f.address));
      assertTrue(f.manager.hasRemotePubForTest(f.address));
      f.receive(f.signed(RudpPacket.Type.DATA, 1, 0, new byte[] {3}));
      assertEquals(List.of((byte) 3), delivered, "the session stopped working");

      nanos.addAndGet(TimeUnit.SECONDS.toNanos(16));
      f.manager.tick();
      assertEquals(1, f.manager.sessionCount(), "handshakes that never finished were kept");
      assertTrue(f.manager.hasRemotePubForTest(f.address));
    }
  }

  @Test
  void aFinishedHandshakeFromANewAddressTakesOver() throws Exception {
    try (RudpFixture f = fixture()) {
      f.handshake();
      long oldCid = f.cid;
      RudpPacket hello = hello(f, 777001);
      f.receive(hello, ELSEWHERE);
      adopt(f, hello);
      f.receive(f.signed(RudpPacket.Type.HELLO_FINISH, 0, 0, new byte[0]), ELSEWHERE);

      assertEquals(1, f.manager.sessionCount());
      assertNull(f.manager.remoteAddressForTest(oldCid));
      assertEquals(777001, f.manager.remoteConnectionIdForTest(ELSEWHERE));
      assertEquals(-1, f.manager.remoteConnectionIdForTest(f.address));
    }
  }

  @Test
  void unfinishedReplacementsOfOnePeerAreBounded() throws Exception {
    try (RudpFixture f = fixture()) {
      f.handshake();
      for (int i = 0; i < 40; i++) {
        nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(100));
        f.receive(hello(f, 777001 + i), new InetSocketAddress("127.0.1." + (i + 1), 62002));
      }
      assertEquals(1 + RudpSessionManager.MAX_REPLACEMENTS_PER_PEER, f.manager.sessionCount());
      assertTrue(f.manager.hasRemotePubForTest(f.address));

      // The peer's own HELLO still gets through, even with the table of the peer full.
      f.drain();
      RudpPacket hello = hello(f, 888001);
      f.receive(hello);
      adopt(f, hello);
      finish(f);
      assertEquals(1, f.manager.sessionCount());
      assertEquals(888001, f.manager.remoteConnectionIdForTest(f.address));
    }
  }

  @Test
  void aLateFinishDoesNotEndANewerSession() throws Exception {
    try (RudpFixture f = fixture()) {
      f.handshake();
      RudpPacket old = hello(f, 777001);
      f.receive(old, ELSEWHERE);
      adopt(f, old);
      byte[] oldTranscript = f.transcript;

      // The peer's first association goes idle here, and this node dials it again.
      InetSocketAddress third = new InetSocketAddress("127.0.0.3", 62003);
      assertNotEquals(-1, f.manager.connect(third));
      RudpPacket dial = f.take(RudpPacket.Type.HELLO);
      byte[] ack = RudpAuth.createAckPayload(f.peer, dial.connectionId(), dial.payload());
      f.cid = dial.connectionId();
      f.transcript = RudpAuth.transcript(dial.payload(), ack);
      f.receive(new RudpPacket(RudpPacket.Type.HELLO_ACK, f.cid, 0, 0, ack), third);
      f.receive(f.signed(RudpPacket.Type.HELLO_READY, 0, 0, new byte[0]), third);
      assertTrue(f.manager.hasRemotePubForTest(third));

      f.cid = 777001;
      f.transcript = oldTranscript;
      f.receive(f.signed(RudpPacket.Type.HELLO_FINISH, 0, 0, new byte[0]), ELSEWHERE);
      assertTrue(f.manager.hasRemotePubForTest(third), "an older handshake ended a newer session");
      assertNull(f.manager.remoteAddressForTest(777001));
    }
  }

  @Test
  void aPeerThatRestartsMidMessageGetsTheMessagesBehindIt() throws Exception {
    try (RudpFixture f = fixture()) {
      f.handshake();
      assertTrue(f.manager.sendData(f.address, new byte[3 * RudpPacket.MAX_FRAGMENT_PAYLOAD]));
      byte[] whole = new byte[2 * RudpPacket.MAX_FRAGMENT_PAYLOAD];
      whole[0] = 7;
      assertTrue(f.manager.sendData(f.address, whole));
      f.drain();
      // The peer took the first fragment, then restarted without the rest.
      f.receive(f.signed(RudpPacket.Type.DATA_ACK, 0, 1, new byte[0]));

      RudpPacket hello = hello(f, 777001);
      f.receive(hello);
      adopt(f, hello);
      finish(f);

      ByteArrayOutputStream received = new ByteArrayOutputStream();
      int next = 0;
      for (RudpPacketEnvelope envelope : f.drain()) {
        RudpPacket plain =
            RudpAuth.unprotect(
                f.local.ed25519PubRaw(), f.peer.ed25519PubRaw(), f.transcript, envelope.packet());
        assertNotNull(plain);
        ByteBuffer fragment = ByteBuffer.wrap(plain.payload());
        fragment.getInt();
        assertEquals(next++, fragment.getInt(), "a fragment without the ones before it");
        assertEquals(next, plain.sequence());
        fragment.getInt();
        received.write(plain.payload(), fragment.position(), fragment.remaining());
      }
      assertArrayEquals(whole, received.toByteArray());
    }
  }

  @Test
  void oneNoisySourceDoesNotUseUpEveryonesHandshakes() throws Exception {
    try (RudpFixture f = fixture()) {
      byte[] junk = new byte[RudpAuth.HELLO_PAYLOAD_LENGTH];
      for (int i = 0; i < 1000; i++) {
        f.receive(new RudpPacket(RudpPacket.Type.HELLO, i + 1, 0, 0, junk), ELSEWHERE);
      }
      assertFalse(f.manager.hasRemotePubForTest(f.address));
      f.handshake();
    }
  }

  private static RudpPacket ackOf(RudpFixture f, long cid) {
    for (RudpPacketEnvelope envelope : f.drain()) {
      if (envelope.packet().type() == RudpPacket.Type.HELLO_ACK
          && envelope.packet().connectionId() == cid) {
        return envelope.packet();
      }
    }
    return null;
  }

  /** The peer opens a new association from {@code from}; not finished yet. */
  private static void reopen(RudpFixture f, long cid, InetSocketAddress from) throws Exception {
    RudpPacket hello = hello(f, cid);
    f.receive(hello, from);
    RudpPacket ack = ackOf(f, cid);
    assertNotNull(ack, "handshake refused");
    f.cid = cid;
    f.transcript = RudpAuth.transcript(hello.payload(), ack.payload());
  }

  private static boolean sentOn(RudpFixture f, byte first) {
    boolean sent = false;
    for (RudpPacketEnvelope envelope : f.drain()) {
      sent |=
          envelope.packet().type() == RudpPacket.Type.DATA
              && envelope.packet().connectionId() == f.cid
              && envelope.packet().payload()[0] == first;
    }
    return sent;
  }

  /** The fixture's node has the lower ({@code true}) or the higher key of the two. */
  private RudpFixture fixtureWithLowerKey(boolean lower) throws Exception {
    while (true) {
      RudpFixture f = fixture();
      if (Arrays.compareUnsigned(f.local.ed25519PubRaw(), f.peer.ed25519PubRaw()) < 0 == lower) {
        return f;
      }
      f.close();
    }
  }

  @Test
  void messagesForThePeersNewAddressSurviveTheTakeover() throws Exception {
    try (RudpFixture f = fixtureWithLowerKey(false)) {
      f.handshake();
      reopen(f, 777001, ELSEWHERE);
      assertTrue(f.manager.sendData(ELSEWHERE, new byte[] {9}));
      f.receive(f.signed(RudpPacket.Type.HELLO_FINISH, 0, 0, new byte[0]), ELSEWHERE);
      assertEquals(777001, f.manager.remoteConnectionIdForTest(ELSEWHERE));
      assertTrue(sentOn(f, (byte) 9), "accepted message lost at the takeover");
    }
  }

  private static List<Byte> messagesSentOn(RudpFixture f) {
    List<Byte> sent = new ArrayList<>();
    for (RudpPacketEnvelope envelope : f.drain()) {
      if (envelope.packet().type() == RudpPacket.Type.DATA
          && envelope.packet().connectionId() == f.cid) {
        sent.add(envelope.packet().payload()[0]);
      }
    }
    return sent;
  }

  @Test
  void messagesOfEverySessionOfThePeerSurviveTheTakeover() throws Exception {
    try (RudpFixture f = fixtureWithLowerKey(false)) {
      f.handshake();
      assertTrue(f.manager.sendData(f.address, new byte[] {8}));
      reopen(f, 777001, ELSEWHERE);
      assertTrue(f.manager.sendData(ELSEWHERE, new byte[] {9}));
      f.drain();
      f.receive(f.signed(RudpPacket.Type.HELLO_FINISH, 0, 0, new byte[0]), ELSEWHERE);
      assertEquals(1, f.manager.sessionCount());
      assertEquals(List.of((byte) 8, (byte) 9), messagesSentOn(f));
    }
  }

  /** The node's own dial to {@code address} completes; the fixture's peer now speaks on it. */
  private static void answerDial(RudpFixture f, RudpPacket dial, InetSocketAddress address)
      throws Exception {
    byte[] ack = RudpAuth.createAckPayload(f.peer, dial.connectionId(), dial.payload());
    f.cid = dial.connectionId();
    f.transcript = RudpAuth.transcript(dial.payload(), ack);
    f.receive(new RudpPacket(RudpPacket.Type.HELLO_ACK, f.cid, 0, 0, ack), address);
    f.receive(f.signed(RudpPacket.Type.HELLO_READY, 0, 0, new byte[0]), address);
    assertTrue(f.manager.hasRemotePubForTest(address));
  }

  @Test
  void messagesOfTheOldSessionMoveToAnAnsweredDial() throws Exception {
    try (RudpFixture f = fixture()) {
      f.handshake();
      assertTrue(f.manager.sendData(f.address, new byte[] {8}));
      f.drain();
      assertNotEquals(-1, f.manager.connect(ELSEWHERE));
      answerDial(f, f.take(RudpPacket.Type.HELLO), ELSEWHERE);
      assertEquals(1, f.manager.sessionCount(), "the session the peer gave up was kept");
      assertEquals(List.of((byte) 8), messagesSentOn(f));
    }
  }

  @Test
  void aProbedAddressCannotStealADialWithAReplayedHello() throws Exception {
    try (RudpFixture f = fixtureWithLowerKey(false)) {
      f.registry.learnObservedEndpoint(f.peer.ed25519PubRaw(), "127.0.0.1", 62001);
      assertTrue(f.manager.sendData(f.address, new byte[] {9}));
      RudpPacket dial = f.take(RudpPacket.Type.HELLO);
      f.manager.probe("127.0.0.2", 62002, false);
      f.receive(hello(f, 777001), ELSEWHERE);
      f.drain();
      assertNotEquals(-1, f.manager.remoteConnectionIdForTest(f.address), "dial dropped");
      answerDial(f, dial, f.address);
      assertEquals(List.of((byte) 9), messagesSentOn(f));
    }
  }

  @Test
  void otherPeersWaitingHandshakesDoNotKeepOutOneThatReconnects() throws Exception {
    try (RudpFixture f = fixture()) {
      f.handshake();
      long cid = 1000;
      for (int k = 0; k < 8; k++) {
        IdentityKeys other = PowTestIdentities.next();
        InetSocketAddress from = new InetSocketAddress("127.1." + k + ".1", 5000);
        byte[] first = RudpAuth.createHelloPayload(other, ++cid, f.local.ed25519PubRaw());
        f.receive(new RudpPacket(RudpPacket.Type.HELLO, cid, 0, 0, first), from);
        byte[] transcript = RudpAuth.transcript(first, ackOf(f, cid).payload());
        f.receive(
            RudpAuth.protect(
                other,
                f.local.ed25519PubRaw(),
                transcript,
                new RudpPacket(RudpPacket.Type.HELLO_FINISH, cid, 0, 0, new byte[0])),
            from);
        for (int i = 0; i < 4; i++) {
          byte[] again = RudpAuth.createHelloPayload(other, ++cid, f.local.ed25519PubRaw());
          f.receive(new RudpPacket(RudpPacket.Type.HELLO, cid, 0, 0, again), from);
        }
        nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(300));
      }
      assertEquals(9 + 32, f.manager.sessionCount());
      f.manager.setMaxSessions(9);
      reopen(f, 777001, f.address);
      assertEquals(9 + 32, f.manager.sessionCount(), "more sessions than the cap allows");
    }
  }

  @Test
  void aReplayedHelloDoesNotStealAnUnfinishedDial() throws Exception {
    try (RudpFixture f = fixture()) {
      f.registry.learnObservedEndpoint(f.peer.ed25519PubRaw(), "127.0.0.1", 62001);
      assertTrue(f.manager.sendData(f.address, new byte[] {9}));
      RudpPacket dial = f.take(RudpPacket.Type.HELLO);
      f.receive(hello(f, 777001), ELSEWHERE);
      f.drain();

      f.cid = dial.connectionId();
      byte[] ack = RudpAuth.createAckPayload(f.peer, f.cid, dial.payload());
      f.transcript = RudpAuth.transcript(dial.payload(), ack);
      f.receive(new RudpPacket(RudpPacket.Type.HELLO_ACK, f.cid, 0, 0, ack));
      f.receive(f.signed(RudpPacket.Type.HELLO_READY, 0, 0, new byte[0]));
      assertTrue(f.manager.hasRemotePubForTest(f.address));
      assertTrue(sentOn(f, (byte) 9), "the dial lost its message");
    }
  }

  @Test
  void deliverDialsThePeerInsteadOfUsingAReplayedHandshake() throws Exception {
    try (RudpFixture f = fixture()) {
      f.registry.learnObservedEndpoint(f.peer.ed25519PubRaw(), "127.0.0.1", 62001);
      f.handshake();
      nanos.addAndGet(TimeUnit.SECONDS.toNanos(119));
      f.receive(hello(f, 777001), ELSEWHERE);
      nanos.addAndGet(TimeUnit.SECONDS.toNanos(2));
      f.manager.tick();
      f.drain();
      assertTrue(f.manager.deliver(f.peer.ed25519PubRaw(), new byte[] {9}));
      f.take(RudpPacket.Type.HELLO);
      assertNotEquals(-1, f.manager.remoteConnectionIdForTest(f.address));
    }
  }

  @Test
  void aPeerThatMovedIsNotHeldUpByADialToItsOldAddress() throws Exception {
    try (RudpFixture f = fixtureWithLowerKey(true)) {
      f.registry.learnObservedEndpoint(f.peer.ed25519PubRaw(), "127.0.0.1", 62001);
      assertTrue(f.manager.sendData(f.address, new byte[] {9}));
      reopen(f, 777001, ELSEWHERE);
      RudpPacket finish = f.signed(RudpPacket.Type.HELLO_FINISH, 0, 0, new byte[0]);
      f.receive(finish, ELSEWHERE);
      assertEquals(-1, f.manager.remoteConnectionIdForTest(ELSEWHERE), "our dial has priority");

      nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(600));
      f.manager.tick();
      f.drain();
      f.receive(finish, ELSEWHERE);
      assertTrue(f.manager.hasRemotePubForTest(ELSEWHERE), "waited for an address with no answer");
      assertEquals(1, f.manager.sessionCount());
      assertTrue(sentOn(f, (byte) 9));
    }
  }

  /** The peer restarts at a new address, and both dial each other within one round trip. */
  @Test
  void bothEndsAgreeWhenThisNodeDialsDuringATakeover() throws Exception {
    for (boolean lower : new boolean[] {true, false}) {
      delivered.clear();
      List<Byte> atPeer = new ArrayList<>();
      InetSocketAddress here = new InetSocketAddress("127.0.0.9", 62009);
      EmbeddedChannel peerChannel = new EmbeddedChannel();
      try (RudpFixture f = fixtureWithLowerKey(lower)) {
        RudpSessionManager peer =
            new RudpSessionManager(
                f.peer,
                new PeerRegistry(IceBridgeConfig.newBuilder().controlHttpPort(8798).build()),
                new IceBridgeMetrics(),
                (pub, payload) -> atPeer.add(payload[0]),
                nanos::get,
                false);
        peer.setChannel(peerChannel);
        try {
          f.handshake();
          assertTrue(peer.sendData(here, new byte[] {5}));
          fromPeer(f, peerChannel);
          assertTrue(f.manager.sendData(ELSEWHERE, new byte[] {9}));
          for (int i = 0; i < 6; i++) {
            for (RudpPacketEnvelope envelope : f.drain()) {
              if (envelope.recipient().equals(ELSEWHERE)) {
                peer.onPacket(new RudpPacketEnvelope(envelope.packet(), here, ELSEWHERE));
              }
            }
            fromPeer(f, peerChannel);
          }
          assertTrue(f.manager.hasRemotePubForTest(ELSEWHERE), "lower key: " + lower);
          assertTrue(peer.hasRemotePubForTest(here), "lower key: " + lower);
          assertEquals(
              f.manager.remoteConnectionIdForTest(ELSEWHERE), peer.remoteConnectionIdForTest(here));
          assertEquals(List.of((byte) 9), atPeer);
          assertEquals(List.of((byte) 5), delivered);
        } finally {
          peer.shutdown();
        }
      } finally {
        peerChannel.finishAndReleaseAll();
      }
    }
  }

  private static void fromPeer(RudpFixture f, EmbeddedChannel peerChannel) {
    List<RudpPacketEnvelope> sent = new ArrayList<>();
    RudpPacketEnvelope envelope;
    while ((envelope = peerChannel.readOutbound()) != null) {
      sent.add(envelope);
    }
    for (RudpPacketEnvelope one : sent) {
      f.receive(one.packet(), ELSEWHERE);
    }
  }
}
