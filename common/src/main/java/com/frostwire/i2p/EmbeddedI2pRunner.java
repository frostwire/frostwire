/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import net.i2p.router.ClientManagerFacade;
import net.i2p.router.Router;
import net.i2p.sam.SAMBridge;

/**
 * FrostWire's own I2P router (the Java router from i2p.i2p) and its SAM bridge, in this JVM. The
 * {@link I2pRouterLifecycle} drives it; nothing here starts on its own.
 *
 * <p>The router keeps its state (keys, network database, logs) in {@code baseDir}. On the first
 * start the files the router expects next to it are copied there from the classpath: the reseed
 * certificates (without them the first bootstrap fails with "unknown signer") and {@code
 * hosts.txt}. The SAM bridge listens on loopback only.
 */
public final class EmbeddedI2pRunner implements I2pRouterLifecycle.Runner {

  /** Standard SAM bridge port of I2P routers (7656). */
  public static final int DEFAULT_SAM_PORT = 7656;

  private static final String RESOURCE_ROOT = "/i2p/";
  private static final long STARTUP_TIMEOUT_MS = 30_000;

  /** One path per line, relative to {@link #RESOURCE_ROOT}: the certificates and hosts.txt. */
  static final String RESOURCE_INDEX = RESOURCE_ROOT + "resources.txt";

  private final File baseDir;
  private final int requestedSamPort;
  private final int requestedI2cpPort;
  private final boolean mobile;
  private int samPort;
  private int i2cpPort;
  private Router router;
  private SAMBridge sam;
  private Thread samThread;

  /** Stops the router if FrostWire exits while it runs; removed when the router stops. */
  private Thread exitHook;

  /**
   * Prepares a runner; the router is created by {@code start()}.
   *
   * @param baseDir directory that holds the router's files and {@code sam.keys}
   * @param samPort TCP port of the SAM bridge, bound on 127.0.0.1; 0 picks a free port at each
   *     start (read it with {@link #getSamPort()} once the router has started)
   * @param i2cpPort TCP port of the I2CP interface, bound on 127.0.0.1; 0 picks a free port
   */
  public EmbeddedI2pRunner(File baseDir, int samPort, int i2cpPort) {
    this(baseDir, samPort, i2cpPort, false);
  }

  /**
   * Prepares a runner; the router is created by {@code start()}.
   *
   * @param baseDir directory that holds the router's files and {@code sam.keys}
   * @param samPort TCP port of the SAM bridge, bound on 127.0.0.1; 0 picks a free port at each
   *     start (read it with {@link #getSamPort()} once the router has started)
   * @param i2cpPort TCP port of the I2CP interface, bound on 127.0.0.1; 0 picks a free port
   * @param mobile true on a phone: the router shares less of the bandwidth and does not run its own
   *     UPnP scanner (libtorrent maps FrostWire's ports)
   */
  public EmbeddedI2pRunner(File baseDir, int samPort, int i2cpPort, boolean mobile) {
    this.baseDir = baseDir;
    this.requestedSamPort = samPort;
    this.requestedI2cpPort = i2cpPort;
    this.samPort = samPort;
    this.i2cpPort = i2cpPort;
    this.mobile = mobile;
  }

  /**
   * The port the SAM bridge listens on: the one given to the constructor, or, when that was 0, the
   * free port picked by the last start. Thread-safe.
   */
  public synchronized int getSamPort() {
    return samPort;
  }

  @Override
  public synchronized void start() throws Exception {
    samPort = requestedSamPort != 0 ? requestedSamPort : pickFreePort();
    i2cpPort = requestedI2cpPort != 0 ? requestedI2cpPort : pickFreePort();
    // Before anything is started: if another program holds a port, the SAM bridge fails in its own
    // thread, waitForPort() connects to that program and FrostWire would call the router started
    // and point libtorrent (and the user's traffic) at a stranger.
    requireFreePort(samPort, "SAM bridge");
    requireFreePort(i2cpPort, "I2CP");
    prepareBaseDir(baseDir);
    String dir = baseDir.getAbsolutePath();
    for (String key :
        new String[] {
          "i2p.dir.base",
          "i2p.dir.config",
          "i2p.dir.router",
          "i2p.dir.pid",
          "i2p.dir.log",
          "i2p.dir.app"
        }) {
      System.setProperty(key, dir);
    }
    router = new Router(routerProperties(i2cpPort, mobile));
    router.setKillVMOnEnd(false);
    router.runRouter();
    // SAM can answer HELLO before the Java router can create client sessions. In the same JVM
    // it uses the internal I2CP client manager, which rejects those early sessions.
    waitForClientManager(router.getContext().clientManager());

    Properties i2cp = new Properties();
    i2cp.setProperty("i2cp.tcp.host", "127.0.0.1");
    i2cp.setProperty("i2cp.tcp.port", Integer.toString(i2cpPort));
    sam =
        new SAMBridge(
            "127.0.0.1", samPort, false, i2cp, new File(baseDir, "sam.keys").getPath(), baseDir);
    samThread = new Thread(sam, "I2P-SAM");
    samThread.setDaemon(true);
    samThread.start();
    waitForPort(samPort, STARTUP_TIMEOUT_MS);
    exitHook = new Thread(this::stop, "I2P-router-exit");
    Runtime.getRuntime().addShutdownHook(exitHook);
  }

  /**
   * The bytes the router has sent and received since it started, over all its traffic (its own and
   * the tunnels it carries for others), or null while it is not running.
   *
   * @return {received, sent}, or null
   */
  public synchronized long[] trafficBytes() {
    Router r = router;
    if (r == null) {
      return null;
    }
    try {
      var limiter = r.getContext().bandwidthLimiter();
      return new long[] {
        limiter.getTotalAllocatedInboundBytes(), limiter.getTotalAllocatedOutboundBytes()
      };
    } catch (RuntimeException notReady) {
      return null; // the router is still starting or already stopping
    }
  }

  @Override
  public synchronized void stop() {
    if (exitHook != null) {
      try {
        Runtime.getRuntime().removeShutdownHook(exitHook);
      } catch (IllegalStateException alreadyExiting) {
        // the JVM is exiting and this is the hook itself
      }
      exitHook = null;
    }
    if (sam != null) {
      try {
        sam.shutdown(null);
      } catch (Throwable ignored) {
        // the router goes down next either way
      }
      sam = null;
    }
    if (router != null) {
      router.shutdown(Router.EXIT_HARD);
      router = null;
    }
  }

  /** The desktop settings: loopback I2CP on {@code i2cpPort}, modest bandwidth and sharing. */
  static Properties routerProperties(int i2cpPort) {
    return routerProperties(i2cpPort, false);
  }

  /**
   * The router's settings: loopback I2CP on {@code i2cpPort}, modest bandwidth and sharing; on a
   * phone ({@code mobile}) a smaller share of the bandwidth for other people's tunnels and no UPnP.
   */
  static Properties routerProperties(int i2cpPort, boolean mobile) {
    Properties p = new Properties();
    p.setProperty("i2cp.hostname", "127.0.0.1");
    p.setProperty("i2cp.port", Integer.toString(i2cpPort));
    p.setProperty("i2cp.disableInterface", "false");
    p.setProperty("router.sharePercentage", mobile ? "10" : "25");
    if (mobile) {
      p.setProperty("i2np.upnp.enable", "false");
    }
    p.setProperty("i2np.bandwidth.inboundKBytesPerSecond", "128");
    p.setProperty("i2np.bandwidth.outboundKBytesPerSecond", "128");
    return p;
  }

  /** Copies the certificates and hosts.txt into {@code dir} when they are not there yet. */
  static void prepareBaseDir(File dir) throws IOException {
    for (String rel : resourcePaths()) {
      File target = new File(dir, rel);
      if (target.isFile()) {
        continue;
      }
      File parent = target.getParentFile();
      if (!parent.isDirectory() && !parent.mkdirs()) {
        throw new IOException("Cannot create " + parent);
      }
      try (InputStream in = EmbeddedI2pRunner.class.getResourceAsStream(RESOURCE_ROOT + rel)) {
        if (in == null) {
          throw new IOException("Missing I2P resource " + rel);
        }
        Files.copy(in, target.toPath());
      }
    }
  }

  static List<String> resourcePaths() throws IOException {
    List<String> paths = new ArrayList<>();
    try (InputStream in = EmbeddedI2pRunner.class.getResourceAsStream(RESOURCE_INDEX)) {
      if (in == null) {
        throw new IOException("Missing " + RESOURCE_INDEX);
      }
      for (String line : readFully(in).split("\\R")) {
        String t = line.trim();
        if (!t.isEmpty()) {
          paths.add(t);
        }
      }
    }
    return paths;
  }

  /** The whole stream as UTF-8 text ({@code InputStream.readAllBytes} needs Android 13). */
  private static String readFully(InputStream in) throws IOException {
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    byte[] buffer = new byte[4096];
    int n;
    while ((n = in.read(buffer)) != -1) {
      out.write(buffer, 0, n);
    }
    return new String(out.toByteArray(), StandardCharsets.UTF_8);
  }

  /**
   * Fails when something already listens on {@code 127.0.0.1:port} (or the port cannot be bound).
   *
   * @param port the TCP port to probe
   * @param what what the port is for, for the message
   * @throws IOException if the port is taken
   */
  static void requireFreePort(int port, String what) throws IOException {
    try (java.net.ServerSocket probe = new java.net.ServerSocket()) {
      probe.setReuseAddress(false);
      probe.bind(new InetSocketAddress("127.0.0.1", port));
    } catch (IOException e) {
      throw new IOException(
          "The " + what + " port " + port + " is already in use by another program", e);
    }
  }

  /** A TCP port that is free on 127.0.0.1 right now (the caller binds it a moment later). */
  static int pickFreePort() throws IOException {
    try (java.net.ServerSocket probe = new java.net.ServerSocket()) {
      probe.bind(new InetSocketAddress("127.0.0.1", 0));
      return probe.getLocalPort();
    }
  }

  private static void waitForClientManager(ClientManagerFacade clientManager) throws IOException {
    long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(STARTUP_TIMEOUT_MS);
    while (true) {
      // I2P 2.7 publishes its manager under the facade's startup monitor.
      synchronized (clientManager) {
        if (clientManager.isAlive()) {
          return;
        }
      }
      if (System.nanoTime() >= deadline) {
        throw new IOException("The built-in I2P router did not start its client manager");
      }
      try {
        Thread.sleep(50);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IOException("Interrupted while starting the I2P client manager", e);
      }
    }
  }

  private static void waitForPort(int port, long timeoutMs) throws IOException {
    long end = System.currentTimeMillis() + timeoutMs;
    while (true) {
      try (Socket s = new Socket()) {
        s.connect(new InetSocketAddress("127.0.0.1", port), 500);
        return;
      } catch (IOException e) {
        if (System.currentTimeMillis() > end) {
          throw new IOException("The I2P SAM bridge did not open port " + port, e);
        }
      }
      try {
        Thread.sleep(200);
      } catch (InterruptedException ie) {
        Thread.currentThread().interrupt();
        throw new IOException("Interrupted while starting the I2P SAM bridge", ie);
      }
    }
  }
}
