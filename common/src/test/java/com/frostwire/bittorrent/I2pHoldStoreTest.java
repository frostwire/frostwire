/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The torrents paused because I2P went away are remembered across restarts. */
class I2pHoldStoreTest {

  private static final String V1 = "0123456789abcdef0123456789abcdef01234567";
  private static final String V2 = "ab".repeat(32);

  @TempDir Path dir;

  @Test
  void heldTorrentsSurviveARestart() {
    File f = dir.resolve("i2p-holds.txt").toFile();
    I2pHoldStore store = new I2pHoldStore(f);
    store.load();
    assertTrue(store.add(V1.toUpperCase()));
    assertTrue(store.add(V2));
    assertFalse(store.add(V1), "already held");
    assertTrue(store.flushIfDirty());

    I2pHoldStore again = new I2pHoldStore(f);
    again.load();
    assertTrue(again.contains(V1));
    assertTrue(again.contains(V2));
    assertEquals(2, again.size());
  }

  @Test
  void aReleasedTorrentIsForgottenOnDiskToo() {
    File f = dir.resolve("i2p-holds.txt").toFile();
    I2pHoldStore store = new I2pHoldStore(f);
    store.load();
    store.add(V1);
    store.flushIfDirty();
    assertTrue(store.remove(V1));
    assertFalse(store.remove(V1));
    store.flushIfDirty();

    I2pHoldStore again = new I2pHoldStore(f);
    again.load();
    assertFalse(again.contains(V1));
  }

  @Test
  void invalidHashesAreRefusedAndBadLinesSkipped() throws Exception {
    File f = dir.resolve("i2p-holds.txt").toFile();
    Files.write(
        f.toPath(), ("# comment\nnot-a-hash\n\n" + V1 + "\n").getBytes(StandardCharsets.UTF_8));
    I2pHoldStore store = new I2pHoldStore(f);
    store.load();
    assertEquals(1, store.size());
    assertFalse(store.add("xyz"));
    assertFalse(store.add(null));
    assertFalse(store.contains(null));
  }

  @Test
  void aMissingFileIsAnEmptyStoreAndNothingIsWrittenUntilSomethingChanges() {
    File f = dir.resolve("sub/i2p-holds.txt").toFile();
    I2pHoldStore store = new I2pHoldStore(f);
    store.load();
    assertEquals(0, store.size());
    assertTrue(store.flushIfDirty());
    assertFalse(f.exists(), "nothing to write");
    store.add(V1);
    assertTrue(store.flushIfDirty());
    assertTrue(f.isFile(), "its folder is created");
  }
}
