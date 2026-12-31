/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import static org.junit.jupiter.api.Assertions.*;

import com.frostwire.util.Hex;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LocalIndexTableTest {

  private File tempDir;
  private File dbFile;
  private LocalIndexTable table;

  @BeforeEach
  void setUp() throws IOException {
    tempDir = Files.createTempDirectory("local-index-test-").toFile();
    dbFile = new File(tempDir, "test.db");
    table = LocalIndexTable.open(dbFile);
  }

  @AfterEach
  void tearDown() {
    if (table != null && table.isOpen()) {
      table.close();
    }
    deleteRecursive(tempDir);
  }

  private static void deleteRecursive(File f) {
    if (f == null || !f.exists()) return;
    if (f.isDirectory()) {
      File[] kids = f.listFiles();
      if (kids != null) for (File k : kids) deleteRecursive(k);
    }
    //noinspection ResultOfMethodCallIgnored
    f.delete();
  }

  private LocalSharedTorrent sampleTorrent(String name, long now) {
    return new LocalSharedTorrent.Builder()
        .infoHash(randomBytes(20))
        .name(name)
        .sizeBytes(1024L * 1024L)
        .fileCount(3)
        .filesJson("[{\"path\":\"a.iso\",\"size\":1048576}]")
        .publisherNodeId(randomBytes(20))
        .publisherEd25519Pub(randomBytes(32))
        .publisherUtpPort(49152)
        .addedAt(now)
        .lastSeenAt(now)
        .build();
  }

  private LocalSharedTorrent sampleTorrentWithTags(String name, String tags, long now) {
    return new LocalSharedTorrent.Builder()
        .infoHash(randomBytes(20))
        .name(name)
        .sizeBytes(1024L * 1024L)
        .fileCount(3)
        .filesJson("[{\"path\":\"a.iso\",\"size\":1048576}]")
        .tags(tags)
        .publisherNodeId(randomBytes(20))
        .publisherEd25519Pub(randomBytes(32))
        .publisherUtpPort(49152)
        .addedAt(now)
        .lastSeenAt(now)
        .build();
  }

  private LocalSharedTorrent torrentWithFiles(String name, String filesJson, long now) {
    return new LocalSharedTorrent.Builder()
        .infoHash(randomBytes(20))
        .name(name)
        .sizeBytes(1024L * 1024L)
        .fileCount(3)
        .filesJson(filesJson)
        .publisherNodeId(randomBytes(20))
        .publisherEd25519Pub(randomBytes(32))
        .publisherUtpPort(49152)
        .addedAt(now)
        .lastSeenAt(now)
        .build();
  }

  private static byte[] randomBytes(int n) {
    byte[] b = new byte[n];
    new SecureRandom().nextBytes(b);
    return b;
  }

  private static String hexOf(byte[] b) {
    return Hex.encode(b);
  }

  @Test
  void cachedTotalsTrackStoredBytesAcrossChangesAndReopen() {
    assertEquals(new LocalIndexTable.IndexTotals(0, 0), LocalIndexTable.cachedTotals());
    LocalSharedTorrent first = torrentWithFiles("first", "[]", 1);
    LocalSharedTorrent second = torrentWithFiles("second", "[]", 1);
    table.upsert(first);
    assertEquals(new LocalIndexTable.IndexTotals(1, 2), LocalIndexTable.cachedTotals());
    table.upsert(second);
    String json = "[{\"path\":\"café.mp3\",\"size\":1}]";
    long bytes = json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
    table.upsert(first.toBuilder().filesJson(json).build());
    assertEquals(new LocalIndexTable.IndexTotals(2, bytes + 2), LocalIndexTable.cachedTotals());
    table.delete(second.infoHashHex());
    table.delete(second.infoHashHex());
    assertEquals(new LocalIndexTable.IndexTotals(1, bytes), LocalIndexTable.cachedTotals());
    table.close();
    assertNull(LocalIndexTable.cachedTotals());
    table = LocalIndexTable.open(dbFile);
    assertEquals(new LocalIndexTable.IndexTotals(1, bytes), LocalIndexTable.cachedTotals());
    table.delete(first.infoHashHex());
    assertEquals(new LocalIndexTable.IndexTotals(0, 0), LocalIndexTable.cachedTotals());
  }

  @Test
  void summariesOmitFilesButGetPreservesThem() {
    String files = "[{\"path\":\"manual.pdf\",\"size\":500},{\"path\":\"notes.txt\",\"size\":500}]";
    LocalSharedTorrent torrent = torrentWithFiles("Collection", files, 1000);
    table.upsert(torrent);

    LocalSharedTorrent name = table.search("collection", 10).get(0);
    LocalSharedTorrent path = table.search("manual", 10).get(0);
    LocalSharedTorrent listed = table.listAll().get(0);
    assertEquals("manual.pdf", path.matchedFile());
    assertEquals(files, table.get(torrent.infoHashHex()).orElseThrow().filesJson());
    assertEquals(
        List.of("[]", "[]", "[]"), List.of(name.filesJson(), path.filesJson(), listed.filesJson()));
  }

  private static String fileList(int files) {
    StringBuilder json = new StringBuilder("[");
    for (int i = 0; i < files; i++) {
      json.append(i == 0 ? "" : ",")
          .append("{\"path\":\"Collection/folder/document number ")
          .append(i)
          .append(".pdf\",\"size\":1000}");
    }
    return json.append(']').toString();
  }

  private static com.frostwire.jlibtorrent.SessionManager countingSession(AtomicInteger puts) {
    return new com.frostwire.jlibtorrent.SessionManager() {
      @Override
      public void dhtPutItem(
          byte[] publicKey, byte[] privateKey, com.frostwire.jlibtorrent.Entry entry, byte[] salt) {
        puts.incrementAndGet();
      }
    };
  }

  @Test
  void largeCatalogScansTransfersOnceAndRechecksOnlyManifestRows() throws Exception {
    Set<String> active = new HashSet<>();
    String files = fileList(3000);
    for (int i = 1; i <= 1500; i++) {
      LocalSharedTorrent row =
          i <= 1480
              ? sampleTorrent("Collection " + i, i + 1)
              : torrentWithFiles("Collection " + i, files, i + 1);
      table.upsert(row);
      active.add(row.infoHashHex());
    }
    AtomicInteger passes = new AtomicInteger();
    AtomicInteger checks = new AtomicInteger();
    ShareVisibilityPolicy single =
        hash -> {
          checks.incrementAndGet();
          return active.contains(hash);
        };
    ShareVisibilityPolicy policy =
        ShareVisibilityPolicy.catalog(
            hash -> fail("Final check must use the transfer from this tick"),
            () -> {
              passes.incrementAndGet();
              return new ShareVisibilityPolicy.Catalog(new HashSet<>(active), single);
            });
    AtomicInteger keys = new AtomicInteger();
    AtomicInteger summaries = new AtomicInteger();
    LocalIndex measured =
        (LocalIndex)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {LocalIndex.class},
                (proxy, method, args) -> {
                  Object result = method.invoke(table, args);
                  switch (method.getName()) {
                    case "recentHashes" -> keys.addAndGet(((List<?>) result).size());
                    case "getSummary" -> summaries.incrementAndGet();
                    default -> fail("Unexpected index access: " + method);
                  }
                  return result;
                });
    AtomicInteger puts = new AtomicInteger();
    com.frostwire.jlibtorrent.SessionManager session = countingSession(puts);
    IndexAnnouncementPublisher publisher =
        new IndexAnnouncementPublisher(measured, IdentityKeys.generate(0), policy);
    int rows = publisher.publishIfNeeded(session);
    assertTrue(rows > 0);
    assertEquals(rows, checks.getAndSet(0));
    assertEquals(1, passes.getAndSet(0));
    for (int tick = 0; tick < 3; tick++) {
      keys.set(0);
      summaries.set(0);
      assertEquals(0, publisher.publishIfNeeded(session));
      assertEquals(1, passes.getAndSet(0));
      assertEquals(rows, checks.getAndSet(0));
      assertEquals(16, keys.get());
      assertEquals(rows + 1, summaries.get(), "one extra row to detect overflow");
    }
    assertEquals(1, puts.get());

    LocalSharedTorrent older = sampleTorrent("Older than the advertised rows", 1);
    table.upsert(older);
    active.add(older.infoHashHex());
    assertEquals(0, publisher.publishIfNeeded(session));
    assertEquals(1, puts.get());
    LocalSharedTorrent newest = sampleTorrent("Newest", 1502);
    table.upsert(newest);
    active.add(newest.infoHashHex());
    assertTrue(publisher.publishIfNeeded(session) > 0);
    assertEquals(2, puts.get());

    active.clear();
    active.add(older.infoHashHex());
    active.add("0".repeat(40)); // A live seed with no index row.
    checks.set(0);
    assertEquals(1, publisher.publishIfNeeded(session));
    assertEquals(1, checks.getAndSet(0));
    keys.set(0);
    summaries.set(0);
    assertEquals(0, publisher.publishIfNeeded(session));
    assertEquals(1, keys.get());
    assertEquals(1, summaries.get());
    assertEquals(1, checks.getAndSet(0));
    assertEquals(3, puts.get());
    active.remove(older.infoHashHex());
    keys.set(0);
    summaries.set(0);
    assertEquals(0, publisher.publishIfNeeded(session));
    assertEquals(0, publisher.publishIfNeeded(session));
    assertEquals(0, keys.get());
    assertEquals(0, summaries.get());
    active.clear();
    assertEquals(0, publisher.publishIfNeeded(session));
    assertEquals(0, checks.get());
    assertEquals(4, puts.get(), "withdraw once");

    keys.set(0);
    new IndexAnnouncementPublisher(
            measured, IdentityKeys.generate(0), ShareVisibilityPolicy.INCLUDE_ALL)
        .publishIfNeeded(session);
    assertEquals(16, keys.get(), "plain predicates also stop after the first page");
  }

  @Test
  void summaryAndContainsAgreeWithGet() {
    LocalSharedTorrent torrent = fullTorrent();
    String hash = torrent.infoHashHex();
    assertFalse(table.contains(hash));
    assertTrue(table.getSummary(hash).isEmpty());
    table.upsert(torrent);
    assertTrue(table.contains(hash.toUpperCase(java.util.Locale.ROOT)));
    LocalSharedTorrent summary = table.getSummary(hash).orElseThrow();
    assertEquals("[]", summary.filesJson());
    assertEquals(fieldsButFiles(torrent), fieldsButFiles(summary));
    assertEquals(fieldsButFiles(torrent), fieldsButFiles(table.get(hash).orElseThrow()));
  }

  @Test
  void summaryAndContainsDoNotReadTheFileList() throws Exception {
    LocalSharedTorrent torrent = fullTorrent();
    String hash = torrent.infoHashHex();
    table.upsert(torrent);
    // Any query that still names the column now fails.
    try (Connection other = DriverManager.getConnection("jdbc:sqlite:" + dbFile);
        Statement rename = other.createStatement()) {
      rename.execute("ALTER TABLE shared_torrents RENAME COLUMN files_json TO hidden_files_json");
    }
    assertThrows(IllegalStateException.class, () -> table.get(hash));
    assertTrue(table.contains(hash));
    assertEquals(fieldsButFiles(torrent), fieldsButFiles(table.getSummary(hash).orElseThrow()));
  }

  private LocalSharedTorrent fullTorrent() {
    return torrentWithFiles("Collection", fileList(3), 1000).toBuilder()
        .tags("music;live")
        .lastSeenAt(2000)
        .lastPublishedAt(3000L)
        .build();
  }

  private static List<Object> fieldsButFiles(LocalSharedTorrent t) {
    return java.util.Arrays.asList(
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
  void unusualFileListsAreIndexedAsAlways() throws Exception {
    // A list with a syntax error has no files, not even those before the error.
    assertEquals(
        List.of(), indexedFiles("[{\"path\":\"first.pdf\",\"size\":1},{\"path\":"), "truncated");
    assertEquals(List.of(), indexedFiles("[{\"path\":\"a\",\"size\":1}"), "no closing bracket");
    assertEquals(List.of(), indexedFiles("[{\"path\":\"a\",\"size\":1}] garbage"));
    assertEquals(List.of(), indexedFiles("[{\"path\":\"a\",\"size\":1}][]"));
    assertEquals(List.of(), indexedFiles("{\"path\":\"a\",\"size\":1}"), "not a list");
    assertEquals(List.of(), indexedFiles("null"));
    assertEquals(List.of("a=1"), indexedFiles("[{\"path\":\"a\",\"size\":1}] \n"));

    // The last of two fields with one name counts, and a file without a path is skipped.
    String next = ",{\"path\":\"next\",\"size\":2}]";
    assertEquals(List.of("next=2"), indexedFiles("[{\"size\":\"bad\",\"path\":null}" + next));
    assertEquals(List.of("next=2"), indexedFiles("[{\"path\":\"a\",\"path\":null}" + next));
    assertEquals(List.of("next=2"), indexedFiles("[{\"path\":\"\",\"size\":\"bad\"}" + next));
    assertEquals(List.of("next=2"), indexedFiles("[{\"size\":5}" + next));
    assertEquals(
        List.of("a=0", "next=2"),
        indexedFiles("[{\"path\":\"a\",\"size\":8,\"size\":null}" + next));

    // Values of another kind are converted.
    assertEquals(List.of("a=1", "next=2"), indexedFiles("[{\"path\":\"a\",\"size\":1.5}" + next));
    assertEquals(List.of("a=7", "next=2"), indexedFiles("[{\"path\":\"a\",\"size\":\"7\"}" + next));
    assertEquals(List.of("true=0", "next=2"), indexedFiles("[{\"path\":true}" + next));
    assertEquals(List.of("a=0", "next=2"), indexedFiles("[{\"path\":[\"a\"]}" + next));
    assertEquals(
        List.of("a=1", "next=2"),
        indexedFiles("[{\"x\":{\"path\":[1]},\"size\":1,\"path\":\"a\"}" + next));

    // One that can't be converted ends the list, and the files before it stay.
    String first = "[{\"path\":\"first\",\"size\":3},";
    assertEquals(
        List.of("first=3"), indexedFiles(first + "{\"path\":\"a\",\"size\":\"bad\"}" + next));
    assertEquals(List.of("first=3"), indexedFiles(first + "{\"path\":{}}" + next));
    assertEquals(List.of("first=3"), indexedFiles(first + "7" + next));
    assertEquals(List.of("first=3"), indexedFiles(first + "null" + next));
  }

  private List<String> indexedFiles(String filesJson) throws Exception {
    LocalSharedTorrent torrent = torrentWithFiles("Collection", filesJson, 1000);
    table.upsert(torrent);
    List<String> files = new java.util.ArrayList<>();
    try (Connection other = DriverManager.getConnection("jdbc:sqlite:" + dbFile);
        Statement query = other.createStatement();
        ResultSet rows =
            query.executeQuery("SELECT file_path, file_size FROM shared_files ORDER BY rowid")) {
      while (rows.next()) {
        files.add(rows.getString(1) + "=" + rows.getLong(2));
      }
    }
    table.delete(torrent.infoHashHex());
    return files;
  }

  private static final String INSERT_FILE = "INSERT INTO shared_files ";
  private static final String FIRST = "[{\"path\":\"first.pdf\",\"size\":1}]";
  private static final String SECOND = "[{\"path\":\"second.pdf\",\"size\":1}]";

  /** What a connection call throws, by the start of its SQL, or by its name for the others. */
  private final Map<String, Throwable> failures = new ConcurrentHashMap<>();

  /** How often a full-text query ran on the connection of {@link #reopenWithFailures}. */
  private final AtomicInteger fullTextSearches = new AtomicInteger();

  private Connection real;

  /** Reopens the table on a connection that throws {@link #failures}. */
  private void reopenWithFailures() throws Exception {
    table.close();
    Driver sqlite = DriverManager.getDriver("jdbc:sqlite:" + dbFile);
    real = sqlite.connect("jdbc:sqlite:" + dbFile, new java.util.Properties());
    Connection failing =
        (Connection)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {Connection.class},
                (proxy, method, args) -> {
                  String call =
                      method.getName().equals("prepareStatement")
                          ? args[0].toString()
                          : method.getName();
                  for (Map.Entry<String, Throwable> failure : failures.entrySet()) {
                    if (call.startsWith(failure.getKey())) {
                      throw failure.getValue();
                    }
                  }
                  try {
                    Object result = method.invoke(real, args);
                    return method.getName().equals("prepareStatement") && call.contains(" MATCH ")
                        ? countingExecutions((PreparedStatement) result)
                        : result;
                  } catch (InvocationTargetException e) {
                    throw e.getCause();
                  }
                });
    table = openWith(sqlite, failing);
  }

  private PreparedStatement countingExecutions(PreparedStatement statement) {
    return (PreparedStatement)
        Proxy.newProxyInstance(
            getClass().getClassLoader(),
            new Class<?>[] {PreparedStatement.class},
            (proxy, method, args) -> {
              if (method.getName().equals("executeQuery")) {
                fullTextSearches.incrementAndGet();
              }
              try {
                return method.invoke(statement, args);
              } catch (InvocationTargetException e) {
                throw e.getCause();
              }
            });
  }

  @Test
  void anErrorWhileStoringFilesLeavesTheIndexAsItWas() throws Exception {
    reopenWithFailures();
    LocalSharedTorrent kept = torrentWithFiles("Before", FIRST, 1000);
    LocalSharedTorrent added = torrentWithFiles("Added", SECOND, 1000);
    table.upsert(kept);
    LocalIndexTable.IndexTotals totals = LocalIndexTable.cachedTotals();

    failures.put(INSERT_FILE, new OutOfMemoryError("injected"));
    assertThrows(OutOfMemoryError.class, () -> table.upsert(added));
    assertThrows(
        OutOfMemoryError.class,
        () -> table.upsert(kept.toBuilder().name("After").filesJson(SECOND).build()));
    failures.clear();

    assertFalse(table.contains(added.infoHashHex()), "stored without its files");
    assertEquals("Before", table.get(kept.infoHashHex()).orElseThrow().name());
    assertEquals(1, table.search("first", 10).size());
    assertEquals(totals, LocalIndexTable.cachedTotals());
    table.upsert(added);
    assertEquals(1, table.search("second", 10).size());
  }

  @Test
  void aTorrentIsFoundByItsPresentNameOnly() throws Exception {
    assertRenamedAndDeletedNamesAreForgotten();
  }

  @Test
  void aDatabaseWithOldNamesInItsIndexIsRepaired() throws Exception {
    // As every version before 7.2.4 left it: only the insert trigger was ever created.
    try (Connection other = DriverManager.getConnection("jdbc:sqlite:" + dbFile);
        Statement change = other.createStatement()) {
      change.execute("DROP TRIGGER IF EXISTS shared_torrents_ad");
      change.execute("DROP TRIGGER IF EXISTS shared_torrents_au");
    }
    LocalSharedTorrent renamed = torrentWithFiles("Former", FIRST, 1000);
    LocalSharedTorrent removed = torrentWithFiles("Removed", SECOND, 1000);
    table.upsert(renamed);
    table.upsert(renamed.toBuilder().name("Present").build());
    table.upsert(removed);
    table.delete(removed.infoHashHex());
    assertEquals(1, table.search("former", 10).size(), "precondition: an old name");

    table.close();
    table = LocalIndexTable.open(dbFile);
    assertEquals(0, table.search("former", 10).size());
    assertEquals("Present", table.search("present", 10).get(0).name());
    table.upsert(torrentWithFiles("Next", SECOND, 1000));
    assertEquals(0, table.search("removed", 10).size());
    table.delete(renamed.infoHashHex());
    assertRenamedAndDeletedNamesAreForgotten();
  }

  private void assertRenamedAndDeletedNamesAreForgotten() throws Exception {
    LocalSharedTorrent torrent = torrentWithFiles("Before", FIRST, 1000);
    table.upsert(torrent);
    table.upsert(torrent.toBuilder().name("Later").tags("label").build());
    assertEquals(0, table.search("before", 10).size());
    assertEquals(1, table.search("later", 10).size());
    assertEquals(1, table.search("label", 10).size());
    table.updateLastSeen(torrent.infoHashHex(), 2000);

    table.delete(torrent.infoHashHex());
    table.upsert(torrentWithFiles("Next", SECOND, 1000));
    assertEquals(0, table.search("later", 10).size(), "the name of a removed torrent");
    try (Connection other = DriverManager.getConnection("jdbc:sqlite:" + dbFile);
        Statement check = other.createStatement()) {
      // Throws when the index does not match the table.
      check.execute(
          "INSERT INTO shared_torrents_fts(shared_torrents_fts, rank)"
              + " VALUES('integrity-check', 1)");
    }
  }

  @Test
  void theSameFilesAreNotWrittenAgain() throws Exception {
    reopenWithFailures();
    LocalSharedTorrent torrent = torrentWithFiles("Before", FIRST, 1000);
    LocalSharedTorrent withoutFiles = torrentWithFiles("Empty", "[{\"size\":1}]", 1000);
    table.upsert(torrent);
    table.upsert(withoutFiles);
    LocalIndexTable.IndexTotals totals = LocalIndexTable.cachedTotals();

    failures.put("DELETE FROM shared_files", new SQLException("deleted again"));
    failures.put(INSERT_FILE, new SQLException("written again"));
    table.upsert(torrent.toBuilder().name("After").lastSeenAt(2000).build());
    table.upsert(withoutFiles.toBuilder().lastSeenAt(2000).build());
    failures.clear();

    LocalSharedTorrent found = table.search("first", 10).get(0);
    assertEquals("After", found.name());
    assertEquals(2000, found.lastSeenAt());
    assertEquals(1, table.search("after", 10).size());
    assertEquals(0, table.search("before", 10).size());
    assertEquals(totals, LocalIndexTable.cachedTotals());
  }

  @Test
  void aListWithoutFilesReplacesOneWithFiles() {
    LocalSharedTorrent torrent = torrentWithFiles("Known", FIRST, 1000);
    table.upsert(torrent);
    table.upsert(torrent.toBuilder().filesJson("[]").build());
    assertEquals(0, table.search("first", 10).size());
  }

  @Test
  void aNewTorrentDoesNotScanTheFilesOfTheOthers() throws Exception {
    reopenWithFailures();
    failures.put("DELETE FROM shared_files_fts WHERE torrent_rowid", new SQLException("a scan"));
    table.upsert(torrentWithFiles("New", FIRST, 1000));
    assertEquals(1, table.search("first", 10).size());
  }

  @Test
  void missingFilesOfAKnownTorrentAreAddedAgain() throws Exception {
    String both = "[{\"path\":\"first.pdf\",\"size\":1},{\"path\":\"second.pdf\",\"size\":1}]";
    LocalSharedTorrent torrent = torrentWithFiles("Known", both, 1000);
    for (String damage :
        List.of(
            "DELETE FROM shared_files",
            "DELETE FROM shared_files WHERE file_path = 'second.pdf';"
                + "DELETE FROM shared_files_fts WHERE file_path = 'second.pdf'",
            "UPDATE shared_files SET fts_rowid = NULL WHERE file_path = 'second.pdf'")) {
      table.upsert(torrent);
      try (Connection other = DriverManager.getConnection("jdbc:sqlite:" + dbFile);
          Statement change = other.createStatement()) {
        for (String statement : damage.split(";")) {
          change.execute(statement);
        }
        table.upsert(torrent);
        try (ResultSet rows =
            change.executeQuery(
                "SELECT (SELECT count(fts_rowid) FROM shared_files),"
                    + " (SELECT count(*) FROM shared_files_fts)")) {
          assertTrue(rows.next());
          assertEquals("2, 2", rows.getInt(1) + ", " + rows.getInt(2), damage);
        }
      }
      assertEquals(1, table.search("second", 10).size(), damage);
    }
  }

  @Test
  void aFailedRollbackNeverStoresHalfATorrent() throws Exception {
    LocalSharedTorrent kept = torrentWithFiles("Before", FIRST, 1000);
    LocalSharedTorrent added = torrentWithFiles("Added", SECOND, 1000);
    table.upsert(kept);
    for (Throwable cleanup :
        List.of(
            new SQLException("rollback injected"),
            new IllegalStateException("rollback injected"),
            new OutOfMemoryError("rollback injected"))) {
      reopenWithFailures();
      OutOfMemoryError original = new OutOfMemoryError("write injected");
      failures.put(INSERT_FILE, original);
      failures.put("rollback", cleanup);
      assertSame(original, assertThrows(OutOfMemoryError.class, () -> table.upsert(added)));
      failures.clear();
      boolean open = table.isOpen();
      LocalIndexTable.IndexTotals totals = LocalIndexTable.cachedTotals();

      table.close();
      table = LocalIndexTable.open(dbFile);
      assertFalse(table.contains(added.infoHashHex()), "stored without its files");
      assertEquals(1, table.search("first", 10).size());
      assertFalse(open, "a later write could commit what was pending");
      assertNull(totals);
      assertEquals(List.of(cleanup), List.of(original.getSuppressed()));
    }
  }

  @Test
  void anErrorThatSqliteRollsBackItselfDoesNotCloseTheTable() throws Exception {
    // As a full disk can: the rollback of the connection then fails, with nothing left to undo.
    reopenWithFailures();
    LocalSharedTorrent kept = torrentWithFiles("Before", FIRST, 1000);
    LocalSharedTorrent added = torrentWithFiles("Added", SECOND, 1000);
    table.upsert(kept);
    try (Statement trigger = real.createStatement()) {
      trigger.execute(
          "CREATE TRIGGER injected BEFORE INSERT ON shared_files"
              + " BEGIN SELECT RAISE(ROLLBACK, 'injected'); END");
      assertThrows(IllegalStateException.class, () -> table.upsert(added));
      assertTrue(table.isOpen());
      trigger.execute("DROP TRIGGER injected");
    }
    assertFalse(table.contains(added.infoHashHex()));
    assertEquals(1, table.search("first", 10).size());
    table.upsert(added);
    assertEquals(1, table.search("second", 10).size());
  }

  @Test
  void anErrorWhileDeletingKeepsTheTorrentWithItsFiles() throws Exception {
    reopenWithFailures();
    LocalSharedTorrent kept = torrentWithFiles("Before", FIRST, 1000);
    table.upsert(kept);
    LocalIndexTable.IndexTotals totals = LocalIndexTable.cachedTotals();
    for (Throwable failure : List.of(new SQLException("injected"), new OutOfMemoryError("inj"))) {
      failures.put("DELETE FROM shared_torrents ", failure);
      Throwable thrown = assertThrows(Throwable.class, () -> table.delete(kept.infoHashHex()));
      assertSame(failure, failure instanceof SQLException ? thrown.getCause() : thrown);
      failures.clear();
      assertTrue(table.contains(kept.infoHashHex()));
      assertEquals(1, table.search("first", 10).size(), "its files are still found");
      assertEquals(totals, LocalIndexTable.cachedTotals());
    }
    table.delete(kept.infoHashHex());
    assertFalse(table.contains(kept.infoHashHex()));
    assertEquals(new LocalIndexTable.IndexTotals(0, 0), LocalIndexTable.cachedTotals());
  }

  /**
   * Opens the table on the given connection, by putting a driver that returns it before SQLite's.
   */
  private LocalIndexTable openWith(Driver sqlite, Connection connection) throws Exception {
    Driver first =
        (Driver)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {Driver.class},
                (proxy, method, args) ->
                    switch (method.getName()) {
                      case "connect" ->
                          args[0].toString().endsWith(dbFile.getPath()) ? connection : null;
                      case "equals" -> proxy == args[0];
                      case "hashCode" -> System.identityHashCode(proxy);
                      default -> null;
                    });
    DriverManager.deregisterDriver(sqlite);
    DriverManager.registerDriver(first);
    DriverManager.registerDriver(sqlite);
    try {
      return LocalIndexTable.open(dbFile);
    } finally {
      DriverManager.deregisterDriver(first);
    }
  }

  @Test
  void theFullTextSearchDoesNotRunOncePerResult() throws Exception {
    reopenWithFailures();
    for (int i = 0; i < 20; i++) {
      table.upsert(
          torrentWithFiles("Other " + i, "[{\"path\":\"song " + i + ".mp3\",\"size\":1}]", 1000));
    }
    fullTextSearches.set(0);
    assertEquals(20, table.search("song", 20).size());
    assertEquals(2, fullTextSearches.get(), "one over the names and one over the files");
  }

  @Test
  void aTorrentWithThousandsOfMatchingFilesDoesNotHideTheOthers() {
    LocalSharedTorrent large = torrentWithFiles("Large", fileList(10_000), 1000);
    table.upsert(large);
    for (int i = 0; i < 5; i++) {
      table.upsert(
          torrentWithFiles("Other " + i, "[{\"path\":\"document " + i + "\",\"size\":1}]", 1000));
    }
    table.search("document", 10);
    long before = ThreadAllocation.bytes();
    List<LocalSharedTorrent> found = table.search("document", 10);
    long allocated = ThreadAllocation.bytes() - before;
    assertEquals(6, found.size());
    assertEquals(1, found.stream().filter(t -> t.name().equals("Large")).count());
    // Reading the paths of all the matching files would take over 1 MB.
    assertTrue(allocated < 700 * 1024, "bytes to search 10,005 matching files: " + allocated);
  }

  @Test
  void aTorrentIsRankedByItsBestFileNotItsFirst() {
    // The fewer other words in a path, the better it matches.
    table.upsert(
        torrentWithFiles(
            "Best",
            "[{\"path\":\"song with many other words in its path\",\"size\":1},"
                + "{\"path\":\"song\",\"size\":1}]",
            1000));
    table.upsert(torrentWithFiles("Other", "[{\"path\":\"song two three\",\"size\":1}]", 1000));

    List<LocalSharedTorrent> found = table.search("song", 10);
    assertEquals(List.of("Best", "Other"), found.stream().map(t -> t.name()).toList());
    assertEquals("song", found.get(0).matchedFile());
    assertEquals("Best", table.search("song", 1).get(0).name());
  }

  @Test
  void fileMatchesAreTheBestFileOfEachTorrentInOrder() throws Exception {
    String[] words = {"alpha", "beta", "gamma", "live", "café"};
    int results = 0;
    for (int seed = 0; seed < 20; seed++) {
      java.util.Random random = new java.util.Random(seed);
      List<String> stored = new java.util.ArrayList<>();
      for (int i = 0; i < 15; i++) {
        StringBuilder files = new StringBuilder("[");
        for (int f = random.nextInt(random.nextInt(4) == 0 ? 60 : 6); f >= 0; f--) {
          files.append(files.length() > 1 ? "," : "").append("{\"path\":\"");
          for (int w = random.nextInt(5); w >= 0; w--) {
            files.append(words[random.nextInt(words.length)]).append(' ');
          }
          files.append(random.nextBoolean() ? "" : f).append(".bin\",\"size\":1}");
        }
        String name = random.nextInt(3) == 0 ? words[random.nextInt(words.length)] : "other";
        LocalSharedTorrent torrent = torrentWithFiles(name + " " + i, files + "]", 1000);
        table.upsert(torrent);
        stored.add(torrent.infoHashHex());
      }
      for (int q = 0; q < 10; q++) {
        String query = words[random.nextInt(words.length)];
        if (random.nextBoolean()) {
          query += " " + words[random.nextInt(words.length)];
        }
        int limit = 1 + random.nextInt(18);
        List<LocalSharedTorrent> found = table.search(query, limit);
        List<String> byFile = new java.util.ArrayList<>();
        Set<String> byName = new java.util.HashSet<>();
        for (LocalSharedTorrent t : found) {
          if (t.matchedFile() == null) {
            byName.add(t.infoHashHex());
          } else {
            byFile.add(t.infoHashHex() + "=" + t.matchedFile());
          }
        }
        assertEquals(
            bestFilePerTorrent(query, byName, limit), byFile, "seed " + seed + ": " + query);
        results += byFile.size();
      }
      for (String hash : stored) {
        table.delete(hash);
      }
    }
    assertTrue(results > 500, "results compared: " + results);
  }

  /** All the matching files, best first, reduced to the first one of each torrent. */
  private List<String> bestFilePerTorrent(String query, Set<String> byName, int limit)
      throws SQLException {
    List<String> found = new java.util.ArrayList<>();
    Set<String> seen = new java.util.HashSet<>(byName);
    try (Connection other = DriverManager.getConnection("jdbc:sqlite:" + dbFile);
        PreparedStatement files =
            other.prepareStatement(
                "SELECT s.info_hash, f.file_path"
                    + " FROM shared_torrents s JOIN shared_files_fts f ON f.torrent_rowid = s.rowid"
                    + " WHERE shared_files_fts MATCH ? ORDER BY bm25(shared_files_fts), f.rowid")) {
      files.setString(1, "\"" + query.replace(" ", "\" \"") + "\"");
      try (ResultSet rows = files.executeQuery()) {
        while (rows.next() && seen.size() < limit) {
          if (seen.add(rows.getString(1))) {
            found.add(rows.getString(1) + "=" + rows.getString(2));
          }
        }
      }
    }
    return found;
  }

  @Test
  void indexingAHugeTorrentReadsOnlyTheFilesItKeeps() {
    LocalSharedTorrent torrent = torrentWithFiles("Collection", fileList(200_000), 1000);
    long before = ThreadAllocation.bytes();
    table.upsert(torrent);
    long allocated = ThreadAllocation.bytes() - before;
    // Storing the list itself takes about one copy of it.
    long limit = torrent.filesJson().length() + 40L * 1024 * 1024;
    assertTrue(allocated < limit, "bytes to index 200,000 files: " + allocated);
    assertEquals(1, table.search("document 9999", 10).size());
    assertEquals(0, table.search("document 10000", 10).size(), "files past the cap aren't indexed");
  }

  @Test
  void openCreatesSchemaAndIsOpen() {
    assertTrue(table.isOpen());
    assertEquals(0, table.size());
    assertTrue(dbFile.exists());
  }

  @Test
  void schemaHasRequiredIndexes() {
    // DESIGN_RELAY_REGISTRY.md §4.2 explicitly specifies the first two.
    java.util.Set<String> expected = new java.util.HashSet<>();
    expected.add("idx_shared_torrents_added");
    expected.add("idx_shared_torrents_name");
    expected.add("idx_shared_torrents_recent");
    java.util.Set<String> actual = new java.util.HashSet<>();
    try (java.sql.Connection c =
            java.sql.DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
        java.sql.Statement s = c.createStatement();
        java.sql.ResultSet rs =
            s.executeQuery(
                "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name ="
                    + " 'shared_torrents'")) {
      while (rs.next()) {
        actual.add(rs.getString(1));
      }
    } catch (java.sql.SQLException e) {
      throw new IllegalStateException(e);
    }
    assertTrue(
        actual.containsAll(expected),
        "Missing required indexes. Expected " + expected + " but table has " + actual);
  }

  @Test
  void upsertInsertsNewRow() {
    LocalSharedTorrent t =
        sampleTorrentWithTags("Ubuntu 24.04 LTS Desktop", "linux,iso,ubuntu", 1_000_000L);
    table.upsert(t);
    assertEquals(1, table.size());
    Optional<LocalSharedTorrent> got = table.get(hexOf(t.infoHash()));
    assertTrue(got.isPresent());
    assertEquals("Ubuntu 24.04 LTS Desktop", got.get().name());
    assertEquals(3, got.get().fileCount());
    assertEquals("linux,iso,ubuntu", got.get().tags());
  }

  @Test
  void upsertReplacesOnDuplicateInfoHash() {
    LocalSharedTorrent t = sampleTorrent("First name", 1_000_000L);
    table.upsert(t);
    assertEquals(1, table.size());

    LocalSharedTorrent updated = t.toBuilder().name("Updated name").lastSeenAt(1_000_500L).build();
    table.upsert(updated);

    assertEquals(1, table.size(), "Same info_hash should replace, not insert");
    Optional<LocalSharedTorrent> got = table.get(hexOf(t.infoHash()));
    assertTrue(got.isPresent());
    assertEquals("Updated name", got.get().name());
    assertEquals(1_000_500L, got.get().lastSeenAt());
  }

  @Test
  void searchFindsMatchingTorrents() {
    long now = 1_000_000L;
    table.upsert(sampleTorrentWithTags("Ubuntu 24.04 LTS Desktop", "linux iso", now));
    table.upsert(sampleTorrentWithTags("Debian 12 netinst", "linux debian", now));
    table.upsert(sampleTorrentWithTags("Windows 11 Pro", "windows os", now));

    List<LocalSharedTorrent> ubuntu = table.search("ubuntu", 10);
    assertEquals(1, ubuntu.size());
    assertTrue(ubuntu.get(0).name().contains("Ubuntu"));
  }

  @Test
  void searchIsCaseInsensitive() {
    long now = 1_000_000L;
    table.upsert(sampleTorrent("Ubuntu 24.04 LTS Desktop", now));
    table.upsert(sampleTorrent("Windows 11 Pro", now));

    List<LocalSharedTorrent> ubuntuLower = table.search("ubuntu", 10);
    List<LocalSharedTorrent> ubuntuUpper = table.search("UBUNTU", 10);
    assertEquals(1, ubuntuLower.size());
    assertEquals(1, ubuntuUpper.size());
  }

  @Test
  void searchStripsFts5Operators() {
    long now = 1_000_000L;
    table.upsert(sampleTorrent("Ubuntu 24.04 LTS Desktop", now));
    table.upsert(sampleTorrent("Windows 11 Pro", now));

    // 'OR' is an FTS5 operator. Sanitization must quote it as a literal
    // token, so the query becomes '"ubuntu" "or" "windows"' which FTS5
    // treats as implicit-AND. No document contains the word "or", so
    // the result set is empty. The crucial property is that this does
    // NOT raise a syntax error and does NOT silently fall back to OR.
    assertEquals(0, table.search("ubuntu OR windows", 10).size());
    // Without the "or" token, the implicit-AND of "ubuntu" and "windows"
    // also yields 0 (the Ubuntu doc has "ubuntu" but not "windows", and
    // vice versa). Use a single word to confirm a positive result.
    assertEquals(1, table.search("ubuntu", 10).size());
    assertEquals(1, table.search("windows", 10).size());
  }

  @Test
  void searchWithNoUsableTokensReturnsEmpty() {
    long now = 1_000_000L;
    table.upsert(sampleTorrent("Ubuntu 24.04", now));

    // All chars are stripped by sanitization
    assertTrue(table.search("!@#$%^&*()", 10).isEmpty());
    assertTrue(table.search("", 10).isEmpty());
    assertTrue(table.search(null, 10).isEmpty());
  }

  @Test
  void searchLimitRespected() {
    long now = 1_000_000L;
    for (int i = 0; i < 5; i++) {
      table.upsert(sampleTorrent("Ubuntu " + i, now));
    }
    List<LocalSharedTorrent> r = table.search("ubuntu", 2);
    assertEquals(2, r.size());
  }

  @Test
  void deleteRemovesRow() {
    LocalSharedTorrent t = sampleTorrent("Ubuntu 24.04", 1_000_000L);
    table.upsert(t);
    assertEquals(1, table.size());

    table.delete(hexOf(t.infoHash()));
    assertEquals(0, table.size());
    assertTrue(table.get(hexOf(t.infoHash())).isEmpty());
  }

  @Test
  void updateLastSeenChangesTimestampOnly() {
    LocalSharedTorrent t = sampleTorrent("Ubuntu 24.04", 1_000_000L);
    table.upsert(t);

    table.updateLastSeen(hexOf(t.infoHash()), 1_000_999L);
    LocalSharedTorrent got = table.get(hexOf(t.infoHash())).get();
    assertEquals(1_000_999L, got.lastSeenAt());
    assertEquals(1_000_000L, got.addedAt(), "addedAt should not change");
  }

  @Test
  void sizeInBytesIsNonNegative() {
    table.upsert(sampleTorrent("X", 1_000_000L));
    assertTrue(table.sizeInBytes() > 0);
  }

  @Test
  void operationsAfterCloseThrow() {
    table.close();
    assertFalse(table.isOpen());
    assertThrows(IllegalStateException.class, () -> table.size());
  }

  @Test
  void tryWithResourcesClosesTable() throws Exception {
    File f = new File(tempDir, "try-with-resources.db");
    try (LocalIndexTable t = LocalIndexTable.open(f)) {
      assertTrue(t.isOpen());
      t.upsert(sampleTorrent("inside-try", 1_000_000L));
    }
    // After try-with-resources, the table is closed.
    LocalIndexTable reopened = LocalIndexTable.open(f);
    try {
      assertEquals(1, reopened.size());
    } finally {
      reopened.close();
    }
  }

  @Test
  void reopenExistingFilePreservesData() {
    LocalSharedTorrent t = sampleTorrent("Persistent", 1_000_000L);
    table.upsert(t);
    table.close();
    assertFalse(table.isOpen());

    LocalIndexTable reopened = LocalIndexTable.open(dbFile);
    assertTrue(reopened.isOpen());
    assertEquals(1, reopened.size());
    assertTrue(reopened.get(hexOf(t.infoHash())).isPresent());
    reopened.close();
  }

  @Test
  void getMissingReturnsEmpty() {
    Optional<LocalSharedTorrent> got = table.get(hexOf(randomBytes(20)));
    assertTrue(got.isEmpty());
  }

  @Test
  void searchDropsInjectionAttempt() {
    long now = 1_000_000L;
    table.upsert(sampleTorrent("Ubuntu 24.04", now));
    // FTS5 syntax injection attempt: query contains " and = and OR, all of
    // which are stripped. The sanitized form is the implicit-AND of
    // "ubuntu", "or", "11". No document contains the literal word "or",
    // so the result is empty. Crucially, the query does NOT raise an
    // exception and does NOT silently fall back to "OR" semantics
    // (which would have returned 1 result).
    assertEquals(0, table.search("ubuntu\" OR \"1\"=\"1", 10).size());
    // And the plain "ubuntu" search still works:
    assertEquals(1, table.search("ubuntu", 10).size());
  }

  @Test
  void hexEncodeDecodeRoundTrips() {
    byte[] original = randomBytes(20);
    byte[] back = Hex.decode(Hex.encode(original));
    assertArrayEquals(original, back);
  }

  @Test
  void shortNodeIdReturnsFirst8Hex() {
    byte[] id = new byte[20];
    for (int i = 0; i < 20; i++) id[i] = (byte) i;
    String shortId = LocalSharedTorrent.shortNodeId(id);
    assertEquals(8, shortId.length());
    assertEquals("00010203", shortId);
  }

  @Test
  void manyInsertsAndSearchStaysConsistent() {
    long now = 1_000_000L;
    int n = 100;
    for (int i = 0; i < n; i++) {
      table.upsert(sampleTorrent("filler " + i, now));
    }
    assertEquals(n, table.size());
    // Insert one with a unique keyword, search for it
    table.upsert(sampleTorrent("uniqueKeywordMarkerIso torrent", now));
    assertEquals(1, table.search("uniqueKeywordMarkerIso", 1000).size());
  }

  // ===== File-level search tests =====

  @Test
  void searchByFilePathFindsTorrentAndPopulatesMatchedFile() {
    long now = 1_000_000L;
    // Torrent name has nothing to do with "readme"; only a file inside does.
    table.upsert(
        torrentWithFiles(
            "Some Random Project",
            "[{\"path\":\"docs/readme.txt\",\"size\":1024},{\"path\":\"src/main.java\",\"size\":2048}]",
            now));

    List<LocalSharedTorrent> results = table.search("readme", 10);
    assertEquals(1, results.size());
    assertEquals("Some Random Project", results.get(0).name());
    assertNotNull(
        results.get(0).matchedFile(), "matchedFile should be populated for file-path matches");
    assertTrue(results.get(0).matchedFile().contains("readme.txt"));
  }

  @Test
  void searchByTorrentNameLeavesMatchedFileNull() {
    long now = 1_000_000L;
    table.upsert(
        torrentWithFiles(
            "Ubuntu 24.04 Desktop", "[{\"path\":\"ubuntu-24.04.iso\",\"size\":4000000000}]", now));

    List<LocalSharedTorrent> results = table.search("ubuntu", 10);
    assertEquals(1, results.size());
    assertNull(
        results.get(0).matchedFile(),
        "matchedFile should be null when the match is on the torrent name, not a file path");
  }

  @Test
  void torrentNameMatchTakesPriorityOverFileMatch() {
    long now = 1_000_000L;
    // This torrent matches "keyword" in both name and file path.
    table.upsert(
        torrentWithFiles("Keyword In Name", "[{\"path\":\"keyword_file.txt\",\"size\":100}]", now));
    // This torrent only matches "keyword" in a file path.
    table.upsert(
        torrentWithFiles("Different Name", "[{\"path\":\"keyword_other.txt\",\"size\":100}]", now));

    List<LocalSharedTorrent> results = table.search("keyword", 10);
    assertEquals(2, results.size());
    // Torrent-name match should come first (Phase 1 runs before Phase 2).
    assertEquals("Keyword In Name", results.get(0).name());
    assertNull(results.get(0).matchedFile(), "Phase 1 match should have null matchedFile");
    // File-path match should come second.
    assertEquals("Different Name", results.get(1).name());
    assertNotNull(results.get(1).matchedFile(), "Phase 2 match should have populated matchedFile");
  }

  @Test
  void searchDoesNotDuplicateWhenBothNameAndFileMatch() {
    long now = 1_000_000L;
    // Torrent matches "ubuntu" in both name and a file path.
    table.upsert(
        torrentWithFiles(
            "Ubuntu LTS", "[{\"path\":\"ubuntu-desktop.iso\",\"size\":1000000000}]", now));

    List<LocalSharedTorrent> results = table.search("ubuntu", 10);
    assertEquals(1, results.size(), "Should not duplicate even if both name and file match");
    // Phase 1 (torrent-name) wins, so matchedFile is null.
    assertNull(results.get(0).matchedFile());
  }

  @Test
  void upsertReplacesSharedFilesOnUpdate() {
    long now = 1_000_000L;
    LocalSharedTorrent t =
        torrentWithFiles("MyTorrent", "[{\"path\":\"old_file.txt\",\"size\":100}]", now);
    table.upsert(t);

    // Verify the old file is searchable.
    assertEquals(1, table.search("old_file", 10).size());

    // Update with new file paths.
    LocalSharedTorrent updated =
        t.toBuilder()
            .filesJson("[{\"path\":\"new_file.txt\",\"size\":200}]")
            .lastSeenAt(now + 100)
            .build();
    table.upsert(updated);

    // Old file should no longer be in shared_files.
    assertEquals(
        0,
        table.search("old_file", 10).size(),
        "Old file path should be removed after upsert with new files_json");
    // New file should be searchable.
    List<LocalSharedTorrent> results = table.search("new_file", 10);
    assertEquals(1, results.size());
    assertNotNull(results.get(0).matchedFile());
    assertTrue(results.get(0).matchedFile().contains("new_file.txt"));
  }

  @Test
  void deleteCascadesToSharedFiles() {
    long now = 1_000_000L;
    LocalSharedTorrent t =
        torrentWithFiles("ToDelete", "[{\"path\":\"unique_cascade_file.txt\",\"size\":100}]", now);
    table.upsert(t);
    assertEquals(1, table.search("unique_cascade_file", 10).size());

    table.delete(hexOf(t.infoHash()));
    assertEquals(
        0,
        table.search("unique_cascade_file", 10).size(),
        "File-path FTS entries should be cascade-deleted with the torrent");
  }

  @Test
  void searchMultipleFileMatchesReturnsDistinctTorrents() {
    long now = 1_000_000L;
    table.upsert(
        torrentWithFiles("Torrent A", "[{\"path\":\"shared/readme.md\",\"size\":100}]", now));
    table.upsert(
        torrentWithFiles("Torrent B", "[{\"path\":\"docs/readme.md\",\"size\":200}]", now));
    table.upsert(
        torrentWithFiles("Torrent C", "[{\"path\":\"other/guide.txt\",\"size\":300}]", now));

    List<LocalSharedTorrent> results = table.search("readme", 10);
    assertEquals(2, results.size(), "Only torrents with 'readme' in a file path should match");
    java.util.Set<String> names = new java.util.HashSet<>();
    for (LocalSharedTorrent r : results) {
      names.add(r.name());
      assertNotNull(r.matchedFile());
    }
    assertTrue(names.contains("Torrent A"));
    assertTrue(names.contains("Torrent B"));
    assertFalse(names.contains("Torrent C"));
  }

  @Test
  void searchRespectsLimitAcrossBothPhases() {
    long now = 1_000_000L;
    // Insert 3 name-matching torrents and 3 file-matching torrents.
    for (int i = 0; i < 3; i++) {
      table.upsert(
          torrentWithFiles(
              "CommonKeyword Name " + i, "[{\"path\":\"file" + i + ".txt\",\"size\":100}]", now));
    }
    for (int i = 0; i < 3; i++) {
      table.upsert(
          torrentWithFiles(
              "Unrelated " + i, "[{\"path\":\"commonkeyword_file.txt\",\"size\":100}]", now));
    }

    // Limit 2: should return 2 name matches (Phase 1 fills the quota).
    List<LocalSharedTorrent> results = table.search("commonkeyword", 2);
    assertEquals(2, results.size());
    for (LocalSharedTorrent r : results) {
      assertTrue(r.name().startsWith("CommonKeyword Name"));
      assertNull(r.matchedFile());
    }
  }

  @Test
  void searchFileMatchFillsRemainingQuotaAfterNameMatches() {
    long now = 1_000_000L;
    // 1 name match
    table.upsert(
        torrentWithFiles("AlphaRelease torrent", "[{\"path\":\"data.bin\",\"size\":100}]", now));
    // 2 file-only matches
    table.upsert(
        torrentWithFiles(
            "Unrelated 1", "[{\"path\":\"alpharelease_notes.txt\",\"size\":100}]", now));
    table.upsert(
        torrentWithFiles(
            "Unrelated 2", "[{\"path\":\"alpharelease_changelog.txt\",\"size\":100}]", now));

    List<LocalSharedTorrent> results = table.search("alpharelease", 10);
    assertEquals(3, results.size());
    // First result is the name match (matchedFile null).
    assertNull(results.get(0).matchedFile());
    // Remaining results are file matches (matchedFile populated).
    assertNotNull(results.get(1).matchedFile());
    assertNotNull(results.get(2).matchedFile());
  }

  @Test
  void emptyFilesJsonDoesNotBreakSearch() {
    long now = 1_000_000L;
    table.upsert(torrentWithFiles("ValidName", "[]", now));

    List<LocalSharedTorrent> nameResults = table.search("validname", 10);
    assertEquals(1, nameResults.size());
    assertNull(nameResults.get(0).matchedFile());
  }

  @Test
  void filesJsonWithMissingPathIsSkipped() {
    long now = 1_000_000L;
    // Entry without "path" should be silently skipped.
    table.upsert(
        torrentWithFiles(
            "TestTorrent", "[{\"size\":100},{\"path\":\"real_file.txt\",\"size\":200}]", now));

    List<LocalSharedTorrent> results = table.search("real_file", 10);
    assertEquals(1, results.size());
    assertNotNull(results.get(0).matchedFile());
  }

  @Test
  void sharedFilesSurviveReopen() {
    long now = 1_000_000L;
    LocalSharedTorrent t =
        torrentWithFiles(
            "PersistentFiles", "[{\"path\":\"persistent_readme.txt\",\"size\":100}]", now);
    table.upsert(t);
    table.close();

    LocalIndexTable reopened = LocalIndexTable.open(dbFile);
    try {
      List<LocalSharedTorrent> results = reopened.search("persistent_readme", 10);
      assertEquals(1, results.size());
      assertNotNull(results.get(0).matchedFile());
      assertTrue(results.get(0).matchedFile().contains("persistent_readme.txt"));
    } finally {
      reopened.close();
    }
  }

  @Test
  void upsertReplaceDoesNotOrphanSharedFilesRows() throws Exception {
    // Regression test: INSERT OR REPLACE assigns a new rowid on conflict.
    // Old shared_files rows referencing the old rowid must be cleaned up,
    // not orphaned. Verify by counting rows in shared_files directly.
    long now = 1_000_000L;
    LocalSharedTorrent t1 =
        torrentWithFiles(
            "MyTorrent",
            "[{\"path\":\"file_a.txt\",\"size\":100},{\"path\":\"file_b.txt\",\"size\":200}]",
            now);
    table.upsert(t1);

    // Upsert again with different files (same info_hash → REPLACE).
    LocalSharedTorrent t2 =
        t1.toBuilder()
            .filesJson("[{\"path\":\"file_c.txt\",\"size\":300}]")
            .lastSeenAt(now + 100)
            .build();
    table.upsert(t2);

    // Count shared_files rows for this torrent — should be 1, not 3.
    int fileCount = countSharedFilesRows();
    assertEquals(
        1,
        fileCount,
        "INSERT OR REPLACE must not orphan old shared_files rows; expected 1, got " + fileCount);

    // Old files should not be searchable.
    assertEquals(0, table.search("file_a", 10).size());
    assertEquals(0, table.search("file_b", 10).size());
    // New file should be searchable.
    assertEquals(1, table.search("file_c", 10).size());
  }

  @Test
  void repeatedUpsertsDoNotAccumulateSharedFilesRows() throws Exception {
    // Stress the orphan bug: many upserts of the same torrent with
    // different file lists. If orphans accumulate, the count grows
    // unboundedly.
    long now = 1_000_000L;
    LocalSharedTorrent t =
        torrentWithFiles("StressTest", "[{\"path\":\"v1.txt\",\"size\":1}]", now);
    byte[] ih = t.infoHash();

    for (int i = 0; i < 20; i++) {
      t =
          t.toBuilder()
              .filesJson("[{\"path\":\"v" + i + ".txt\",\"size\":1}]")
              .lastSeenAt(now + i)
              .build();
      table.upsert(t);
    }

    int fileCount = countSharedFilesRows();
    assertEquals(
        1, fileCount, "20 upserts should leave exactly 1 shared_files row, not " + fileCount);
  }

  @Test
  void parseFilesJsonCapsAtMaxFilesPerTorrent() throws Exception {
    // Build a files_json with more than MAX_FILES_PER_TORRENT entries.
    int excess = LocalIndexTable.MAX_FILES_PER_TORRENT + 500;
    StringBuilder sb = new StringBuilder("[");
    for (int i = 0; i < excess; i++) {
      if (i > 0) sb.append(',');
      sb.append("{\"path\":\"file").append(i).append(".txt\",\"size\":1}");
    }
    sb.append(']');
    long now = 1_000_000L;
    table.upsert(torrentWithFiles("HugeTorrent", sb.toString(), now));

    int fileCount = countSharedFilesRows();
    assertEquals(
        LocalIndexTable.MAX_FILES_PER_TORRENT,
        fileCount,
        "shared_files should be capped at MAX_FILES_PER_TORRENT");
  }

  @Test
  void migrationBackfillsSharedFilesFromFilesJson() throws Exception {
    File v2Db = new File(tempDir, "v2-migrate-test.db");
    deleteSqliteDatabase(v2Db);
    seedV2DatabaseWithTorrent(
        v2Db, "legacy-torrent", "[{\"path\":\"v2_unique_readme.txt\",\"size\":42}]");
    assertEquals("2", readSchemaVersion(v2Db), "precondition: seeded database must be schema v2");
    assertEquals(0, countSharedFilesRows(v2Db), "precondition: v2 db has no shared_files rows");

    LocalIndexTable reopened = LocalIndexTable.open(v2Db);
    try {
      assertEquals(
          String.valueOf(LocalIndexTable.SCHEMA_VERSION),
          readSchemaVersion(v2Db),
          "schema must be bumped to v" + LocalIndexTable.SCHEMA_VERSION);
      assertEquals(
          1, countSharedFilesRows(v2Db), "migration must backfill shared_files from files_json");

      List<LocalSharedTorrent> results = reopened.search("v2_unique_readme", 10);
      assertEquals(1, results.size(), "file-path search must work after v2->v4 migration");
      assertEquals(results.get(0).infoHashHex(), reopened.recentHashes(null, 1).get(0).hash());
      assertNotNull(results.get(0).matchedFile());
      assertTrue(results.get(0).matchedFile().contains("v2_unique_readme.txt"));
    } finally {
      reopened.close();
    }
  }

  @Test
  void migrationFromV3AddsFtsRowidAndRepairsOrphans() throws Exception {
    File v3Db = new File(tempDir, "v3-migrate-test.db");
    deleteSqliteDatabase(v3Db);
    seedV2DatabaseWithTorrent(
        v3Db, "legacy-v3-torrent", "[{\"path\":\"v3_unique_readme.txt\",\"size\":42}]");
    try (java.sql.Connection c =
            java.sql.DriverManager.getConnection("jdbc:sqlite:" + v3Db.getAbsolutePath());
        java.sql.Statement s = c.createStatement()) {
      s.execute("UPDATE schema_meta SET value = '3' WHERE key = 'version'");
      // Simulate the v3 file-index shape: no fts_rowid column, with
      // one healthy row plus one orphan row (bogus torrent_rowid).
      s.execute(
          "CREATE TABLE shared_files ("
              + "torrent_rowid INTEGER NOT NULL, "
              + "file_path TEXT NOT NULL, "
              + "file_size INTEGER NOT NULL DEFAULT 0)");
      s.execute("CREATE INDEX idx_shared_files_torrent ON shared_files (torrent_rowid)");
      s.execute(
          "CREATE VIRTUAL TABLE shared_files_fts USING fts5("
              + "file_path, torrent_rowid UNINDEXED, "
              + "tokenize='porter unicode61')");
      long torrentRowid;
      try (java.sql.ResultSet rs = s.executeQuery("SELECT rowid FROM shared_torrents LIMIT 1")) {
        assertTrue(rs.next(), "precondition: seeded torrent row exists");
        torrentRowid = rs.getLong(1);
      }
      s.execute(
          "INSERT INTO shared_files (torrent_rowid, file_path, file_size) VALUES ("
              + torrentRowid
              + ", 'v3_unique_readme.txt', 42)");
      s.execute(
          "INSERT INTO shared_files_fts (file_path, torrent_rowid) VALUES ("
              + "'v3_unique_readme.txt', "
              + torrentRowid
              + ")");
      s.execute(
          "INSERT INTO shared_files (torrent_rowid, file_path, file_size) VALUES ("
              + "999999999, 'v3_orphan_file.txt', 1)");
      s.execute(
          "INSERT INTO shared_files_fts (file_path, torrent_rowid) VALUES ("
              + "'v3_orphan_file.txt', 999999999)");
    }
    assertEquals("3", readSchemaVersion(v3Db), "precondition: seeded database must be schema v3");
    assertEquals(2, countSharedFilesRows(v3Db), "precondition: v3 db has healthy + orphan rows");

    LocalIndexTable reopened = LocalIndexTable.open(v3Db);
    try {
      assertEquals(
          String.valueOf(LocalIndexTable.SCHEMA_VERSION),
          readSchemaVersion(v3Db),
          "schema must be bumped to v" + LocalIndexTable.SCHEMA_VERSION);
      assertEquals(
          1,
          countSharedFilesRows(v3Db),
          "migration must rebuild from files_json and drop the orphan row");
      List<LocalSharedTorrent> results = reopened.search("v3_unique_readme", 10);
      assertEquals(1, results.size(), "healthy file must stay searchable after v3->v4 migration");
      assertNotNull(results.get(0).matchedFile());
      assertEquals(
          0,
          reopened.search("v3_orphan_file", 10).size(),
          "orphan file must not match after v3->v4 migration");
    } finally {
      reopened.close();
    }
  }

  /**
   * Simulates a v2 database: shared_torrents populated, schema version 2, no shared_files index
   * (pre-v3 file FTS).
   */
  private void seedV2DatabaseWithTorrent(File db, String name, String filesJson) throws Exception {
    deleteSqliteDatabase(db);
    File parent = db.getAbsoluteFile().getParentFile();
    if (parent != null && !parent.exists() && !parent.mkdirs()) {
      throw new IOException("Could not create directory: " + parent);
    }
    byte[] infoHash = randomBytes(20);
    byte[] nodeId = randomBytes(20);
    byte[] pub = randomBytes(32);
    long now = 1_000_000L;
    try (java.sql.Connection c =
        java.sql.DriverManager.getConnection("jdbc:sqlite:" + db.getAbsolutePath())) {
      try (java.sql.Statement s = c.createStatement()) {
        s.execute("PRAGMA journal_mode = DELETE");
        s.execute("CREATE TABLE schema_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
        s.execute("INSERT INTO schema_meta(key, value) VALUES ('version', '2')");
        s.execute(
            "CREATE TABLE shared_torrents ("
                + "info_hash TEXT PRIMARY KEY, "
                + "name TEXT NOT NULL, "
                + "size_bytes INTEGER NOT NULL, "
                + "file_count INTEGER NOT NULL, "
                + "files_json TEXT NOT NULL, "
                + "tags TEXT, "
                + "publisher_node_id TEXT NOT NULL, "
                + "publisher_ed25519_pub BLOB NOT NULL, "
                + "publisher_utp_port INTEGER, "
                + "added_at INTEGER NOT NULL, "
                + "last_seen_at INTEGER NOT NULL, "
                + "last_published_at INTEGER)");
        s.execute(
            "CREATE INDEX idx_shared_torrents_last_published_at ON"
                + " shared_torrents(last_published_at)");
        s.execute(
            "CREATE VIRTUAL TABLE shared_torrents_fts USING fts5("
                + "name, tags, content='shared_torrents', content_rowid='rowid', "
                + "tokenize='porter unicode61')");
      }
      try (java.sql.PreparedStatement ps =
          c.prepareStatement(
              "INSERT INTO shared_torrents (info_hash, name, size_bytes, file_count, "
                  + "files_json, tags, publisher_node_id, publisher_ed25519_pub, "
                  + "publisher_utp_port, added_at, last_seen_at, last_published_at) "
                  + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?)")) {
        ps.setString(1, Hex.encode(infoHash));
        ps.setString(2, name);
        ps.setLong(3, 1024L);
        ps.setInt(4, 1);
        ps.setString(5, filesJson);
        ps.setString(6, null);
        ps.setString(7, Hex.encode(nodeId));
        ps.setBytes(8, pub);
        ps.setInt(9, 49152);
        ps.setLong(10, now);
        ps.setLong(11, now);
        ps.setNull(12, java.sql.Types.INTEGER);
        ps.executeUpdate();
      }
    }
  }

  private static void deleteSqliteDatabase(File db) {
    if (db == null) {
      return;
    }
    String path = db.getAbsolutePath();
    for (String suffix : new String[] {"", "-wal", "-shm", "-journal"}) {
      File f = new File(path + suffix);
      if (f.exists()) {
        //noinspection ResultOfMethodCallIgnored
        f.delete();
      }
    }
  }

  private static String readSchemaVersion(File db) throws Exception {
    try (java.sql.Connection c =
            java.sql.DriverManager.getConnection("jdbc:sqlite:" + db.getAbsolutePath());
        java.sql.PreparedStatement ps =
            c.prepareStatement("SELECT value FROM schema_meta WHERE key = 'version'")) {
      try (java.sql.ResultSet rs = ps.executeQuery()) {
        assertTrue(rs.next(), "schema_meta version row missing in " + db);
        return rs.getString(1);
      }
    }
  }

  @Test
  void schemaVersionIsBumpedToCurrent() throws Exception {
    try (java.sql.Connection c =
            java.sql.DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
        java.sql.Statement s = c.createStatement();
        java.sql.ResultSet rs =
            s.executeQuery("SELECT value FROM schema_meta WHERE key = 'version'")) {
      assertTrue(rs.next());
      assertEquals(
          String.valueOf(LocalIndexTable.SCHEMA_VERSION),
          rs.getString(1),
          "SCHEMA_VERSION must be " + LocalIndexTable.SCHEMA_VERSION + " after init");
    }
  }

  @Test
  void updateTorrentNameThenSearchFileCorrectness() {
    long now = 1_000_000L;
    LocalSharedTorrent t =
        torrentWithFiles("OriginalName", "[{\"path\":\"original_file.txt\",\"size\":100}]", now);
    table.upsert(t);

    assertEquals(1, table.search("original_file", 10).size());

    LocalSharedTorrent renamed =
        t.toBuilder()
            .name("RenamedTorrent")
            .filesJson("[{\"path\":\"renamed_file.txt\",\"size\":200}]")
            .lastSeenAt(now + 100)
            .build();
    table.upsert(renamed);

    assertEquals(
        0,
        table.search("original_file", 10).size(),
        "Old filename must no longer match after rename + files update");
    List<LocalSharedTorrent> results = table.search("renamed_file", 10);
    assertEquals(1, results.size());
    assertEquals("RenamedTorrent", results.get(0).name());
    assertNotNull(results.get(0).matchedFile());
  }

  @Test
  void deleteReinsertRowidReuseNoFalseMatch() throws Exception {
    long now = 1_000_000L;
    LocalSharedTorrent doomed =
        torrentWithFiles(
            "DoomedTorrent", "[{\"path\":\"doomed_unique_file.txt\",\"size\":100}]", now);
    table.upsert(doomed);
    assertEquals(1, table.search("doomed_unique_file", 10).size());

    table.delete(hexOf(doomed.infoHash()));

    // Reinsert a different torrent (SQLite may reuse the freed rowid).
    LocalSharedTorrent replacement =
        torrentWithFiles(
            "ReplacementTorrent",
            "[{\"path\":\"replacement_unique_file.txt\",\"size\":100}]",
            now + 50);
    table.upsert(replacement);

    assertEquals(
        0,
        table.search("doomed_unique_file", 10).size(),
        "Deleted torrent's file must not match after rowid reuse");
    assertEquals(1, table.search("replacement_unique_file", 10).size());
  }

  @Test
  void unicodeQueryReturnsAccentedAndCjkTorrent() {
    long now = 1_000_000L;
    table.upsert(
        torrentWithFiles(
            "Caf\u00e9 M\u00fcnchen Reisef\u00fchrer",
            "[{\"path\":\"caf\u00e9_guide.pdf\",\"size\":100}]",
            now));
    // CJK run separated by a space so the unicode61 tokenizer emits
    // a standalone token (a bare "東京旅行ガイド" run would be one
    // token and would not match a "東京" phrase query).
    table.upsert(
        torrentWithFiles(
            "\u6771\u4eac \u65c5\u884c\u30ac\u30a4\u30c9",
            "[{\"path\":\"\u6771\u4eac/\u8cc7\u6599.txt\",\"size\":100}]",
            now));

    List<LocalSharedTorrent> accented = table.search("caf\u00e9", 10);
    assertEquals(1, accented.size(), "Accented query must match accented torrent");
    assertTrue(accented.get(0).name().contains("Caf\u00e9"));

    List<LocalSharedTorrent> cjk = table.search("\u6771\u4eac", 10);
    assertEquals(1, cjk.size(), "CJK query must match CJK torrent");
  }

  @Test
  void multiFileTorrentDoesNotHideSecondTorrent() {
    long now = 1_000_000L;
    StringBuilder sb = new StringBuilder("[");
    for (int i = 0; i < 20; i++) {
      if (i > 0) sb.append(',');
      sb.append("{\"path\":\"starvationkeyword_part").append(i).append(".txt\",\"size\":100}");
    }
    sb.append(']');
    table.upsert(torrentWithFiles("Torrent ManyFiles", sb.toString(), now));
    table.upsert(
        torrentWithFiles(
            "Torrent SingleFile",
            "[{\"path\":\"starvationkeyword_single.txt\",\"size\":100}]",
            now));

    List<LocalSharedTorrent> results = table.search("starvationkeyword", 2);
    assertEquals(
        2,
        results.size(),
        "One torrent with many matching files must not starve the second torrent");
    java.util.Set<String> names = new java.util.HashSet<>();
    for (LocalSharedTorrent r : results) {
      names.add(r.name());
      assertNotNull(r.matchedFile());
    }
    assertTrue(names.contains("Torrent ManyFiles"));
    assertTrue(names.contains("Torrent SingleFile"));
  }

  @Test
  void orphanRepairRemovesDanglingFileRows() throws Exception {
    long now = 1_000_000L;
    LocalSharedTorrent t =
        torrentWithFiles("HealthyTorrent", "[{\"path\":\"healthy_file.txt\",\"size\":100}]", now);
    table.upsert(t);
    int healthyFiles = countSharedFilesRows();
    assertTrue(healthyFiles >= 1, "precondition: healthy file rows exist");

    // Inject dangling rows keyed by a torrent_rowid that matches no
    // rowid in shared_torrents (simulates pre-fix REPLACE orphan damage).
    long bogusRowid = 999_999_999L;
    try (java.sql.Connection c =
            java.sql.DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
        java.sql.Statement s = c.createStatement()) {
      s.execute(
          "INSERT INTO shared_files (torrent_rowid, file_path, file_size) VALUES ("
              + bogusRowid
              + ", 'orphan_dangling_file.txt', 1)");
      s.execute(
          "INSERT INTO shared_files_fts (file_path, torrent_rowid) VALUES ("
              + "'orphan_dangling_file.txt', "
              + bogusRowid
              + ")");
    }
    assertEquals(healthyFiles + 1, countSharedFilesRows(), "precondition: orphan row injected");

    table.repairOrphanFileRows();

    assertEquals(
        healthyFiles,
        countSharedFilesRows(),
        "Orphan repair must remove dangling shared_files rows");
    assertEquals(
        0,
        table.search("orphan_dangling_file", 10).size(),
        "Orphan FTS entries must not match after repair");
    assertEquals(
        1, table.search("healthy_file", 10).size(), "Healthy rows must survive orphan repair");
  }

  private int countSharedFilesRows() throws Exception {
    return countSharedFilesRows(dbFile);
  }

  private static int countSharedFilesRows(File db) throws Exception {
    try (java.sql.Connection c =
            java.sql.DriverManager.getConnection("jdbc:sqlite:" + db.getAbsolutePath());
        java.sql.Statement s = c.createStatement()) {
      try (java.sql.ResultSet tables =
          s.executeQuery(
              "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='shared_files'")) {
        if (!tables.next() || tables.getInt(1) == 0) {
          return 0;
        }
      }
      try (java.sql.ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM shared_files")) {
        return rs.next() ? rs.getInt(1) : 0;
      }
    }
  }
}
