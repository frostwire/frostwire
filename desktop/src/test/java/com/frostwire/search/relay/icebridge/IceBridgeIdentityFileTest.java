/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.search.relay.icebridge;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.frostwire.search.relay.IdentityKeys;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The private keys of a relay started by hand could be read by other accounts on the computer. */
class IceBridgeIdentityFileTest {
  @TempDir Path home;
  private final PrintStream originalOut = System.out;
  private final ByteArrayOutputStream printed = new ByteArrayOutputStream();
  private String originalHome;
  private Path defaultFile;

  @BeforeEach
  void useATemporaryHome() {
    assumeTrue(
        home.getFileSystem().supportedFileAttributeViews().contains("posix"),
        "this file system has no such permissions");
    originalHome = System.getProperty("user.home");
    System.setProperty("user.home", home.toString());
    defaultFile = home.resolve(".frostwire").resolve("icebridge-identity.dat");
    System.setOut(new PrintStream(printed, true, StandardCharsets.UTF_8));
  }

  @AfterEach
  void restore() {
    System.setOut(originalOut);
    if (originalHome != null) {
      System.setProperty("user.home", originalHome);
    }
  }

  @Test
  void newKeysAreForTheirOwnerOnly() throws Exception {
    IceBridgeServer.keepPrivate(defaultFile, defaultFile.getParent());
    assertEquals("rw-------", permissions(defaultFile), "before any key is in it");

    IdentityKeys.save(IdentityKeys.generate(), defaultFile.toFile());

    assertEquals("rw-------", permissions(defaultFile));
    assertFalse(printed.toString(StandardCharsets.UTF_8).contains("WARNING"));
  }

  @Test
  void keysThatWereSavedEarlierBecomePrivateAndStayTheSame() throws Exception {
    byte[] publicKey = saveOpenly(defaultFile);

    IdentityKeys loaded = IceBridgeServer.loadIdentity(null);

    assertArrayEquals(publicKey, loaded.ed25519PubRaw());
    assertEquals("rw-------", permissions(defaultFile));
  }

  @Test
  void aFileInAnotherFolderIsLeftAsItIsWithAWarning() throws Exception {
    Path shared = home.resolve("shared").resolve("identity.dat");
    byte[] publicKey = saveOpenly(shared);
    Files.setPosixFilePermissions(shared.getParent(), PosixFilePermissions.fromString("rwx------"));
    IceBridgeServer.loadIdentity(shared.toFile());
    assertFalse(printed.toString(StandardCharsets.UTF_8).contains("WARNING"), "a private folder");
    Files.setPosixFilePermissions(shared.getParent(), PosixFilePermissions.fromString("rwxr-xr-x"));

    IdentityKeys loaded = IceBridgeServer.loadIdentity(shared.toFile());

    assertArrayEquals(publicKey, loaded.ed25519PubRaw());
    assertEquals("rw-r--r--", permissions(shared));
    String text = printed.toString(StandardCharsets.UTF_8);
    assertTrue(
        text.contains("WARNING") && text.contains("chmod 600 '" + shared.toRealPath() + "'"), text);
  }

  @Test
  void anEmptyFileIsMadePrivateAnywhereAndAFolderInTheWayDoesNotStopTheRelay() throws Exception {
    Path empty = Files.createFile(home.resolve("identity.dat"));
    Files.setPosixFilePermissions(empty, PosixFilePermissions.fromString("rw-r--r--"));
    IceBridgeServer.keepPrivate(empty, defaultFile.getParent());
    assertEquals("rw-------", permissions(empty));

    IceBridgeServer.keepPrivate(empty.resolve("identity.dat"), defaultFile.getParent());
  }

  @Test
  void newKeysBehindALinkAreForTheirOwnerOnly() throws Exception {
    Path elsewhere = Files.createDirectory(home.resolve("elsewhere"));
    Files.createSymbolicLink(home.resolve(".frostwire"), elsewhere);
    IceBridgeServer.keepPrivate(defaultFile, defaultFile.getParent());
    assertEquals("rw-------", permissions(elsewhere.resolve("icebridge-identity.dat")));

    Path link = home.resolve("link.dat");
    Files.createSymbolicLink(link, Path.of("elsewhere", "not there yet.dat"));
    IceBridgeServer.keepPrivate(link, defaultFile.getParent());
    IdentityKeys.save(IdentityKeys.generate(), link.toFile());
    assertEquals("rw-------", permissions(elsewhere.resolve("not there yet.dat")));
    assertTrue(Files.isSymbolicLink(link));
  }

  @Test
  void whereTheFileReallyIsDecidesWhatHappens() throws Exception {
    Path shared = home.resolve("shared").resolve("identity.dat");
    saveOpenly(shared);
    Files.createDirectory(defaultFile.getParent());
    Files.createSymbolicLink(defaultFile, shared);
    IceBridgeServer.loadIdentity(null);
    assertEquals("rw-r--r--", permissions(shared), "a file elsewhere, though linked from here");
    assertTrue(printed.toString(StandardCharsets.UTF_8).contains("WARNING"));

    Path below = defaultFile.resolveSibling("libtorrent").resolve("identity.dat");
    saveOpenly(below);
    Path roundabout = home.resolve("shared/../.frostwire/./libtorrent/identity.dat");
    IceBridgeServer.loadIdentity(roundabout.toFile());
    assertEquals("rw-------", permissions(below));
  }

  @Test
  void aFolderGivenByMistakeStaysUsable() throws Exception {
    Path folder = Files.createDirectories(defaultFile.resolveSibling("libtorrent"));
    Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwxr-xr-x"));

    IceBridgeServer.keepPrivate(folder, defaultFile.getParent());

    assertEquals("rwxr-xr-x", permissions(folder));
  }

  private static byte[] saveOpenly(Path file) throws Exception {
    IdentityKeys keys = IdentityKeys.generate();
    IdentityKeys.save(keys, file.toFile());
    Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));
    // The umask of whoever runs the tests may keep new folders private.
    Files.setPosixFilePermissions(file.getParent(), PosixFilePermissions.fromString("rwxr-xr-x"));
    return keys.ed25519PubRaw();
  }

  private static String permissions(Path file) throws IOException {
    return PosixFilePermissions.toString(Files.getPosixFilePermissions(file));
  }
}
