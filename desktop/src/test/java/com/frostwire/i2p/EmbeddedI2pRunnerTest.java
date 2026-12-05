/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Properties;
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

  @Test
  void everyReseedCertificateOnDiskIsIndexed() throws Exception {
    File certs = new File("resources/i2p/certificates");
    if (!certs.isDirectory()) {
      return; // run from another directory
    }
    List<String> paths = EmbeddedI2pRunner.resourcePaths();
    try (var walk = Files.walk(certs.toPath())) {
      walk.filter(Files::isRegularFile)
          .forEach(
              p -> {
                String rel =
                    "certificates/" + certs.toPath().relativize(p).toString().replace('\\', '/');
                assertTrue(paths.contains(rel), rel + " is missing from resources.txt");
              });
    }
  }

  @Test
  void theRouterListensOnLoopbackOnlyAndNeverWithTheDefaultSharing() {
    Properties p = EmbeddedI2pRunner.routerProperties(17654);
    assertEquals("127.0.0.1", p.getProperty("i2cp.hostname"));
    assertEquals("17654", p.getProperty("i2cp.port"));
    assertFalse(Integer.parseInt(p.getProperty("router.sharePercentage")) > 50);
  }
}
