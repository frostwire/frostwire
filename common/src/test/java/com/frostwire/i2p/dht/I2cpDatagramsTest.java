/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p.dht;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import net.i2p.I2PAppContext;
import net.i2p.client.I2PClient;
import net.i2p.client.I2PClientFactory;
import net.i2p.client.I2PSession;
import net.i2p.crypto.SigType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Two real transient destinations and DG1 signatures. Only the router is simulated. */
class I2cpDatagramsTest {
  @Test
  void confinesExternalContext(@TempDir Path home) throws Exception {
    Path dir = home.resolve("i2p");
    var context = I2cpDatagrams.externalContext(dir);
    assertEquals(dir, context.getConfigDir().toPath());
    assertEquals(dir, context.getBaseDir().toPath());
    assertEquals(dir, context.getRouterDir().toPath());
    assertEquals(dir, context.getLogDir().toPath());
    assertEquals(dir, context.getAppDir().toPath());
    assertEquals(dir, context.getPIDDir().toPath());
    assertTrue(context.getTempDir().toPath().startsWith(dir));
    assertFalse(context.isRouterContext());
    assertEquals(context, I2cpDatagrams.externalContext(dir));
  }

  @Test
  void refusesUnrelatedGlobalClientBeforeCreatingKeys(@TempDir Path home) throws Exception {
    initializeClient(home);
    Path other = home.resolve("other");
    assertThrows(IOException.class, () -> I2cpDatagrams.createSession(other, new Properties()));
    assertFalse(Files.exists(other));
  }

  private static void initializeClient(Path dir) throws Exception {
    if (I2PAppContext.getCurrentContext() == null) {
      I2PSession session = I2cpDatagrams.createSession(dir, new Properties());
      assertTrue(session.isClosed());
      var client = I2PAppContext.getGlobalContext();
      assertEquals(dir, client.getConfigDir().toPath());
      client.random().saveSeed();
      assertTrue(Files.isRegularFile(dir.resolve("prngseed.rnd")));
    }
  }

  static final class Router {
    final List<Integer> added = new ArrayList<>();
    final List<Integer> removed = new ArrayList<>();
    final I2PSession session;
    Router remote;
    byte[] message;
    int protocol;
    int from;
    int to;
    int discarded;
    int sent;
    int connected;
    int destroyed;
    I2cpDatagrams listener;
    Runnable onRemove = () -> {};
    Runnable onLookup = () -> {};

    Router(Path dir) throws Exception {
      initializeClient(dir);
      I2PClient client = I2PClientFactory.createClient();
      ByteArrayOutputStream keys = new ByteArrayOutputStream();
      client.createDestination(keys, SigType.EdDSA_SHA512_Ed25519);
      I2PSession local =
          client.createSession(new ByteArrayInputStream(keys.toByteArray()), new Properties());
      session =
          (I2PSession)
              Proxy.newProxyInstance(
                  I2PSession.class.getClassLoader(),
                  new Class<?>[] {I2PSession.class},
                  (proxy, method, args) -> {
                    switch (method.getName()) {
                      case "addMuxedSessionListener":
                        listener = (I2cpDatagrams) args[0];
                        added.add((Integer) args[2]);
                        return null;
                      case "removeListener":
                        removed.add((Integer) args[1]);
                        onRemove.run();
                        return null;
                      case "connect":
                        connected++;
                        return null;
                      case "destroySession":
                        destroyed++;
                        return null;
                      case "isClosed":
                        return false;
                      case "isOffline":
                        return false;
                      case "getPrivateKey":
                        return local.getPrivateKey();
                      case "getMyDestination":
                        return local.getMyDestination();
                      case "lookupDest":
                        onLookup.run();
                        return remote.session.getMyDestination();
                      case "sendMessage":
                        sent++;
                        remote.message = (byte[]) args[1];
                        remote.protocol = (Integer) args[4];
                        remote.from = (Integer) args[5];
                        remote.to = (Integer) args[6];
                        return true;
                      case "receiveMessage":
                        return message;
                      case "discardMessage":
                        discarded++;
                        return null;
                      default:
                        throw new AssertionError(method.getName());
                    }
                  });
    }

    void deliver(I2cpDatagrams transport) {
      transport.messageAvailable(session, 1, message.length, protocol, from, to);
    }

    byte[] hash() {
      return session.getMyDestination().calculateHash().getData();
    }
  }

  @Test
  void signedPingRawPongAndBorrowedSessionCleanup(@TempDir Path dir) throws Exception {
    Router a = new Router(dir);
    Router b = new Router(dir);
    a.remote = b;
    b.remote = a;
    try (I2cpDatagrams left = I2cpDatagrams.attach(a.session, 9000, () -> true);
        I2cpDatagrams right = I2cpDatagrams.attach(b.session, 9100, () -> true)) {
      DhtNode first = left.node();
      DhtNode second = right.node();
      assertTrue(first.ping(b.hash(), 9100));
      assertEquals(I2PSession.PROTO_DATAGRAM, b.protocol);
      assertEquals(9100, b.to);
      assertEquals(9000, b.from);
      // Corrupt only the signature so the payload still parses as a valid ping.
      int signature = a.session.getMyDestination().toByteArray().length;
      b.message[signature] ^= 1;
      b.deliver(right);
      second.tick();
      assertEquals(0, second.snapshot().length);
      b.message[signature] ^= 1;
      b.deliver(right);
      second.tick();
      assertEquals(I2PSession.PROTO_DATAGRAM_RAW, a.protocol);
      assertEquals(9001, a.to);
      assertEquals(9100, a.from);
      a.deliver(left);
      first.tick();
      assertArrayEquals(
          b.hash(), Contact.read(java.nio.ByteBuffer.wrap(first.snapshot())).destination());
      left.disconnected(a.session);
      assertFalse(left.active());
    }
    assertEquals(List.of(9000, 9001), a.added);
    assertEquals(0, a.destroyed);
    assertEquals(a.added, a.removed);
    assertEquals(b.added, b.removed);
  }

  @Test
  void dropsOversizeWrongProtocolOverflowAndRevokedSend(@TempDir Path dir) throws Exception {
    Router a = new Router(dir);
    Router b = new Router(dir);
    a.remote = b;
    AtomicBoolean allowed = new AtomicBoolean(true);
    a.onLookup = () -> allowed.set(false);
    try (I2cpDatagrams left = I2cpDatagrams.attach(a.session, 9000, () -> true)) {
      left.send(b.hash(), 9100, true, new byte[5], allowed::get);
      assertFalse(allowed.get());
      assertEquals(0, b.protocol);
      a.message = new byte[4];
      a.from = 9100;
      a.to = 9000;
      a.protocol = I2PSession.PROTO_DATAGRAM_RAW;
      a.deliver(left);
      left.messageAvailable(a.session, 1, Long.MAX_VALUE, I2PSession.PROTO_DATAGRAM, 9100, 9000);
      a.to = 9001;
      for (int i = 0; i < 65; i++) a.deliver(left);
      assertEquals(3, a.discarded);
    }
  }
}
