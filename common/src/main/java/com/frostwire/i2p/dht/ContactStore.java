/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p.dht;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Worker-only, one snapshot per router directory. Only compact contacts survive a restart. */
final class ContactStore {
  private final Path file;

  ContactStore(Path routerDirectory) {
    file = routerDirectory.resolve("frostwire-i2p.dht");
  }

  boolean exists() {
    return Files.isRegularFile(file);
  }

  void load(DhtNode node) throws IOException {
    if (!Files.isRegularFile(file)) return;
    long size = Files.size(file);
    if (size > DhtNode.MAX_CONTACTS * Contact.SIZE || size % Contact.SIZE != 0) return;
    byte[] data = new byte[(int) size];
    try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
      in.readFully(data);
      if (in.read() == -1) node.restore(data);
    }
  }

  void save(DhtNode node) throws IOException {
    Files.createDirectories(file.getParent());
    Path tmp = Files.createTempFile(file.getParent(), "i2p-dht-", ".tmp");
    try {
      Files.write(tmp, node.snapshot());
      Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(tmp);
    }
  }
}
