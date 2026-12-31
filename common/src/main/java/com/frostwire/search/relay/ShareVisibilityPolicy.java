/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import java.util.Set;
import java.util.function.Supplier;

/**
 * Decides whether a local-index row may appear in Local search results and in answers to remote
 * distributed-search queries.
 *
 * <p>Default product policy: only torrents the user is still actively transferring (in session with
 * metadata / in the swarm). Historical index rows are hidden unless the user enables "include
 * inactive".
 */
@FunctionalInterface
public interface ShareVisibilityPolicy {

  /** Always include (used when "include inactive shares" is on). */
  ShareVisibilityPolicy INCLUDE_ALL = infoHashHex -> true;

  /**
   * One announcement only. Live policies supply lowercase v1 keys and recheck the same transfers.
   * Plain predicates have no key set and are evaluated as each page arrives.
   */
  record Catalog(Set<String> hashes, ShareVisibilityPolicy recheck) {
    boolean contains(String hash) {
      return hashes == null
          ? ShareVisibility.isPubliclyShared(hash, recheck)
          : hashes.contains(hash);
    }
  }

  /**
   * Finds what may be announced now, for one announcement. A policy that has to search a list for
   * each hash overrides this to build the set in one pass (see {@link #catalog}).
   */
  default Catalog publiclySharedHashes() {
    return new Catalog(null, this);
  }

  /**
   * Returns {@code policy} with a scan that finds all the shared hashes in one pass.
   *
   * @param policy answers for a single hash
   * @param scan runs once for each announcement
   */
  static ShareVisibilityPolicy catalog(ShareVisibilityPolicy policy, Supplier<Catalog> scan) {
    return new ShareVisibilityPolicy() {
      @Override
      public boolean isVisible(String hash) {
        return policy.isVisible(hash);
      }

      @Override
      public Catalog publiclySharedHashes() {
        return scan.get();
      }
    };
  }

  /**
   * Tells whether a torrent may be shown in local search results and returned to remote searchers.
   *
   * @param infoHashHex 40-char hex info-hash (any case)
   * @return true if this torrent may be returned from local/distributed search
   */
  boolean isVisible(String infoHashHex);
}
