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
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import net.i2p.router.ClientManagerFacade;
import net.i2p.router.Router;
import net.i2p.sam.FrostWireSamBridge;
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
public final class EmbeddedI2pRunner
    implements I2pRouterLifecycle.Runner, java.util.function.BooleanSupplier {

  /** Standard SAM bridge port of I2P routers (7656). */
  public static final int DEFAULT_SAM_PORT = 7656;

  private static final String RESOURCE_ROOT = "/i2p/";
  private static final long STARTUP_TIMEOUT_MS = 30_000;
  private static final long STOP_TIMEOUT_MS = 5_000;
  private static final int PORT_PROBE_CONNECT_TIMEOUT_MS = 200;

  /** One path per line, relative to {@link #RESOURCE_ROOT}: the certificates and hosts.txt. */
  static final String RESOURCE_INDEX = RESOURCE_ROOT + "resources.txt";

  static {
    // Loading I2P's Router class otherwise switches the whole JVM to GMT, so that FrostWire reads
    // and shows local times as UTC. This is I2P's switch for programs that embed the router.
    System.setProperty("I2P_DISABLE_TIMEZONE_OVERRIDE", "true");
  }

  private final File baseDir;
  private final int requestedSamPort;
  private final int requestedI2cpPort;
  private final boolean mobile;
  private int samPort;
  private int i2cpPort;
  private Router router;

  /** The running router, for {@link #clientTunnelsReady()}, which must not wait for a start. */
  private volatile Router liveRouter;

  private volatile FrostWireSamBridge sam;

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
    sam = new FrostWireSamBridge(samPort, i2cp, baseDir);
    samThread = new Thread(sam, "I2P-SAM");
    samThread.setDaemon(true);
    samThread.start();
    waitForPort(samPort, samThread, STARTUP_TIMEOUT_MS);
    liveRouter = router;
    exitHook = new Thread(this::stop, "I2P-router-exit");
    Runtime.getRuntime().addShutdownHook(exitHook);
  }

  /** Supplies readiness to the engine while this runner is selected. */
  @Override
  public boolean getAsBoolean() {
    return clientTunnelsReady();
  }

  /** Router state directory, including the DHT contacts. */
  public File directory() {
    return baseDir;
  }

  /** Current borrowed streaming session, or null while SAM is between destinations. */
  public net.i2p.client.I2PSession torrentSession() {
    FrostWireSamBridge bridge = sam;
    return bridge == null ? null : bridge.torrentSession();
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

  /**
   * Whether the router has client tunnels up in both directions for a local client: the SAM session
   * libtorrent opened (the only client of FrostWire's router) can carry traffic. A started router
   * has none for the first tens of seconds. Never blocks, any thread.
   *
   * @return true when a client session has inbound and outbound tunnels
   */
  public boolean clientTunnelsReady() {
    Router r = liveRouter;
    if (r == null) {
      return false;
    }
    try {
      var ctx = r.getContext();
      return !ctx.clientManager().listClients().isEmpty()
          && ctx.tunnelManager().getInboundClientTunnelCount() > 0
          && ctx.tunnelManager().getOutboundClientTunnelCount() > 0;
    } catch (RuntimeException notReady) {
      return false; // starting or stopping
    }
  }

  @Override
  public synchronized void stop() {
    liveRouter = null;
    if (exitHook != null) {
      try {
        Runtime.getRuntime().removeShutdownHook(exitHook);
      } catch (IllegalStateException alreadyExiting) {
        // the JVM is exiting and this is the hook itself
      }
      exitHook = null;
    }
    SAMBridge bridge = sam;
    Thread bridgeThread = samThread;
    sam = null;
    samThread = null;
    stopSamBridge(bridge, bridgeThread);
    if (router != null) {
      router.shutdown(Router.EXIT_HARD);
      router = null;
    }
  }

  /**
   * Stops a {@link SAMBridge} running on an externally created thread and waits up to {@link
   * #STOP_TIMEOUT_MS} for that thread to exit and release its listening socket.
   *
   * <p>{@link SAMBridge#shutdown(String[])} only interrupts its internal {@code _runner} thread,
   * which is {@code null} when the bridge is started via {@code new Thread(sam)} instead of {@code
   * SAMBridge.startup()}. Without interrupting {@code bridgeThread}, it stays blocked in {@code
   * ServerSocketChannel.accept()} and holds the SAM port open for the lifetime of the JVM.
   *
   * <p>If the calling thread is already interrupted (for example, {@link I2pRouterLifecycle}
   * cleaning up after an interrupted {@link #start()}), the interrupt status is temporarily cleared
   * while waiting for {@code bridgeThread} to close its socket and restored before returning.
   *
   * @param bridge the SAM bridge instance to shut down, or {@code null}
   * @param bridgeThread the thread executing {@code bridge.run()}, or {@code null}
   */
  static void stopSamBridge(SAMBridge bridge, Thread bridgeThread) {
    if (bridge != null) {
      try {
        bridge.shutdown(null);
      } catch (Throwable ignored) {
        // the router goes down next either way
      }
    }
    if (bridgeThread != null) {
      bridgeThread.interrupt();
      boolean interrupted = Thread.interrupted();
      long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(STOP_TIMEOUT_MS);
      try {
        while (bridgeThread.isAlive()) {
          long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
          if (remainingMs <= 0) {
            break;
          }
          try {
            bridgeThread.join(remainingMs);
          } catch (InterruptedException e) {
            interrupted = true;
          }
        }
      } finally {
        if (interrupted) {
          Thread.currentThread().interrupt();
        }
      }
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

  /**
   * Copies the current certificates and blocklists into {@code dir}, and hosts.txt when it is not
   * there yet.
   */
  static void prepareBaseDir(File dir) throws IOException {
    for (String rel : resourcePaths()) {
      File target = new File(dir, rel);
      // I2P renews certificates and blocklists with its releases, so ours replace what is there.
      // The
      // router adds hosts it learns to hosts.txt.
      if (target.isFile() && rel.equals("hosts.txt")) {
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
        Files.copy(in, target.toPath(), StandardCopyOption.REPLACE_EXISTING);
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
   * Fails when something already listens on {@code 127.0.0.1:port} (or the port cannot be bound),
   * while allowing leftover {@code TIME_WAIT} sockets from a recently stopped router or SAM bridge.
   *
   * <p>The bind check uses {@code SO_REUSEADDR=true} (matching {@link SAMBridge}'s {@code
   * ServerSocketChannel}) so {@code TIME_WAIT} tuples do not trigger a false conflict, then follows
   * with a loopback connect check so wildcard ({@code 0.0.0.0}) or Windows reusable listeners are
   * still detected and rejected.
   *
   * @param port the TCP port to probe
   * @param what what the port is for, for the error message
   * @throws IOException if the port is actively in use or cannot be bound
   */
  static void requireFreePort(int port, String what) throws IOException {
    try (java.net.ServerSocket probe = new java.net.ServerSocket()) {
      probe.setReuseAddress(true);
      probe.bind(new InetSocketAddress("127.0.0.1", port));
    } catch (IOException e) {
      throw new IOException(
          "The " + what + " port " + port + " is already in use by another program", e);
    }
    // bind() with SO_REUSEADDR=true succeeds when another program listens on 0.0.0.0:port (Unix)
    // or on the same port (Windows); a loopback connect catches any active listener while an
    // unbound port (even with TIME_WAIT sockets) fails with ConnectException (Unix/macOS/Android)
    // or SocketTimeoutException within 200 ms (Windows, which retries SYN for ~1-2 s before RST).
    boolean listening = false;
    try (Socket probe = new Socket()) {
      probe.connect(new InetSocketAddress("127.0.0.1", port), PORT_PROBE_CONNECT_TIMEOUT_MS);
      listening = true;
    } catch (IOException expectedWhenFree) {
      // Expected ConnectException (or SocketTimeoutException on Windows) when nothing listens.
    }
    if (listening) {
      throw new IOException(
          "The " + what + " port " + port + " is already in use by another program");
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

  /**
   * Waits until the SAM bridge started on {@code bridgeThread} accepts loopback connections on
   * {@code port}, failing fast if {@code bridgeThread} exits before the port opens.
   *
   * @param port the loopback TCP port the SAM bridge is expected to listen on
   * @param bridgeThread the thread running {@link SAMBridge#run()}
   * @param timeoutMs maximum time to wait in milliseconds
   * @throws IOException if the bridge exits, times out, or the wait is interrupted
   */
  static void waitForPort(int port, Thread bridgeThread, long timeoutMs) throws IOException {
    long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
    while (true) {
      if (!bridgeThread.isAlive()) {
        throw new IOException("The I2P SAM bridge stopped before opening port " + port);
      }
      try (Socket s = new Socket()) {
        s.connect(new InetSocketAddress("127.0.0.1", port), 500);
        if (!bridgeThread.isAlive()) {
          throw new IOException("The I2P SAM bridge stopped before opening port " + port);
        }
        return;
      } catch (IOException e) {
        if (!bridgeThread.isAlive()) {
          throw new IOException("The I2P SAM bridge stopped before opening port " + port, e);
        }
        if (System.nanoTime() >= deadline) {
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
