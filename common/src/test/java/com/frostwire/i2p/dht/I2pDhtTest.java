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
  private I2pDht.State state = I2pDht.State.MAGNET;
  private boolean sparse = true;
  private final List<byte[]> peers = new ArrayList<>();

  private I2pDht.Run setup() throws Exception {
    local = new Router(dir);
    remote = new Router(dir);
    local.remote = remote;
    contact = Contact.local(remote.hash(), 9100, new SecureRandom());
    return new I2pDht.Run(
        dir,
        () -> local.session,
        null,
        () -> enabled,
        () ->
            List.of(
                new I2pDht.Download(
                    "ab".repeat(32),
                    () -> allowed ? state : I2pDht.State.BLOCKED,
                    () -> sparse,
                    peers::add)));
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
    if (peer != null) {
      fields.put("values", List.of(peer));
      fields.put("token", new byte[] {4, 2});
    }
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
    local = new Router(dir);
    remote = new Router(dir);
    local.remote = remote;
    contact = Contact.local(remote.hash(), 9100, new SecureRandom());
    List<I2pDht.Download> downloads =
        List.of(
            new I2pDht.Download(
                "01".repeat(20), () -> I2pDht.State.BLOCKED, () -> true, peers::add),
            new I2pDht.Download(
                "02".repeat(20), () -> I2pDht.State.MAGNET, () -> false, peers::add),
            new I2pDht.Download("03".repeat(20), () -> I2pDht.State.MAGNET, () -> true, peers::add),
            new I2pDht.Download(
                "04".repeat(20), () -> I2pDht.State.MAGNET, () -> true, peers::add));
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
    Router a = new Router(dir);
    Router b = new Router(dir);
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
    local = new Router(dir);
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
  void magnetWaitsForMetadataThenAnnouncesEvenWithEnoughPeersAndRefreshesAsSeed() throws Exception {
    I2pDht.Run run = setup();
    bootstrap(run);
    reply(new byte[32]);
    run.tick(3);
    assertEquals(2, local.sent);
    sparse = false;
    state = I2pDht.State.DOWNLOAD;
    run.tick(30_002);
    assertEquals("get_peers", query().method);
    reply(new byte[32]);
    run.tick(30_003);
    assertAnnouncement(false);
    state = I2pDht.State.SEED;
    run.tick(30_002 + 18 * 60_000);
    assertEquals(4, local.sent);
    run.tick(30_002 + 19 * 60_000);
    assertEquals("get_peers", query().method);
    reply(new byte[32]);
    run.tick(30_003 + 19 * 60_000);
    assertAnnouncement(true);
    assertEquals(1, peers.size());
    run.close();
  }

  private void assertAnnouncement(boolean seed) {
    assertEquals(I2PSession.PROTO_DATAGRAM_RAW, remote.protocol);
    assertEquals(contact.port + 1, remote.to);
    Krpc packet = new Krpc(remote.message, false);
    assertEquals("announce_peer", packet.method);
    assertEquals(seed, packet.seed);
    assertArrayEquals(new byte[] {4, 2}, packet.token);
    assertArrayEquals(HexFormat.of().parseHex("ab".repeat(20)), packet.target);
  }

  @Test
  void sparseDownloadRetriesLookupWithoutReannouncingEarly() throws Exception {
    I2pDht.Run run = setup();
    state = I2pDht.State.DOWNLOAD;
    bootstrap(run);
    reply(new byte[32]);
    run.tick(3);
    assertAnnouncement(false);
    run.tick(120_002);
    assertEquals("get_peers", query().method);
    reply(new byte[32]);
    run.tick(120_003);
    assertEquals(4, local.sent);
    assertEquals(2, peers.size());
    run.close();
  }

  @Test
  void revocationBeforeTokenProcessingStopsAnnouncements() throws Exception {
    state = I2pDht.State.DOWNLOAD;
    for (boolean turnOff : new boolean[] {false, true}) {
      enabled = allowed = true;
      I2pDht.Run run = setup();
      bootstrap(run);
      reply(new byte[32]);
      enabled = !turnOff;
      allowed = turnOff;
      run.tick(3);
      assertEquals(2, local.sent);
      assertTrue(peers.isEmpty());
      run.close();
      dir = dir.resolve("next");
    }
  }

  @Test
  void externalNodeCannotAnnounceEvenWhenGivenPublicMetadata() throws Exception {
    setup();
    try (I2cpDatagrams owned = I2cpDatagrams.connect(local.session, 9000, () -> true)) {
      DhtNode node = owned.node();
      assertTrue(node.ping(remote.hash(), contact.port));
      reply(null);
      node.tick();
      assertTrue(node.lookup(new byte[20], () -> true, peers::add, () -> I2pDht.State.DOWNLOAD));
      reply(new byte[32]);
      node.tick();
      assertFalse(node.searching());
      assertEquals(1, peers.size());
      assertEquals(2, local.sent);
    }
  }

  @Test
  void withNoContactAnExternalRouterIsNotContactedAndTheWorkerSleepsLonger() throws Exception {
    int[] opened = {0};
    I2pDht.Run run =
        new I2pDht.Run(
            dir,
            null,
            "127.0.0.1",
            () -> enabled,
            List::of,
            (options, port, active) -> {
              opened[0]++;
              throw new java.io.IOException("no I2CP here");
            });
    run.tick(0);
    assertEquals(0, opened[0]);
    assertEquals(I2pDht.IDLE_MS, run.pause());
    run.offer(new byte[32], 9100);
    assertEquals(I2pDht.BUSY_MS, run.pause());
    run.tick(1);
    assertEquals(1, opened[0]);
    assertEquals(I2pDht.IDLE_MS, run.pause(), "it waits a minute before it tries again");
    run.tick(60_001);
    assertEquals(2, opened[0]);
    java.nio.file.Files.write(dir.resolve("frostwire-i2p.dht"), new byte[Contact.SIZE]);
    I2pDht.Run saved =
        new I2pDht.Run(
            dir,
            null,
            "127.0.0.1",
            () -> enabled,
            List::of,
            (options, port, active) -> {
              opened[0]++;
              throw new java.io.IOException("no I2CP here");
            });
    saved.tick(0);
    assertEquals(3, opened[0], "saved contacts are a reason to connect");
  }

  @Test
  void theWorkerIsQuickOnlyWhileThereIsSomethingToDo() throws Exception {
    I2pDht.Run run = setup();
    run.tick(0);
    assertEquals(I2pDht.IDLE_MS, run.pause());
    bootstrap(run);
    assertEquals(I2pDht.BUSY_MS, run.pause());
    enabled = false;
    run.tick(3);
    assertEquals(I2pDht.IDLE_MS, run.pause());
    run.close();
  }

  @Test
  void ownsOnlyTheExternalSession() throws Exception {
    Router router = new Router(dir);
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
