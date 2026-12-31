/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import static org.junit.jupiter.api.Assertions.*;

import com.frostwire.jlibtorrent.Entry;
import com.frostwire.jlibtorrent.SessionManager;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IndexAnnouncementPublisherTest {

  @Test
  void constructorRejectsNulls() throws Exception {
    IdentityKeys keys = IdentityKeys.generate();
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    assertThrows(IllegalArgumentException.class, () -> new IndexAnnouncementPublisher(null, keys));
    assertThrows(IllegalArgumentException.class, () -> new IndexAnnouncementPublisher(index, null));
  }

  @Test
  void buildManifestProducesValidBencode() throws Exception {
    IdentityKeys keys = IdentityKeys.generate();
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    IndexAnnouncementPublisher pub =
        new IndexAnnouncementPublisher(index, keys, ShareVisibilityPolicy.INCLUDE_ALL);

    index.upsert(torrent("ubuntu-24.04.iso", 5_000_000_000L, 1));
    index.upsert(torrent("debian-12.iso", 3_000_000_000L, 1));

    Entry manifest = pub.buildManifest(1234567890L);
    assertNotNull(manifest, "Manifest must not be null for non-empty rows");

    byte[] bencoded = manifest.bencode();
    assertTrue(bencoded.length > 0, "Bencoded manifest must be non-empty");
    assertTrue(
        bencoded.length <= IndexAnnouncementPublisher.MAX_MANIFEST_BYTES,
        "Manifest must fit within size limit, was " + bencoded.length);

    // Parse the bencoded manifest
    Map<String, Entry> dict = manifest.dictionary();
    assertEquals(IndexAnnouncementPublisher.MANIFEST_VERSION, (int) dict.get("v").integer());
    assertNotNull(dict.get("pub"), "Publisher key must be present");
    assertNotNull(dict.get("ts"), "Timestamp must be present");

    List<Entry> rowEntries = dict.get("rows").list();
    assertEquals(2, rowEntries.size(), "Both rows must be present");

    // Check first row
    Map<String, Entry> row0 = rowEntries.get(0).dictionary();
    assertEquals("ubuntu-24.04.iso", row0.get("n").string());
    assertEquals(5_000_000_000L, row0.get("s").integer());
    assertEquals(1, (int) row0.get("fc").integer());
    assertNotNull(row0.get("ih"), "Info hash must be present");
  }

  @Test
  void buildManifestTruncatesRowsToFitSizeLimit() throws Exception {
    IdentityKeys keys = IdentityKeys.generate();
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    IndexAnnouncementPublisher pub =
        new IndexAnnouncementPublisher(index, keys, ShareVisibilityPolicy.INCLUDE_ALL);

    // Add many rows with long names to exceed the size limit
    for (int i = 0; i < 50; i++) {
      index.upsert(
          torrent(
              "very-long-torrent-name-that-takes-space-" + i + "-extra-padding-to-fill-bytes",
              1_000_000L * i,
              1 + i));
    }

    Entry manifest = pub.buildManifest(1234567890L);
    assertNotNull(manifest, "Manifest must not be null even with truncation");

    byte[] bencoded = manifest.bencode();
    assertTrue(
        bencoded.length <= IndexAnnouncementPublisher.MAX_MANIFEST_BYTES,
        "Truncated manifest must fit within limit, was " + bencoded.length);

    List<Entry> rowEntries = manifest.dictionary().get("rows").list();
    assertTrue(
        rowEntries.size() < 50,
        "Must have fewer rows than input due to truncation, got " + rowEntries.size());
    assertTrue(rowEntries.size() > 0, "Must include at least one row");
  }

  @Test
  void publishIfNeededReturnsZeroWithNullSession() throws Exception {
    IdentityKeys keys = IdentityKeys.generate();
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    index.upsert(torrent("ubuntu", 100L, 1));
    IndexAnnouncementPublisher pub = new IndexAnnouncementPublisher(index, keys);

    assertEquals(0, pub.publishIfNeeded(null));
  }

  @Test
  void manifestRequiresCurrentExplicitPublicVisibility() throws Exception {
    IdentityKeys keys = IdentityKeys.generate();
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    LocalSharedTorrent publicRow = torrent("public", 100, 1);
    LocalSharedTorrent hiddenRow = torrent("hidden", 100, 1);
    index.upsert(publicRow);
    index.upsert(hiddenRow);
    Entry empty = new IndexAnnouncementPublisher(index, keys).buildManifest(1234567890L);
    assertTrue(empty.dictionary().get("rows").list().isEmpty());
    Set<String> visible = new HashSet<>();
    visible.add(publicRow.infoHashHex());
    IndexAnnouncementPublisher publisher =
        new IndexAnnouncementPublisher(index, keys, visible::contains);
    Entry manifest = publisher.buildManifest(1234567890L);
    assertEquals(1, manifest.dictionary().get("rows").list().size());
    assertEquals(
        publicRow.infoHashHex(),
        manifest.dictionary().get("rows").list().get(0).dictionary().get("ih").string());
    visible.clear();
    assertTrue(publisher.buildManifest(1234567890L).dictionary().get("rows").list().isEmpty());
  }

  @Test
  void publicationReplacesWithdrawnSharesAndClearsPreviousProcessAdvertisement() throws Exception {
    IdentityKeys keys = IdentityKeys.generate();
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    LocalSharedTorrent row = torrent("public", 100, 1);
    index.upsert(row);
    Set<String> visible = new HashSet<>();
    visible.add(row.infoHashHex());
    IndexAnnouncementPublisher publisher =
        new IndexAnnouncementPublisher(index, keys, visible::contains);
    RecordingSession session = new RecordingSession();
    assertEquals(1, publisher.publishIfNeeded(session));
    assertEquals(1, session.manifest.dictionary().get("rows").list().size());
    visible.clear();
    index.delete(row.infoHashHex());
    assertEquals(0, publisher.publishIfNeeded(session));
    assertEquals(2, session.puts);
    assertTrue(session.manifest.dictionary().get("rows").list().isEmpty());

    IndexAnnouncementPublisher restarted = new IndexAnnouncementPublisher(index, keys);
    assertEquals(0, restarted.publishIfNeeded(session));
    assertEquals(3, session.puts, "startup clears an advertisement left by a previous process");
    assertTrue(session.manifest.dictionary().get("rows").list().isEmpty());
    restarted.publishIfNeeded(session);
    assertEquals(3, session.puts, "unchanged empty state need not republish every tick");
  }

  @Test
  void publishesOnlyChangedOrDueRowsAndRetriesFailedPuts(@TempDir Path dir) throws Exception {
    try (LocalIndexTable index = LocalIndexTable.open(dir.resolve("catalog.db").toFile())) {
      AtomicLong now = new AtomicLong(1_800_000_000L);
      LocalSharedTorrent first =
          torrent("first", 100, 1).toBuilder().addedAt(1).lastSeenAt(1).build();
      LocalSharedTorrent newer =
          torrent("newer", 200, 2).toBuilder().addedAt(2).lastSeenAt(2).build();
      index.upsert(first);
      Set<String> hidden = new HashSet<>();
      IndexAnnouncementPublisher publisher =
          new IndexAnnouncementPublisher(
              index, IdentityKeys.generate(0), hash -> !hidden.contains(hash), now::get);
      RecordingSession session = new RecordingSession();
      assertEquals(1, publisher.publishIfNeeded(session));
      now.addAndGet(RelayConstants.RELAY_REPUBLISH_INTERVAL_SEC - 1);
      assertEquals(0, publisher.publishIfNeeded(session));
      assertEquals(1, session.puts);
      now.incrementAndGet();
      assertEquals(1, publisher.publishIfNeeded(session));
      assertEquals(2, session.puts);

      index.upsert(newer);
      session.failure = new IllegalStateException("put failed");
      assertEquals(0, publisher.publishIfNeeded(session));
      session.failure = null;
      assertEquals(2, publisher.publishIfNeeded(session));
      assertEquals("newer", session.firstName());

      index.upsert(newer.toBuilder().name("renamed").build());
      assertEquals(2, publisher.publishIfNeeded(session));
      assertEquals("renamed", session.firstName());
      hidden.add(newer.infoHashHex());
      assertEquals(1, publisher.publishIfNeeded(session));
      assertEquals("first", session.firstName());
      hidden.clear();
      assertEquals(2, publisher.publishIfNeeded(session));
      index.delete(newer.infoHashHex());
      session.failure = new CancellationException("stopped");
      assertEquals(0, publisher.publishIfNeeded(session));
      session.failure = null;
      assertEquals(1, publisher.publishIfNeeded(session));
      assertEquals("first", session.firstName());
    }
  }

  @Test
  void skipsHiddenPagesWithoutReadingTheirSummaries() throws Exception {
    InMemoryLocalIndex index = new InMemoryLocalIndex();
    for (int i = 0; i < 40; i++) {
      index.upsert(torrent("hidden " + i, 1, 1));
    }
    LocalSharedTorrent visible = torrent("visible", 1, 1);
    index.upsert(visible);
    Set<String> live = new HashSet<>(Set.of(visible.infoHashHex()));
    ShareVisibilityPolicy policy =
        ShareVisibilityPolicy.catalog(
            live::contains,
            () -> new ShareVisibilityPolicy.Catalog(Set.of(visible.infoHashHex()), live::contains));
    IndexAnnouncementPublisher publisher =
        new IndexAnnouncementPublisher(index, IdentityKeys.generate(0), policy);
    RecordingSession session = new RecordingSession();
    assertEquals(1, publisher.publishIfNeeded(session));
    assertEquals("visible", session.firstName());
    assertEquals(1, index.reads);

    live.clear(); // The snapshot still contains the seed, but the final check must reject it.
    assertEquals(0, publisher.publishIfNeeded(session));
    assertEquals(2, session.puts);
    assertTrue(session.manifest.dictionary().get("rows").list().isEmpty());
  }

  private static final class RecordingSession extends SessionManager {
    Entry manifest;
    int puts;
    RuntimeException failure;

    String firstName() {
      return manifest.dictionary().get("rows").list().get(0).dictionary().get("n").string();
    }

    @Override
    public void dhtPutItem(byte[] publicKey, byte[] privateKey, Entry entry, byte[] salt) {
      if (failure != null) throw failure;
      manifest = entry;
      puts++;
    }
  }

  private static final AtomicInteger HASH_COUNTER = new AtomicInteger();

  private static LocalSharedTorrent torrent(String name, long size, int fileCount) {
    byte[] hash = new byte[20];
    int n = HASH_COUNTER.incrementAndGet();
    hash[0] = (byte) (n >>> 24);
    hash[1] = (byte) (n >>> 16);
    hash[2] = (byte) (n >>> 8);
    hash[3] = (byte) n;
    byte[] nodeId = new byte[20];
    byte[] ed = new byte[32];
    long now = System.currentTimeMillis() / 1000L;
    return new LocalSharedTorrent.Builder()
        .infoHash(hash)
        .name(name)
        .sizeBytes(size)
        .fileCount(fileCount)
        .filesJson("[]")
        .publisherNodeId(nodeId)
        .publisherEd25519Pub(ed)
        .publisherUtpPort(0)
        .addedAt(now)
        .lastSeenAt(now)
        .build();
  }

  private static final class InMemoryLocalIndex implements LocalIndex {
    private final List<LocalSharedTorrent> rows = new ArrayList<>();
    int reads;

    @Override
    public void upsert(LocalSharedTorrent torrent) {
      rows.removeIf(r -> r.infoHashHex().equals(torrent.infoHashHex()));
      rows.add(torrent);
    }

    @Override
    public void delete(String infoHashHex) {
      rows.removeIf(r -> r.infoHashHex().equalsIgnoreCase(infoHashHex));
    }

    @Override
    public Optional<LocalSharedTorrent> get(String infoHashHex) {
      reads++;
      for (LocalSharedTorrent r : rows) {
        if (r.infoHashHex().equalsIgnoreCase(infoHashHex)) {
          return Optional.of(r);
        }
      }
      return Optional.empty();
    }

    @Override
    public List<LocalSharedTorrent> search(String query, int limit) {
      return Collections.emptyList();
    }

    @Override
    public List<RecentHash> recentHashes(RecentHash after, int limit, String... only) {
      List<RecentHash> page = new ArrayList<>();
      for (LocalSharedTorrent row : rows) {
        if (after != null) {
          if (row.infoHashHex().equals(after.hash())) after = null;
        } else {
          page.add(new RecentHash(row.lastSeenAt(), row.infoHashHex()));
          if (page.size() == limit) break;
        }
      }
      return page;
    }

    @Override
    public void updateLastSeen(String infoHashHex, long ts) {}

    @Override
    public int size() {
      return rows.size();
    }
  }
}
