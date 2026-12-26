/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Storage boundary for the local distributed-search torrent index.
 *
 * <p>Desktop uses a SQLite + FTS5 implementation. Headless relayd may use an in-memory
 * implementation or no-op implementation depending on role.
 */
public interface LocalIndex {
  /**
   * Inserts the torrent, or replaces the stored one with the same info hash.
   *
   * <p>Use a complete torrent here. Writing a summary from {@link #search} or {@link #listAll}
   * would replace the stored file list with an empty one.
   *
   * @param torrent the torrent to store
   */
  void upsert(LocalSharedTorrent torrent);

  /**
   * Removes the torrent with the given info hash; does nothing when it is not stored.
   *
   * @param infoHashHex info hash in hex
   */
  void delete(String infoHashHex);

  /**
   * Looks up one torrent, including its full stored {@link LocalSharedTorrent#filesJson()} list.
   *
   * @param infoHashHex info hash in hex
   * @return the stored torrent, or empty when none has that hash
   */
  Optional<LocalSharedTorrent> get(String infoHashHex);

  /**
   * Looks up one torrent without keeping its file list, which can be many megabytes. Use it to hold
   * several torrents at once. The default drops the list after {@link #get} loaded it; an
   * implementation backed by a database should not read the list at all.
   *
   * @param infoHashHex info hash in hex
   * @return a summary with {@link LocalSharedTorrent#filesJson()} set to {@code "[]"}, or empty
   *     when none has that hash
   */
  default Optional<LocalSharedTorrent> getSummary(String infoHashHex) {
    return get(infoHashHex).map(t -> t.toBuilder().filesJson("[]").build());
  }

  /**
   * Returns true when a torrent with the given info hash is stored. An implementation backed by a
   * database should answer without reading the torrent's file list.
   *
   * @param infoHashHex info hash in hex
   */
  default boolean contains(String infoHashHex) {
    return get(infoHashHex).isPresent();
  }

  /**
   * Searches the index by torrent name and by the file paths inside torrents.
   *
   * <p>Results are summaries with {@link LocalSharedTorrent#filesJson()} set to {@code "[]"}.
   * File-path hits retain {@link LocalSharedTorrent#matchedFile()}. Use {@link #get} for the full
   * file list.
   *
   * @param query free text typed by the user
   * @param limit maximum number of results
   * @return the matches, best first; possibly empty
   */
  List<LocalSharedTorrent> search(String query, int limit);

  /**
   * Records that the torrent's announcement was published to the DHT.
   *
   * @param infoHashHex info hash in hex
   * @param timestamp publication time, in Unix seconds
   */
  void markPublished(String infoHashHex, long timestamp);

  /**
   * Returns the info hashes whose announcement is due: never published, or last published more than
   * {@code thresholdSec} before {@code nowSec}.
   *
   * @param nowSec current time in Unix seconds
   * @param thresholdSec maximum age of an announcement in seconds
   * @return hex info hashes; possibly empty
   */
  List<String> needsRepublish(long nowSec, long thresholdSec);

  /**
   * Sets the time at which the torrent was last seen locally, which orders {@link #listAll()}.
   *
   * @param infoHashHex info hash in hex
   * @param ts time in Unix seconds
   */
  void updateLastSeen(String infoHashHex, long ts);

  /** Returns the number of torrents in the index. */
  int size();

  /**
   * Return all torrents in the index, ordered by most recently seen first. Used by catalog browse
   * responses. The default implementation returns an empty list; production implementations should
   * override with a real query.
   *
   * @return summaries with {@link LocalSharedTorrent#filesJson()} set to {@code "[]"}. Use {@link
   *     #get} for the full file list.
   */
  default List<LocalSharedTorrent> listAll() {
    return Collections.emptyList();
  }
}
