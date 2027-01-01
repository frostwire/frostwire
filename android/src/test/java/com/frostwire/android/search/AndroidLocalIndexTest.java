/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.database.DatabaseUtils;
import android.database.SQLException;
import android.database.sqlite.SQLiteCursor;
import android.database.sqlite.SQLiteDatabase;
import com.frostwire.search.relay.LocalIndex;
import com.frostwire.search.relay.LocalSharedTorrent;
import com.frostwire.util.Hex;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class AndroidLocalIndexTest {

  private static final String DB_NAME = "test-shared-torrents.db";
  private AndroidLocalIndex index;

  @Before
  public void setUp() {
    Context ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext();
    index = AndroidLocalIndex.open(ctx, DB_NAME);
  }

  @After
  public void tearDown() {
    if (index != null) {
      index.close();
    }
  }

  @Test
  public void summariesOmitFilesWithLike() {
    assertFalse(index.hasTrigger("shared_torrents_ai"));
    assertSummaryProjections();
  }

  @Test
  public void summariesOmitFilesWithFts5Queries() {
    openWithFullTextTables();
    assertSummaryProjections();
  }

  @Test
  public void matchedFtsFileFindsIntegerTorrentRowId() {
    openWithFullTextTables();
    index.upsert(
        makeTorrentWithFiles(
            "rowid", "Collection", 500, "[{\"path\":\"manual.pdf\",\"size\":500}]"));

    assertEquals("manual.pdf", index.search("manual", 10).get(0).matchedFile());
  }

  @Test
  public void torrentsFoundByNameDoNotReduceTheOthersWithLike() {
    assertNameMatchesDoNotReduceTheOthers();
  }

  @Test
  public void torrentsFoundByNameDoNotReduceTheOthersWithFts5Queries() {
    openWithFullTextTables();
    assertNameMatchesDoNotReduceTheOthers();
  }

  private void assertNameMatchesDoNotReduceTheOthers() {
    // The first three match by name and by file, the others by file only.
    for (int i = 0; i < 6; i++) {
      index.upsert(
          makeTorrentWithFiles(
              "t" + i, (i < 3 ? "Ubuntu " : "Other ") + i, 1, fileList("ubuntu " + i + ".iso")));
    }

    List<String> found = new ArrayList<>();
    for (LocalSharedTorrent t : index.search("ubuntu", 5)) {
      found.add(t.name() + "=" + t.matchedFile());
    }
    assertEquals(5, found.size());
    assertEquals(
        Set.of("Ubuntu 0=null", "Ubuntu 1=null", "Ubuntu 2=null"), Set.copyOf(found.subList(0, 3)));
    assertEquals(List.of("Other 3=ubuntu 3.iso", "Other 4=ubuntu 4.iso"), found.subList(3, 5));
  }

  @Test
  public void fileMatchesAreSortedByRankAndShowTheBestFile() {
    openWithFullTextTables();
    index.upsert(makeTorrentWithFiles("a", "First", 1, fileList("song 1", "song 2", "song 3")));
    index.upsert(makeTorrentWithFiles("b", "Second", 1, fileList("song 4")));
    index.upsert(makeTorrentWithFiles("c", "Third", 1, fileList("song 5", "song 6")));
    // Ranks of the six files, in the order they are read. Lower is better.
    ArrayDeque<String> ranks = new ArrayDeque<>(List.of("-1", "-9", "-9", "-3", "-2", "-1"));
    SQLiteDatabase db = ReflectionHelpers.getField(index, "db");
    db.setCustomScalarFunction("bm25", ignored -> ranks.remove());

    List<String> found = new ArrayList<>();
    for (LocalSharedTorrent t : index.search("song", 10)) {
      found.add(t.name() + "=" + t.matchedFile());
    }
    // The best file of a torrent places it and is shown, as on the desktop.
    assertEquals(List.of("First=song 2", "Second=song 4", "Third=song 5"), found);
  }

  @Test
  public void aBadRowDoesNotDropTheTorrentsAfterIt() {
    openWithFullTextTables();
    index.upsert(makeTorrentWithFiles("a", "First", 1, fileList("song 1")));
    index.upsert(makeTorrentWithFiles("b", "Bad", 1, fileList("song 2")));
    index.upsert(makeTorrentWithFiles("c", "Third", 1, fileList("song 3")));
    SQLiteDatabase db = ReflectionHelpers.getField(index, "db");
    // FTS4 rejects the 'delete' command of the update trigger, and the indexed text stays the same.
    db.execSQL("DROP TRIGGER shared_torrents_au");
    // Last seen before it was added, which the torrent's builder rejects.
    db.execSQL("UPDATE shared_torrents SET last_seen_at = added_at - 1 WHERE name = 'Bad'");

    List<String> found = new ArrayList<>();
    for (LocalSharedTorrent t : index.search("song", 10)) {
      found.add(t.name());
    }
    assertEquals(List.of("First", "Third"), found);
  }

  @Test
  public void theFullTextSearchDoesNotRunOncePerResult() {
    openWithFullTextTables();
    for (int i = 0; i < 20; i++) {
      String hash = "t" + (char) ('a' + i);
      index.upsert(makeTorrentWithFiles(hash, "Other " + i, 1, fileList("song " + i)));
    }
    AtomicInteger searches = new AtomicInteger();
    SQLiteDatabase db = ReflectionHelpers.getField(index, "db");
    SQLiteDatabase.CursorFactory counting =
        (database, driver, table, query) -> {
          if (query.toString().contains(" MATCH ")) {
            searches.incrementAndGet();
          }
          return new SQLiteCursor(driver, table, query);
        };
    ReflectionHelpers.setField(db, "mCursorFactory", counting);

    assertEquals(20, index.search("song", 20).size());
    assertEquals("one over the names and one over the files", 2, searches.get());
  }

  private static String fileList(String... paths) {
    StringBuilder files = new StringBuilder("[");
    for (String path : paths) {
      files.append(files.length() > 1 ? "," : "");
      files.append("{\"path\":\"").append(path).append("\",\"size\":10}");
    }
    return files.append(']').toString();
  }

  private void openWithFullTextTables() {
    // Robolectric's SQLite lacks FTS5. FTS4 and a constant rank exercise the FTS5 branch's
    // column projections and row ID comparison, not FTS5 itself.
    // Reopen so the index detects the full-text tables.
    SQLiteDatabase db = ReflectionHelpers.getField(index, "db");
    db.execSQL("CREATE VIRTUAL TABLE shared_torrents_fts USING fts4(name, tags)");
    db.execSQL("CREATE VIRTUAL TABLE shared_files_fts USING fts4(file_path, torrent_rowid)");
    index.close();
    Context ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext();
    index = AndroidLocalIndex.open(ctx, DB_NAME);
    db = ReflectionHelpers.getField(index, "db");
    db.setCustomScalarFunction("bm25", ignored -> "0");
    assertTrue(index.hasTrigger("shared_torrents_ai"));
  }

  private void assertSummaryProjections() {
    String files = "[{\"path\":\"manual.pdf\",\"size\":500},{\"path\":\"notes.txt\",\"size\":500}]";
    LocalSharedTorrent torrent = makeTorrentWithFiles("summary", "Collection", 1000, files);
    index.upsert(torrent);

    LocalSharedTorrent name = index.search("collection", 10).get(0);
    LocalSharedTorrent path = index.search("manual", 10).get(0);
    LocalSharedTorrent listed = index.listAll().get(0);
    assertEquals(files, index.get(torrent.infoHashHex()).orElseThrow().filesJson());
    assertEquals(
        List.of("[]", "[]", "[]"), List.of(name.filesJson(), path.filesJson(), listed.filesJson()));
    assertEquals("manual.pdf", path.matchedFile());
  }

  @Test
  public void summaryAndContainsDoNotReadTheFileList() {
    LocalSharedTorrent torrent =
        makeTorrent("nofiles", "Collection", 1000, 2, 1000, 2000).toBuilder()
            .tags("music;live")
            .lastPublishedAt(3000L)
            .build();
    index.upsert(torrent);
    String hash = torrent.infoHashHex();
    assertEquals(fieldsButFiles(torrent), fieldsButFiles(index.get(hash).orElseThrow()));
    SQLiteDatabase db = ReflectionHelpers.getField(index, "db");
    // Any query that still names the column now fails.
    db.execSQL("ALTER TABLE shared_torrents RENAME COLUMN files_json TO hidden_files_json");

    assertFalse(index.get(hash).isPresent());
    assertTrue(index.contains(hash));
    LocalSharedTorrent summary = index.getSummary(hash).orElseThrow();
    assertEquals(fieldsButFiles(torrent), fieldsButFiles(summary));
    assertEquals("[]", summary.filesJson());
  }

  private static List<Object> fieldsButFiles(LocalSharedTorrent t) {
    return Arrays.asList(
        t.infoHashHex(),
        t.name(),
        t.sizeBytes(),
        t.fileCount(),
        t.tags(),
        Hex.encode(t.publisherNodeId()),
        Hex.encode(t.publisherEd25519Pub()),
        t.publisherUtpPort(),
        t.addedAt(),
        t.lastSeenAt(),
        t.lastPublishedAt(),
        t.matchedFile());
  }

  @Test
  public void summaryAndContainsAgreeOnWhatIsMissing() {
    String missing = makeTorrent("missing", "Never stored", 1, 1).infoHashHex();
    assertFalse(index.contains(missing));
    assertFalse(index.getSummary(missing).isPresent());
    assertFalse(index.contains(null));
    assertFalse(index.getSummary(null).isPresent());
  }

  /** One such row must not stop the announcement of all the others. */
  @Test
  public void anInvalidRowHasNoSummary() {
    LocalSharedTorrent torrent = makeTorrent("clock", "Clock set back", 1, 1);
    index.upsert(torrent);
    SQLiteDatabase db = ReflectionHelpers.getField(index, "db");
    db.execSQL("UPDATE shared_torrents SET last_seen_at = added_at - 1");

    assertFalse(index.getSummary(torrent.infoHashHex()).isPresent());
  }

  @Test
  public void aFileListTooBigForOneCursorRowDoesNotHideTheTorrent() {
    // Android reads rows through a 2 MB window, and get() fails when the list does not fit.
    LocalSharedTorrent torrent =
        makeTorrentWithFiles("huge", "Huge collection", 1000, manyFiles(60_000));
    assertTrue(torrent.filesJson().length() > 2 * 1024 * 1024);
    index.upsert(torrent);

    assertTrue(index.contains(torrent.infoHashHex()));
    assertEquals("Huge collection", index.getSummary(torrent.infoHashHex()).orElseThrow().name());
  }

  @Test
  public void indexingReadsOnlyTheFilesItKeeps() {
    // The list breaks right after the last file that is kept. Reading further would fail.
    String files = manyFiles(AndroidLocalIndex.MAX_FILES_PER_TORRENT);
    String brokenAfterCap = files.substring(0, files.length() - 1) + ",{\"path\":";
    index.upsert(makeTorrentWithFiles("capped", "Collection", 1000, brokenAfterCap));

    assertEquals("file-9999.txt", index.search("file-9999", 10).get(0).matchedFile());
  }

  @Test
  public void aBrokenFileListHasNoFiles() {
    String first = "[{\"path\":\"first.pdf\",\"size\":1}";
    index.upsert(makeTorrentWithFiles("cut", "Cut short", 1, first + ",{\"path\":"));
    index.upsert(makeTorrentWithFiles("tail", "Text after it", 1, first + "] garbage"));
    index.upsert(
        makeTorrentWithFiles("odd", "Odd values", 1, first + ",{\"path\":true},{\"path\":null}]"));

    List<LocalSharedTorrent> found = index.search("first.pdf", 10);
    assertEquals(1, found.size());
    assertEquals("Odd values", found.get(0).name());
    assertEquals("true", index.search("true", 10).get(0).matchedFile());
  }

  @Test
  public void aFailureWhileStoringFilesLeavesTheIndexAsItWas() {
    LocalSharedTorrent kept =
        makeTorrentWithFiles("kept", "Before", 1, "[{\"path\":\"first.pdf\",\"size\":1}]");
    LocalSharedTorrent added =
        makeTorrentWithFiles("added", "Added", 1, "[{\"path\":\"second.pdf\",\"size\":1}]");
    index.upsert(kept);
    SQLiteDatabase db = ReflectionHelpers.getField(index, "db");
    db.execSQL(
        "CREATE TRIGGER injected BEFORE INSERT ON shared_files"
            + " BEGIN SELECT RAISE(ABORT, 'injected'); END");
    assertThrows(SQLException.class, () -> index.upsert(added));
    LocalSharedTorrent changed =
        kept.toBuilder().name("After").filesJson(added.filesJson()).build();
    assertThrows(SQLException.class, () -> index.upsert(changed));
    db.execSQL("DROP TRIGGER injected");

    assertFalse("stored without its files", index.contains(added.infoHashHex()));
    assertEquals("Before", index.get(kept.infoHashHex()).orElseThrow().name());
    assertEquals(1, index.search("first.pdf", 10).size());
  }

  @Test
  public void onlyChangedOrMissingFilesAreWrittenAgainWithLike() {
    assertOnlyChangedOrMissingFilesAreWrittenAgain(
        "DELETE FROM shared_files WHERE file_path = 'second.pdf'");
  }

  @Test
  public void onlyChangedOrMissingFilesAreWrittenAgainWithFts5Queries() {
    openWithFullTextTables();
    String notSearchable = ";DELETE FROM shared_files_fts WHERE file_path = 'second.pdf'";
    assertOnlyChangedOrMissingFilesAreWrittenAgain(
        "DELETE FROM shared_files WHERE file_path = 'second.pdf'" + notSearchable,
        "UPDATE shared_files SET fts_rowid = NULL WHERE file_path = 'second.pdf'" + notSearchable);
  }

  private void assertOnlyChangedOrMissingFilesAreWrittenAgain(String... damages) {
    LocalSharedTorrent torrent =
        makeTorrentWithFiles("known", "Before", 1, fileList("first.pdf", "second.pdf"));
    index.upsert(torrent);
    SQLiteDatabase db = ReflectionHelpers.getField(index, "db");
    // The stand-in for FTS5 doesn't have its way of deleting.
    db.execSQL("DROP TRIGGER IF EXISTS shared_torrents_au");
    db.execSQL(
        "CREATE TRIGGER injected BEFORE DELETE ON shared_files"
            + " BEGIN SELECT RAISE(ABORT, 'written again'); END");
    index.upsert(torrent.toBuilder().name("After").build());
    db.execSQL("DROP TRIGGER injected");
    assertEquals("After", index.search("second", 10).get(0).name());

    for (String damage : damages) {
      for (String statement : damage.split(";")) {
        db.execSQL(statement);
      }
      index.upsert(torrent);
      assertEquals(damage, "second.pdf", index.search("second", 10).get(0).matchedFile());
      assertEquals(damage, 2, DatabaseUtils.queryNumEntries(db, "shared_files"));
    }

    index.upsert(torrent.toBuilder().filesJson(fileList("third.pdf")).build());
    assertEquals(0, index.search("second", 10).size());
    assertEquals("third.pdf", index.search("third", 10).get(0).matchedFile());

    index.upsert(torrent.toBuilder().filesJson("[]").build());
    assertEquals(0, index.search("third", 10).size());
  }

  private static String manyFiles(int count) {
    StringBuilder files = new StringBuilder("[");
    for (int i = 0; i < count; i++) {
      if (i > 0) files.append(',');
      files.append("{\"path\":\"file-").append(i).append(".txt\",\"size\":10}");
    }
    return files.append(']').toString();
  }

  @Test
  public void upsert_and_get_roundTrip() {
    LocalSharedTorrent t = makeTorrent("abc123", "Ubuntu ISO", 1, 1);
    index.upsert(t);

    Optional<LocalSharedTorrent> fetched = index.get(t.infoHashHex());
    assertTrue(fetched.isPresent());
    assertEquals(t.name(), fetched.get().name());
    assertEquals(t.sizeBytes(), fetched.get().sizeBytes());
    assertEquals(t.infoHashHex(), fetched.get().infoHashHex());
  }

  @Test
  public void upsert_replacesExisting() {
    LocalSharedTorrent t1 = makeTorrent("replace123", "Original Name", 100, 1);
    index.upsert(t1);

    LocalSharedTorrent t2 = makeTorrent("replace123", "Updated Name", 200, 2);
    index.upsert(t2);

    Optional<LocalSharedTorrent> fetched = index.get(t2.infoHashHex());
    assertTrue(fetched.isPresent());
    assertEquals("Updated Name", fetched.get().name());
    assertEquals(200, fetched.get().sizeBytes());
    assertEquals(2, fetched.get().fileCount());
  }

  @Test
  public void delete_removesTorrent() {
    LocalSharedTorrent t = makeTorrent("del123", "Deletable", 50, 1);
    index.upsert(t);
    assertEquals(1, index.size());

    index.delete(t.infoHashHex());
    assertEquals(0, index.size());
    assertFalse(index.get(t.infoHashHex()).isPresent());
  }

  @Test
  public void recentHashesPageThroughTiedTimes() {
    LocalSharedTorrent first = makeTorrent("first", "First", 100, 1, 123);
    LocalSharedTorrent second = makeTorrent("second", "Second", 100, 1, 123);
    index.upsert(first);
    index.upsert(second);
    List<LocalIndex.RecentHash> both = index.recentHashes(null, 2);
    assertEquals(2, both.size());
    assertEquals(both.subList(1, 2), index.recentHashes(null, 16, both.get(1).hash(), "missing"));
    assertTrue(both.get(0).hash().compareTo(both.get(1).hash()) > 0);
    assertEquals(both.subList(1, 2), index.recentHashes(both.get(0), 1));
    assertTrue(index.recentHashes(both.get(1), 1).isEmpty());
  }

  @Test
  public void updateLastSeen() {
    LocalSharedTorrent t = makeTorrent("seen001", "Seen Test", 100, 1);
    index.upsert(t);

    long newTs = System.currentTimeMillis() / 1000;
    index.updateLastSeen(t.infoHashHex(), newTs);

    Optional<LocalSharedTorrent> fetched = index.get(t.infoHashHex());
    assertTrue(fetched.isPresent());
    assertEquals(newTs, fetched.get().lastSeenAt());
  }

  @Test
  public void size_returnsCorrectCount() {
    assertEquals(0, index.size());
    index.upsert(makeTorrent("sz001", "Size 1", 100, 1));
    assertEquals(1, index.size());
    index.upsert(makeTorrent("sz002", "Size 2", 200, 1));
    assertEquals(2, index.size());
  }

  @Test
  public void listAll_returnsAllOrderedByLastSeenDesc() {
    index.upsert(makeTorrent("a100", "First", 100, 1, 1000, 1000));
    index.upsert(makeTorrent("b200", "Second", 200, 1, 2000, 2000));
    index.upsert(makeTorrent("c300", "Third", 300, 1, 3000, 3000));

    List<LocalSharedTorrent> all = index.listAll();
    assertEquals(3, all.size());
    assertEquals("Third", all.get(0).name());
    assertEquals("Second", all.get(1).name());
    assertEquals("First", all.get(2).name());
  }

  @Test
  public void get_nonExistent_returnsEmpty() {
    assertFalse(index.get("nonexistent").isPresent());
  }

  @Test
  public void upsert_preservesAllFields() {
    byte[] infoHash = new byte[20];
    byte[] nodeId = new byte[20];
    byte[] pubKey = new byte[32];
    Arrays.fill(infoHash, (byte) 0xAB);
    Arrays.fill(nodeId, (byte) 0xCD);
    Arrays.fill(pubKey, (byte) 0xEF);

    LocalSharedTorrent t =
        new LocalSharedTorrent.Builder()
            .infoHash(infoHash)
            .name("Full Field Test")
            .sizeBytes(9999)
            .fileCount(42)
            .filesJson("[{\"path\":\"a.txt\",\"size\":100}]")
            .tags("music;video")
            .publisherNodeId(nodeId)
            .publisherEd25519Pub(pubKey)
            .publisherUtpPort(6881)
            .addedAt(1000)
            .lastSeenAt(2000)
            .build();

    index.upsert(t);
    Optional<LocalSharedTorrent> fetched = index.get(t.infoHashHex());
    assertTrue(fetched.isPresent());
    LocalSharedTorrent r = fetched.get();
    assertEquals("Full Field Test", r.name());
    assertEquals(9999, r.sizeBytes());
    assertEquals(42, r.fileCount());
    assertEquals("[{\"path\":\"a.txt\",\"size\":100}]", r.filesJson());
    assertEquals("music;video", r.tags());
    assertEquals(6881, r.publisherUtpPort());
    assertEquals(1000, r.addedAt());
    assertEquals(2000, r.lastSeenAt());
    assertNotNull(r.publisherEd25519Pub());
    assertEquals(32, r.publisherEd25519Pub().length);
  }

  // Robolectric and many Android releases lack FTS5 and use LIKE for substring matches.

  /** A name must contain every word, in any position. */
  @Test
  public void search_requiresAllWordsInName() {
    index.upsert(makeTorrent("both", "ubuntu-24.04-desktop.iso", 1, 1));
    index.upsert(makeTorrent("one", "ubuntu desktop", 1, 1));

    List<LocalSharedTorrent> results = index.search("ubuntu iso", 10);
    assertEquals(1, results.size());
    assertEquals("ubuntu-24.04-desktop.iso", results.get(0).name());
  }

  /** Each word can match either the name or the tags. */
  @Test
  public void search_combinesNameAndTags() {
    index.upsert(makeTorrent("tag", "Ubuntu", 1, 1).toBuilder().tags("iso").build());

    assertEquals(1, index.search("iso ubuntu", 10).size());
  }

  /** The displayed file must itself contain every word. */
  @Test
  public void search_requiresAllWordsInOneFile() {
    String path = "images/ubuntu-24.04-desktop.iso";
    index.upsert(makeTorrentWithFiles("both", "Pack", 20, fileList("ubuntu.txt", path)));
    index.upsert(makeTorrentWithFiles("split", "Other", 20, fileList("ubuntu.txt", "debian.iso")));

    List<LocalSharedTorrent> results = index.search("ubuntu iso", 10);
    assertEquals(1, results.size());
    assertEquals(path, results.get(0).matchedFile());
  }

  /** An ASCII I in a peer's query has the same meaning on a Turkish phone. */
  @Test
  public void search_ignoresTurkishDefaultLocale() {
    Locale original = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("tr"));
      index.upsert(makeTorrent("tr", "linux-iso", 1, 1));

      assertEquals(1, index.search("LINUX ISO", 10).size());
    } finally {
      Locale.setDefault(original);
    }
  }

  /** Times both LIKE searches at the query limit without a machine-dependent deadline. */
  @Test
  public void search_longestQueryWithDistinctWords() {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < 128; i++) {
      text.append((char) (0x4e00 + i)).append(' ');
    }
    String query = text.toString();
    String path = query.replace(' ', '-');
    index.upsert(makeTorrent("name", path, 1, 1));
    // Make SQLite check the last word on every path.
    String[] paths = new String[1000];
    for (int i = 0; i < paths.length - 1; i++) {
      paths[i] = path.substring(0, path.length() - 2) + i;
    }
    paths[paths.length - 1] = path;
    index.upsert(makeTorrentWithFiles("file", "Pack", 10000, fileList(paths)));

    Instant start = Instant.now();
    List<LocalSharedTorrent> results = index.search(query, 10);
    Duration elapsed = Duration.between(start, Instant.now());
    System.out.println(
        "LIKE search for 128 words across 1000 paths took " + elapsed.toMillis() + " ms");
    assertEquals(2, results.size());
    assertEquals(path, results.get(0).name());
    assertEquals(path, results.get(1).matchedFile());
  }

  @Test
  public void search_byTorrentName_returnsMatch() {
    index.upsert(makeTorrent("srch001", "Ubuntu Studio ISO", 4000, 1));
    index.upsert(makeTorrent("srch002", "Debian Netinst", 500, 1));

    List<LocalSharedTorrent> results = index.search("ubuntu", 10);
    assertEquals(1, results.size());
    assertEquals("Ubuntu Studio ISO", results.get(0).name());
  }

  @Test
  public void search_byFilePath_returnsMatchedFile() {
    index.upsert(
        makeTorrentWithFiles(
            "file001",
            "Linux Distro Pack",
            1000,
            "[{\"path\":\"ubuntu-24.04.iso\",\"size\":1000}]"));

    List<LocalSharedTorrent> results = index.search("ubuntu", 10);
    assertEquals(1, results.size());
    assertNotNull(results.get(0).matchedFile());
    assertTrue(results.get(0).matchedFile().contains("ubuntu"));
  }

  @Test
  public void search_emptyQuery_returnsEmpty() {
    index.upsert(makeTorrent("empty001", "Some Torrent", 100, 1));
    List<LocalSharedTorrent> results = index.search("", 10);
    assertTrue(results.isEmpty());
  }

  @Test
  public void search_respectsLimit() {
    for (int i = 0; i < 5; i++) {
      index.upsert(makeTorrent("u" + i + "00", "Ubuntu Variant " + i, 100 + i, 1));
    }
    List<LocalSharedTorrent> results = index.search("ubuntu", 2);
    assertEquals(2, results.size());
  }

  @Test
  public void upsert_updateKeepsFileSearchWorking() {
    index.upsert(
        makeTorrentWithFiles(
            "upd001", "Update Sync v1", 500, "[{\"path\":\"old-document.txt\",\"size\":10}]"));
    assertEquals(1, index.search("old-document", 10).size());

    // Update in place: new file searchable, old file gone, stable results.
    index.upsert(
        makeTorrentWithFiles(
            "upd001", "Update Sync v2", 600, "[{\"path\":\"new-document.txt\",\"size\":10}]"));
    List<LocalSharedTorrent> fresh = index.search("new-document", 10);
    assertEquals(1, fresh.size());
    assertEquals("Update Sync v2", fresh.get(0).name());
    assertTrue(index.search("old-document", 10).isEmpty());
    assertEquals(1, index.size());
  }

  @Test
  public void delete_thenReinsert_noFalseFileMatch() {
    index.upsert(
        makeTorrentWithFiles(
            "rei001", "First Incarnation", 100, "[{\"path\":\"ghost-file.txt\",\"size\":10}]"));
    assertEquals(1, index.search("ghost-file", 10).size());

    index.delete(makeTorrent("rei001", "x", 1, 1).infoHashHex());

    // Reinsert same hash with no files: stale file rows must not resurface.
    LocalSharedTorrent bare = makeTorrent("rei001", "Second Incarnation", 200, 1);
    index.upsert(bare);
    assertTrue(index.search("ghost-file", 10).isEmpty());
    assertEquals(1, index.search("second", 10).size());
  }

  @Test
  public void search_unicodeQuery_doesNotThrow() {
    index.upsert(makeTorrent("uni001", "Café Música Pack", 100, 1));
    // ASCII sanitizers dropped accents entirely; unicode sanitizer keeps them.
    List<LocalSharedTorrent> results = index.search("café música", 10);
    assertNotNull(results);
    assertFalse(results.isEmpty());
  }

  @Test
  public void search_multiFileTorrent_doesNotHideSecondTorrent() {
    StringBuilder files = new StringBuilder("[");
    for (int i = 0; i < 20; i++) {
      if (i > 0) files.append(',');
      files.append("{\"path\":\"shared-prefix-file-").append(i).append(".txt\",\"size\":10}");
    }
    files.append(']');
    index.upsert(makeTorrentWithFiles("mf0001", "Big Multi Pack", 200, files.toString()));
    index.upsert(
        makeTorrentWithFiles(
            "mf0002", "Small Pack", 10, "[{\"path\":\"shared-prefix-loner.txt\",\"size\":10}]"));

    List<LocalSharedTorrent> results = index.search("shared-prefix", 2);
    assertEquals(2, results.size());
    HashSet<String> names = new HashSet<>();
    for (LocalSharedTorrent t : results) {
      names.add(t.name());
    }
    assertTrue(names.contains("Big Multi Pack"));
    assertTrue(names.contains("Small Pack"));
  }

  /**
   * On Android 8 the failed CREATE VIRTUAL TABLE leaves the table's name in the schema. The index
   * took that for a working FTS5, so nothing could be shared or found.
   */
  @Test
  public void anFts5TableThatOnlyHasANameIsNotUsed() {
    index.close();
    Context ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext();
    try (SQLiteDatabase db = ctx.openOrCreateDatabase(DB_NAME, Context.MODE_PRIVATE, null)) {
      db.execSQL("PRAGMA writable_schema = ON");
      db.execSQL(
          "INSERT INTO sqlite_master (type, name, tbl_name, rootpage, sql) VALUES ('table',"
              + " 'shared_torrents_fts', 'shared_torrents_fts', 0,"
              + " 'CREATE VIRTUAL TABLE shared_torrents_fts USING fts5(name)')");
      // What the version before this fix added to it.
      db.execSQL(
          "CREATE TRIGGER shared_torrents_ai AFTER INSERT ON shared_torrents BEGIN"
              + " INSERT INTO shared_torrents_fts(rowid, name) VALUES (new.rowid, new.name); END");
    }
    index = AndroidLocalIndex.open(ctx, DB_NAME);

    index.upsert(makeTorrentWithFiles("a", "Ubuntu", 1, fileList("manual.pdf")));

    assertEquals("Ubuntu", index.search("ubuntu", 5).get(0).name());
    assertEquals("manual.pdf", index.search("manual", 5).get(0).matchedFile());
    assertFalse(index.hasTrigger("shared_torrents_ai"));
  }

  @Test
  public void triggers_existAfterOpen() {
    // Under Robolectric FTS5 is unavailable so no trigger exists; on a
    // real device all three must exist. The original bug (three CREATE
    // TRIGGER statements in one execSQL call) left _ai installed while
    // _ad/_au were silently missing — assert they always agree.
    boolean ai = index.hasTrigger("shared_torrents_ai");
    assertEquals(ai, index.hasTrigger("shared_torrents_ad"));
    assertEquals(ai, index.hasTrigger("shared_torrents_au"));
  }

  @Test
  public void upsert_syncsSharedFiles_forReSearch() {
    index.upsert(
        makeTorrentWithFiles(
            "sync001",
            "Sync Test",
            500,
            "[{\"path\":\"readme.txt\",\"size\":10},{\"path\":\"manual.pdf\",\"size\":490}]"));

    List<LocalSharedTorrent> results = index.search("readme", 10);
    assertEquals(1, results.size());
    assertEquals("Sync Test", results.get(0).name());
    assertNotNull(results.get(0).matchedFile());
  }

  // Security tests — LIKE wildcard injection prevention

  @Test
  public void search_percentWildcard_doesNotMatchAll() {
    index.upsert(makeTorrent("pct001", "Alpha Torrent", 100, 1));
    index.upsert(makeTorrent("pct002", "Beta Torrent", 200, 1));
    index.upsert(makeTorrent("pct003", "Gamma Torrent", 300, 1));

    List<LocalSharedTorrent> results = index.search("%", 100);
    assertEquals("Percent wildcard must not match all torrents", 0, results.size());
  }

  @Test
  public void search_underscoreWildcard_doesNotMatchAll() {
    index.upsert(makeTorrent("und001", "Alpha Torrent", 100, 1));
    index.upsert(makeTorrent("und002", "Beta Torrent", 200, 1));

    List<LocalSharedTorrent> results = index.search("_", 100);
    assertEquals("Underscore wildcard must not match all torrents", 0, results.size());
  }

  @Test
  public void search_combinedWildcards_doesNotMatchAll() {
    index.upsert(makeTorrent("cw001", "Alpha Torrent", 100, 1));
    index.upsert(makeTorrent("cw002", "Beta Torrent", 200, 1));

    List<LocalSharedTorrent> results = index.search("%_%", 100);
    assertEquals(0, results.size());
  }

  @Test
  public void search_longQuery_isTruncated() {
    index.upsert(makeTorrent("lq001", "Alpha", 100, 1));
    String longQuery = "a".repeat(1000);
    List<LocalSharedTorrent> results = index.search(longQuery, 10);
    assertTrue(results.isEmpty());
  }

  private static LocalSharedTorrent makeTorrent(
      String hashSuffix, String name, long size, int fileCount) {
    return makeTorrent(hashSuffix, name, size, fileCount, System.currentTimeMillis() / 1000);
  }

  private static LocalSharedTorrent makeTorrent(
      String hashSuffix, String name, long size, int fileCount, long addedAt) {
    return makeTorrent(hashSuffix, name, size, fileCount, addedAt, addedAt);
  }

  private static LocalSharedTorrent makeTorrent(
      String hashSuffix, String name, long size, int fileCount, long addedAt, long lastSeenAt) {
    byte[] infoHash = new byte[20];
    byte[] nodeId = new byte[20];
    byte[] pubKey = new byte[32];
    Arrays.fill(nodeId, (byte) 'n');
    Arrays.fill(pubKey, (byte) 'p');
    for (int i = 0; i < infoHash.length && i < hashSuffix.length(); i++) {
      infoHash[i] = (byte) hashSuffix.charAt(i);
    }
    for (int i = hashSuffix.length(); i < infoHash.length; i++) {
      infoHash[i] = (byte) ('0' + (i % 10));
    }

    return new LocalSharedTorrent.Builder()
        .infoHash(infoHash)
        .name(name)
        .sizeBytes(size)
        .fileCount(fileCount)
        .filesJson("[]")
        .tags("")
        .publisherNodeId(nodeId)
        .publisherEd25519Pub(pubKey)
        .publisherUtpPort(6881)
        .addedAt(addedAt)
        .lastSeenAt(lastSeenAt)
        .build();
  }

  private static LocalSharedTorrent makeTorrentWithFiles(
      String hashSuffix, String name, long size, String filesJson) {
    LocalSharedTorrent t = makeTorrent(hashSuffix, name, size, 2);
    return t.toBuilder().filesJson(filesJson).build();
  }
}
