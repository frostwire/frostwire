/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.bittorrent.BTEngine;

/**
 * Tiny installer that wires {@link SharedTorrentIndexer} into a {@link BTEngine} without disturbing
 * any existing listener.
 */
public final class SharedTorrentIndexerInstaller {
  private SharedTorrentIndexerInstaller() {}

  /** Install with placeholder identity (for tests or headless nodes). */
  public static SharedTorrentIndexer install(BTEngine engine, LocalIndex index) {
    SharedTorrentIndexer indexer = new SharedTorrentIndexer(index);
    BTEngineListenerChain.install(engine, indexer);
    return indexer;
  }

  /** Install with a real node identity. */
  public static SharedTorrentIndexer install(
      BTEngine engine, LocalIndex index, IdentityKeys identity) {
    return install(engine, index, identity, null);
  }

  /**
   * Creates an indexer with a real node identity and chains it into the engine's listeners, keeping
   * any listener already installed.
   *
   * @param engine BitTorrent engine whose downloads are indexed
   * @param index index that receives the torrents
   * @param identity node identity recorded as publisher of the indexed torrents
   * @param indexChangedListener run after the index changes; null for none
   * @return the installed indexer
   */
  public static SharedTorrentIndexer install(
      BTEngine engine, LocalIndex index, IdentityKeys identity, Runnable indexChangedListener) {
    SharedTorrentIndexer indexer = new SharedTorrentIndexer(index, identity, indexChangedListener);
    BTEngineListenerChain.install(engine, indexer);
    return indexer;
  }
}
