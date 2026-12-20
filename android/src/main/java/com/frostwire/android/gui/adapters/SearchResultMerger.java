/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.adapters;

import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.SearchResult;
import com.frostwire.search.torrent.TorrentCrawledSearchResult;
import com.frostwire.search.torrent.TorrentSearchResult;
import java.util.List;
import java.util.Locale;

/**
 * Adds search results to a list so that a torrent a distributed-search peer found is listed once,
 * as the peer's signed copy. Only that copy names the peer the finished download endorses, and
 * search engines answer before peers do, so the engine's copy was the one people tapped.
 *
 * <ul>
 *   <li>A peer's copy takes the place of an engine's copy of the same torrent already listed.
 *   <li>An engine's copy of a torrent a peer's copy is listed for is left out.
 *   <li>A second peer's copy of the same torrent is left out: the first peer keeps the credit.
 *   <li>Everything else is appended as before, engine duplicates included.
 * </ul>
 */
final class SearchResultMerger {

  private SearchResultMerger() {}

  /**
   * Appends {@code incoming} to {@code list} by the rules above. Not thread-safe: the caller holds
   * the list's lock.
   *
   * @param list the results so far; changed in place
   * @param incoming the new results, in the order they came
   */
  static void merge(List<SearchResult> list, List<? extends SearchResult> incoming) {
    for (SearchResult result : incoming) {
      String hash = torrentHash(result);
      if (hash == null) {
        list.add(result);
        continue;
      }
      boolean fromPeer = sourcePeer(result) != null;
      int engineCopy = -1;
      boolean peerCopyListed = false;
      for (int i = 0; i < list.size(); i++) {
        SearchResult listed = list.get(i);
        if (!hash.equals(torrentHash(listed))) {
          continue;
        }
        if (sourcePeer(listed) != null) {
          peerCopyListed = true;
          break;
        }
        if (engineCopy < 0) {
          engineCopy = i;
        }
      }
      if (peerCopyListed) {
        continue;
      }
      if (fromPeer && engineCopy >= 0) {
        list.set(engineCopy, result);
        list.removeIf(r -> r != result && hash.equals(torrentHash(r)) && sourcePeer(r) == null);
      } else {
        list.add(result);
      }
    }
  }

  /** The info hash of a torrent result in lowercase, or null when it is not a torrent. */
  private static String torrentHash(SearchResult result) {
    String hash = null;
    if (result instanceof TorrentSearchResult && !(result instanceof TorrentCrawledSearchResult)) {
      hash = ((TorrentSearchResult) result).getHash();
    } else if (result instanceof CompositeFileSearchResult) {
      CompositeFileSearchResult composite = (CompositeFileSearchResult) result;
      if (composite.isTorrent()) {
        hash = composite.getTorrentHash().orElse(null);
      }
    }
    return hash == null || hash.isEmpty() ? null : hash.toLowerCase(Locale.ROOT);
  }

  /** The distributed-search peer a result names, as the download reads it, or null. */
  private static byte[] sourcePeer(SearchResult result) {
    if (result instanceof TorrentSearchResult && !(result instanceof TorrentCrawledSearchResult)) {
      return ((TorrentSearchResult) result).getDistributedSourcePeerPub();
    }
    if (result instanceof CompositeFileSearchResult) {
      return ((CompositeFileSearchResult) result).getDistributedSourcePeerPub().orElse(null);
    }
    return null;
  }
}
