/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import com.frostwire.util.Logger;
import com.frostwire.util.WholeFiles;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The I2P only torrents that were running (downloading, seeding or queued) when the I2P router
 * became unusable and that the engine paused for that reason: they, and only they, are resumed when
 * the router is usable again. A torrent the user paused, or one that was already paused, is never
 * in here. Kept in a small text file next to the resume data (one canonical hash per line), so a
 * restart while I2P is down still knows which torrents to bring back.
 *
 * <p>Memory operations are cheap and thread-safe; {@link #load()} and {@link #flushIfDirty()} touch
 * the file and belong on a background thread.
 */
public final class I2pHoldStore {

  private static final Logger LOG = Logger.getLogger(I2pHoldStore.class);

  private final File file;
  private final Set<String> held = ConcurrentHashMap.newKeySet();
  private final AtomicBoolean dirty = new AtomicBoolean(false);
  private final Object ioLock = new Object();

  /**
   * Creates an empty store bound to {@code file}; nothing is read until {@link #load()}.
   *
   * @param file the file to read and write
   */
  public I2pHoldStore(File file) {
    if (file == null) {
      throw new IllegalArgumentException("file");
    }
    this.file = file;
  }

  /** Reads the file, if there is one; unreadable files and bad lines are skipped, never thrown. */
  public void load() {
    synchronized (ioLock) {
      held.clear();
      dirty.set(false);
      if (!file.isFile() || file.length() > TorrentNetworkPolicyStore.MAX_FILE_BYTES) {
        return;
      }
      try {
        for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
          String key = TorrentNetworkPolicyStore.normalizeKey(line);
          if (key != null && held.size() < TorrentNetworkPolicyStore.MAX_ENTRIES) {
            held.add(key);
          }
        }
      } catch (IOException | SecurityException e) {
        LOG.warn("I2pHoldStore: cannot read " + file + ": " + e);
      }
    }
  }

  /**
   * Remembers that the engine paused this torrent because I2P is not usable.
   *
   * @param canonicalHash the torrent's canonical hash (v1, else v2, hex)
   * @return true when it was not held before; false for an invalid hash or one already held
   */
  public boolean add(String canonicalHash) {
    String key = TorrentNetworkPolicyStore.normalizeKey(canonicalHash);
    if (key == null || held.size() >= TorrentNetworkPolicyStore.MAX_ENTRIES || !held.add(key)) {
      return false;
    }
    dirty.set(true);
    return true;
  }

  /**
   * Forgets the torrent: it was resumed, the user took it over, or it is gone.
   *
   * @return true when it was held
   */
  public boolean remove(String canonicalHash) {
    String key = TorrentNetworkPolicyStore.normalizeKey(canonicalHash);
    if (key == null || !held.remove(key)) {
      return false;
    }
    dirty.set(true);
    return true;
  }

  /** Whether the engine paused this torrent because I2P is not usable. Memory only. */
  public boolean contains(String canonicalHash) {
    String key = TorrentNetworkPolicyStore.normalizeKey(canonicalHash);
    return key != null && held.contains(key);
  }

  /** How many torrents are held. */
  public int size() {
    return held.size();
  }

  /**
   * Writes the file when something changed since the last load or flush (temporary file, then
   * renamed over the old one).
   *
   * @return true when the file is up to date, false when the write failed (retried by the next
   *     flush)
   */
  public boolean flushIfDirty() {
    synchronized (ioLock) {
      if (!dirty.getAndSet(false)) {
        return true;
      }
      StringBuilder text = new StringBuilder();
      for (String key : new TreeSet<>(held)) {
        text.append(key).append('\n');
      }
      File tmp = new File(file.getPath() + ".tmp");
      try {
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
          throw new IOException("cannot create " + parent);
        }
        try (FileOutputStream out = new FileOutputStream(tmp)) {
          out.write(text.toString().getBytes(StandardCharsets.UTF_8));
          out.getFD().sync();
        }
        WholeFiles.replace(tmp.toPath(), file.toPath());
        return true;
      } catch (IOException | SecurityException e) {
        dirty.set(true);
        LOG.warn("I2pHoldStore: cannot write " + file + ": " + e);
        if (!tmp.delete() && tmp.exists()) {
          LOG.warn("I2pHoldStore: cannot delete " + tmp);
        }
        return false;
      }
    }
  }
}
