/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.android.search;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.SQLException;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import com.frostwire.search.relay.FilesJson;
import com.frostwire.search.relay.LocalIndex;
import com.frostwire.search.relay.LocalSharedTorrent;
import com.frostwire.util.Hex;
import com.frostwire.util.Logger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Android implementation of {@link LocalIndex} backed by {@link SQLiteDatabase} with FTS5 full-text
 * search.
 *
 * <p>Mirrors the schema of the desktop {@code LocalIndexTable}: {@code shared_torrents} + {@code
 * shared_torrents_fts} (external-content FTS5 with triggers) + {@code shared_files} + {@code
 * shared_files_fts} (standalone FTS5, manually managed).
 *
 * <p>The database file lives in app-private storage via {@link Context#getDatabasePath(String)}.
 */
public final class AndroidLocalIndex implements LocalIndex, AutoCloseable {

  private static final Logger LOG = Logger.getLogger(AndroidLocalIndex.class);

  /**
   * File name, under the app's database directory, of the shared-torrents database used by {@link
   * #open(Context)}.
   */
  public static final String DEFAULT_DB_NAME = "frostwire-shared-torrents.db";

  static final int SCHEMA_VERSION = 3;

  static final String TABLE = "shared_torrents";
  static final String FTS = "shared_torrents_fts";
  static final String FILES_TABLE = "shared_files";
  static final String FILES_FTS = "shared_files_fts";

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
          + "last_published_at INTEGER)";

  private static final String CREATE_FTS_SQL =
      "CREATE VIRTUAL TABLE IF NOT EXISTS "
          + FTS
          + " USING fts5("
          + "name, tags, "
          + "content='"
          + TABLE
          + "', content_rowid='rowid', "
          + "tokenize='porter unicode61')";

  private static final String CREATE_FILES_TABLE_SQL =
      "CREATE TABLE IF NOT EXISTS "
          + FILES_TABLE
          + " ("
          + "torrent_rowid INTEGER NOT NULL, "
          + "file_path TEXT NOT NULL, "
          + "file_size INTEGER NOT NULL DEFAULT 0, "
          + "fts_rowid INTEGER)";

  private static final String CREATE_INDEX_FILES_TORRENT_SQL =
      "CREATE INDEX IF NOT EXISTS idx_"
          + FILES_TABLE
          + "_torrent "
          + "ON "
          + FILES_TABLE
          + " (torrent_rowid)";

  private static final String CREATE_FILES_FTS_SQL =
      "CREATE VIRTUAL TABLE IF NOT EXISTS "
          + FILES_FTS
          + " USING fts5("
          + "file_path, torrent_rowid UNINDEXED, "
          + "tokenize='porter unicode61')";

  private static final String CREATE_TRIGGER_AI_SQL =
      "CREATE TRIGGER IF NOT EXISTS "
          + TABLE
          + "_ai AFTER INSERT ON "
          + TABLE
          + " BEGIN "
          + "INSERT INTO "
          + FTS
          + "(rowid, name, tags) VALUES (new.rowid, new.name, new.tags); "
          + "END;";

  private static final String CREATE_TRIGGER_AD_SQL =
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
          + "END;";

  private static final String CREATE_TRIGGER_AU_SQL =
      "CREATE TRIGGER IF NOT EXISTS "
          + TABLE
          + "_au AFTER UPDATE ON "
          + TABLE
          + " BEGIN "
          + "INSERT INTO "
          + FTS
          + "("
          + FTS
          + ", rowid, name, tags) VALUES('delete', old.rowid, old.name, old.tags); "
          + "INSERT INTO "
          + FTS
          + "(rowid, name, tags) VALUES (new.rowid, new.name, new.tags); "
          + "END;";

  private static final String CREATE_META_SQL =
      "CREATE TABLE IF NOT EXISTS schema_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)";

  private static final String CREATE_INDEX_ADDED_SQL =
      "CREATE INDEX IF NOT EXISTS idx_" + TABLE + "_added ON " + TABLE + " (added_at)";

  private static final String CREATE_INDEX_NAME_SQL =
      "CREATE INDEX IF NOT EXISTS idx_" + TABLE + "_name ON " + TABLE + " (name)";

  private static final String CREATE_INDEX_RECENT_SQL =
      "CREATE INDEX IF NOT EXISTS idx_"
          + TABLE
          + "_recent ON "
          + TABLE
          + " (last_seen_at, info_hash)";

  private static final String[] SELECT_COLUMNS = {
    "info_hash",
    "name",
    "size_bytes",
    "file_count",
    "files_json",
    "tags",
    "publisher_node_id",
    "publisher_ed25519_pub",
    "publisher_utp_port",
    "added_at",
    "last_seen_at",
    "last_published_at"
  };

  private static final String[] SUMMARY_COLUMNS = {
    "info_hash",
    "name",
    "size_bytes",
    "file_count",
    "tags",
    "publisher_node_id",
    "publisher_ed25519_pub",
    "publisher_utp_port",
    "added_at",
    "last_seen_at",
    "last_published_at"
  };

  private final DbHelper helper;
  private final SQLiteDatabase db;
  private volatile boolean open = false;
  private final boolean fts5Available;

  private AndroidLocalIndex(Context context, String dbName) {
    this.helper = new DbHelper(context.getApplicationContext(), dbName);
    // Asked for before the first open: the file stays in WAL mode between runs, and an open that
    // did not ask for it first tried to switch it back to TRUNCATE, failed on the locked database
    // and logged a warning every time.
    this.helper.setWriteAheadLoggingEnabled(true);
    this.db = helper.getWritableDatabase();
    this.open = true;
    this.fts5Available = checkFts5Available();
    synchronized (db) {
      db.execSQL(CREATE_INDEX_RECENT_SQL);
      repairMissingTriggers();
      repairOrphanFileRows();
    }
  }

  /**
   * Opens (creating and migrating if needed) the index in the default database {@link
   * #DEFAULT_DB_NAME}. Opens the database on the calling thread, so call off the main thread.
   *
   * @param context any context, its application context is used
   * @return an open index; the caller must close it
   */
  public static AndroidLocalIndex open(Context context) {
    return new AndroidLocalIndex(context, DEFAULT_DB_NAME);
  }

  /**
   * Opens the index in the named database file, creating and migrating it if needed. Opens on the
   * calling thread, so call off the main thread.
   *
   * @param context any context, its application context is used
   * @param dbName the database file name in the app's database directory
   * @return an open index; the caller must close it
   */
  public static AndroidLocalIndex open(Context context, String dbName) {
    return new AndroidLocalIndex(context, dbName);
  }

  @Override
  public void upsert(LocalSharedTorrent t) {
    ensureOpen();
    synchronized (db) {
      db.beginTransaction();
      try {
        // Update in place when the row already exists so the implicit
        // rowid stays stable; db.replace() would allocate a new rowid
        // and orphan shared_files/shared_files_fts rows keyed by it.
        Long existingRowid = lookupRowid(t.infoHashHex());
        boolean filesAreStored =
            existingRowid != null && filesAreStored(existingRowid, t.filesJson());
        ContentValues cv = new ContentValues(12);
        cv.put("info_hash", t.infoHashHex());
        cv.put("name", t.name());
        cv.put("size_bytes", t.sizeBytes());
        cv.put("file_count", t.fileCount());
        cv.put("files_json", t.filesJson());
        cv.put("tags", t.tags());
        cv.put("publisher_node_id", Hex.encode(t.publisherNodeId()));
        cv.put("publisher_ed25519_pub", t.publisherEd25519Pub());
        cv.put("publisher_utp_port", t.publisherUtpPort());
        cv.put("added_at", t.addedAt());
        cv.put("last_seen_at", t.lastSeenAt());
        if (t.lastPublishedAt() != null) {
          cv.put("last_published_at", t.lastPublishedAt());
        } else {
          cv.putNull("last_published_at");
        }
        if (existingRowid != null) {
          db.update(TABLE, cv, "info_hash = ?", new String[] {normalizeHex(t.infoHashHex())});
        } else {
          db.insertOrThrow(TABLE, null, cv);
        }
        if (!filesAreStored) {
          syncSharedFiles(t.infoHashHex(), t.filesJson());
        }
        db.setTransactionSuccessful();
      } finally {
        db.endTransaction();
      }
    }
  }

  @Override
  public void delete(String infoHashHex) {
    ensureOpen();
    String hex = normalizeHex(infoHashHex);
    synchronized (db) {
      db.beginTransaction();
      try {
        Long rowid = lookupRowid(hex);
        if (rowid != null) {
          if (fts5Available) {
            deleteFilesFtsRows(rowid);
          }
          db.delete(FILES_TABLE, "torrent_rowid = ?", new String[] {String.valueOf(rowid)});
        }
        db.delete(TABLE, "info_hash = ?", new String[] {hex});
        db.setTransactionSuccessful();
      } finally {
        db.endTransaction();
      }
    }
  }

  @Override
  public Optional<LocalSharedTorrent> get(String infoHashHex) {
    ensureOpen();
    String hex = normalizeHex(infoHashHex);
    synchronized (db) {
      try (Cursor c =
          db.query(
              TABLE, SELECT_COLUMNS, "info_hash = ?", new String[] {hex}, null, null, null, "1")) {
        if (c.moveToFirst()) {
          return Optional.of(
              readSummary(c).filesJson(c.getString(c.getColumnIndexOrThrow("files_json"))).build());
        }
      } catch (Throwable e) {
        LOG.warn("get failed for " + hex, e);
      }
    }
    return Optional.empty();
  }

  /** Reads every column but the file list, which can be many megabytes. */
  @Override
  public Optional<LocalSharedTorrent> getSummary(String infoHashHex) {
    ensureOpen();
    try {
      LocalSharedTorrent.Builder summary;
      synchronized (db) {
        summary = queryTorrentByHash(infoHashHex);
      }
      return summary == null ? Optional.empty() : Optional.of(summary.build());
    } catch (IllegalArgumentException e) {
      // Like get(): one bad row must not stop a caller that goes through many.
      LOG.warn("getSummary failed for " + infoHashHex, e);
      return Optional.empty();
    }
  }

  @Override
  public boolean contains(String infoHashHex) {
    ensureOpen();
    synchronized (db) {
      return lookupRowid(infoHashHex) != null;
    }
  }

  @Override
  public List<LocalSharedTorrent> search(String query, int limit) {
    ensureOpen();
    if (query == null || query.trim().isEmpty()) {
      return new ArrayList<>();
    }
    if (query.length() > 256) {
      query = query.substring(0, 256);
    }
    int cap = Math.max(1, limit);
    if (fts5Available) {
      return searchFts5(query, cap);
    }
    return searchLike(query, cap);
  }

  private List<LocalSharedTorrent> searchFts5(String query, int cap) {
    String ftsQuery = sanitizeFtsQuery(query);
    if (ftsQuery.isEmpty()) {
      return new ArrayList<>();
    }
    List<LocalSharedTorrent> out = new ArrayList<>();
    HashSet<String> seen = new HashSet<>();
    synchronized (db) {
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
      try (Cursor c = db.rawQuery(torrentSql, new String[] {ftsQuery, String.valueOf(cap)})) {
        while (c.moveToNext()) {
          LocalSharedTorrent t = readSummary(c).build();
          if (seen.add(t.infoHashHex())) {
            out.add(t);
          }
        }
      } catch (Throwable e) {
        LOG.warn("search (torrent-name) failed for query: " + ftsQuery, e);
      }
      // Torrents that match through a file path only.
      if (out.size() < cap) {
        try {
          for (FileMatch match : matchFiles(ftsQuery)) {
            if (out.size() >= cap) {
              break;
            }
            LocalSharedTorrent t = readFileMatch(match);
            if (t != null && !seen.contains(t.infoHashHex())) {
              out.add(t);
            }
          }
        } catch (Throwable e) {
          LOG.warn("search (file-path) failed for query: " + ftsQuery, e);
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
   * result order, like the desktop's {@code LocalIndexTable}. Keeps one small object per torrent,
   * however many of its files match. A lower bm25 rank is better, and the first file found wins a
   * tie.
   */
  private List<FileMatch> matchFiles(String ftsQuery) {
    Map<Long, FileMatch> byTorrent = new HashMap<>();
    try (Cursor c =
        db.rawQuery(
            "SELECT torrent_rowid, rowid, bm25("
                + FILES_FTS
                + ") FROM "
                + FILES_FTS
                + " WHERE "
                + FILES_FTS
                + " MATCH ? ORDER BY rowid",
            new String[] {ftsQuery})) {
      while (c.moveToNext()) {
        long torrent = c.getLong(0);
        double rank = c.getDouble(2);
        FileMatch match = byTorrent.get(torrent);
        if (match == null) {
          byTorrent.put(torrent, new FileMatch(torrent, c.getLong(1), rank));
        } else if (rank < match.rank) {
          match.rank = rank;
          match.file = c.getLong(1);
        }
      }
    }
    List<FileMatch> matches = new ArrayList<>(byTorrent.values());
    matches.sort(
        (a, b) -> a.rank != b.rank ? Double.compare(a.rank, b.rank) : Long.compare(a.file, b.file));
    return matches;
  }

  /** Reads the torrent with its best matching file, or null when it is gone or its row is bad. */
  private LocalSharedTorrent readFileMatch(FileMatch match) {
    // rawQuery binds arguments as text.
    try (Cursor c =
        db.rawQuery(
            "SELECT info_hash, name, size_bytes, file_count, tags, "
                + "publisher_node_id, publisher_ed25519_pub, publisher_utp_port, "
                + "added_at, last_seen_at, last_published_at, "
                + "(SELECT file_path FROM "
                + FILES_FTS
                + " WHERE rowid = CAST(? AS INTEGER)) AS matched_file "
                + "FROM "
                + TABLE
                + " WHERE rowid = CAST(? AS INTEGER)",
            new String[] {String.valueOf(match.file), String.valueOf(match.torrent)})) {
      return c.moveToFirst()
          ? readSummary(c).matchedFile(c.getString(c.getColumnIndexOrThrow("matched_file"))).build()
          : null;
    } catch (IllegalArgumentException e) {
      // As in getSummary: one bad row must not drop the torrents after it.
      LOG.warn("Skipped a bad row in the search results, rowid " + match.torrent, e);
      return null;
    }
  }

  private List<LocalSharedTorrent> searchLike(String query, int cap) {
    String sanitized = sanitizeLikeQuery(query);
    if (sanitized.isEmpty()) {
      return new ArrayList<>();
    }
    String pattern = "%" + sanitized + "%";
    List<LocalSharedTorrent> out = new ArrayList<>();
    HashSet<String> seen = new HashSet<>();
    synchronized (db) {
      String torrentSql =
          "SELECT info_hash, name, size_bytes, file_count, tags, "
              + "publisher_node_id, publisher_ed25519_pub, publisher_utp_port, "
              + "added_at, last_seen_at, last_published_at "
              + "FROM "
              + TABLE
              + " WHERE LOWER(name) LIKE ? ESCAPE '\\' OR LOWER(tags) LIKE ? ESCAPE '\\' "
              + "ORDER BY last_seen_at DESC LIMIT ?";
      try (Cursor c =
          db.rawQuery(torrentSql, new String[] {pattern, pattern, String.valueOf(cap)})) {
        while (c.moveToNext()) {
          LocalSharedTorrent t = readSummary(c).build();
          if (seen.add(t.infoHashHex())) {
            out.add(t);
          }
        }
      } catch (Throwable e) {
        LOG.warn("search (LIKE torrent-name) failed for query: " + sanitized, e);
      }
      if (out.size() < cap) {
        // Distinct info_hash first so one torrent with many matching
        // files cannot eat the LIMIT and hide a second torrent.
        String hashSql =
            "SELECT DISTINCT s.info_hash "
                + "FROM "
                + TABLE
                + " s "
                + "JOIN "
                + FILES_TABLE
                + " sf ON sf.torrent_rowid = s.rowid "
                + "WHERE LOWER(sf.file_path) LIKE ? ESCAPE '\\' "
                + "LIMIT ?";
        // As many as the limit, not as are missing: those found by name can be among them.
        try (Cursor c = db.rawQuery(hashSql, new String[] {pattern, String.valueOf(cap)})) {
          while (c.moveToNext() && out.size() < cap) {
            String hash = c.getString(0);
            if (!seen.add(hash)) {
              continue;
            }
            LocalSharedTorrent.Builder t = queryTorrentByHash(hash);
            if (t == null) {
              continue;
            }
            out.add(t.matchedFile(matchedLikeFile(hash, pattern)).build());
          }
        } catch (Throwable e) {
          LOG.warn("search (LIKE file-path) failed for query: " + sanitized, e);
        }
      }
    }
    return out;
  }

  @Override
  public List<RecentHash> recentHashes(RecentHash after, int limit, String... only) {
    ensureOpen();
    List<RecentHash> page = new ArrayList<>();
    if (limit <= 0) return page;
    String where =
        only.length == 0
            ? "1"
            : "info_hash IN ("
                + String.join(",", java.util.Collections.nCopies(only.length, "?"))
                + ")";
    List<String> args = new ArrayList<>(java.util.Arrays.asList(only));
    if (after != null) {
      where += " AND (last_seen_at, info_hash) < (?, ?)";
      args.add(Long.toString(after.lastSeenAt()));
      args.add(after.hash());
    }
    synchronized (db) {
      try (Cursor c =
          db.query(
              TABLE,
              new String[] {"last_seen_at", "info_hash"},
              where,
              args.toArray(new String[0]),
              null,
              null,
              "last_seen_at DESC, info_hash DESC",
              Integer.toString(limit))) {
        while (c.moveToNext()) {
          page.add(new RecentHash(c.getLong(0), c.getString(1)));
        }
      }
    }
    return page;
  }

  @Override
  public void updateLastSeen(String infoHashHex, long ts) {
    ensureOpen();
    ContentValues cv = new ContentValues(1);
    cv.put("last_seen_at", ts);
    synchronized (db) {
      db.update(TABLE, cv, "info_hash = ?", new String[] {normalizeHex(infoHashHex)});
    }
  }

  @Override
  public int size() {
    ensureOpen();
    synchronized (db) {
      try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + TABLE, null)) {
        if (c.moveToFirst()) {
          return c.getInt(0);
        }
      }
    }
    return 0;
  }

  @Override
  public List<LocalSharedTorrent> listAll() {
    ensureOpen();
    List<LocalSharedTorrent> out = new ArrayList<>();
    synchronized (db) {
      try (Cursor c =
          db.query(TABLE, SUMMARY_COLUMNS, null, null, null, null, "last_seen_at DESC")) {
        while (c.moveToNext()) {
          out.add(readSummary(c).build());
        }
      } catch (Throwable e) {
        LOG.warn("listAll failed", e);
      }
    }
    return out;
  }

  /**
   * Returns whether this index is still usable; false once {@link #close()} has been called.
   *
   * @return true until the index is closed
   */
  public boolean isOpen() {
    return open;
  }

  @Override
  public void close() {
    if (!open) {
      return;
    }
    synchronized (db) {
      if (!open) {
        return;
      }
      open = false;
      try {
        helper.close();
      } catch (Throwable t) {
        LOG.warn("Error closing database", t);
      }
    }
  }

  private boolean checkFts5Available() {
    try (Cursor c =
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name=?", new String[] {FTS})) {
      return c.moveToFirst();
    }
  }

  private Long lookupRowid(String infoHashHex) {
    try (Cursor c =
        db.rawQuery(
            "SELECT rowid FROM " + TABLE + " WHERE info_hash = ?",
            new String[] {normalizeHex(infoHashHex)})) {
      if (c.moveToFirst()) {
        return c.getLong(0);
      }
    }
    return null;
  }

  /**
   * Whether the torrent has this same file list, and all of its file rows. The lists are compared
   * by SQLite: a long one does not fit in a cursor. The rows are counted apart from them, because a
   * join reads the list once per file on Android 8 to 10.
   */
  private boolean filesAreStored(long torrentRowid, String filesJson) {
    String rowid = String.valueOf(torrentRowid);
    try (Cursor c =
        db.rawQuery(
            "SELECT files_json = ?, (SELECT count(*) FROM "
                + FILES_TABLE
                + " WHERE torrent_rowid = ?), (SELECT count("
                + (fts5Available ? "fts_rowid" : "*")
                + ") FROM "
                + FILES_TABLE
                + " WHERE torrent_rowid = ?) FROM "
                + TABLE
                + " WHERE rowid = ?",
            new String[] {filesJson, rowid, rowid, rowid})) {
      return c.moveToFirst()
          && c.getInt(0) == 1
          && c.getInt(1) == c.getInt(2)
          && c.getInt(1) == FilesJson.parse(filesJson, MAX_FILES_PER_TORRENT).size();
    }
  }

  private void syncSharedFiles(String infoHashHex, String filesJson) {
    Long torrentRowid = lookupRowid(infoHashHex);
    if (torrentRowid == null) {
      return;
    }
    // Clean BOTH tables by stable rowid. FTS rows are deleted by their
    // rowid list (read from the fts_rowid column) so no orphan postings
    // survive the resync.
    if (fts5Available) {
      deleteFilesFtsRows(torrentRowid);
    }
    db.delete(FILES_TABLE, "torrent_rowid = ?", new String[] {String.valueOf(torrentRowid)});
    List<FilesJson.FileEntry> entries = FilesJson.parse(filesJson, MAX_FILES_PER_TORRENT);
    if (entries.isEmpty()) {
      return;
    }
    // insertOrThrow, not insert, which only logs a failure: the torrent would be stored without
    // files.
    for (FilesJson.FileEntry e : entries) {
      long ftsRowid = -1;
      if (fts5Available) {
        ContentValues ftsCv = new ContentValues(2);
        ftsCv.put("file_path", e.path());
        ftsCv.put("torrent_rowid", torrentRowid);
        ftsRowid = db.insertOrThrow(FILES_FTS, null, ftsCv);
      }
      ContentValues fileCv = new ContentValues(4);
      fileCv.put("torrent_rowid", torrentRowid);
      fileCv.put("file_path", e.path());
      fileCv.put("file_size", e.size());
      if (ftsRowid >= 0) {
        fileCv.put("fts_rowid", ftsRowid);
      }
      db.insertOrThrow(FILES_TABLE, null, fileCv);
    }
  }

  /**
   * Delete indexed FTS rows for one torrent by their rowid list, read from the {@code fts_rowid}
   * column of {@code shared_files}. Caller must hold {@code synchronized (db)} and check {@code
   * fts5Available}.
   */
  private void deleteFilesFtsRows(long torrentRowid) {
    List<Long> ftsRowids = new ArrayList<>();
    try (Cursor c =
        db.rawQuery(
            "SELECT fts_rowid FROM "
                + FILES_TABLE
                + " WHERE torrent_rowid = ? AND fts_rowid IS NOT NULL",
            new String[] {String.valueOf(torrentRowid)})) {
      while (c.moveToNext()) {
        ftsRowids.add(c.getLong(0));
      }
    } catch (SQLException e) {
      LOG.warn("deleteFilesFtsRows lookup failed for rowid " + torrentRowid, e);
    }
    for (Long ftsRowid : ftsRowids) {
      try {
        db.delete(FILES_FTS, "rowid = ?", new String[] {String.valueOf(ftsRowid)});
      } catch (SQLException e) {
        LOG.warn("deleteFilesFtsRows delete failed for fts rowid " + ftsRowid, e);
      }
    }
  }

  private LocalSharedTorrent.Builder queryTorrentByHash(String infoHashHex) {
    try (Cursor c =
        db.query(
            TABLE,
            SUMMARY_COLUMNS,
            "info_hash = ?",
            new String[] {normalizeHex(infoHashHex)},
            null,
            null,
            null,
            "1")) {
      if (c.moveToFirst()) {
        return readSummary(c);
      }
    } catch (Throwable e) {
      LOG.warn("queryTorrentByHash failed for " + infoHashHex, e);
    }
    return null;
  }

  private String matchedLikeFile(String infoHashHex, String pattern) {
    Long rowid = lookupRowid(infoHashHex);
    if (rowid == null) {
      return null;
    }
    try (Cursor c =
        db.rawQuery(
            "SELECT file_path FROM "
                + FILES_TABLE
                + " WHERE torrent_rowid = ? AND LOWER(file_path) LIKE ? ESCAPE '\\' LIMIT 1",
            new String[] {String.valueOf(rowid), pattern})) {
      if (c.moveToFirst()) {
        return c.getString(0);
      }
    } catch (Throwable e) {
      LOG.warn("matchedLikeFile failed for " + infoHashHex, e);
    }
    return null;
  }

  /**
   * Recreate any missing FTS triggers. Databases created while {@code onCreate()} passed three
   * CREATE TRIGGER statements in a single {@code execSQL()} call only installed the first trigger
   * (Android's {@code execSQL} executes a single statement). Caller must hold {@code synchronized
   * (db)}.
   */
  private void repairMissingTriggers() {
    if (!fts5Available) {
      return;
    }
    createTriggerIfMissing(TABLE + "_ai", CREATE_TRIGGER_AI_SQL);
    createTriggerIfMissing(TABLE + "_ad", CREATE_TRIGGER_AD_SQL);
    createTriggerIfMissing(TABLE + "_au", CREATE_TRIGGER_AU_SQL);
  }

  private void createTriggerIfMissing(String triggerName, String createSql) {
    try (Cursor c =
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='trigger' AND name=?",
            new String[] {triggerName})) {
      if (c.moveToFirst()) {
        return;
      }
    } catch (Throwable e) {
      LOG.warn("trigger lookup failed for " + triggerName, e);
      return;
    }
    try {
      db.execSQL(createSql);
    } catch (Throwable e) {
      LOG.warn("trigger repair failed for " + triggerName, e);
    }
  }

  /**
   * Delete file rows whose torrent_rowid matches no shared_torrents rowid. Caller must hold {@code
   * synchronized (db)}.
   */
  private void repairOrphanFileRows() {
    try {
      db.delete(FILES_TABLE, "torrent_rowid NOT IN (SELECT rowid FROM " + TABLE + ")", null);
    } catch (Throwable e) {
      LOG.warn("repairOrphanFileRows failed", e);
    }
  }

  boolean hasTrigger(String triggerName) {
    synchronized (db) {
      try (Cursor c =
          db.rawQuery(
              "SELECT name FROM sqlite_master WHERE type='trigger' AND name=?",
              new String[] {triggerName})) {
        return c.moveToFirst();
      } catch (Throwable e) {
        LOG.warn("hasTrigger failed for " + triggerName, e);
        return false;
      }
    }
  }

  private LocalSharedTorrent.Builder readSummary(Cursor c) {
    LocalSharedTorrent.Builder b = new LocalSharedTorrent.Builder();
    b.infoHash(Hex.decode(c.getString(c.getColumnIndexOrThrow("info_hash"))))
        .name(c.getString(c.getColumnIndexOrThrow("name")))
        .sizeBytes(c.getLong(c.getColumnIndexOrThrow("size_bytes")))
        .fileCount(c.getInt(c.getColumnIndexOrThrow("file_count")))
        .tags(c.getString(c.getColumnIndexOrThrow("tags")))
        .publisherNodeId(Hex.decode(c.getString(c.getColumnIndexOrThrow("publisher_node_id"))))
        .publisherEd25519Pub(c.getBlob(c.getColumnIndexOrThrow("publisher_ed25519_pub")))
        .publisherUtpPort(c.getInt(c.getColumnIndexOrThrow("publisher_utp_port")))
        .addedAt(c.getLong(c.getColumnIndexOrThrow("added_at")))
        .lastSeenAt(c.getLong(c.getColumnIndexOrThrow("last_seen_at")));
    int lpIdx = c.getColumnIndex("last_published_at");
    if (lpIdx >= 0 && !c.isNull(lpIdx)) {
      b.lastPublishedAt(c.getLong(lpIdx));
    }
    return b;
  }

  private void ensureOpen() {
    if (!open) {
      throw new IllegalStateException("AndroidLocalIndex is closed");
    }
  }

  private static String normalizeHex(String hex) {
    return hex == null ? "" : hex.toLowerCase();
  }

  /**
   * Sanitize a free-form user query into a safe FTS5 MATCH expression. Keeps Unicode letters/digits
   * (Character.isLetterOrDigit) so accented queries match the porter+unicode61 tokenizer; wraps
   * each token in double quotes so FTS5 reserved words become literal text.
   *
   * <p><b>Safety note:</b> quoting is safe only because tokens contain letters/digits — no {@code
   * "} or {@code *} can survive into them.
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

  /**
   * Sanitize a free-form query for use in a LIKE pattern.
   *
   * <p>Escapes LIKE wildcards ({@code %}, {@code _}) and the escape character ({@code \}) so that a
   * remote peer cannot inject {@code %} to match the entire local index in a single query. Also
   * strips control characters and caps the length.
   *
   * <p>The corresponding LIKE clause must use {@code ESCAPE '\\'}.
   */
  private static String sanitizeLikeQuery(String raw) {
    if (raw == null) return "";
    String lowered = raw.toLowerCase();
    if (lowered.length() > 256) {
      lowered = lowered.substring(0, 256);
    }
    StringBuilder out = new StringBuilder(lowered.length());
    for (int i = 0; i < lowered.length(); i++) {
      char ch = lowered.charAt(i);
      if (ch == '%' || ch == '_' || ch == '\\') {
        out.append('\\').append(ch);
      } else if (ch >= ' ') {
        out.append(ch);
      }
    }
    return out.toString().trim();
  }

  private static final class DbHelper extends SQLiteOpenHelper {

    DbHelper(Context context, String name) {
      super(context, name, null, SCHEMA_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
      db.execSQL(CREATE_META_SQL);
      db.execSQL(CREATE_TABLE_SQL);
      db.execSQL(CREATE_FILES_TABLE_SQL);
      db.execSQL(CREATE_INDEX_FILES_TORRENT_SQL);
      db.execSQL(CREATE_INDEX_ADDED_SQL);
      db.execSQL(CREATE_INDEX_NAME_SQL);
      try {
        db.execSQL(CREATE_FTS_SQL);
        db.execSQL(CREATE_TRIGGER_AI_SQL);
        db.execSQL(CREATE_TRIGGER_AD_SQL);
        db.execSQL(CREATE_TRIGGER_AU_SQL);
        db.execSQL(CREATE_FILES_FTS_SQL);
      } catch (Throwable t) {
        // Android's built-in SQLite has no FTS5 on many releases: this is the expected fallback,
        // not a failure, so no stack trace; the message says why when it is something else.
        LOG.info("FTS5 not available (" + t.getMessage() + "), falling back to LIKE-based search");
      }
      ContentValues cv = new ContentValues(2);
      cv.put("key", "version");
      cv.put("value", String.valueOf(SCHEMA_VERSION));
      db.insert("schema_meta", null, cv);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
      db.execSQL("DROP TABLE IF EXISTS " + FILES_FTS);
      db.execSQL("DROP TABLE IF EXISTS " + FILES_TABLE);
      db.execSQL("DROP TRIGGER IF EXISTS " + TABLE + "_ai");
      db.execSQL("DROP TRIGGER IF EXISTS " + TABLE + "_ad");
      db.execSQL("DROP TRIGGER IF EXISTS " + TABLE + "_au");
      db.execSQL("DROP TABLE IF EXISTS " + FTS);
      db.execSQL("DROP TABLE IF EXISTS " + TABLE);
      db.execSQL("DROP TABLE IF EXISTS schema_meta");
      onCreate(db);
    }
  }
}
