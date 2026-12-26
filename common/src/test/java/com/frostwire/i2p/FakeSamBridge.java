/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A stand-in for a third-party I2P router's SAM bridge, enough for libtorrent and FrostWire's
 * probe: it answers HELLO, SESSION CREATE, NAMING LOOKUP and STREAM ACCEPT (an accept then waits
 * for ever, as a router with no incoming peer does). {@link #kill()} drops every socket like a
 * router that dies; {@link #revive()} listens again on the same port, like a router that comes
 * back. No I2P network: nothing is ever connected through it.
 */
public final class FakeSamBridge implements AutoCloseable {

  /** A destination made of characters libtorrent accepts in an I2P name (base64 alphabet). */
  static final String DESTINATION = "A".repeat(516) + "AAAA";

  private final List<Socket> clients = new CopyOnWriteArrayList<>();
  private final AtomicInteger hellos = new AtomicInteger();
  private final AtomicInteger sessions = new AtomicInteger();
  private final AtomicInteger accepts = new AtomicInteger();
  private final List<String> lookups = new CopyOnWriteArrayList<>();
  private volatile ServerSocket server;
  private volatile boolean refuseSessions;

  private FakeSamBridge() {}

  /** Starts a bridge on a free loopback port. */
  public static FakeSamBridge start() throws IOException {
    FakeSamBridge b = new FakeSamBridge();
    b.listen(0);
    return b;
  }

  /** The port the bridge listens on (the same after a {@link #kill()} and {@link #revive()}). */
  public int port() {
    return server.getLocalPort();
  }

  /** HELLO commands answered so far (each probe and each libtorrent connection says one). */
  public int hellos() {
    return hellos.get();
  }

  /** Whether a client asked the fake SAM bridge to resolve this destination. */
  public boolean lookedUp(String name) {
    return lookups.contains(name);
  }

  /** SESSION CREATE commands answered with OK so far. */
  public int sessions() {
    return sessions.get();
  }

  /** STREAM ACCEPT commands answered so far: libtorrent waits for incoming peers with one. */
  public int accepts() {
    return accepts.get();
  }

  /** From now on SESSION CREATE fails with I2P_ERROR, like a router that cannot build tunnels. */
  public void refuseSessions(boolean refuse) {
    refuseSessions = refuse;
  }

  /** Drops the listening socket and every connection, like a router process that died. */
  public synchronized void kill() {
    ServerSocket s = server;
    if (s != null) {
      try {
        s.close();
      } catch (IOException ignored) {
        // closing anyway
      }
    }
    for (Socket c : clients) {
      try {
        c.close();
      } catch (IOException ignored) {
        // closing anyway
      }
    }
    clients.clear();
  }

  /** Listens again on the same port after {@link #kill()}. */
  public synchronized void revive() throws IOException {
    listen(server.getLocalPort());
  }

  private void listen(int onPort) throws IOException {
    ServerSocket s = new ServerSocket();
    s.setReuseAddress(true);
    s.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), onPort));
    server = s;
    Thread t = new Thread(() -> acceptLoop(s), "FakeSamBridge-" + s.getLocalPort());
    t.setDaemon(true);
    t.start();
  }

  private void acceptLoop(ServerSocket s) {
    while (!s.isClosed()) {
      try {
        Socket c = s.accept();
        clients.add(c);
        Thread t = new Thread(() -> serve(c), "FakeSamBridge-client");
        t.setDaemon(true);
        t.start();
      } catch (IOException closed) {
        return;
      }
    }
  }

  private void serve(Socket c) {
    try (c) {
      BufferedReader in =
          new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.US_ASCII));
      OutputStream out = c.getOutputStream();
      String line;
      while ((line = in.readLine()) != null) {
        String reply = answer(line);
        if (reply != null) {
          out.write((reply + "\n").getBytes(StandardCharsets.US_ASCII));
          out.flush();
        }
      }
    } catch (IOException dropped) {
      // the client or kill() closed it
    } finally {
      clients.remove(c);
    }
  }

  private String answer(String line) {
    if (line.startsWith("HELLO VERSION")) {
      hellos.incrementAndGet();
      return "HELLO REPLY RESULT=OK VERSION=3.1";
    }
    if (line.startsWith("SESSION CREATE")) {
      if (refuseSessions) {
        return "SESSION STATUS RESULT=I2P_ERROR MESSAGE=\"no tunnels\"";
      }
      sessions.incrementAndGet();
      return "SESSION STATUS RESULT=OK DESTINATION=" + DESTINATION;
    }
    if (line.startsWith("NAMING LOOKUP")) {
      lookups.add(line.substring(line.indexOf("NAME=") + 5));
      return "NAMING REPLY RESULT=OK NAME=ME VALUE=" + DESTINATION;
    }
    if (line.startsWith("STREAM ACCEPT")) {
      accepts.incrementAndGet();
      return "STREAM STATUS RESULT=OK";
    }
    return null;
  }

  @Override
  public void close() {
    kill();
  }
}
