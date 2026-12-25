/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Adapted from I2PSnark DHT by zzz (GPLv2, KRPC).
 *     I2PSnark Copyright (C) 2003 Mark J. Wielaard. GPLv2 or any later version
 *     per I2P LICENSE.txt. FrostWire modifications by Angel Leon.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p.dht;

import com.frostwire.util.Logger;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.function.BooleanSupplier;
import net.i2p.I2PAppContext;
import net.i2p.I2PException;
import net.i2p.client.I2PSession;
import net.i2p.client.I2PSessionException;
import net.i2p.client.I2PSessionMuxedListener;
import net.i2p.client.SendMessageOptions;
import net.i2p.client.datagram.I2PDatagramDissector;
import net.i2p.client.datagram.I2PDatagramMaker;
import net.i2p.client.datagram.I2PInvalidDatagramException;
import net.i2p.client.impl.I2PClientImpl;
import net.i2p.crypto.SigType;
import net.i2p.data.DataFormatException;
import net.i2p.data.Destination;
import net.i2p.data.Hash;

/**
 * I2PSnark KRPC over I2CP. Open, send, poll and close on one background worker. I2CP callbacks only
 * drain messages into a bounded inbox. Rebuild the node on disconnect or destination change.
 */
final class I2cpDatagrams implements Datagrams, I2PSessionMuxedListener, AutoCloseable {
  private static final Logger LOG = Logger.getLogger(I2cpDatagrams.class);
  private static final int SIGNED = I2PSession.PROTO_DATAGRAM;
  private static final int RAW = I2PSession.PROTO_DATAGRAM_RAW;
  private static final int MAX_SIGNED = Krpc.MAX_PACKET + 2048;
  private final I2PSession session;
  private final int port;
  private final Hash identity;
  private final BooleanSupplier enabled;
  private final boolean owned;
  private final ArrayBlockingQueue<Frame> inbox = new ArrayBlockingQueue<>(64);
  private final Map<Hash, Destination> destinations = new LinkedHashMap<>();
  private volatile boolean disconnected;
  private boolean closed;

  private record Frame(int from, int to, byte[] data) {}

  // createDestination and RandomSource.writeSeed use the global context even when createSession
  // receives an explicit one. Initialize it before either can fall back to the working directory.
  // Never use a RouterContext for createSession: it ignores the external I2CP host.
  private static I2PAppContext external;

  static synchronized I2PAppContext externalContext(Path directory) throws IOException {
    Path root = Files.createDirectories(directory.toAbsolutePath());
    // Android clears the global slot when its embedded router shuts down.
    if (external == null
        || I2PAppContext.getCurrentContext() == null
        || !external.getConfigDir().toPath().equals(root)) {
      Properties dirs = new Properties();
      for (String name : new String[] {"base", "config", "router", "pid", "log", "app", "temp"}) {
        dirs.setProperty("i2p.dir." + name, root.toString());
      }
      external = new I2PAppContext(dirs);
    }
    return external;
  }

  /** Fresh transient destination for a configured I2CP endpoint. Never infer I2CP from SAM. */
  static I2cpDatagrams open(Path directory, Properties settings, int port, BooleanSupplier enabled)
      throws I2PException, IOException {
    if (!enabled.getAsBoolean()) throw new IllegalStateException("I2P disabled");
    return connect(createSession(directory, settings), port, enabled);
  }

  static I2PSession createSession(Path directory, Properties settings)
      throws I2PException, IOException {
    // An unrelated global client cannot be redirected by createSession. Fail before key
    // generation rather than writing a seed or logs to its directory. A running embedded
    // router already owns its private I2P directories.
    I2PAppContext global = I2PAppContext.getCurrentContext();
    if (global != null
        && !global.isRouterContext()
        && (!global.getConfigDir().toPath().equals(directory.toAbsolutePath())
            || !global.getLogDir().toPath().equals(directory.toAbsolutePath()))) {
      throw new IOException("I2P client is bound to another directory");
    }
    I2PAppContext context = externalContext(directory);
    I2PClientImpl client = new I2PClientImpl();
    ByteArrayOutputStream keys = new ByteArrayOutputStream();
    client.createDestination(keys, SigType.EdDSA_SHA512_Ed25519);
    return client.createSession(context, new ByteArrayInputStream(keys.toByteArray()), settings);
  }

  static I2cpDatagrams connect(I2PSession session, int port, BooleanSupplier enabled)
      throws I2PSessionException {
    try {
      if (!enabled.getAsBoolean()) throw new IllegalStateException("I2P disabled");
      session.connect();
      return new I2cpDatagrams(session, port, enabled, true);
    } catch (I2PSessionException | RuntimeException failure) {
      session.destroySession();
      throw failure;
    }
  }

  /** Borrow a connected session with these two protocol/port pairs reserved for this node. */
  static I2cpDatagrams attach(I2PSession session, int port, BooleanSupplier enabled) {
    return new I2cpDatagrams(session, port, enabled, false);
  }

  private I2cpDatagrams(I2PSession session, int port, BooleanSupplier enabled, boolean owned) {
    if (port < 1 || port > 65534) throw new IllegalArgumentException("Invalid I2P query port");
    this.session = session;
    identity = session.getMyDestination().calculateHash();
    this.port = port;
    this.enabled = enabled;
    this.owned = owned;
    if (!active()) throw new IllegalStateException("I2P unavailable");
    session.addMuxedSessionListener(this, SIGNED, port);
    try {
      session.addMuxedSessionListener(this, RAW, port + 1);
    } catch (RuntimeException failure) {
      session.removeListener(SIGNED, port);
      throw failure;
    }
  }

  DhtNode node() {
    return new DhtNode(destination(), port, this, () -> System.nanoTime() / 1_000_000L, !owned);
  }

  byte[] destination() {
    return identity.getData().clone();
  }

  boolean active() {
    return !disconnected
        && enabled.getAsBoolean()
        && !session.isClosed()
        && identity.equals(session.getMyDestination().calculateHash());
  }

  @Override
  public void send(
      byte[] destination, int to, boolean signed, byte[] payload, BooleanSupplier allowed) {
    if (!active() || !allowed.getAsBoolean()) return;
    Hash hash = Hash.create(Krpc.bytes(destination, 32));
    try {
      Destination dest = destinations.get(hash);
      if (dest == null) {
        dest = session.lookupDest(hash, 5000);
        if (dest == null || !hash.equals(dest.calculateHash())) return;
        cache(dest);
      }
      byte[] data = signed ? new I2PDatagramMaker(session).makeI2PDatagram(payload) : payload;
      if (data == null || !active() || !allowed.getAsBoolean()) return;
      SendMessageOptions options = new SendMessageOptions();
      if (signed) options.setGzip(true);
      else options.setSendLeaseSet(false);
      session.sendMessage(dest, data, 0, data.length, signed ? SIGNED : RAW, port, to, options);
    } catch (I2PSessionException failure) {
      LOG.debug("I2P DHT send failed");
    }
  }

  private void cache(Destination dest) {
    Hash hash = dest.calculateHash();
    destinations.remove(hash);
    if (destinations.size() >= DhtNode.MAX_CONTACTS)
      destinations.remove(destinations.keySet().iterator().next());
    destinations.put(hash, dest);
  }

  @Override
  public void messageAvailable(I2PSession source, int id, long size, int proto, int from, int to) {
    boolean signed = proto == SIGNED && to == port;
    int max = signed ? MAX_SIGNED : Krpc.MAX_PACKET;
    if (disconnected
        || (!signed && !(proto == RAW && to == port + 1))
        || from <= 0
        || from >= 65535
        || size <= 0
        || size > max
        || inbox.remainingCapacity() == 0) {
      source.discardMessage(id);
      return;
    }
    try {
      byte[] data = source.receiveMessage(id);
      if (data != null && data.length > 0 && data.length <= max && !disconnected)
        inbox.offer(new Frame(from, to, data));
    } catch (I2PSessionException failure) {
      LOG.debug("I2P DHT receive failed");
    }
  }

  @Override
  public boolean poll(Receiver receiver) {
    if (!active()) return false;
    Frame frame = inbox.poll();
    if (frame == null) return false;
    byte[] data = frame.data;
    byte[] sender = null;
    if (frame.to == port) {
      try {
        I2PDatagramDissector signed = new I2PDatagramDissector();
        signed.loadI2PDatagram(data);
        data = signed.getPayload();
        Destination dest = signed.getSender();
        cache(dest);
        sender = dest.calculateHash().getData();
      } catch (DataFormatException | I2PInvalidDatagramException | RuntimeException invalid) {
        // Invalid or unsupported signing keys may also fail inside the provider.
        return true;
      }
    }
    receiver.receive(sender, frame.from, frame.to, data);
    return true;
  }

  @Override
  public void messageAvailable(I2PSession source, int id, long size) {
    source.discardMessage(id);
  }

  @Override
  public void disconnected(I2PSession source) {
    disconnected = true;
    inbox.clear();
  }

  @Override
  public void errorOccurred(I2PSession source, String message, Throwable cause) {
    LOG.debug("I2P DHT session error");
  }

  @Override
  public void reportAbuse(I2PSession source, int severity) {
    LOG.warn("I2P DHT session abuse report");
  }

  @Override
  public void close() throws I2PSessionException {
    if (closed) return;
    closed = true;
    disconnected(session);
    session.removeListener(SIGNED, port);
    session.removeListener(RAW, port + 1);
    destinations.clear();
    if (owned) session.destroySession();
  }
}
