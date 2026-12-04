/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.bittorrent.DefaultTrackers;
import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.FileSearchResult;
import com.frostwire.search.ISearchPerformer;
import com.frostwire.search.SearchError;
import com.frostwire.search.SearchListener;
import com.frostwire.search.SearchResult;
import com.frostwire.util.Logger;
import com.frostwire.util.UrlUtils;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Search performer that reads from the local {@link LocalIndex} and surfaces matching rows as
 * FrostWire search results.
 *
 * <p><b>Purpose:</b> Local search is a <em>self-test / diagnostic</em> of the same shared-torrent
 * index that {@link RelaySearchService} uses to answer inbound distributed searches over IceBridge.
 * Enabling it in the search UI does <strong>not</strong> query peers — it only proves that this
 * node would return these hits to a remote requester. Production discovery of other nodes' shares
 * is {@link DistributedSearchPerformer} via IceBridge.
 *
 * <p>It queries the {@code shared_torrents} table populated by {@link SharedTorrentIndexer} and
 * returns each row as a magnet-bearing {@link CompositeFileSearchResult}. It performs no network
 * I/O and reports itself as a non-crawler performer so {@code SearchManager} routes it to the
 * single-page executor.
 *
 * <p><b>Karma weighting (optional):</b> if a {@link PeerKarmaCache} is supplied at construction,
 * results are sorted by the publisher's received karma ({@link
 * PeerKarmaCache#receivedKarma(byte[])}, descending). Ties keep the index's natural order (FTS5
 * rank). Lookups never wait; an unknown publisher's chain is fetched in the background. Pass {@code
 * null} for the karma cache to preserve the original FTS5-only ordering.
 *
 * <p>Source label: {@link #SOURCE_NAME}.
 */
public final class LocalSharedTorrentSearchPerformer implements ISearchPerformer {

  /** Source label ({@code "Local"}) put on the results. */
  public static final String SOURCE_NAME = "Local";

  /** Maximum number of rows returned when no limit is given. */
  public static final int DEFAULT_RESULT_LIMIT = 50;

  private static final Logger LOG = Logger.getLogger(LocalSharedTorrentSearchPerformer.class);

  private final long token;
  private final String keywords;
  private final LocalIndex index;
  private final PeerKarmaCache karmaCache;
  private final ShareVisibilityPolicy visibility;
  private final int limit;

  private boolean stopped;
  private SearchListener listener;

  /**
   * Creates a performer with the default limit, index ordering and no visibility filter.
   *
   * @param token search token echoed to the listener; must be non-negative
   * @param keywords query text; must not be null
   * @param index local catalog to query; must not be null
   * @throws IllegalArgumentException if an argument is null or the token is negative
   */
  public LocalSharedTorrentSearchPerformer(long token, String keywords, LocalIndex index) {
    this(token, keywords, index, null, null, DEFAULT_RESULT_LIMIT);
  }

  /**
   * Creates a performer with a custom result limit.
   *
   * @param token search token echoed to the listener; must be non-negative
   * @param keywords query text; must not be null
   * @param index local catalog to query; must not be null
   * @param limit maximum number of rows returned; must be positive
   * @throws IllegalArgumentException if an argument is invalid
   */
  public LocalSharedTorrentSearchPerformer(
      long token, String keywords, LocalIndex index, int limit) {
    this(token, keywords, index, null, null, limit);
  }

  /**
   * Creates a performer that sorts results by the publisher's received karma.
   *
   * @param token search token echoed to the listener; must be non-negative
   * @param keywords query text; must not be null
   * @param index local catalog to query; must not be null
   * @param karmaCache supplies publisher karma for sorting; null keeps the index order
   * @throws IllegalArgumentException if an argument is invalid
   */
  public LocalSharedTorrentSearchPerformer(
      long token, String keywords, LocalIndex index, PeerKarmaCache karmaCache) {
    this(token, keywords, index, karmaCache, null, DEFAULT_RESULT_LIMIT);
  }

  /**
   * Creates a performer with karma sorting and a custom result limit.
   *
   * @param token search token echoed to the listener; must be non-negative
   * @param keywords query text; must not be null
   * @param index local catalog to query; must not be null
   * @param karmaCache supplies publisher karma for sorting; null keeps the index order
   * @param limit maximum number of rows returned; must be positive
   * @throws IllegalArgumentException if an argument is invalid
   */
  public LocalSharedTorrentSearchPerformer(
      long token, String keywords, LocalIndex index, PeerKarmaCache karmaCache, int limit) {
    this(token, keywords, index, karmaCache, null, limit);
  }

  /**
   * Creates a performer with every option.
   *
   * @param token search token echoed to the listener; must be non-negative
   * @param keywords query text; must not be null
   * @param index local catalog to query; must not be null
   * @param karmaCache supplies publisher karma for sorting; null keeps the index order
   * @param visibility policy deciding which rows may be shown; null shows every row
   * @param limit maximum number of rows returned; must be positive
   * @throws IllegalArgumentException if an argument is invalid
   */
  public LocalSharedTorrentSearchPerformer(
      long token,
      String keywords,
      LocalIndex index,
      PeerKarmaCache karmaCache,
      ShareVisibilityPolicy visibility,
      int limit) {
    if (token < 0) {
      throw new IllegalArgumentException("token must be >= 0");
    }
    if (keywords == null) {
      throw new IllegalArgumentException("keywords is null");
    }
    if (index == null) {
      throw new IllegalArgumentException("index is null");
    }
    if (limit <= 0) {
      throw new IllegalArgumentException("limit must be > 0");
    }
    this.token = token;
    this.keywords = keywords;
    this.index = index;
    this.karmaCache = karmaCache;
    this.visibility = visibility;
    this.limit = limit;
  }

  @Override
  public long getToken() {
    return token;
  }

  /** Returns the query text this performer was created with. */
  public String getKeywords() {
    return keywords;
  }

  @Override
  public void perform() {
    SearchListener l;
    List<FileSearchResult> results = Collections.emptyList();
    try {
      l = listener;
      if (stopped || l == null) {
        return;
      }
      results = queryIndex();
      if (stopped) {
        return;
      }
      List<SearchResult> widened = new ArrayList<>(results.size());
      widened.addAll(results);
      l.onResults(token, widened);
    } catch (Throwable t) {
      LOG.warn("LocalSharedTorrentSearchPerformer failed for token " + token, t);
      if (listener != null && !stopped) {
        listener.onError(token, new SearchError(-1, t.getMessage()));
      }
    }
  }

  @Override
  public void crawl(com.frostwire.search.CrawlableSearchResult sr) {
    // Local results already carry their file metadata; nothing to crawl.
  }

  @Override
  public void stop() {
    stopped = true;
    try {
      if (listener != null) {
        listener.onStopped(token);
      }
    } catch (Throwable t) {
      LOG.warn("Error stopping local search: " + t.getMessage());
    }
  }

  @Override
  public boolean isStopped() {
    return stopped;
  }

  @Override
  public SearchListener getListener() {
    return listener;
  }

  @Override
  public void setListener(SearchListener listener) {
    this.listener = listener;
  }

  @Override
  public boolean isDDOSProtectionActive() {
    return false;
  }

  @Override
  public boolean isCrawler() {
    return false;
  }

  private List<FileSearchResult> queryIndex() {
    // Over-fetch slightly so active-only filtering still fills the limit.
    int fetch =
        visibility == null || visibility == ShareVisibilityPolicy.INCLUDE_ALL
            ? limit
            : Math.min(limit * 4, Math.max(limit, 200));
    List<LocalSharedTorrent> rows =
        ShareVisibility.filter(index.search(keywords, fetch), visibility);
    if (rows.size() > limit) {
      rows = rows.subList(0, limit);
    }
    if (karmaCache == null) {
      List<FileSearchResult> out = new ArrayList<>(rows.size());
      for (LocalSharedTorrent row : rows) {
        out.add(toResult(row));
      }
      return out;
    }
    // Sorted by the publisher's received karma (frostwire/frostwire#1417), read once per row.
    // Stable: ties keep FTS5 rank order.
    Map<LocalSharedTorrent, Double> karma = new IdentityHashMap<>();
    for (LocalSharedTorrent row : rows) {
      karma.put(row, karmaFor(row));
    }
    List<LocalSharedTorrent> sorted = new ArrayList<>(rows);
    sorted.sort((a, b) -> Double.compare(karma.get(b), karma.get(a)));
    List<FileSearchResult> out = new ArrayList<>(sorted.size());
    for (LocalSharedTorrent row : sorted) {
      out.add(toResult(row));
    }
    return out;
  }

  private double karmaFor(LocalSharedTorrent t) {
    try {
      byte[] pub = t.publisherEd25519Pub();
      if (pub == null || pub.length != 32) {
        return 0;
      }
      return karmaCache.receivedKarma(pub);
    } catch (Throwable ignored) {
      return 0;
    }
  }

  static CompositeFileSearchResult toResult(LocalSharedTorrent t) {
    return toResult(t, SOURCE_NAME);
  }

  static CompositeFileSearchResult toResult(LocalSharedTorrent t, String source) {
    String name = t.name();
    String infoHashHex = t.infoHashHex();
    long size = t.sizeBytes();
    String magnet =
        UrlUtils.buildMagnetUrl(infoHashHex, name, DefaultTrackers.MAGNET_URL_PARAMETERS);
    String detailsUrl = magnet;
    String matched = t.matchedFile();
    if (matched != null && (matched.isEmpty() || matched.length() > 4096)) {
      matched = null;
    }
    String filename = matched != null ? matched : name + ".torrent";
    return CompositeFileSearchResult.builder()
        .displayName(name)
        .filename(filename)
        .size(size)
        .detailsUrl(detailsUrl)
        .source(source)
        .creationTime(t.addedAt() * 1000L)
        .preliminary(false)
        .torrent(magnet, infoHashHex, 0, magnet)
        .build();
  }
}
