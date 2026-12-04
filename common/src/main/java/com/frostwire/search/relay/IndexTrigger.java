/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

/**
 * Reason why a {@link SharedTorrentIndexer} pass ran. Used in logs and (eventually) in the
 * distributed-search event bus to label {@code LOCAL_INDEX_UPDATED} events.
 */
public enum IndexTrigger {
  /**
   * A download was added to the engine ({@code downloadAdded}), or an already-restored download was
   * handed to {@code indexExisting}.
   */
  ADDED,
  /**
   * The engine reported progress on a download ({@code downloadUpdate}), for example because its
   * metadata arrived.
   */
  UPDATE,
  /**
   * Label used in the indexer's log lines when a torrent has been indexed, as opposed to the event
   * that queued it.
   */
  CREATED
}
