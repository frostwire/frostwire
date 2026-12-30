package com.frostwire.gui.bittorrent;

import com.frostwire.gui.filters.TableLineFilter;
import com.limegroup.gnutella.settings.BittorrentSettings;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Filters out certain rows from the data model.
 *
 * @author Sumeet Thadani, Sam Berlin, Gubatron
 */
public class BTDownloadRowFilteredModel extends BTDownloadModel {
  /** The filter to use in this row filter. */
  private final TableLineFilter<BTDownloadDataLine> FILTER;

  /** The filtered out lines. Guarded by {@link #getListLock()}, like the lines shown. */
  private final List<BTDownloadDataLine> HIDDEN;

  /** Constructs a TableRowFilter with the specified TableLineFilter. */
  BTDownloadRowFilteredModel(TableLineFilter<BTDownloadDataLine> f) {
    if (f == null) throw new NullPointerException("null filter");
    FILTER = f;
    HIDDEN = new ArrayList<>();
  }

  /** Determines whether or not this line should be added. */
  public int add(BTDownloadDataLine tl, int row) {
    if (!allow(tl)) {
      synchronized (getListLock()) {
        HIDDEN.add(tl);
      }
      return -1;
    } else {
      return super.add(tl, row);
    }
  }

  @Override
  public void clear() {
    synchronized (getListLock()) {
      HIDDEN.clear();
    }
    super.clear();
  }

  /** Notification that the filters have changed. */
  void filtersChanged() {
    rebuild();
  }

  /**
   * Drops the row of a transfer, whether shown or filtered out, without removing the transfer
   * itself. EDT only.
   */
  void removeLine(BTDownload downloader) {
    int row = getRow(downloader);
    if (row != -1) {
      removeLine(row);
      return;
    }
    BTDownloadDataLine line = takeHiddenLine(downloader);
    if (line != null) {
      remove(downloader.getHash());
      line.cleanup();
    }
  }

  private BTDownloadDataLine takeHiddenLine(BTDownload downloader) {
    synchronized (getListLock()) {
      for (Iterator<BTDownloadDataLine> it = HIDDEN.iterator(); it.hasNext(); ) {
        BTDownloadDataLine line = it.next();
        if (line.getInitializeObject().equals(downloader)) {
          it.remove();
          return line;
        }
      }
    }
    return null;
  }

  /** Determines whether or not the specified line is allowed by the filter. */
  private boolean allow(BTDownloadDataLine tl) {
    return FILTER.allow(tl);
  }

  /** Returns every transfer, the shown ones in table order and then the filtered out ones. */
  @Override
  public List<BTDownload> snapshotAllDownloads() {
    synchronized (getListLock()) {
      List<BTDownload> downloads = super.snapshotAllDownloads();
      for (BTDownloadDataLine line : HIDDEN) {
        downloads.add(line.getInitializeObject());
      }
      return downloads;
    }
  }

  /**
   * Re-applies the filter to every transfer, shown or hidden: one sort of the shown lines and one
   * table-changed event, instead of a sorted insert and an insert event per row. Both lists change
   * in one step, so a reader on another thread never misses a transfer or sees it twice.
   */
  private void rebuild() {
    List<BTDownloadDataLine> all;
    synchronized (getListLock()) {
      all = new ArrayList<>(_list);
      all.addAll(HIDDEN);
    }
    List<BTDownloadDataLine> shown = new ArrayList<>(all.size());
    List<BTDownloadDataLine> hidden = new ArrayList<>();
    for (BTDownloadDataLine line : all) {
      (allow(line) ? shown : hidden).add(line);
    }
    setRows(
        shown,
        () -> {
          HIDDEN.clear();
          HIDDEN.addAll(hidden);
        });
  }

  @Override
  public void sort(int col) {
    super.sort(col);
    saveSortSettings();
  }

  @Override
  public void unsort() {
    super.unsort();
    saveSortSettings();
  }

  private void saveSortSettings() {
    BittorrentSettings.BTMEDIATOR_COLUMN_SORT_INDEX.setValue(getSortColumn());
    BittorrentSettings.BTMEDIATOR_COLUMN_SORT_ORDER.setValue(isSortAscending());
  }
}
