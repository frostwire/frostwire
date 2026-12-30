/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.search.relay.IdentityKeys;
import com.frostwire.search.relay.PowTestIdentities;
import com.frostwire.search.relay.icebridge.peer.PeerRecord;
import java.io.File;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IceBridgeJanitorTest {
  @TempDir Path directory;

  /** A phone that was quiet for a while keeps its role and gets its replies. */
  @Test
  void aQuietPeerStaysWhileItsSessionIsOpen() throws Exception {
    try (IceBridgeServer relay = server("relay");
        IceBridgeServer peer = server("peer")) {
      byte[] peerPub = peer.identity().ed25519PubRaw();
      byte[] relayPub = relay.identity().ed25519PubRaw();
      byte[] gone = PowTestIdentities.next().ed25519PubRaw();
      long start = System.currentTimeMillis();
      peer.registry().register(record(relayPub, relay.rudpPort(), start));
      relay.registry().register(record(peerPub, peer.rudpPort(), start - 60_000));
      relay.registry().register(record(gone, 6889, start));
      assertTrue(peer.rudpSessionManager().deliver(relayPub, new byte[] {0x01}));
      await(() -> relay.registry().lookup(peerPub).lastSeenMs() >= start); // the message arrived
      assertTrue(relay.rudpSessionManager().hasLiveSession(peerPub));
      await(() -> silentForASecond(relay, peerPub) && silentForASecond(relay, gone));

      relay.runJanitor();

      assertNull(relay.registry().lookup(gone));
      assertNotNull(relay.registry().lookup(peerPub));
      assertEquals(IceBridgeConfig.Role.FORWARDER, relay.registry().lookup(peerPub).role());
      assertTrue(relay.rudpSessionManager().deliver(peerPub, new byte[] {0x02}));

      relay.rudpSessionManager().shutdown();
      await(() -> silentForASecond(relay, peerPub));
      relay.runJanitor();
      assertNull(relay.registry().lookup(peerPub), "no session, no exception");
    }
  }

  private static boolean silentForASecond(IceBridgeServer server, byte[] pub) {
    PeerRecord record = server.registry().lookup(pub);
    return record == null || System.currentTimeMillis() - record.lastSeenMs() > 1_000;
  }

  private static PeerRecord record(byte[] pub, int port, long lastSeen) {
    return new PeerRecord(pub, "127.0.0.1", port, IceBridgeConfig.Role.FORWARDER, lastSeen);
  }

  private static void await(BooleanSupplier condition) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (!condition.getAsBoolean()) {
      assertTrue(System.nanoTime() < deadline, "timed out");
      Thread.sleep(20);
    }
  }

  private IceBridgeServer server(String name) throws Exception {
    File identityFile = directory.resolve(name).resolve("identity.dat").toFile();
    assertTrue(identityFile.getParentFile().mkdirs());
    IdentityKeys.save(PowTestIdentities.next(), identityFile);
    IceBridgeServer server =
        new IceBridgeServer(
            IceBridgeConfig.newBuilder()
                .host("127.0.0.1")
                .rudpPort(0)
                .relayPort(0)
                .controlHttpPort(0)
                .dhtEnabled(false)
                .peerTtlSec(1)
                .identityFile(identityFile)
                .build());
    server.start();
    return server;
  }
}
