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

package com.limegroup.gnutella.gui.search;

import com.frostwire.gui.bittorrent.BTDownloadMediator;
import com.frostwire.search.engines.SearchEngine;
import com.frostwire.search.relay.DisplayKarma;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.IconManager;
import com.limegroup.gnutella.gui.tables.AbstractDataLine;
import com.limegroup.gnutella.gui.tables.LimeTableColumn;
import com.limegroup.gnutella.gui.tables.SizeHolder;
import java.awt.GraphicsEnvironment;
import java.util.Date;
import javax.swing.*;
import org.apache.commons.io.FilenameUtils;

/** A single line of a search result. */
public final class SearchResultDataLine extends AbstractDataLine<UISearchResult> {
  /** The SearchTableColumns. */
  private final SearchTableColumns COLUMNS;

  /** The SearchResult that created this particular line. */
  private UISearchResult RESULT;

  /** The media type of this document. */
  private NamedMediaType _mediaType;

  /** The date this was added to the network. */
  private Date addedOn;

  private SearchResultActionsHolder actionsHolder;
  private SearchResultNameHolder name;
  private boolean downloading;
  private SizeHolder size;
  private SourceHolder source;
  private String karmaPeerHex;

  /**
   * Creates an empty line; call {@link #initialize(UISearchResult)} before using it.
   *
   * @param stc the column set that describes this table's columns
   */
  public SearchResultDataLine(SearchTableColumns stc) {
    COLUMNS = stc;
  }

  /** Initializes this line with the specified search result. */
  public void initialize(UISearchResult sr) {
    super.initialize(sr);
    RESULT = sr;
    _mediaType = NamedMediaType.getFromExtension(getExtension());
    addedOn = sr.getCreationTime() > 0 ? new Date(sr.getCreationTime()) : null;
    actionsHolder = new SearchResultActionsHolder(sr);
    name = new SearchResultNameHolder(sr);
    // Show seeds for non-preliminary results (torrents, etc) that have seed counts
    // Preliminary results (YouTube, etc) have isPreliminary=true and should not show seeds
    downloading = isDownloading();
    size = new SizeHolder(getSize());
    source = new SourceHolder(RESULT);
    karmaPeerHex = sr.getDistributedSourcePeerHex();
  }

  /** Returns the file name followed by the seeds in parentheses, for logs and debugging. */
  public String toString() {
    return getFilename() + " (" + getSeeds() + ")";
  }

  private boolean isDownloading() {
    // Avoid constructing BTDownloadMediator (and its DOWNLOAD_TABLE_*
    // settings) in headless unit tests / CI — that path needs a display
    // and partial init leaves duplicate setting keys on retry.
    if (GraphicsEnvironment.isHeadless()) {
      return false;
    }
    try {
      return RESULT.getHash() != null
          && BTDownloadMediator.instance().isDownloading(RESULT.getHash());
    } catch (Throwable t) {
      return false;
    }
  }

  /** Returns the NamedMediaType. */
  NamedMediaType getNamedMediaType() {
    return _mediaType;
  }

  /**
   * Returns the icon. Read on every getValueAt (a cache lookup), not once in initialize():
   * IconManager answers the EDT with a placeholder until the native icon for the extension has
   * loaded in the background, and the table's refresh repaints the row when the icon changes.
   */
  private Icon getIcon() {
    if (GraphicsEnvironment.isHeadless()) {
      return null;
    }
    try {
      if (downloading) {
        return GUIMediator.getThemeImage("downloading");
      }
      String ext = FilenameUtils.getExtension(getFilename());
      return IconManager.instance().getIconForExtension(ext);
    } catch (Throwable t) {
      return null;
    }
  }

  /** Returns the extension of this result. */
  String getExtension() {
    return RESULT.getExtension();
  }

  /**
   * Returns this filename, as passed to the constructor. Limitation: if the original filename was
   * "a.", the returned value will be "a".
   */
  public String getFilename() {
    return RESULT.getFilename();
  }

  /** Returns the title shown in the Name column. */
  public String getDisplayName() {
    return RESULT.getDisplayName();
  }

  /** Gets the size of this TableLine. */
  public long getSize() {
    return RESULT.getSize();
  }

  /** Gets the LimeTableColumn for this column. */
  public LimeTableColumn getColumn(int idx) {
    return COLUMNS.getColumn(idx);
  }

  /** Returns the number of columns. */
  public int getColumnCount() {
    return SearchTableColumns.COLUMN_COUNT;
  }

  /** Determines if the column is dynamic. */
  public boolean isDynamic(int idx) {
    return false;
  }

  /** Determines if the column is clippable. */
  public boolean isClippable(int idx) {
    switch (idx) {
      case SearchTableColumns.COUNT_IDX:
      case SearchTableColumns.TYPE_IDX:
        return false;
      default:
        return true;
    }
  }

  /**
   * Returns the index of the Name column, the one searched when the user types in the table to jump
   * to a row.
   */
  public int getTypeAheadColumn() {
    return SearchTableColumns.NAME_IDX;
  }

  /** Whether this row is a distributed result, the only kind that shows its peer's karma. */
  boolean hasKarma() {
    return karmaPeerHex != null;
  }

  /**
   * The karma of the peer that returned this distributed result, from the cache: null for other
   * results, and until the value has loaded off the EDT (the table repaints these rows then).
   */
  DisplayKarma getKarma() {
    return karmaPeerHex != null
        ? DistributedSearchEngineWire.karmaDisplay().get(karmaPeerHex)
        : null;
  }

  @Override
  public String[] getToolTipArray(int col) {
    return col == SearchTableColumns.KARMA_IDX && hasKarma()
        ? new String[] {I18n.tr("Karma of the peer that shared this result")}
        : null;
  }

  @Override
  public boolean isTooltipRequired(int col) {
    return col == SearchTableColumns.KARMA_IDX && hasKarma();
  }

  /** Gets the value for the specified idx. */
  public Object getValueAt(int index) {
    switch (index) {
      case SearchTableColumns.ACTIONS_IDX:
        return actionsHolder;
      case SearchTableColumns.COUNT_IDX:
        return getSeedsAsInteger();
      case SearchTableColumns.TYPE_IDX:
        return getIcon();
      case SearchTableColumns.NAME_IDX:
        return name;
      case SearchTableColumns.SIZE_IDX:
        return size;
      case SearchTableColumns.SOURCE_IDX:
        return source;
      case SearchTableColumns.ADDED_IDX:
        return addedOn;
      case SearchTableColumns.EXTENSION_IDX:
        return getExtension();
      case SearchTableColumns.KARMA_IDX:
        return getKarma();
      default:
        return null;
    }
  }

  /**
   * Returns <code>true</code> if <code>this</code> {@link UISearchResult} is the same kind as
   * <code>line</code>'s, e.g. one from gnutella and one from gnutella. Currently we compare
   * classes.
   *
   * @param line line to which we compare
   * @return <code>true</code> if <code>this</code> {@link UISearchResult} is the same kind as
   *     <code>line</code>'s, e.g. one from gnutella and one from gnutella
   */
  final boolean isSameKindAs(SearchResultDataLine line) {
    return getSearchResult().getClass().equals(line.getSearchResult().getClass());
  }

  /**
   * Returns the underlying search result.
   *
   * @return the underlying search result
   */
  UISearchResult getSearchResult() {
    return RESULT;
  }

  /**
   * Returns the popularity number of the result as reported by the source (seeders for torrents, a
   * view count for some other sources), 0 when unknown.
   */
  public int getSeeds() {
    return RESULT.getSeeds();
  }

  /**
   * Returns the value of the Seeds column: the seeds when greater than 0 and the result is not a
   * preliminary one that only leads to a secondary search; otherwise {@code null}, which the table
   * shows blank.
   */
  public Integer getSeedsAsInteger() {
    int seedValue = RESULT.getSeeds();
    boolean shouldShowSeeds = seedValue > 0 && !isPreliminaryUI(RESULT);
    return shouldShowSeeds ? seedValue : null;
  }

  /** Returns the info hash of the result, {@code null} when it is not a torrent. */
  public String getHash() {
    return RESULT.getHash();
  }

  /** Returns the engine that produced the result. */
  public SearchEngine getSearchEngine() {
    return RESULT.getSearchEngine();
  }

  private boolean isPreliminaryUI(UISearchResult uiResult) {
    com.frostwire.search.SearchResult sr = uiResult.getSearchResult();
    return sr.isPreliminary()
        || (uiResult instanceof TelluridePartialUISearchResult)
        || (uiResult instanceof TelluridePlaylistPartialUISearchResult);
  }
}
