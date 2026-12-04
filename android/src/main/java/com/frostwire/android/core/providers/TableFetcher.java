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

package com.frostwire.android.core.providers;

import android.database.Cursor;
import android.net.Uri;
import com.frostwire.android.core.FWFileDescriptor;

/**
 * Describes how to read one kind of media (audio, pictures, videos, documents, ...) from a
 * MediaStore table: which columns and rows to query, how to order them and how to turn a cursor row
 * into an {@link FWFileDescriptor}. Implementations are obtained from {@link
 * TableFetchers#getFetcher(byte)}. Usage order: query with {@link #getColumns()}, {@link #where()}
 * and {@link #whereArgs()}, call {@link #prepareColumnIds(Cursor)} once on the resulting cursor,
 * then {@link #fetchFWFileDescriptor(Cursor)} for each row.
 *
 * @author gubatron
 * @author aldenml
 */
public interface TableFetcher {

  /**
   * Returns the MediaStore column names to put in the query projection; empty for the unknown
   * fetcher.
   */
  String[] getColumns();

  /**
   * Returns the SQL ORDER BY expression for the query (newest first by DATE_ADDED for every
   * concrete fetcher), or null when no ordering applies.
   */
  String getSortByExpression();

  /**
   * Returns the content URI of the external MediaStore table to query, or null when there is none
   * (ringtones and the unknown fetcher).
   */
  Uri getExternalContentUri();

  /**
   * Looks up and caches the cursor column indexes of {@link #getColumns()}; must be called on a
   * cursor before {@link #fetchFWFileDescriptor(Cursor)} is used with it.
   */
  void prepareColumnIds(Cursor cur);

  /**
   * Builds an {@link FWFileDescriptor} from the row the cursor is currently positioned on, using
   * the indexes cached by {@link #prepareColumnIds(Cursor)}. Does not move the cursor.
   */
  FWFileDescriptor fetchFWFileDescriptor(Cursor cur);

  /** Returns the {@code Constants.FILE_TYPE_*} value of the files this fetcher reads, as a byte. */
  byte getFileType();

  /**
   * Returns the SQL selection (WHERE clause, with {@code ?} placeholders filled by {@link
   * #whereArgs()}) that restricts the rows, or null to select all rows of the table.
   */
  String where();

  /**
   * Returns the values for the {@code ?} placeholders of {@link #where()}; empty when there are
   * none.
   */
  String[] whereArgs();

  /** Returns the {@code Constants.FILE_TYPE_*} value of the files this fetcher reads, as an int. */
  int getType();
}
