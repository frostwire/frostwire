/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.search.relay.icebridge.udp;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class RudpSessionManagerTest {
  @Test
  void challengedHandshakeDeliversSignedData() throws Exception {
    List<byte[]> received = new ArrayList<>();
    try (RudpFixture f = new RudpFixture((pub, payload) -> received.add(payload))) {
      f.handshake();
      byte[] payload = {1, 2, 3};
      f.receive(f.signed(RudpPacket.Type.DATA, 1, 0, payload));
      assertEquals(1, received.size());
      assertArrayEquals(payload, received.get(0));
      assertEquals(1, f.take(RudpPacket.Type.DATA_ACK).ackThrough());
    }
  }

  @Test
  void bareHelloDoesNotAuthenticateOrDeliverData() throws Exception {
    List<byte[]> received = new ArrayList<>();
    try (RudpFixture f = new RudpFixture((pub, payload) -> received.add(payload))) {
      f.receive(
          new RudpPacket(
              RudpPacket.Type.HELLO, f.cid, 0, 0, RudpAuth.createHelloPayload(f.peer, f.cid)));
      assertEquals(1, f.manager.sessionCount());
      assertFalse(f.manager.hasRemotePubForTest(f.address));
      f.take(RudpPacket.Type.HELLO_ACK);
      f.receive(new RudpPacket(RudpPacket.Type.DATA, f.cid, 1, 0, new byte[] {1}));
      assertTrue(received.isEmpty());
      assertTrue(f.drain().isEmpty());
    }
  }

  @Test
  void badHelloIsDropped() throws Exception {
    try (RudpFixture f = new RudpFixture((pub, payload) -> fail("unexpected delivery"))) {
      f.receive(new RudpPacket(RudpPacket.Type.HELLO, f.cid, 0, 0, new byte[104]));
      assertEquals(0, f.manager.sessionCount());
      assertTrue(f.drain().isEmpty());
    }
  }

  @Test
  void unknownAckAndRelayDoNotCreateState() throws Exception {
    try (RudpFixture f = new RudpFixture((pub, payload) -> fail("unexpected delivery"))) {
      f.receive(new RudpPacket(RudpPacket.Type.DATA_ACK, f.cid, 0, 99, new byte[0]));
      f.receive(
          new RudpPacket(
              RudpPacket.Type.RELAY,
              f.cid,
              1,
              0,
              RelayFrame.encode(
                  f.peer.ed25519PubRaw(), f.local.ed25519PubRaw(), 1, new byte[] {1})));
      assertEquals(0, f.manager.sessionCount());
      assertEquals(0, f.registry.size());
      assertTrue(f.drain().isEmpty());
    }
  }

  /** One client that floods the relay with small packets took the allowance of everybody. */
  @Test
  void aFloodFromOneAddressLeavesRoomForTheOthers() throws Exception {
    List<byte[]> received = new ArrayList<>();
    AtomicLong now = new AtomicLong(1);
    try (RudpFixture flooder = new RudpFixture((pub, payload) -> received.add(payload), now::get)) {
      RudpFixture other = new RudpFixture(flooder, "198.51.100.7");
      flooder.handshake();
      other.handshake();

      flood(flooder, flooder.address);
      other.receive(other.signed(RudpPacket.Type.DATA, 1, 0, new byte[] {1}));
      assertEquals(1, received.size(), "the other peer is not cut off");
      assertEquals(1, other.take(RudpPacket.Type.DATA_ACK).ackThrough());

      RudpPacket packet = flooder.signed(RudpPacket.Type.DATA, 1, 0, new byte[] {2});
      flooder.receive(packet);
      assertEquals(1, received.size(), "the share of the flooder is used up");
      now.addAndGet(TimeUnit.SECONDS.toNanos(1));
      flooder.receive(packet);
      assertEquals(2, received.size(), "and fills again");
    }
  }

  /** Another relay, or many users behind one address, may use what nobody else needs. */
  @Test
  void aBusyAddressKeepsItsSpeedWhileTheRelayHasRoom() throws Exception {
    List<byte[]> received = new ArrayList<>();
    AtomicLong now = new AtomicLong(1);
    try (RudpFixture busy = new RudpFixture((pub, payload) -> received.add(payload), now::get)) {
      busy.handshake();
      int seconds = 4;
      for (int i = 1; i <= seconds * 1000; i++) {
        busy.receive(busy.signed(RudpPacket.Type.DATA, i, 0, new byte[] {1}));
        now.addAndGet(TimeUnit.MILLISECONDS.toNanos(1));
      }
      assertEquals(seconds * 1000, received.size());
    }
  }

  @Test
  void forgedSendersSpendOnlyTheShareOfTheConnectionTheyName() throws Exception {
    List<byte[]> received = new ArrayList<>();
    try (RudpFixture victim = new RudpFixture((pub, payload) -> received.add(payload), () -> 1)) {
      RudpFixture other = new RudpFixture(victim, "198.51.100.7");
      victim.handshake();
      other.handshake();
      flood(victim, other.address);
      other.receive(other.signed(RudpPacket.Type.DATA, 1, 0, new byte[] {1}));
      assertEquals(1, received.size());
    }
  }

  @Test
  void anUnfinishedHandshakeDoesNotSpendTheShareOfItsAddress() throws Exception {
    List<byte[]> received = new ArrayList<>();
    try (RudpFixture peer = new RudpFixture((pub, payload) -> received.add(payload), () -> 1)) {
      peer.handshake();
      RudpFixture forged = new RudpFixture(peer, "127.0.0.1");
      forged.receive(
          new RudpPacket(
              RudpPacket.Type.HELLO,
              forged.cid,
              0,
              0,
              RudpAuth.createHelloPayload(forged.peer, forged.cid)),
          new InetSocketAddress("127.0.0.1", 62002));
      assertEquals(2, peer.manager.sessionCount());
      peer.drain();
      flood(forged, peer.address);
      peer.receive(peer.signed(RudpPacket.Type.DATA, 1, 0, new byte[] {1}));
      assertEquals(1, received.size());
    }
  }

  /** As many packets at once as the relay takes from everybody together, with a bad signature. */
  private static void flood(RudpFixture connection, InetSocketAddress sender) {
    RudpPacket bad =
        new RudpPacket(
            RudpPacket.Type.DATA, connection.cid, 1, 0, new byte[RudpAuth.SIGNATURE_LENGTH]);
    for (int i = 0; i < 2000; i++) {
      connection.receive(bad, sender);
    }
  }
}
