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

package com.frostwire.search.internetarchive;

import java.util.List;

/**
 * One document of an Archive.org advanced-search JSON response (an "item"), deserialized by Gson.
 * Only the fields FrostWire requests and uses are declared.
 *
 * @author gubatron
 * @author aldenml
 */
public final class InternetArchiveItem {
  /**
   * Item title. Archive.org sends either a single string or a list of strings, so the type is
   * {@code Object}; callers take the string, or the first list element.
   */
  public Object title;

  /** Archive.org media type of the item (for example audio, movies, texts). */
  public String mediatype;

  // public Object description;
  /** URL of the item's license, used to map to a Creative Commons license; may be null. */
  public String licenseurl;

  /**
   * ISO date and time at which the item was made public on Archive.org; parsed as the result's
   * creation time.
   */
  public String publicdate;

  /** Total download count Archive.org reports for the item. */
  public int downloads;

  /**
   * Archive.org's {@code month} field, requested in the search field list; not used by FrostWire.
   */
  public int month;

  /**
   * Unique Archive.org item identifier; it forms the item's URLs, {@code /details/<identifier>} and
   * {@code /download/<identifier>/<file>}.
   */
  public String identifier;

  /** Format labels of the files the item contains, as listed by the search response. */
  public List<String> format;

  /**
   * Archive.org collections the item belongs to. Items in the {@code samples_only} collection are
   * dropped from the results.
   */
  public List<String> collection;
}
