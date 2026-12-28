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

package com.limegroup.gnutella.gui.options.panes;

import com.frostwire.gui.theme.SkinMenuItem;
import com.frostwire.gui.theme.SkinPopupMenu;
import com.frostwire.util.Logger;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.PaddedPanel;
import com.limegroup.gnutella.gui.options.panes.ipfilter.AddRangeManuallyDialog;
import com.limegroup.gnutella.gui.options.panes.ipfilter.IPRange;
import com.limegroup.gnutella.gui.options.panes.ipfilter.SavedIPFilter;
import com.limegroup.gnutella.gui.tables.*;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.*;

/**
 * Table of the blocked IP ranges shown on the IP filter options page, with Description, Start and
 * End columns and an Edit/Remove popup menu. It is a process-wide singleton wired to its {@link
 * IPFilterPaneItem} through {@link #setPaneItem(IPFilterPaneItem)}.
 */
public class IPFilterTableMediator
    extends AbstractTableMediator<
        IPFilterTableMediator.IPFilterModel, IPFilterTableMediator.IPFilterDataLine, IPRange> {
  private static final Logger LOG = Logger.getLogger(IPFilterTableMediator.class);
  private static volatile IPFilterTableMediator INSTANCE = null;
  private static final Object SHOWING = new Object();
  private IPFilterPaneItem paneItem;

  private IPFilterTableMediator() {
    super("IP_FILTER_TABLE_MEDIATOR_ID");
  }

  /**
   * Returns the single mediator, creating it on first use. Synchronized, but the first call builds
   * Swing components, so make it on the EDT.
   */
  public static synchronized IPFilterTableMediator getInstance() {
    if (INSTANCE == null) {
      INSTANCE = new IPFilterTableMediator();
    }
    return INSTANCE;
  }

  /**
   * Makes the table show the saved ranges, if the Options page has been opened. To be called after
   * each change to them, from any thread but the EDT, because it reads the file.
   */
  public static void showSavedRanges() {
    IPFilterTableMediator table = INSTANCE;
    if (table == null) {
      return;
    }
    // One at a time, so that the last one to be shown is also the last one that was read.
    synchronized (SHOWING) {
      try {
        List<IPFilterDataLine> lines = table.DATA_MODEL.linesFor(SavedIPFilter.load());
        GUIMediator.safeInvokeAndWait(() -> table.DATA_MODEL.show(lines));
      } catch (IOException | RuntimeException e) {
        LOG.error("The IP filter table does not show what is saved", e);
      }
    }
  }

  /**
   * Sets the pane that the popup menu's Edit and Remove actions call back into. Until it is set the
   * popup menu is not offered.
   *
   * @param paneItem the owning options pane
   */
  public void setPaneItem(IPFilterPaneItem paneItem) {
    this.paneItem = paneItem;
  }

  @Override
  protected void updateSplashScreen() {}

  @Override
  protected void setupConstants() {
    MAIN_PANEL = new PaddedPanel();
    DATA_MODEL = new IPFilterTableMediator.IPFilterModel();
    TABLE = new LimeJTable(DATA_MODEL);
    TABLE.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
    // Disable tooltips to prevent macOS Input Method freeze on EDT (STRICT-EDT violation)
    javax.swing.ToolTipManager.sharedInstance().unregisterComponent(TABLE);
  }

  @Override
  protected JPopupMenu createPopupMenu() {
    if (TABLE.getSelectionModel().isSelectionEmpty() || paneItem == null) {
      return null;
    }
    int selectedRow = TABLE.getSelectedRow();
    if (selectedRow < 0) {
      return null;
    }
    IPFilterDataLine dataLine = DATA_MODEL.get(selectedRow);
    if (dataLine == null) {
      return null;
    }
    IPRange selectedRange = dataLine.getInitializeObject();
    if (selectedRange == null) {
      return null;
    }
    LOG.info(
        "createPopupMenu() - selectedRow="
            + selectedRow
            + ", selectedRange="
            + selectedRange
            + ", modelSize="
            + DATA_MODEL.getRowCount());
    JPopupMenu menu = new SkinPopupMenu();
    menu.add(
        new SkinMenuItem(
            new AbstractAction(I18n.tr("Edit")) {
              @Override
              public void actionPerformed(ActionEvent e) {
                new AddRangeManuallyDialog(paneItem, selectedRange).setVisible(true);
              }
            }));
    menu.add(
        new SkinMenuItem(
            new AbstractAction(I18n.tr("Remove")) {
              @Override
              public void actionPerformed(ActionEvent e) {
                paneItem.onRangeRemoved(selectedRange);
              }
            }));
    return menu;
  }

  /**
   * One row of the table, backed by an {@link IPRange}; the three columns show its description,
   * start address and end address.
   */
  public static class IPFilterDataLine extends AbstractDataLine<IPRange> {
    private static final int DESCRIPTION_ID = 0;
    private static final int START = 1;
    private static final int END = 2;
    private static final LimeTableColumn[] columns =
        new LimeTableColumn[] {
          new LimeTableColumn(
              DESCRIPTION_ID,
              "DESCRIPTION_ID",
              I18n.tr("Description"),
              180,
              true,
              true,
              true,
              String.class),
          new LimeTableColumn(
              START, "START", I18n.tr("Start"), 180, true, true, true, String.class),
          new LimeTableColumn(END, "END", I18n.tr("End"), 180, true, true, true, String.class)
        };

    IPFilterDataLine() {}

    @Override
    public int getColumnCount() {
      return 3;
    }

    @Override
    public LimeTableColumn getColumn(int col) {
      return columns[col];
    }

    @Override
    public boolean isDynamic(int col) {
      return false;
    }

    @Override
    public boolean isClippable(int col) {
      return false;
    }

    @Override
    public Object getValueAt(int col) {
      IPRange ipRangeHolder = getInitializeObject();
      switch (col) {
        case DESCRIPTION_ID:
          return ipRangeHolder.description();
        case START:
          return ipRangeHolder.startAddress();
        case END:
          return ipRangeHolder.endAddress();
        default:
          return null;
      }
    }

    @Override
    public int getTypeAheadColumn() {
      return 0;
    }
  }

  class IPFilterModel extends BasicDataLineModel<IPFilterDataLine, IPRange> {
    IPFilterModel() {
      super(IPFilterDataLine.class);
    }

    /**
     * The lines for these ranges: those in the table that are still right, and new ones. In a
     * sorted table they come first and stay in their order, so that only the new ones move.
     */
    private List<IPFilterDataLine> linesFor(List<IPRange> ranges) {
      Map<IPRange, IPFilterDataLine> shown = new LinkedHashMap<>();
      synchronized (getListLock()) {
        for (IPFilterDataLine line : _list) {
          shown.put(line.getInitializeObject(), line);
        }
      }
      Set<IPFilterDataLine> lines = new LinkedHashSet<>();
      if (isSorted()) {
        Set<IPRange> saved = new HashSet<>(ranges);
        shown.forEach(
            (range, line) -> {
              if (saved.contains(range)) {
                lines.add(line);
              }
            });
      }
      for (IPRange range : ranges) {
        IPFilterDataLine line = shown.get(range);
        if (line == null) {
          line = createDataLine();
        }
        line.initialize(range); // its description may be another one
        lines.add(line);
      }
      return new ArrayList<>(lines);
    }

    /** Shows these lines at once. In a sorted table a background thread then moves the new ones. */
    private void show(List<IPFilterDataLine> lines) {
      synchronized (getListLock()) {
        _list.clear();
        _list.addAll(lines);
      }
      fireTableDataChanged();
      resort();
    }
  }
}
