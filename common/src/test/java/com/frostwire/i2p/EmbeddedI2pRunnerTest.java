/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TimeZone;
import java.util.stream.Collectors;
import net.i2p.router.Blocklist;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EmbeddedI2pRunnerTest {

  /**
   * Another program on the SAM port: the runner must refuse before it starts a router, not report
   * "started" because something answers on the port.
   */
  @Test
  void startRefusesAPortThatAnotherProgramHolds(@TempDir File dir) throws Exception {
    try (java.net.ServerSocket stranger =
        new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
      EmbeddedI2pRunner runner = new EmbeddedI2pRunner(dir, stranger.getLocalPort(), 0);
      try {
        java.io.IOException e =
            org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, runner::start);
        assertTrue(e.getMessage().contains("already in use"), e.getMessage());
        assertFalse(new File(dir, "hosts.txt").exists(), "nothing was set up");
      } finally {
        runner.stop();
      }
    }
  }

  @Test
  void theResourceIndexListsTheReseedCertificatesAndHostsTxt() throws Exception {
    List<String> paths = EmbeddedI2pRunner.resourcePaths();
    assertTrue(paths.contains("hosts.txt"));
    assertTrue(
        paths.stream().anyMatch(p -> p.startsWith("certificates/reseed/") && p.endsWith(".crt")),
        "without reseed certificates the first bootstrap fails with 'unknown signer'");
    assertEquals(paths.size(), paths.stream().distinct().count());
  }

  @Test
  void prepareCopiesEveryIndexedFileAndKeepsWhatIsAlreadyThere(@TempDir File dir) throws Exception {
    EmbeddedI2pRunner.prepareBaseDir(dir);
    for (String rel : EmbeddedI2pRunner.resourcePaths()) {
      File f = new File(dir, rel);
      assertTrue(f.isFile() && f.length() > 0, rel);
    }

    File hosts = new File(dir, "hosts.txt");
    Files.writeString(hosts.toPath(), "mine");
    EmbeddedI2pRunner.prepareBaseDir(dir);
    assertEquals("mine", Files.readString(hosts.toPath()), "a second start does not overwrite");
  }

  /**
   * Who signs for the reseed hosts of the I2P version we ship ({@code
   * Reseeder.DEFAULT_SSL_SEED_URL}).
   */
  @Test
  void everyReseedHostOfTheRouterHasItsSignersCertificate() throws Exception {
    List<String> paths = EmbeddedI2pRunner.resourcePaths();
    for (String signer :
        List.of(
            "idk_at_stormycloud.org",
            "damian.buho_at_proton.me",
            "freedompeer_at_skhron.eu",
            "reseedserver_at_mail.i2p",
            "admin_at_likogan.dev",
            "sahil_at_mail.i2p",
            "diyarciftci_at_protonmail.com",
            "admin_at_stormycloud.org",
            "r4sas-reseed_at_mail.i2p",
            "i2p-reseed_at_mk16.de",
            "echelon3_at_mail.i2p",
            "reseed_at_diva.exchange",
            "igor_at_novg.net",
            "creativecowpat_at_mail.i2p",
            "lazygravy_at_mail.i2p")) {
      assertTrue(
          paths.contains("certificates/reseed/" + signer + ".crt"),
          signer + ": its hosts fail with 'unknown signer'");
    }
  }

  @Test
  void prepareReplacesACertificateThatWasRenewed(@TempDir File dir) throws Exception {
    EmbeddedI2pRunner.prepareBaseDir(dir);
    File cert = new File(dir, "certificates/reseed/lazygravy_at_mail.i2p.crt");
    byte[] current = Files.readAllBytes(cert.toPath());
    Files.writeString(cert.toPath(), "the one from an older FrostWire");
    EmbeddedI2pRunner.prepareBaseDir(dir);
    assertArrayEquals(current, Files.readAllBytes(cert.toPath()));
  }

  /**
   * I2P updates its two blocklists with every release (#1745), so the bundled copies replace the
   * ones an older FrostWire left.
   */
  @Test
  void theRouterGetsItsCurrentBlocklists(@TempDir File dir) throws Exception {
    List<String> names = List.of(Blocklist.BLOCKLIST_FILE_DEFAULT, Blocklist.BLOCKLIST_TOR_FILE);
    for (String name : names) {
      Files.writeString(new File(dir, name).toPath(), "# from an older version\n");
    }
    EmbeddedI2pRunner.prepareBaseDir(dir);
    for (String name : names) {
      long entries =
          Files.readAllLines(new File(dir, name).toPath()).stream()
              .filter(line -> !line.isBlank() && !line.startsWith("#"))
              .count();
      assertTrue(entries > 50, name + " has " + entries + " entries");
    }
  }

  /** The others are for the router console's news, plugins and updates, and we ship no console. */
  @Test
  void onlyTheCertificatesAnEmbeddedRouterUsesAreBundled() throws Exception {
    assertEquals(
        Set.of("family", "reseed", "ssl"),
        EmbeddedI2pRunner.resourcePaths().stream()
            .filter(p -> p.startsWith("certificates/"))
            .map(p -> p.split("/")[1])
            .collect(Collectors.toSet()));
  }

  @Test
  void everyReseedCertificateOnDiskIsIndexed() throws Exception {
    File certs = new File("../common/src/main/resources/i2p/certificates");
    if (!certs.isDirectory()) {
      certs = new File("common/src/main/resources/i2p/certificates");
    }
    if (!certs.isDirectory()) {
      return; // run from another directory
    }
    List<String> paths = EmbeddedI2pRunner.resourcePaths();
    final File root = certs;
    try (var walk = Files.walk(root.toPath())) {
      walk.filter(Files::isRegularFile)
          .forEach(
              p -> {
                String rel =
                    "certificates/" + root.toPath().relativize(p).toString().replace('\\', '/');
                assertTrue(paths.contains(rel), rel + " is missing from resources.txt");
              });
    }
  }

  /**
   * I2P's Router class switches the JVM to GMT when it loads, unless told not to, and FrostWire
   * would then read and show every local time as UTC. Loaded apart from the other tests' classes,
   * as that happens once.
   */
  @Test
  void theRouterLeavesTheTimeZoneOfTheProcessAlone() throws Exception {
    String override = "I2P_DISABLE_TIMEZONE_OVERRIDE";
    String savedOverride = System.clearProperty(override);
    String savedProperty = System.getProperty("user.timezone");
    TimeZone saved = TimeZone.getDefault();
    List<URL> classpath = new ArrayList<>();
    for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
      classpath.add(new File(entry).toURI().toURL());
    }
    try (URLClassLoader fresh =
        new URLClassLoader(classpath.toArray(new URL[0]), ClassLoader.getPlatformClassLoader())) {
      TimeZone.setDefault(TimeZone.getTimeZone("America/Denver"));
      Class.forName(EmbeddedI2pRunner.class.getName(), true, fresh);
      Class.forName("net.i2p.router.Router", true, fresh);
      assertEquals("America/Denver", TimeZone.getDefault().getID());
    } finally {
      TimeZone.setDefault(saved);
      restore("user.timezone", savedProperty);
      restore(override, savedOverride);
    }
  }

  private static void restore(String key, String value) {
    if (value == null) {
      System.clearProperty(key);
    } else {
      System.setProperty(key, value);
    }
  }

  @Test
  void theRouterListensOnLoopbackOnlyAndNeverWithTheDefaultSharing() {
    Properties p = EmbeddedI2pRunner.routerProperties(17654);
    assertEquals("127.0.0.1", p.getProperty("i2cp.hostname"));
    assertEquals("17654", p.getProperty("i2cp.port"));
    assertFalse(Integer.parseInt(p.getProperty("router.sharePercentage")) > 50);
  }

  @Test
  void aPhoneRouterSharesLessAndLeavesPortMappingToLibtorrent() {
    Properties phone = EmbeddedI2pRunner.routerProperties(17654, true);
    Properties desktop = EmbeddedI2pRunner.routerProperties(17654, false);
    assertEquals("false", phone.getProperty("i2np.upnp.enable"));
    assertTrue(
        Integer.parseInt(phone.getProperty("router.sharePercentage"))
            < Integer.parseInt(desktop.getProperty("router.sharePercentage")));
    assertNull(desktop.getProperty("i2np.upnp.enable"), "the desktop keeps the router default");
    assertEquals(EmbeddedI2pRunner.routerProperties(17654), desktop);
  }

  @Test
  void portZeroPicksAFreeLoopbackPortAtEveryStartAndReportsIt(@TempDir File dir) throws Exception {
    EmbeddedI2pRunner runner = new EmbeddedI2pRunner(dir, 0, 0, true);
    assertEquals(0, runner.getSamPort(), "nothing is picked before the first start");
    int a = EmbeddedI2pRunner.pickFreePort();
    int b = EmbeddedI2pRunner.pickFreePort();
    assertTrue(a > 0 && a < 65536 && b > 0 && b < 65536);
    // the picked port can be bound right away: it was free
    try (java.net.ServerSocket s = new java.net.ServerSocket()) {
      s.bind(new java.net.InetSocketAddress("127.0.0.1", a));
    }
  }

  @Test
  void aFixedPortIsReportedAsIs(@TempDir File dir) {
    assertEquals(7656, new EmbeddedI2pRunner(dir, 7656, 7654).getSamPort());
  }

  /**
   * After a SAM bridge (ours or an external router's) stops while a client was connected, the OS
   * keeps the closed TCP tuple in TIME_WAIT for 30-60 s. Nothing is listening on the port, so
   * requireFreePort must accept it rather than falsely blaming another program.
   */
  @Test
  void requireFreePortAcceptsAPortInTimeWaitAndRejectsWildcardListener() throws Exception {
    int port;
    try (java.net.ServerSocket server = new java.net.ServerSocket()) {
      server.setReuseAddress(true);
      server.bind(new java.net.InetSocketAddress("127.0.0.1", 0));
      port = server.getLocalPort();
      try (java.net.Socket client = new java.net.Socket("127.0.0.1", port);
          java.net.Socket accepted = server.accept()) {
        assertTrue(client.isConnected() && accepted.isConnected());
        // Try-with-resources closes accepted (declared last) before client, so the server side
        // initiates the active close and enters TIME_WAIT on 127.0.0.1:port.
      }
    }
    // Listening socket is closed, only TIME_WAIT remains: must not be reported as in use.
    EmbeddedI2pRunner.requireFreePort(port, "SAM bridge");

    // A wildcard 0.0.0.0 listener still owns loopback connections and must be rejected.
    try (java.net.ServerSocket wildcard = new java.net.ServerSocket()) {
      wildcard.setReuseAddress(true);
      wildcard.bind(new java.net.InetSocketAddress("0.0.0.0", 0));
      int wildcardPort = wildcard.getLocalPort();
      java.io.IOException e =
          org.junit.jupiter.api.Assertions.assertThrows(
              java.io.IOException.class,
              () -> EmbeddedI2pRunner.requireFreePort(wildcardPort, "SAM bridge"));
      assertTrue(e.getMessage().contains("already in use"), e.getMessage());
    }
  }

  /**
   * Regression test: {@link net.i2p.sam.SAMBridge#shutdown(String[])} does not interrupt an
   * externally created thread (its internal {@code _runner} field is null). {@link
   * EmbeddedI2pRunner#stopSamBridge} must interrupt and join the listener thread so the SAM port is
   * released immediately and can be bound again in the same JVM — even when called from an already
   * interrupted thread during failed-start cleanup.
   */
  @Test
  void stopSamBridgeClosesListenerSocketAndReleasesPort(@TempDir File dir) throws Exception {
    String[] i2pDirKeys = {
      "i2p.dir.base",
      "i2p.dir.config",
      "i2p.dir.router",
      "i2p.dir.pid",
      "i2p.dir.log",
      "i2p.dir.app"
    };
    java.util.Map<String, String> previousDirs = new java.util.HashMap<>();
    String absDir = dir.getAbsolutePath();
    for (String key : i2pDirKeys) {
      previousDirs.put(key, System.getProperty(key));
      System.setProperty(key, absDir);
    }
    int port = EmbeddedI2pRunner.pickFreePort();
    Properties i2cp = new Properties();
    i2cp.setProperty("i2cp.tcp.host", "127.0.0.1");
    i2cp.setProperty("i2cp.tcp.port", Integer.toString(EmbeddedI2pRunner.pickFreePort()));
    net.i2p.sam.SAMBridge bridge = null;
    Thread bridgeThread = null;
    try {
      bridge =
          new net.i2p.sam.SAMBridge(
              "127.0.0.1", port, false, i2cp, new File(dir, "sam.keys").getPath(), dir);
      bridgeThread = new Thread(bridge, "I2P-SAM-test");
      bridgeThread.setDaemon(true);
      bridgeThread.start();
      // Wait for SAMBridge.run() to reach RUNNING and answer a SAM HELLO, proving it is blocked
      // inside accept() rather than merely bound in the constructor.
      long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
      while (bridge.getState() != net.i2p.app.ClientAppState.RUNNING) {
        assertTrue(System.nanoTime() < deadline, "SAMBridge did not reach RUNNING");
        Thread.sleep(10);
      }
      try (java.net.Socket s = new java.net.Socket("127.0.0.1", port)) {
        s.setSoTimeout(5_000);
        var w = new java.io.PrintWriter(s.getOutputStream(), true);
        var r = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream()));
        w.println("HELLO VERSION MIN=3.0 MAX=3.3");
        String reply = r.readLine();
        assertTrue(
            reply != null && reply.startsWith("HELLO REPLY RESULT=OK"), () -> "SAM: " + reply);
      }

      // Simulate cleanup on an already-interrupted caller thread (e.g. interrupted waitForPort).
      Thread.currentThread().interrupt();
      try {
        EmbeddedI2pRunner.stopSamBridge(bridge, bridgeThread);
        assertTrue(Thread.interrupted(), "caller interrupt status must be preserved");
      } finally {
        Thread.interrupted(); // clear so test teardown is never poisoned
      }
      assertFalse(bridgeThread.isAlive(), "SAM bridge listener thread must exit on stop");
      EmbeddedI2pRunner.requireFreePort(port, "SAM bridge");
    } finally {
      EmbeddedI2pRunner.stopSamBridge(bridge, bridgeThread);
      for (java.util.Map.Entry<String, String> entry : previousDirs.entrySet()) {
        if (entry.getValue() == null) {
          System.clearProperty(entry.getKey());
        } else {
          System.setProperty(entry.getKey(), entry.getValue());
        }
      }
    }
  }

  /**
   * If the SAM bridge thread exits immediately (for example after a bind race), {@link
   * EmbeddedI2pRunner#waitForPort} must fail fast instead of waiting out the full startup timeout
   * or accepting a connection to an unrelated process on that port.
   */
  @Test
  void waitForPortFailsFastWhenBridgeThreadHasExitedEvenIfStrangerHoldsPort() throws Exception {
    try (java.net.ServerSocket stranger =
        new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
      Thread deadBridge = new Thread(() -> {}, "I2P-SAM-dead");
      deadBridge.start();
      deadBridge.join(5_000);
      assertFalse(deadBridge.isAlive());

      long start = System.nanoTime();
      java.io.IOException e =
          org.junit.jupiter.api.Assertions.assertThrows(
              java.io.IOException.class,
              () -> EmbeddedI2pRunner.waitForPort(stranger.getLocalPort(), deadBridge, 30_000));
      long elapsedMs =
          java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
      assertTrue(e.getMessage().contains("stopped before opening port"), e.getMessage());
      assertTrue(elapsedMs < 2_000, "must fail fast, took " + elapsedMs + " ms");
    }
  }

  /**
   * The SAM bridge is a jar we build ourselves, so no dependency update brings it along with the
   * router: it stayed at 2.7.0 while the router went to 2.14.1.
   */
  @Test
  void theSamBridgeIsFromTheSameI2pReleaseAsTheRouter() throws Exception {
    java.net.URI jar =
        net.i2p.sam.SAMBridge.class.getProtectionDomain().getCodeSource().getLocation().toURI();
    try (java.util.jar.JarFile sam = new java.util.jar.JarFile(new File(jar))) {
      assertEquals(
          net.i2p.CoreVersion.VERSION + "-0",
          sam.getManifest()
              .getMainAttributes()
              .getValue(java.util.jar.Attributes.Name.IMPLEMENTATION_VERSION),
          "build sam.jar from the router's release: docs/I2P_EMBEDDED_ROUTER_LICENSING.md");
      for (java.util.jar.JarEntry entry : java.util.Collections.list(sam.entries())) {
        if (entry.getName().endsWith(".class")) {
          byte[] code = sam.getInputStream(entry).readAllBytes();
          assertEquals(
              52,
              (code[6] & 0xff) << 8 | code[7] & 0xff,
              entry.getName() + " is not Java 8: it can call methods Android 8 does not have");
        }
      }
    }
  }
}
