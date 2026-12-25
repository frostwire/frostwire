/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p.dht;

import static org.junit.jupiter.api.Assertions.*;

import com.frostwire.i2p.dht.I2cpDatagramsTest.Router;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import net.i2p.client.I2PSession;
import net.i2p.client.datagram.I2PDatagramDissector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

class I2pDhtTest {
  @TempDir Path dir;
  private Router local;
  private Router remote;
  private Contact contact;
  private boolean enabled = true;
  private boolean allowed = true;
  private boolean sparse = true;
  private final List<byte[]> peers = new ArrayList<>();

  private I2pDht.Run setup() throws Exception {
    local = new Router();
    remote = new Router();
    local.remote = remote;
    contact = Contact.local(remote.hash(), 9100, new SecureRandom());
    return new I2pDht.Run(
        dir,
        () -> local.session,
        null,
        () -> enabled,
        () ->
            List.of(new I2pDht.Download("ab".repeat(32), () -> allowed, () -> sparse, peers::add)));
  }

  private Krpc query() throws Exception {
    assertEquals(I2PSession.PROTO_DATAGRAM, remote.protocol);
    I2PDatagramDissector signed = new I2PDatagramDissector();
    signed.loadI2PDatagram(remote.message);
    assertArrayEquals(local.hash(), signed.getSender().calculateHash().getData());
    return new Krpc(signed.getPayload(), true);
  }

  private void reply(byte[] peer) throws Exception {
    Map<String, Object> fields = new HashMap<>();
    if (peer != null) fields.put("values", List.of(peer));
    local.message = Krpc.reply(contact.id, query().transaction, fields);
    local.protocol = I2PSession.PROTO_DATAGRAM_RAW;
    local.from = contact.port;
    local.to = remote.from + 1;
    local.deliver(local.listener);
  }

  private void bootstrap(I2pDht.Run run) throws Exception {
    run.offer(new byte[31], 9100);
    run.offer(remote.hash(), 65535);
    run.tick(0);
    assertEquals(0, local.sent);
    byte[] hash = remote.hash().clone();
    run.offer(hash, 9100);
    hash[0]++;
    run.tick(1);
    assertEquals("ping", query().method);
    reply(null);
    run.tick(2);
  }

  @Test
  void rotatesEligibleDownloadsWithoutStartingASecondSearchInTheSameInterval() throws Exception {
    local = new Router();
    remote = new Router();
    local.remote = remote;
    contact = Contact.local(remote.hash(), 9100, new SecureRandom());
    List<I2pDht.Download> downloads =
        List.of(
            new I2pDht.Download("01".repeat(20), () -> false, () -> true, peers::add),
            new I2pDht.Download("02".repeat(20), () -> true, () -> false, peers::add),
            new I2pDht.Download("03".repeat(20), () -> true, () -> true, peers::add),
            new I2pDht.Download("04".repeat(20), () -> true, () -> true, peers::add));
    I2pDht.Run run = new I2pDht.Run(dir, () -> local.session, null, () -> enabled, () -> downloads);
    bootstrap(run);
    assertEquals(3, query().target[0]);
    reply(new byte[32]);
    run.tick(3);
    assertEquals(2, local.sent);
    run.tick(30_002);
    assertEquals(4, query().target[0]);
    run.close();
  }

  @Test
  @Timeout(30)
  void stopRevokesInFlightResolutionAndDetachesOnSameWorker() throws Exception {
    Router a = new Router();
    Router b = new Router();
    a.remote = b;
    CountDownLatch resolving = new CountDownLatch(1);
    CountDownLatch resume = new CountDownLatch(1);
    CountDownLatch removed = new CountDownLatch(2);
    AtomicReference<Thread> resolver = new AtomicReference<>();
    AtomicReference<Thread> closer = new AtomicReference<>();
    a.onLookup =
        () -> {
          resolver.set(Thread.currentThread());
          resolving.countDown();
          try {
            resume.await();
          } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
          }
        };
    a.onRemove =
        () -> {
          closer.set(Thread.currentThread());
          removed.countDown();
        };
    I2pDht service = new I2pDht(List::of);
    service.startShared(dir, () -> a.session, () -> true);
    try {
      service.bootstrap(b.hash(), 9100);
      resolving.await();
    } finally {
      service.stop();
      resume.countDown();
    }
    removed.await();
    assertNotSame(Thread.currentThread(), resolver.get());
    assertSame(resolver.get(), closer.get());
    assertEquals(0, a.sent);
    assertEquals(0, a.destroyed);
  }

  @Test
  void verifiesContactThenBacksOffAndRechecksPrivacy() throws Exception {
    I2pDht.Run run = setup();
    bootstrap(run);
    assertEquals("get_peers", query().method);
    assertArrayEquals(HexFormat.of().parseHex("ab".repeat(20)), query().target);
    byte[] peer = new byte[32];
    reply(peer);
    run.tick(3);
    assertArrayEquals(peer, peers.get(0));
    run.tick(60_002);
    assertEquals(2, local.sent);
    run.tick(120_002);
    assertEquals(3, local.sent);
    reply(peer);
    run.tick(240_002);
    assertEquals(3, local.sent);
    run.tick(360_002);
    assertEquals(4, local.sent);
    reply(peer);
    allowed = false;
    run.tick(360_003);
    assertEquals(2, peers.size());
    run.tick(390_003);
    assertEquals(4, local.sent);
    enabled = false;
    run.tick(420_003);
    assertEquals(local.added, local.removed);
    assertEquals(0, local.destroyed);
  }

  @Test
  void restartsOnDisconnectOrReplacementAndRestoresOnlyContacts() throws Exception {
    I2pDht.Run run = setup();
    sparse = false;
    bootstrap(run);
    assertEquals(1, local.sent);
    local.listener.disconnected(local.session);
    run.tick(3);
    assertEquals(4, local.added.size());
    assertEquals(2, local.removed.size());
    Router old = local;
    local = new Router();
    local.remote = remote;
    sparse = true;
    run.tick(30_002);
    assertEquals(old.added, old.removed);
    assertEquals(0, old.destroyed);
    assertEquals("get_peers", query().method);
    new Contact(query().id, local.hash(), remote.from);
    run.close();
    assertEquals(local.added, local.removed);
    assertEquals(0, local.destroyed);
  }

  @Test
  void ownsOnlyTheExternalSession() throws Exception {
    Router router = new Router();
    try (I2cpDatagrams owned = I2cpDatagrams.connect(router.session, 9000, () -> true)) {
      assertTrue(owned.active());
      assertEquals(1, router.connected);
    }
    assertEquals(1, router.destroyed);
    assertEquals(router.added, router.removed);
    assertThrows(
        IllegalStateException.class,
        () -> I2cpDatagrams.connect(router.session, 9000, () -> false));
    assertEquals(1, router.connected);
    assertEquals(2, router.destroyed);
  }
}
