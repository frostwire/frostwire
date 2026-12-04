/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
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

package com.frostwire.search;

import com.frostwire.content.ContentValues;
import com.frostwire.content.Context;
import com.frostwire.database.Cursor;
import com.frostwire.database.sqlite.SQLiteDatabase;
import com.frostwire.database.sqlite.SQLiteOpenHelper;
import com.frostwire.database.sqlite.SQLiteQueryBuilder;
import com.frostwire.util.Logger;
import com.limegroup.gnutella.settings.SearchSettings;
import java.io.IOException;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;

/**
 * Desktop SQLite database ({@code crawldb}, schema version 2) behind {@link DatabaseCrawlCache}. It
 * has a single table {@code cache_data} with columns {@code id}, {@code key}, {@code data} (BLOB)
 * and {@code date_added} (seconds since the epoch). Creating or upgrading the schema drops the
 * previous data, and creation also deletes the folder of the old smart search database. Obtain the
 * single shared instance through {@link #instance()}.
 *
 * @author gubatron
 * @author aldenml
 */
public final class CrawlCacheDB {
  private static final Logger LOG = Logger.getLogger(CrawlCacheDB.class);
  private static final String DATABASE_NAME = "crawldb";
  private static final int DATABASE_VERSION = 2;
  private static final String TABLE_NAME = "cache_data";
  private static final String DEFAULT_SORT_ORDER = Columns.DATE_ADDED + " DESC";
  private static final CrawlCacheDB instance = new CrawlCacheDB();

  private final DatabaseHelper databaseHelper;

  private CrawlCacheDB() {
    databaseHelper = new DatabaseHelper(new Context());
  }

  /** Returns the process-wide instance; the database file is opened lazily on first use. */
  public static CrawlCacheDB instance() {
    return instance;
  }

  /**
   * Runs a {@code SELECT} on {@code cache_data}. The caller must close the returned cursor.
   *
   * @param projection columns to return, using the names in {@link Columns}
   * @param selection SQL {@code WHERE} clause with {@code ?} placeholders, or {@code null} for all
   *     rows
   * @param selectionArgs values for the placeholders in {@code selection}
   * @param sortOrder SQL {@code ORDER BY} clause; when null or empty rows are returned newest first
   *     by {@code date_added}
   * @return a cursor over the matching rows
   */
  public Cursor query(
      String[] projection, String selection, String[] selectionArgs, String sortOrder) {
    SQLiteQueryBuilder qb = new SQLiteQueryBuilder();
    qb.setTables(TABLE_NAME);
    // If no sort order is specified use the default
    String orderBy;
    if (StringUtils.isEmpty(sortOrder)) {
      orderBy = DEFAULT_SORT_ORDER;
    } else {
      orderBy = sortOrder;
    }
    // Get the database and run the query
    SQLiteDatabase db = databaseHelper.getReadableDatabase();
    return qb.query(db, projection, selection, selectionArgs, null, null, orderBy);
  }

  /**
   * Inserts a row into {@code cache_data}. When {@code initialValues} has no {@code date_added} it
   * is set to the current time in seconds.
   *
   * @param initialValues column values, may be {@code null} for an empty row
   * @return the row id of the new row, or -1 if the insert failed
   */
  public long insert(ContentValues initialValues) {
    ContentValues values;
    if (initialValues != null) {
      values = new ContentValues(initialValues);
    } else {
      values = new ContentValues();
    }
    Long now = System.currentTimeMillis() / 1000;
    if (!values.containsKey(Columns.DATE_ADDED)) {
      values.put(Columns.DATE_ADDED, now);
    }
    SQLiteDatabase db = databaseHelper.getWritableDatabase();
    return db.insert(TABLE_NAME, "", values);
  }

  /**
   * Deletes rows from {@code cache_data}.
   *
   * @param where SQL {@code WHERE} clause with {@code ?} placeholders, or {@code null} to delete
   *     every row
   * @param whereArgs values for the placeholders in {@code where}
   * @return the number of rows deleted
   */
  public int delete(String where, String[] whereArgs) {
    SQLiteDatabase db = databaseHelper.getWritableDatabase();
    return db.delete(TABLE_NAME, where, whereArgs);
  }

  void truncate() {
    SQLiteDatabase db = databaseHelper.getWritableDatabase();
    // SQLite does not have an explicit TRUNCATE TABLE command like other databases.
    // Instead, it has added a TRUNCATE optimizer to the DELETE statement.
    // To truncate a table in SQLite, you just need to execute a DELETE statement without a WHERE
    // clause.
    // The TRUNCATE optimizer handles the rest.
    db.execSQL("DELETE FROM " + TABLE_NAME);
  }

  /**
   * Updates rows of {@code cache_data}.
   *
   * @param values the new column values
   * @param where SQL {@code WHERE} clause with {@code ?} placeholders, or {@code null} to update
   *     every row
   * @param whereArgs values for the placeholders in {@code where}
   * @return the number of rows updated
   */
  @SuppressWarnings("unused")
  public int update(ContentValues values, String where, String[] whereArgs) {
    SQLiteDatabase db = databaseHelper.getWritableDatabase();
    return db.update(TABLE_NAME, values, where, whereArgs);
  }

  long sizeInBytes() {
    return databaseHelper.sizeInBytes();
  }

  /**
   * Column names of the {@code cache_data} table. Only the columns the cache reads or writes
   * through {@link CrawlCacheDB#query} are public.
   */
  public static final class Columns {
    /** Name of the integer primary key column. */
    public static final String ID = "id";

    /** Name of the BLOB column that holds the cached bytes. */
    public static final String DATA = "data";

    static final String KEY = "key";
    static final String DATE_ADDED = "date_added";

    private Columns() {}
  }

  /** This class helps open, create, and upgrade the database file. */
  private static class DatabaseHelper extends SQLiteOpenHelper {
    // 4MB cache size and scan-resistant cache algorithm "Two Queue" (2Q) with second level soft
    // reference
    DatabaseHelper(Context context) {
      super(context, DATABASE_NAME, DATABASE_VERSION, null);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
      if (SearchSettings.SMART_SEARCH_DATABASE_FOLDER.getValue().exists()) {
        try {
          FileUtils.deleteDirectory(SearchSettings.SMART_SEARCH_DATABASE_FOLDER.getValue());
        } catch (IOException e) {
          LOG.warn("Unable to delete old smart search database");
        }
      }
      db.execSQL(
          "CREATE TABLE "
              + TABLE_NAME
              + " ("
              + Columns.ID
              + " INTEGER PRIMARY KEY,"
              + Columns.KEY
              + " VARCHAR,"
              + Columns.DATA
              + " BLOB,"
              + Columns.DATE_ADDED
              + " INTEGER"
              + ");");
      db.execSQL(
          "CREATE INDEX idx_"
              + TABLE_NAME
              + "_"
              + Columns.ID
              + " ON "
              + TABLE_NAME
              + " ("
              + Columns.ID
              + ")");
      db.execSQL(
          "CREATE INDEX idx_"
              + TABLE_NAME
              + "_"
              + Columns.KEY
              + " ON "
              + TABLE_NAME
              + " ("
              + Columns.KEY
              + ")");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
      LOG.warn(
          "Upgrading documents database from version "
              + oldVersion
              + " to "
              + newVersion
              + ", which will destroy all old data");
      db.execSQL("DROP TABLE IF EXISTS " + TABLE_NAME);
      onCreate(db);
    }
  }
}
