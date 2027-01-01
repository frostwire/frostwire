/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.jlibtorrent.Entry;
import com.frostwire.jlibtorrent.SessionManager;
import com.frostwire.util.Logger;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.LongSupplier;

/**
 * Builds an inline index manifest from public {@link LocalIndex} rows and publishes it as a BEP 46
 * mutable DHT item.
 *
 * <p>The manifest is a bencoded dictionary (§7.2 of the design doc):
 *
 * <pre>
 * {
 *   "v":   1,
 *   "pub": "raw Ed25519 public key in standard Base64 without padding",
 *   "rows": [ { "ih": "hex", "n": "name", "s": sizeBytes, "fc": fileCount } ... ],
 *   "ts":  epoch seconds
 * }
 * </pre>
 *
 * <p>Published under:
 *
 * <ul>
 *   <li>key: 32-byte raw Ed25519 public key
 *   <li>salt: {@link RelayConstants#BEP46_SALT_INDEX}
 * </ul>
 *
 * <p>BEP 44 mutable items are capped at ~1000 bytes of bencoded value. The publisher enforces
 * {@link #MAX_MANIFEST_BYTES} and includes as many rows as fit, sorted by most-recently-seen first.
 *
 * <p>Publication is serialized so only a successful submission advances the refresh time.
 */
public final class IndexAnnouncementPublisher {

  private static final Logger LOG = Logger.getLogger(IndexAnnouncementPublisher.class);

  /** BEP 44 mutable item value size limit (conservative). */
  static final int MAX_MANIFEST_BYTES = 950;

  static final int MANIFEST_VERSION = 1;
  private static final int PAGE_SIZE = 16;

  private final LocalIndex index;
  private final IdentityKeys identity;
  private final ShareVisibilityPolicy visibility;
  private final LongSupplier nowSeconds;
  private byte[] publishedRows;
  private long publishedAt;

  /**
   * Creates a publisher with no visibility policy. Public sharing is opt-in, so without a policy no
   * row is announced; use the three-argument constructor to announce anything.
   *
   * @param index local catalog the manifest is built from; must not be null
   * @param identity identity whose key and salt the item is published under; must not be null
   * @throws IllegalArgumentException if either argument is null
   */
  public IndexAnnouncementPublisher(LocalIndex index, IdentityKeys identity) {
    this(index, identity, null);
  }

  /**
   * Creates a publisher that only announces rows the policy allows to be public (public sharing is
   * opt-in).
   *
   * @param index local catalog the manifest is built from; must not be null
   * @param identity identity whose key and salt the item is published under; must not be null
   * @param visibility policy deciding which rows may be announced; null announces none
   * @throws IllegalArgumentException if the index or identity is null
   */
  public IndexAnnouncementPublisher(
      LocalIndex index, IdentityKeys identity, ShareVisibilityPolicy visibility) {
    this(index, identity, visibility, () -> Instant.now().getEpochSecond());
  }

  IndexAnnouncementPublisher(
      LocalIndex index,
      IdentityKeys identity,
      ShareVisibilityPolicy visibility,
      LongSupplier nowSeconds) {
    if (index == null) {
      throw new IllegalArgumentException("index is null");
    }
    if (identity == null) {
      throw new IllegalArgumentException("identity is null");
    }
    this.index = index;
    this.identity = identity;
    this.visibility = visibility;
    this.nowSeconds = nowSeconds;
  }

  /**
   * Publishes changed rows and refreshes the last advertisement when due. Returns the number of
   * rows submitted, or zero for a skipped tick or an empty advertisement.
   */
  public synchronized int publishIfNeeded(SessionManager session) {
    if (session == null) {
      return 0;
    }
    try {
      long now = nowSeconds.getAsLong();
      Entry manifest = buildManifest(now);
      Entry rows = manifest.dictionary().get("rows");
      // Compare only the wire rows, including their order and metadata, never the timestamp.
      byte[] encoded = rows.bencode();
      if (Arrays.equals(encoded, publishedRows)
          && now - publishedAt < RelayConstants.RELAY_REPUBLISH_INTERVAL_SEC) {
        return 0;
      }

      int count = rows.list().size();
      session.dhtPutItem(
          identity.ed25519PubRaw(),
          identity.ed25519SecretKeyNaCl(),
          manifest,
          RelayConstants.BEP46_SALT_INDEX.getBytes(StandardCharsets.US_ASCII));
      publishedRows = encoded;
      publishedAt = now;
      LOG.info("Published index manifest with " + count + " row(s)");
      return count;
    } catch (Throwable e) {
      LOG.warn("Failed to publish index manifest", e);
      return 0;
    }
  }

  Entry buildManifest(long now) {
    List<Entry> rows = new ArrayList<>();
    // An empty item clears a previous process's advertisement or withdraws the final share.
    Entry empty = buildManifestEntry(rows, now);
    if (visibility == null) return empty;
    ShareVisibilityPolicy.Catalog shared = visibility.publiclySharedHashes();
    if (shared.hashes() != null && shared.hashes().isEmpty()) return empty;

    collectRows(shared, rows, empty.bencode().length);
    // Consent or seeding state may have changed during the index reads.
    rows.removeIf(
        row ->
            !ShareVisibility.isPubliclyShared(
                row.dictionary().get("ih").string(), shared.recheck()));
    return rows.isEmpty() ? empty : buildManifestEntry(rows, now);
  }

  private void collectRows(ShareVisibilityPolicy.Catalog shared, List<Entry> rows, int bytes) {
    // A handful of seeds may be very old or absent. Seek those keys directly.
    Set<String> hashes = shared.hashes();
    String[] only =
        hashes != null && hashes.size() <= PAGE_SIZE
            ? hashes.toArray(new String[0])
            : new String[0];
    LocalIndex.RecentHash after = null;
    List<LocalIndex.RecentHash> page;
    do {
      page = index.recentHashes(after, PAGE_SIZE, only);
      for (LocalIndex.RecentHash key : page) {
        after = key;
        if (!shared.contains(key.hash())) continue;
        LocalSharedTorrent torrent = index.getSummary(key.hash()).orElse(null);
        if (torrent == null) continue;
        Entry row = buildRow(torrent);
        // A bencoded list has fixed delimiters and no length prefix.
        bytes += row.bencode().length;
        if (bytes > MAX_MANIFEST_BYTES) return;
        rows.add(row);
        if (hashes != null && rows.size() == hashes.size()) return;
      }
    } while (page.size() == PAGE_SIZE);
  }

  private static Entry buildRow(LocalSharedTorrent torrent) {
    Map<String, Object> row = new TreeMap<>();
    row.put("fc", new Entry((long) torrent.fileCount()));
    row.put("ih", new Entry(torrent.infoHashHex()));
    row.put("n", new Entry(torrent.name()));
    row.put("s", new Entry(torrent.sizeBytes()));
    return Entry.fromMap(row);
  }

  private Entry buildManifestEntry(List<Entry> rows, long now) {
    Map<String, Object> map = new TreeMap<>();
    map.put(
        "pub",
        new Entry(
            java.util.Base64.getEncoder()
                .withoutPadding()
                .encodeToString(identity.ed25519PubRaw())));
    map.put("rows", Entry.fromList(rows));
    map.put("ts", new Entry(now));
    map.put("v", new Entry((long) MANIFEST_VERSION));
    return Entry.fromMap(map);
  }
}
