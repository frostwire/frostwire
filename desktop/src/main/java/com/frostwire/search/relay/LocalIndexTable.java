/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.util.Hex;
import com.frostwire.util.Logger;
import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * SQLite + FTS5 backed table holding every torrent this FrostWire node is sharing (or has seen).
 * Powers the "Local" search engine and the {@code IndexAnnouncement} republisher.
 *
 * <p>Schema (per {@code DESIGN_RELAY_REGISTRY.md} §4.2):
 *
 * <pre>
 * CREATE TABLE shared_torrents (
 *     info_hash              TEXT PRIMARY KEY,
 *     name                   TEXT NOT NULL,
 *     size_bytes             INTEGER NOT NULL,
 *     file_count             INTEGER NOT NULL,
 *     files_json             TEXT NOT NULL,
 *     tags                   TEXT,
 *     publisher_node_id      TEXT NOT NULL,
 *     publisher_ed25519_pub  BLOB NOT NULL,
 *     publisher_utp_port     INTEGER,
 *     added_at               INTEGER NOT NULL,
 *     last_seen_at           INTEGER NOT NULL,
 *     last_published_at      INTEGER
 * );
 * CREATE INDEX idx_shared_torrents_added          ON shared_torrents(added_at);
 * CREATE INDEX idx_shared_torrents_name           ON shared_torrents(name);
 * CREATE INDEX idx_shared_torrents_last_published ON shared_torrents(last_published_at);
 * </pre>
 *
 * plus a contentless FTS5 mirror ({@code shared_torrents_fts}) kept in sync by triggers on
 * insert/update/delete.
 *
 * <p>Note on {@code publisher_utp_port}: libtorrent never publishes a NULL port — 0 means "not
 * currently listening" — so the column is always written with a value and reads return 0 for "no
 * port".
 */
public final class LocalIndexTable implements LocalIndex, AutoCloseable {
  private static final Logger LOG = Logger.getLogger(LocalIndexTable.class);

  /**
   * File name of the shared-torrents database inside the relay home directory; {@link
   * KarmaChainTable#defaultDbFile(File)} puts the karma tables in the same file.
   */
  public static final String DEFAULT_DB_NAME = "frostwire-shared-torrents.db";

  /** Version of the table layout described in the class comment, kept for diagnostics and tests. */
  public static final int SCHEMA_VERSION = 4;

  static final String TABLE = "shared_torrents";
  static final String FTS = "shared_torrents_fts";
  static final String FILES_TABLE = "shared_files";
  static final String FILES_FTS = "shared_files_fts";

  /**
   * Maximum number of file paths indexed per torrent in {@code shared_files}. Prevents unbounded
   * row growth for torrents with tens of thousands of files (e.g. Linux distro piece archives).
   * Excess files are silently truncated.
   */
  static final int MAX_FILES_PER_TORRENT = 10_000;

  private static final String CREATE_TABLE_SQL =
      "CREATE TABLE IF NOT EXISTS "
          + TABLE
          + " ("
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
          + "last_published_at INTEGER"
          + ")";

  private static final String CREATE_FTS_SQL =
      "CREATE VIRTUAL TABLE IF NOT EXISTS "
          + FTS
          + " USING fts5("
          + "name, tags, "
          + "content='"
          + TABLE
          + "', content_rowid='rowid', "
          + "tokenize='porter unicode61'"
          + ")";

  /**
   * Separate table for individual file paths within torrents. Each row is one file, linked to its
   * parent torrent by {@code torrent_rowid} (which corresponds to the torrent's {@code rowid} in
   * {@code shared_torrents}).
   *
   * <p>{@code fts_rowid} stores the rowid of the matching row in {@code shared_files_fts} so FTS
   * cleanup can delete by indexed {@code rowid} instead of scanning on the UNINDEXED {@code
   * torrent_rowid} column.
   *
   * <p>No FK constraint because SQLite does not allow FK references to the implicit {@code rowid}
   * column. Cascade delete is handled manually in {@link #delete(String)}.
   */
  private static final String CREATE_FILES_TABLE_SQL =
      "CREATE TABLE IF NOT EXISTS "
          + FILES_TABLE
          + " ("
          + "torrent_rowid INTEGER NOT NULL, "
          + "file_path TEXT NOT NULL, "
          + "file_size INTEGER NOT NULL DEFAULT 0, "
          + "fts_rowid INTEGER"
          + ")";

  private static final String CREATE_INDEX_FILES_TORRENT_SQL =
      "CREATE INDEX IF NOT EXISTS idx_"
          + FILES_TABLE
          + "_torrent "
          + "ON "
          + FILES_TABLE
          + " (torrent_rowid)";

  /**
   * FTS5 virtual table indexing individual file paths. Uses a standalone FTS5 table (not external
   * content) to avoid trigger and rowid-reuse issues. Stores {@code torrent_rowid} so search
   * results can join back to {@code shared_torrents} without going through {@code shared_files}.
   */
  private static final String CREATE_FILES_FTS_SQL =
      "CREATE VIRTUAL TABLE IF NOT EXISTS "
          + FILES_FTS
          + " USING fts5("
          + "file_path, torrent_rowid UNINDEXED, "
          + "tokenize='porter unicode61'"
          + ")";

  /**
   * Triggers to keep shared_torrents_fts in sync with shared_torrents (external-content FTS5
   * pattern). Each needs a call of its own: the driver runs only the first statement of a string.
   */
  private static final String CREATE_INSERT_TRIGGER_SQL =
      "CREATE TRIGGER IF NOT EXISTS "
          + TABLE
          + "_ai AFTER INSERT ON "
          + TABLE
          + " BEGIN "
          + "INSERT INTO "
          + FTS
          + "(rowid, name, tags) VALUES (new.rowid, new.name, new.tags); "
          + "END";

  private static final String CREATE_DELETE_TRIGGER_SQL =
      "CREATE TRIGGER IF NOT EXISTS "
          + TABLE
          + "_ad AFTER DELETE ON "
          + TABLE
          + " BEGIN "
          + "INSERT INTO "
          + FTS
          + "("
          + FTS
          + ", rowid, name, tags) VALUES('delete', old.rowid, old.name, old.tags); "
          + "END";

  private static final String CREATE_UPDATE_TRIGGER_SQL =
      "CREATE TRIGGER IF NOT EXISTS "
          + TABLE
          + "_au AFTER UPDATE ON "
          + TABLE
          + " WHEN old.name IS NOT new.name OR old.tags IS NOT new.tags BEGIN "
          + "INSERT INTO "
          + FTS
          + "("
          + FTS
          + ", rowid, name, tags) VALUES('delete', old.rowid, old.name, old.tags); "
          + "INSERT INTO "
          + FTS
          + "(rowid, name, tags) VALUES (new.rowid, new.name, new.tags); "
          + "END";

  /**
   * No triggers for shared_files_fts — the FTS5 index is managed manually in {@link
   * #syncSharedFiles} and {@link #delete}. This avoids issues with FTS5 "delete" trigger commands
   * when rowids are reused after INSERT OR REPLACE on shared_torrents.
   */
  private static final String CREATE_META_SQL =
      "CREATE TABLE IF NOT EXISTS schema_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)";

  private static final String CREATE_INDEX_ADDED_SQL =
      "CREATE INDEX IF NOT EXISTS idx_" + TABLE + "_added ON " + TABLE + " (added_at)";

  private static final String CREATE_INDEX_NAME_SQL =
      "CREATE INDEX IF NOT EXISTS idx_" + TABLE + "_name ON " + TABLE + " (name)";

  private static final String CREATE_INDEX_LAST_PUBLISHED_SQL =
      "CREATE INDEX IF NOT EXISTS idx_"
          + TABLE
          + "_last_published_at ON "
          + TABLE
          + " (last_published_at)";

  /** Number of indexed torrents and total bytes of their stored files_json values. */
  public record IndexTotals(long torrents, long filesJsonBytes) {}

  // The desktop opens a single local index. Keep only its counters reachable from crash reporting.
  private static final AtomicReference<IndexTotals> CURRENT = new AtomicReference<>();
  private IndexTotals totals;

  /** Returns the last committed totals without locking or querying SQLite, or null if unknown. */
  public static IndexTotals cachedTotals() {
    return CURRENT.get();
  }

  private void initializeTotals() {
    // SQLite reads octet_length from record metadata without fetching the file lists.
    try (Statement statement = connection.createStatement();
        ResultSet rs =
            statement.executeQuery(
                "SELECT count(*), coalesce(sum(octet_length(files_json)), 0) FROM " + TABLE)) {
      if (rs.next()) {
        totals = new IndexTotals(rs.getLong(1), rs.getLong(2));
      }
    } catch (SQLException e) {
      LOG.warn("Could not read local index totals", e);
    }
    CURRENT.set(totals);
  }

  // Called under the connection lock. An older table must never overwrite a newly opened one.
  private void adjustTotals(long countDelta, long byteDelta) {
    if (totals != null) {
      IndexTotals next =
          new IndexTotals(totals.torrents() + countDelta, totals.filesJsonBytes() + byteDelta);
      CURRENT.compareAndSet(totals, next);
      totals = next;
    }
  }

  private final Connection connection;
  private final File path;
  private final AtomicBoolean open = new AtomicBoolean(false);

  private LocalIndexTable(File dbFile) {
    this.path = dbFile;
    try {
      File parent = dbFile.getAbsoluteFile().getParentFile();
      if (parent != null && !parent.exists() && !parent.mkdirs()) {
        throw new IllegalStateException("Could not create database directory: " + parent);
      }
      String url = "jdbc:sqlite:" + dbFile.getAbsolutePath();
      this.connection = DriverManager.getConnection(url, "SA", "");
      configurePragmas();
      initializeSchema();
      initializeTotals();
      open.set(true);
    } catch (Exception e) {
      throw new IllegalStateException("Failed to open LocalIndexTable at " + dbFile, e);
    }
  }

  /**
   * Opens, creating it when missing, the SQLite database {@code dbFile} in WAL mode and sets up the
   * tables and the FTS5 indexes. All statements go through one JDBC connection and are serialized
   * on it, so the table can be shared between threads.
   *
   * @param dbFile the database file; missing parent directories are created
   * @return the open table
   * @throws IllegalStateException if the file can not be opened or the schema can not be set up
   */
  public static LocalIndexTable open(File dbFile) {
    return new LocalIndexTable(dbFile);
  }

  /** Returns the database file this table was opened on. */
  public File path() {
    return path;
  }

  /**
   * Returns {@code true} until {@link #close()} is called; every data method throws {@link
   * IllegalStateException} once the table is closed.
   */
  public boolean isOpen() {
    return open.get();
  }

  /** Closes the JDBC connection. Safe to call more than once; later calls do nothing. */
  public void close() {
    if (!open.compareAndSet(true, false)) {
      return;
    }
    synchronized (connection) {
      CURRENT.compareAndSet(totals, null);
    }
    try {
      connection.close();
    } catch (Throwable t) {
      LOG.warn("Error closing connection", t);
    }
  }

  /**
   * Inserts the torrent, or overwrites every column of the row with the same info hash, and
   * refreshes its per-file search rows if its files changed or some rows are missing, all in one
   * transaction. An existing row is updated in place so its file index rows stay attached. Rolls
   * back on failure, and closes the table if even that fails.
   *
   * @param t the torrent to store
   * @throws IllegalStateException if the database operation fails or the table is closed
   */
  public void upsert(LocalSharedTorrent t) {
    ensureOpen();
    synchronized (connection) {
      inTransaction("upsert failed for " + t.infoHashHex(), () -> store(t));
    }
  }

  /** The statements of one write. Returns what it adds to the totals, or null for nothing. */
  private interface Write {
    IndexTotals run() throws SQLException;
  }

  /**
   * Runs a write in one transaction. Whatever ends it early, an OutOfMemoryError included, undoes
   * all of it and is thrown on, an SQLException as an IllegalStateException with {@code message}.
   * Caller must hold the connection's lock.
   */
  private void inTransaction(String message, Write write) {
    IndexTotals added;
    try {
      connection.setAutoCommit(false);
      added = write.run();
      connection.commit();
    } catch (SQLException e) {
      undo(e);
      throw new IllegalStateException(message, e);
    } catch (RuntimeException | Error e) {
      undo(e);
      throw e;
    }
    try {
      connection.setAutoCommit(true);
    } catch (SQLException e) {
      LOG.warn("Failed to restore autoCommit", e);
    }
    if (added != null) {
      adjustTotals(added.torrents(), added.filesJsonBytes());
    }
  }

  /**
   * Rolls back after {@code cause}. Restoring auto-commit commits what is pending, so when the
   * rollback fails too the table is closed instead, which drops it. A failure in here never
   * replaces {@code cause}.
   */
  private void undo(Throwable cause) {
    try {
      connection.rollback();
    } catch (Throwable t) {
      if (!alreadyRolledBack(t)) {
        close();
        suppress(cause, t);
        LOG.warn("Closed the local index: a failed write could not be rolled back", t);
        return;
      }
    }
    try {
      connection.setAutoCommit(true);
    } catch (Throwable t) {
      if (!alreadyRolledBack(t)) {
        suppress(cause, t);
      }
    }
  }

  /** SQLite ends the transaction itself after some errors, a full disk for one. */
  private static boolean alreadyRolledBack(Throwable t) {
    return t instanceof SQLException
        && t.getMessage() != null
        && t.getMessage().contains("no transaction is active");
  }

  private static void suppress(Throwable cause, Throwable t) {
    if (t != cause) {
      cause.addSuppressed(t);
    }
  }

  private IndexTotals store(LocalSharedTorrent t) throws SQLException {
    String updateSql =
        "UPDATE "
            + TABLE
            + " SET name = ?, size_bytes = ?, file_count = ?, files_json = ?, tags = ?, "
            + " publisher_node_id = ?, publisher_ed25519_pub = ?, publisher_utp_port = ?, "
            + " added_at = ?, last_seen_at = ?, last_published_at = ? "
            + " WHERE info_hash = ?";
    String insertSql =
        "INSERT INTO "
            + TABLE
            + " (info_hash, name, size_bytes, file_count, files_json, tags, "
            + " publisher_node_id, publisher_ed25519_pub, publisher_utp_port, "
            + " added_at, last_seen_at, last_published_at) "
            + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?)";
    // Preserve rowid: UPDATE in place when the torrent already
    // exists so shared_files/shared_files_fts rows keyed by the
    // stable rowid are never orphaned. INSERT only for new rows.
    TorrentRow previous = lookupTorrent(normalizeHex(t.infoHashHex()));
    boolean filesAreStored = previous != null && filesAreStored(previous.rowid(), t.filesJson());
    if (previous != null) {
      try (PreparedStatement ps = connection.prepareStatement(updateSql)) {
        ps.setString(1, t.name());
        ps.setLong(2, t.sizeBytes());
        ps.setInt(3, t.fileCount());
        ps.setString(4, t.filesJson());
        ps.setString(5, t.tags());
        ps.setString(6, Hex.encode(t.publisherNodeId()));
        ps.setBytes(7, t.publisherEd25519Pub());
        ps.setInt(8, t.publisherUtpPort());
        ps.setLong(9, t.addedAt());
        ps.setLong(10, t.lastSeenAt());
        if (t.lastPublishedAt() != null) {
          ps.setLong(11, t.lastPublishedAt());
        } else {
          ps.setNull(11, Types.INTEGER);
        }
        ps.setString(12, normalizeHex(t.infoHashHex()));
        ps.executeUpdate();
      }
    } else {
      try (PreparedStatement ps = connection.prepareStatement(insertSql)) {
        ps.setString(1, normalizeHex(t.infoHashHex()));
        ps.setString(2, t.name());
        ps.setLong(3, t.sizeBytes());
        ps.setInt(4, t.fileCount());
        ps.setString(5, t.filesJson());
        ps.setString(6, t.tags());
        ps.setString(7, Hex.encode(t.publisherNodeId()));
        ps.setBytes(8, t.publisherEd25519Pub());
        ps.setInt(9, t.publisherUtpPort());
        ps.setLong(10, t.addedAt());
        ps.setLong(11, t.lastSeenAt());
        if (t.lastPublishedAt() != null) {
          ps.setLong(12, t.lastPublishedAt());
        } else {
          ps.setNull(12, Types.INTEGER);
        }
        ps.executeUpdate();
      }
    }
    if (filesAreStored) {
      return null;
    }
    TorrentRow stored =
        syncSharedFiles(normalizeHex(t.infoHashHex()), t.filesJson(), previous != null);
    if (stored == null) {
      return null;
    }
    return new IndexTotals(
        previous == null ? 1 : 0, stored.bytes() - (previous == null ? 0 : previous.bytes()));
  }

  /**
   * Whether the torrent has this same file list, and all of its file rows. The lists are compared
   * by SQLite, so the stored one, which can be many megabytes, is not read into memory.
   */
  private boolean filesAreStored(long torrentRowid, String filesJson) throws SQLException {
    try (PreparedStatement ps =
        connection.prepareStatement(
            "SELECT files_json = ?1, (SELECT count(*) FROM "
                + FILES_TABLE
                + " WHERE torrent_rowid = ?2), (SELECT count(fts_rowid) FROM "
                + FILES_TABLE
                + " WHERE torrent_rowid = ?2) FROM "
                + TABLE
                + " WHERE rowid = ?2")) {
      ps.setString(1, filesJson);
      ps.setLong(2, torrentRowid);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next()
            && rs.getBoolean(1)
            && rs.getInt(2) == rs.getInt(3)
            && rs.getInt(2) == FilesJson.parse(filesJson, MAX_FILES_PER_TORRENT).size();
      }
    }
  }

  /**
   * Replace all rows in {@code shared_files} and {@code shared_files_fts} for the torrent that was
   * just inserted/updated.
   *
   * <p>FTS index is managed manually (standalone FTS5 table, no triggers). Each {@code
   * shared_files} row stores its FTS counterpart's rowid in {@code fts_rowid} so cleanup deletes
   * FTS rows by indexed {@code rowid} instead of scanning the UNINDEXED {@code torrent_rowid}
   * column.
   *
   * @param known whether the torrent was stored before, so that it may have old rows
   */
  private TorrentRow syncSharedFiles(String infoHashHex, String filesJson, boolean known)
      throws SQLException {
    TorrentRow row = lookupTorrent(infoHashHex);
    if (row == null) {
      return null;
    }
    long torrentRowid = row.rowid();
    if (known) {
      deleteSharedFilesByTorrentRowid(torrentRowid);
    }
    // Insert new shared_files rows and FTS entries.
    List<FilesJson.FileEntry> entries = FilesJson.parse(filesJson, MAX_FILES_PER_TORRENT);
    if (entries.isEmpty()) {
      return row;
    }
    try (PreparedStatement insFts =
        connection.prepareStatement(
            "INSERT INTO " + FILES_FTS + " (file_path, torrent_rowid) VALUES (?,?)")) {
      try (PreparedStatement insFile =
          connection.prepareStatement(
              "INSERT INTO "
                  + FILES_TABLE
                  + " (torrent_rowid, file_path, file_size, fts_rowid) VALUES (?,?,?,?)")) {
        for (FilesJson.FileEntry e : entries) {
          insFts.setString(1, e.path());
          insFts.setLong(2, torrentRowid);
          insFts.executeUpdate();
          long ftsRowid = readLastInsertRowid();
          insFile.setLong(1, torrentRowid);
          insFile.setString(2, e.path());
          insFile.setLong(3, e.size());
          insFile.setLong(4, ftsRowid);
          insFile.addBatch();
        }
        insFile.executeBatch();
      }
    }
    return row;
  }

  /**
   * Delete {@code shared_files} + {@code shared_files_fts} rows for one torrent. FTS rows are
   * deleted by their indexed {@code rowid} (read from the stored {@code fts_rowid} column). Only a
   * torrent without file rows, or with rows from before v4, needs a search through all FTS rows,
   * which takes longer the more files are indexed.
   */
  private void deleteSharedFilesByTorrentRowid(long torrentRowid) throws SQLException {
    List<Long> ftsRowids = new ArrayList<>();
    boolean hasLegacyRows = false;
    try (PreparedStatement sel =
        connection.prepareStatement(
            "SELECT fts_rowid FROM " + FILES_TABLE + " WHERE torrent_rowid = ?")) {
      sel.setLong(1, torrentRowid);
      try (ResultSet rs = sel.executeQuery()) {
        while (rs.next()) {
          long id = rs.getLong(1);
          if (rs.wasNull()) {
            hasLegacyRows = true;
          } else {
            ftsRowids.add(id);
          }
        }
      }
    }
    try (PreparedStatement del =
        connection.prepareStatement("DELETE FROM " + FILES_TABLE + " WHERE torrent_rowid = ?")) {
      del.setLong(1, torrentRowid);
      del.executeUpdate();
    }
    if (!ftsRowids.isEmpty()) {
      try (PreparedStatement delFts =
          connection.prepareStatement("DELETE FROM " + FILES_FTS + " WHERE rowid = ?")) {
        for (long id : ftsRowids) {
          delFts.setLong(1, id);
          delFts.addBatch();
        }
        delFts.executeBatch();
      }
    }
    if (ftsRowids.isEmpty() || hasLegacyRows) {
      try (PreparedStatement delFts =
          connection.prepareStatement("DELETE FROM " + FILES_FTS + " WHERE torrent_rowid = ?")) {
        delFts.setLong(1, torrentRowid);
        delFts.executeUpdate();
      }
    }
  }

  /**
   * Last FTS INSERT's rowid on this connection. Called immediately after each {@code
   * shared_files_fts} INSERT, before any other INSERT (including the paired {@code shared_files}
   * row) so the value is exact. Same connection + synchronized discipline makes this safe.
   */
  private long readLastInsertRowid() throws SQLException {
    try (Statement s = connection.createStatement();
        ResultSet rs = s.executeQuery("SELECT last_insert_rowid()")) {
      if (rs.next()) {
        return rs.getLong(1);
      }
    }
    throw new SQLException("Could not obtain shared_files_fts rowid");
  }

  private record TorrentRow(long rowid, long bytes) {}

  /**
   * Resolve the {@code rowid} and stored file list length of the torrent with the given info_hash.
   * Uses an explicit lookup instead of {@code last_insert_rowid()} because FTS5 trigger INSERTs can
   * interfere with the latter.
   */
  private TorrentRow lookupTorrent(String infoHashHex) throws SQLException {
    try (PreparedStatement ps =
        connection.prepareStatement(
            "SELECT rowid, octet_length(files_json) FROM " + TABLE + " WHERE info_hash = ?")) {
      ps.setString(1, infoHashHex);
      try (ResultSet rs = ps.executeQuery()) {
        if (rs.next()) {
          return new TorrentRow(rs.getLong(1), rs.getLong(2));
        }
      }
    }
    return null;
  }

  /**
   * Deletes the torrent with the given info hash together with its per-file search rows, in one
   * transaction. Does nothing when there is no such torrent. Fails like {@link #upsert}.
   *
   * @param infoHashHex the info hash in hex, case-insensitive
   * @throws IllegalStateException if the database operation fails or the table is closed
   */
  public void delete(String infoHashHex) {
    ensureOpen();
    synchronized (connection) {
      inTransaction("delete failed for " + infoHashHex, () -> remove(normalizeHex(infoHashHex)));
    }
  }

  private IndexTotals remove(String infoHashHex) throws SQLException {
    TorrentRow previous = lookupTorrent(infoHashHex);
    if (previous == null) {
      return null;
    }
    deleteSharedFilesByTorrentRowid(previous.rowid());
    try (PreparedStatement ps =
        connection.prepareStatement("DELETE FROM " + TABLE + " WHERE info_hash = ?")) {
      ps.setString(1, infoHashHex);
      return ps.executeUpdate() == 1 ? new IndexTotals(-1, -previous.bytes()) : null;
    }
  }

  /**
   * Looks up one torrent.
   *
   * @param infoHashHex the info hash in hex, case-insensitive
   * @return the stored torrent, or empty when none has that hash
   * @throws IllegalStateException if the database operation fails or the table is closed
   */
  public Optional<LocalSharedTorrent> get(String infoHashHex) {
    ensureOpen();
    String sql =
        "SELECT info_hash, name, size_bytes, file_count, files_json, tags, "
            + "publisher_node_id, publisher_ed25519_pub, publisher_utp_port, "
            + "added_at, last_seen_at, last_published_at "
            + "FROM "
            + TABLE
            + " WHERE info_hash = ?";
    synchronized (connection) {
      try (PreparedStatement ps = connection.prepareStatement(sql)) {
        ps.setString(1, normalizeHex(infoHashHex));
        try (ResultSet rs = ps.executeQuery()) {
          if (rs.next()) {
            return Optional.of(readSummary(rs).filesJson(rs.getString("files_json")).build());
          }
        }
      } catch (SQLException e) {
        throw new IllegalStateException("get failed for " + infoHashHex, e);
      }
    }
    return Optional.empty();
  }

  @Override
  public Optional<LocalSharedTorrent> getSummary(String infoHashHex) {
    ensureOpen();
    String sql =
        "SELECT info_hash, name, size_bytes, file_count, tags, "
            + "publisher_node_id, publisher_ed25519_pub, publisher_utp_port, "
            + "added_at, last_seen_at, last_published_at "
            + "FROM "
            + TABLE
            + " WHERE info_hash = ?";
    synchronized (connection) {
      try (PreparedStatement ps = connection.prepareStatement(sql)) {
        ps.setString(1, normalizeHex(infoHashHex));
        try (ResultSet rs = ps.executeQuery()) {
          return rs.next() ? Optional.of(readSummary(rs).build()) : Optional.empty();
        }
      } catch (SQLException e) {
        throw new IllegalStateException("getSummary failed for " + infoHashHex, e);
      }
    }
  }

  @Override
  public boolean contains(String infoHashHex) {
    ensureOpen();
    synchronized (connection) {
      try (PreparedStatement ps =
          connection.prepareStatement("SELECT 1 FROM " + TABLE + " WHERE info_hash = ?")) {
        ps.setString(1, normalizeHex(infoHashHex));
        try (ResultSet rs = ps.executeQuery()) {
          return rs.next();
        }
      } catch (SQLException e) {
        throw new IllegalStateException("contains failed for " + infoHashHex, e);
      }
    }
  }

  /**
   * Full-text search over the torrent names, followed by the file paths inside torrents. The query
   * is reduced to lower-case letter and digit tokens, each matched as an exact FTS5 phrase. Name
   * matches come first, ordered by bm25 rank; remaining slots are filled with torrents that only
   * match through a file path, ordered by their best matching file, whose path is the result's
   * matched file. A torrent appears at most once.
   *
   * @param query free text typed by the user; a query without any letter or digit gives an empty
   *     list
   * @param limit maximum number of results; values below 1 are treated as 1
   * @return the matches, possibly empty
   * @throws IllegalStateException if the database operation fails or the table is closed
   */
  public List<LocalSharedTorrent> search(String query, int limit) {
    ensureOpen();
    String ftsQuery = sanitizeFtsQuery(query);
    if (ftsQuery.isEmpty()) {
      return new ArrayList<>();
    }
    int cap = Math.max(1, limit);
    List<LocalSharedTorrent> out = new ArrayList<>();
    java.util.Set<String> seen = new java.util.HashSet<>();
    synchronized (connection) {
      // Phase 1: torrent-name FTS matches (matchedFile = null).
      String torrentSql =
          "SELECT s.info_hash, s.name, s.size_bytes, s.file_count, s.tags, "
              + "s.publisher_node_id, s.publisher_ed25519_pub, s.publisher_utp_port, "
              + "s.added_at, s.last_seen_at, s.last_published_at "
              + "FROM "
              + TABLE
              + " s "
              + "JOIN "
              + FTS
              + " ON "
              + FTS
              + ".rowid = s.rowid "
              + "WHERE "
              + FTS
              + " MATCH ? "
              + "ORDER BY bm25("
              + FTS
              + ") "
              + "LIMIT ?";
      try (PreparedStatement ps = connection.prepareStatement(torrentSql)) {
        ps.setString(1, ftsQuery);
        ps.setInt(2, cap);
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            LocalSharedTorrent t = readSummary(rs).build();
            if (seen.add(t.infoHashHex())) {
              out.add(t);
            }
          }
        }
      } catch (SQLException e) {
        throw new IllegalStateException("search (torrent-name) failed for query: " + ftsQuery, e);
      }
      // Phase 2: torrents that match through a file path only (matchedFile = that path).
      if (out.size() < cap) {
        String rowSql =
            "SELECT info_hash, name, size_bytes, file_count, tags, "
                + "publisher_node_id, publisher_ed25519_pub, publisher_utp_port, "
                + "added_at, last_seen_at, last_published_at, "
                + "(SELECT file_path FROM "
                + FILES_FTS
                + " WHERE rowid = ?) AS matched_file "
                + "FROM "
                + TABLE
                + " WHERE rowid = ?";
        try (PreparedStatement ps = connection.prepareStatement(rowSql)) {
          for (FileMatch match : matchFiles(ftsQuery)) {
            if (out.size() >= cap) {
              break;
            }
            ps.setLong(1, match.file);
            ps.setLong(2, match.torrent);
            try (ResultSet rs = ps.executeQuery()) {
              if (rs.next() && !seen.contains(rs.getString("info_hash"))) {
                out.add(readSummary(rs).matchedFile(rs.getString("matched_file")).build());
              }
            }
          }
        } catch (SQLException e) {
          throw new IllegalStateException("search (file-path) failed for query: " + ftsQuery, e);
        }
      }
    }
    return out;
  }

  /** A torrent and its best matching file, which ranks it and is shown for it. */
  private static final class FileMatch {
    final long torrent;
    long file;
    double rank;

    FileMatch(long torrent, long file, double rank) {
      this.torrent = torrent;
      this.file = file;
      this.rank = rank;
    }
  }

  /**
   * Runs the full-text search over the file paths once and keeps the best file of each torrent, in
   * result order. Keeps one small object per torrent, however many of its files match. A lower bm25
   * rank is better, and the first file found wins a tie.
   */
  private List<FileMatch> matchFiles(String ftsQuery) throws SQLException {
    java.util.Map<Long, FileMatch> byTorrent = new java.util.HashMap<>();
    try (PreparedStatement ps =
        connection.prepareStatement(
            "SELECT torrent_rowid, rowid, bm25("
                + FILES_FTS
                + ") FROM "
                + FILES_FTS
                + " WHERE "
                + FILES_FTS
                + " MATCH ? ORDER BY rowid")) {
      ps.setString(1, ftsQuery);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          long torrent = rs.getLong(1);
          double rank = rs.getDouble(3);
          FileMatch match = byTorrent.get(torrent);
          if (match == null) {
            byTorrent.put(torrent, new FileMatch(torrent, rs.getLong(2), rank));
          } else if (rank < match.rank) {
            match.rank = rank;
            match.file = rs.getLong(2);
          }
        }
      }
    }
    List<FileMatch> matches = new ArrayList<>(byTorrent.values());
    matches.sort(
        (a, b) -> a.rank != b.rank ? Double.compare(a.rank, b.rank) : Long.compare(a.file, b.file));
    return matches;
  }

  /**
   * Records that the torrent was (re)announced to the network, by setting its {@code
   * last_published_at}. Database errors are logged, not thrown.
   *
   * @param infoHashHex the info hash in hex, case-insensitive
   * @param timestamp the publication time, in seconds, the same unit {@link #needsRepublish(long,
   *     long)} compares against
   */
  public void markPublished(String infoHashHex, long timestamp) {
    ensureOpen();
    synchronized (connection) {
      try (PreparedStatement ps =
          connection.prepareStatement(
              "UPDATE " + TABLE + " SET last_published_at = ? WHERE info_hash = ?")) {
        ps.setLong(1, timestamp);
        ps.setString(2, normalizeHex(infoHashHex));
        ps.executeUpdate();
      } catch (SQLException e) {
        LOG.warn("markPublished failed for " + infoHashHex, e);
      }
    }
  }

  /**
   * Returns the info hashes whose announcement is due: never published, or last published before
   * {@code nowSec - thresholdSec}.
   *
   * @param nowSec the current time in seconds
   * @param thresholdSec the maximum age in seconds of an announcement before it must be repeated
   * @return the info hashes as stored (lower-case hex); empty on a database error
   */
  public List<String> needsRepublish(long nowSec, long thresholdSec) {
    ensureOpen();
    String sql =
        "SELECT info_hash FROM "
            + TABLE
            + " WHERE last_published_at IS NULL OR last_published_at < ?";
    long cutoff = nowSec - thresholdSec;
    List<String> out = new ArrayList<>();
    synchronized (connection) {
      try (PreparedStatement ps = connection.prepareStatement(sql)) {
        ps.setLong(1, cutoff);
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            out.add(rs.getString(1));
          }
        }
      } catch (SQLException e) {
        LOG.warn("needsRepublish failed", e);
      }
    }
    return out;
  }

  /**
   * Sets {@code last_seen_at} of the torrent, the value that orders {@link #listAll()}. Database
   * errors are logged, not thrown.
   *
   * @param infoHashHex the info hash in hex, case-insensitive
   * @param ts the time the torrent was last seen, in seconds
   */
  public void updateLastSeen(String infoHashHex, long ts) {
    ensureOpen();
    synchronized (connection) {
      try (PreparedStatement ps =
          connection.prepareStatement(
              "UPDATE " + TABLE + " SET last_seen_at = ? WHERE info_hash = ?")) {
        ps.setLong(1, ts);
        ps.setString(2, normalizeHex(infoHashHex));
        ps.executeUpdate();
      } catch (SQLException e) {
        LOG.warn("updateLastSeen failed for " + infoHashHex, e);
      }
    }
  }

  /** Returns the number of torrents stored, or 0 if the count can not be read. */
  public int size() {
    ensureOpen();
    synchronized (connection) {
      try (PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) FROM " + TABLE);
          ResultSet rs = ps.executeQuery()) {
        if (rs.next()) {
          return rs.getInt(1);
        }
      } catch (SQLException e) {
        LOG.warn("size() failed", e);
      }
    }
    return 0;
  }

  @Override
  public List<LocalSharedTorrent> listAll() {
    ensureOpen();
    String sql =
        "SELECT info_hash, name, size_bytes, file_count, tags, "
            + "publisher_node_id, publisher_ed25519_pub, publisher_utp_port, "
            + "added_at, last_seen_at, last_published_at "
            + "FROM "
            + TABLE
            + " ORDER BY last_seen_at DESC";
    List<LocalSharedTorrent> out = new ArrayList<>();
    synchronized (connection) {
      try (PreparedStatement ps = connection.prepareStatement(sql);
          ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          out.add(readSummary(rs).build());
        }
      } catch (SQLException e) {
        LOG.warn("listAll failed", e);
      }
    }
    return out;
  }

  /**
   * Returns the on-disk size in bytes of the database file plus its {@code -wal} and {@code -shm}
   * side files, ignoring those that do not exist.
   */
  public long sizeInBytes() {
    ensureOpen();
    long total = 0;
    if (path.exists()) total += path.length();
    File wal = new File(path.getAbsolutePath() + "-wal");
    if (wal.exists()) total += wal.length();
    File shm = new File(path.getAbsolutePath() + "-shm");
    if (shm.exists()) total += shm.length();
    return total;
  }

  private LocalSharedTorrent.Builder readSummary(ResultSet rs) throws SQLException {
    LocalSharedTorrent.Builder b = new LocalSharedTorrent.Builder();
    b.infoHash(Hex.decode(rs.getString("info_hash")))
        .name(rs.getString("name"))
        .sizeBytes(rs.getLong("size_bytes"))
        .fileCount(rs.getInt("file_count"))
        .tags(rs.getString("tags"))
        .publisherNodeId(Hex.decode(rs.getString("publisher_node_id")))
        .publisherEd25519Pub(rs.getBytes("publisher_ed25519_pub"))
        .publisherUtpPort(rs.getInt("publisher_utp_port"))
        .addedAt(rs.getLong("added_at"))
        .lastSeenAt(rs.getLong("last_seen_at"));
    long lp = rs.getLong("last_published_at");
    if (!rs.wasNull()) {
      b.lastPublishedAt(lp);
    }
    return b;
  }

  private void configurePragmas() throws SQLException {
    try (Statement s = connection.createStatement()) {
      s.execute("PRAGMA journal_mode = WAL");
      s.execute("PRAGMA synchronous = NORMAL");
      s.execute("PRAGMA foreign_keys = ON");
    }
  }

  private void initializeSchema() throws SQLException {
    try (Statement s = connection.createStatement()) {
      s.execute(CREATE_META_SQL);
      s.execute(CREATE_TABLE_SQL);
      s.execute(CREATE_FTS_SQL);
      createTriggers(s);
      s.execute(CREATE_FILES_TABLE_SQL);
      s.execute(CREATE_FILES_FTS_SQL);
      s.execute(CREATE_INDEX_FILES_TORRENT_SQL);
      s.execute(CREATE_INDEX_ADDED_SQL);
      s.execute(CREATE_INDEX_NAME_SQL);
      s.execute(CREATE_INDEX_LAST_PUBLISHED_SQL);
      migrateSchema(s);
      try (PreparedStatement ps =
          connection.prepareStatement(
              "INSERT OR REPLACE INTO schema_meta(key, value) VALUES('version', ?)")) {
        ps.setString(1, String.valueOf(SCHEMA_VERSION));
        ps.executeUpdate();
      }
    }
  }

  /**
   * Creates the missing triggers. Before 7.2.4 only the one for inserts existed, so the name index
   * kept the old names of changed and deleted torrents. It is rebuilt first, since the other
   * triggers damage an index that does not match the table.
   */
  private void createTriggers(Statement s) throws SQLException {
    s.execute(CREATE_INSERT_TRIGGER_SQL);
    try (ResultSet rs =
        s.executeQuery(
            "SELECT 1 FROM sqlite_master WHERE type = 'trigger' AND name = '" + TABLE + "_au'")) {
      if (rs.next()) {
        return;
      }
    }
    s.execute("INSERT INTO " + FTS + "(" + FTS + ") VALUES('rebuild')");
    s.execute(CREATE_DELETE_TRIGGER_SQL);
    s.execute(CREATE_UPDATE_TRIGGER_SQL);
  }

  /**
   * Upgrade older schema versions to the current one.
   *
   * <ul>
   *   <li>v0–v3 → v4: add {@code fts_rowid} to {@code shared_files} when missing, rebuild all file
   *       rows from {@code files_json} (which populates {@code fts_rowid}), then delete orphan file
   *       rows whose {@code torrent_rowid} matches no {@code rowid} in {@code shared_torrents}.
   *   <li>Fresh databases: file tables were just created above with the current shape; backfill and
   *       repair are no-ops.
   * </ul>
   *
   * <p>CREATE TABLE IF NOT EXISTS won't add columns to an existing table, so pre-v4 databases get
   * ALTER TABLE plus a full rebuild of the file index rows.
   */
  private void migrateSchema(Statement s) throws SQLException {
    int oldVersion = readStoredSchemaVersion();
    if (oldVersion >= SCHEMA_VERSION) {
      return;
    }
    if (oldVersion < 4) {
      if (tableExists(FILES_TABLE) && !hasFtsRowidColumn()) {
        s.execute("ALTER TABLE " + FILES_TABLE + " ADD COLUMN fts_rowid INTEGER");
      } else {
        s.execute(CREATE_FILES_TABLE_SQL);
        s.execute(CREATE_FILES_FTS_SQL);
        s.execute(CREATE_INDEX_FILES_TORRENT_SQL);
      }
      backfillSharedFiles();
      repairOrphanFileRows(s);
      if (oldVersion > 0) {
        LOG.info(
            "Migrated LocalIndexTable schema from v"
                + oldVersion
                + " to v"
                + SCHEMA_VERSION
                + " (added fts_rowid, rebuilt shared_files + shared_files_fts tables, repaired orphans)");
      }
    }
  }

  private boolean tableExists(String table) throws SQLException {
    try (PreparedStatement ps =
        connection.prepareStatement(
            "SELECT COUNT(*) FROM sqlite_master WHERE type IN ('table','virtual') AND name = ?")) {
      ps.setString(1, table);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() && rs.getInt(1) > 0;
      }
    }
  }

  private boolean hasFtsRowidColumn() throws SQLException {
    try (PreparedStatement ps =
        connection.prepareStatement(
            "SELECT COUNT(*) FROM pragma_table_info(?) WHERE name = 'fts_rowid'")) {
      ps.setString(1, FILES_TABLE);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() && rs.getInt(1) > 0;
      }
    } catch (SQLException e) {
      // pragma_table_info(?) parameter form unsupported on old
      // SQLite — fall back to PRAGMA without bind parameter.
      try (Statement st = connection.createStatement();
          ResultSet rs = st.executeQuery("PRAGMA table_info(" + FILES_TABLE + ")")) {
        while (rs.next()) {
          if ("fts_rowid".equals(rs.getString("name"))) {
            return true;
          }
        }
      }
      return false;
    }
  }

  /**
   * Delete any {@code shared_files}/{@code shared_files_fts} rows whose {@code torrent_rowid}
   * matches no {@code rowid} in {@code shared_torrents}. Repairs damage from the pre-fix INSERT OR
   * REPLACE rowid churn.
   */
  void repairOrphanFileRows() throws SQLException {
    synchronized (connection) {
      try (Statement s = connection.createStatement()) {
        repairOrphanFileRows(s);
      }
    }
  }

  private void repairOrphanFileRows(Statement s) throws SQLException {
    s.execute(
        "DELETE FROM "
            + FILES_TABLE
            + " WHERE torrent_rowid NOT IN (SELECT rowid FROM "
            + TABLE
            + ")");
    s.execute(
        "DELETE FROM "
            + FILES_FTS
            + " WHERE torrent_rowid NOT IN (SELECT rowid FROM "
            + TABLE
            + ")");
  }

  private int readStoredSchemaVersion() {
    try (PreparedStatement ps =
        connection.prepareStatement("SELECT value FROM schema_meta WHERE key = 'version'")) {
      try (ResultSet rs = ps.executeQuery()) {
        if (rs.next()) {
          String raw = rs.getString(1);
          if (raw != null && !raw.isEmpty()) {
            return Integer.parseInt(raw.trim());
          }
        }
      }
    } catch (SQLException e) {
      LOG.debug("Could not read schema_meta version; assuming 0", e);
    } catch (NumberFormatException e) {
      LOG.warn("Invalid schema_meta version value; assuming 0", e);
    }
    return 0;
  }

  /**
   * Repopulate {@code shared_files} and FTS from existing {@code shared_torrents} rows. Used after
   * a schema upgrade that adds {@code fts_rowid}. Note: syncSharedFiles deletes each torrent's old
   * file rows first, so stale rows without fts_rowid are replaced (the FTS counterparts are removed
   * via the legacy torrent_rowid fallback on that pass).
   */
  private void backfillSharedFiles() {
    try (PreparedStatement ps =
        connection.prepareStatement("SELECT info_hash, files_json FROM " + TABLE)) {
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          String infoHash = rs.getString(1);
          String filesJson = rs.getString(2);
          try {
            syncSharedFiles(infoHash, filesJson, true);
          } catch (SQLException e) {
            LOG.warn("backfillSharedFiles failed for " + infoHash, e);
          }
        }
      }
    } catch (SQLException e) {
      LOG.warn("backfillSharedFiles query failed", e);
    }
  }

  private void ensureOpen() {
    if (!open.get()) {
      throw new IllegalStateException("LocalIndexTable is closed");
    }
  }

  private static String normalizeHex(String hex) {
    return hex == null ? "" : hex.toLowerCase(Locale.ROOT);
  }

  /**
   * Sanitize a free-form user query into a safe FTS5 MATCH expression.
   *
   * <p>Rules:
   *
   * <ul>
   *   <li>Lowercase with {@code Locale.ROOT} (locale-independent).
   *   <li>Keep Unicode letters and digits ({@code Character.isLetterOrDigit}); replace everything
   *       else (including underscore, dot, dash, slash) with a space so token boundaries match the
   *       FTS5 unicode61 tokenizer, which also splits on non-alphanumeric characters. This
   *       preserves accented and CJK queries.
   *   <li>Split on whitespace, discard empty tokens.
   *   <li>Wrap each remaining token in double quotes (phrase token) so FTS5 reserved words like
   *       {@code OR}, {@code AND}, {@code NOT}, {@code NEAR} become literal text instead of
   *       operators.
   *   <li>Join with single space — FTS5 implicit AND.
   *   <li>Return empty string if no usable tokens remain (caller treats as "no results", not as an
   *       error).
   * </ul>
   *
   * <p><b>Safety note:</b> Wrapping tokens in double quotes is safe because the preceding
   * sanitization step keeps only letters and digits — there is no way for a {@code "}, {@code *},
   * or any other FTS5 syntax character to survive into the quoted token. If the sanitization logic
   * changes, this invariant must be preserved.
   */
  private static String sanitizeFtsQuery(String raw) {
    if (raw == null) return "";
    String lowered = raw.toLowerCase(Locale.ROOT);
    StringBuilder clean = new StringBuilder(lowered.length());
    for (int i = 0; i < lowered.length(); ) {
      int cp = lowered.codePointAt(i);
      if (Character.isLetterOrDigit(cp)) {
        clean.appendCodePoint(cp);
      } else {
        // Replace any non-letter-or-digit (including underscore, dot,
        // dash, slash) with a space so it acts as a token boundary
        // — matching how FTS5's unicode61 tokenizer splits on the
        // same characters.
        clean.append(' ');
      }
      i += Character.charCount(cp);
    }
    String[] tokens = clean.toString().split("\\s+");
    StringBuilder out = new StringBuilder();
    boolean first = true;
    for (String tok : tokens) {
      if (tok.isEmpty()) continue;
      if (!first) out.append(' ');
      out.append('"').append(tok).append('"');
      first = false;
    }
    return out.toString();
  }
}
