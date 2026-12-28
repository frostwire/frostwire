/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa), Jose Molina (@votaguz)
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

package com.frostwire.gui.components.transfers;

import com.frostwire.bittorrent.BTDownloadItem;
import com.frostwire.gui.bittorrent.TransferDetailFilesActionsRenderer;
import com.frostwire.gui.theme.SkinMenu;
import com.frostwire.gui.theme.SkinMenuItem;
import com.frostwire.gui.theme.SkinPopupMenu;
import com.frostwire.jlibtorrent.Priority;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.PaddedPanel;
import com.limegroup.gnutella.gui.PlainText;
import com.limegroup.gnutella.gui.dnd.DNDUtils;
import com.limegroup.gnutella.gui.search.GenericCellEditor;
import com.limegroup.gnutella.gui.tables.AbstractTableMediator;
import com.limegroup.gnutella.gui.tables.LimeJTable;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;

/**
 * Mediator of the Files table: shows the {@link TransferDetailFiles.TransferItemHolder}s, keeps the
 * selection across the once-per-second refreshes (it leaves the table alone when the visible
 * holders did not change) and notifies a callback when a file priority is changed. Table work
 * happens on the EDT.
 */
public class TransferDetailFilesTableMediator
    extends AbstractTableMediator<
        TransferDetailFilesModel,
        TransferDetailFilesDataLine,
        TransferDetailFiles.TransferItemHolder> {

  private Runnable onPriorityChangedCallback;

  TransferDetailFilesTableMediator() {
    super("TRANSFER_DETAIL_FILES_TABLE_MEDIATOR");
  }

  void setOnPriorityChangedCallback(Runnable callback) {
    this.onPriorityChangedCallback = callback;
  }

  void setHolders(List<TransferDetailFiles.TransferItemHolder> holders) {
    // The Files tab refreshes every second. Skip the rebuild when the visible
    // holders are unchanged so the table (and its selection) is left alone.
    if (sameAsDisplayed(holders)) {
      return;
    }
    if (TABLE.isEditing()) {
      TABLE.getCellEditor().cancelCellEditing();
    }
    Set<Integer> selectedFileOffsets = selectedFileOffsets();
    DATA_MODEL.setHolders(holders);
    restoreSelectionByFileOffset(selectedFileOffsets);
  }

  /** True when the displayed rows already match the requested holders in order and identity. */
  private boolean sameAsDisplayed(List<TransferDetailFiles.TransferItemHolder> holders) {
    if (holders == null || DATA_MODEL.getRowCount() != holders.size()) {
      return false;
    }
    for (int row = 0; row < holders.size(); row++) {
      TransferDetailFilesDataLine line = DATA_MODEL.get(row);
      if (line == null || line.getInitializeObject() != holders.get(row)) {
        return false;
      }
    }
    return true;
  }

  private Set<Integer> selectedFileOffsets() {
    Set<Integer> offsets = new HashSet<>();
    for (int viewRow : TABLE.getSelectedRows()) {
      int modelRow = TABLE.convertRowIndexToModel(viewRow);
      TransferDetailFilesDataLine line = DATA_MODEL.get(modelRow);
      if (line != null && line.getInitializeObject() != null) {
        offsets.add(line.getInitializeObject().fileOffset);
      }
    }
    return offsets;
  }

  private void restoreSelectionByFileOffset(Set<Integer> offsets) {
    TABLE.clearSelection();
    if (offsets.isEmpty()) {
      return;
    }
    for (int modelRow = 0; modelRow < DATA_MODEL.getRowCount(); modelRow++) {
      TransferDetailFilesDataLine line = DATA_MODEL.get(modelRow);
      if (line != null
          && line.getInitializeObject() != null
          && offsets.contains(line.getInitializeObject().fileOffset)) {
        int viewRow = TABLE.convertRowIndexToView(modelRow);
        if (viewRow >= 0) {
          TABLE.addRowSelectionInterval(viewRow, viewRow);
        }
      }
    }
  }

  @Override
  protected void updateSplashScreen() {}

  List<TransferDetailFilesDataLine> getSelectedLines() {
    int[] selected = TABLE.getSelectedRows();
    List<TransferDetailFilesDataLine> lines = new ArrayList<>(selected.length);
    for (int aSelected : selected) {
      lines.add(DATA_MODEL.get(aSelected));
    }
    return lines;
  }

  @Override
  protected void setupConstants() {
    MAIN_PANEL = new PaddedPanel();
    DATA_MODEL = new TransferDetailFilesModel();
    TABLE = new LimeJTable(DATA_MODEL);
    TABLE.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
    DATA_MODEL.sort(1); // by file #

    // Dim skipped files in the Name column so they appear visually distinct
    DefaultTableCellRenderer skippedRenderer =
        new DefaultTableCellRenderer() {
          @Override
          public Component getTableCellRendererComponent(
              JTable table,
              Object value,
              boolean isSelected,
              boolean hasFocus,
              int row,
              int column) {
            Component c =
                super.getTableCellRendererComponent(
                    table, value, isSelected, hasFocus, row, column);
            if (!isSelected && row >= 0 && row < DATA_MODEL.getRowCount()) {
              TransferDetailFilesDataLine line = DATA_MODEL.get(row);
              if (line != null) {
                TransferDetailFiles.TransferItemHolder holder = line.getInitializeObject();
                if (holder != null && holder.skipped) {
                  c.setForeground(Color.GRAY);
                } else {
                  c.setForeground(table.getForeground());
                }
              }
            }
            return c;
          }
        };
    PlainText.only(skippedRenderer);
    TABLE.getColumnModel().getColumn(2).setCellRenderer(skippedRenderer); // Name column

    // Click on Priority column shows popup menu
    TABLE.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            int col = TABLE.columnAtPoint(e.getPoint());
            if (col != 6) return; // Priority column
            int row = TABLE.rowAtPoint(e.getPoint());
            if (row < 0 || row >= DATA_MODEL.getRowCount()) return;
            TransferDetailFilesDataLine line = DATA_MODEL.get(row);
            if (line == null) return;
            TransferDetailFiles.TransferItemHolder holder = line.getInitializeObject();
            if (holder == null) return;
            showPriorityPopup(e.getComponent(), e.getX(), e.getY(), holder);
          }
        });
  }

  private void showPriorityPopup(
      Component invoker, int x, int y, TransferDetailFiles.TransferItemHolder holder) {
    JPopupMenu menu = new SkinPopupMenu();
    int[][] priorities = {
      {0, Priority.IGNORE.swig()},
      {1, Priority.NORMAL.swig()},
      {2, Priority.TWO.swig()},
      {3, Priority.THREE.swig()},
      {4, Priority.FOUR.swig()},
      {5, Priority.FIVE.swig()},
      {6, Priority.SIX.swig()},
      {7, Priority.SEVEN.swig()},
    };
    for (int[] pair : priorities) {
      int p = pair[0];
      String label = TransferDetailFilesDataLine.priorityToString(p);
      JMenuItem item = new SkinMenuItem(label);
      if (holder.priority == p) {
        item.setEnabled(false);
      }
      final int targetPriority = pair[1];
      item.addActionListener(e -> setFilePriority(holder, targetPriority));
      menu.add(item);
    }
    menu.show(invoker, x, y);
  }

  private void setFilePriority(TransferDetailFiles.TransferItemHolder holder, int priority) {
    if (!(holder.transferItem instanceof BTDownloadItem)) {
      return;
    }
    BTDownloadItem btItem = (BTDownloadItem) holder.transferItem;
    BackgroundQueuedExecutorService.schedule(
        () -> {
          btItem.setPriority(Priority.fromSwig(priority));
          if (onPriorityChangedCallback != null) {
            SwingUtilities.invokeLater(onPriorityChangedCallback);
          }
        });
  }

  @Override
  protected JPopupMenu createPopupMenu() {
    int selectedRow = TABLE.getSelectedRow();
    if (selectedRow < 0) {
      return null;
    }
    TransferDetailFilesModel dataModel = getDataModel();
    TransferDetailFilesDataLine transferDetailFilesDataLine = dataModel.get(selectedRow);
    if (transferDetailFilesDataLine == null) {
      return null;
    }
    TransferDetailFiles.TransferItemHolder transferItemHolder =
        transferDetailFilesDataLine.getInitializeObject();
    if (transferItemHolder == null) {
      return null;
    }
    JPopupMenu menu = new SkinPopupMenu();
    if (transferItemHolder.skipped) {
      menu.add(new TransferDetailFilesActionsRenderer.DownloadAction(transferItemHolder));
    } else {
      menu.add(new TransferDetailFilesActionsRenderer.OpenInFolderAction(transferItemHolder));
      if (transferItemHolder.complete) {
        menu.add(new TransferDetailFilesActionsRenderer.PlayAction(transferItemHolder));
        menu.add(new TransferDetailFilesActionsRenderer.ShareAction(transferItemHolder));
      }
    }
    // Also add priority submenu
    menu.addSeparator();
    JMenu priorityMenu = new SkinMenu(I18n.tr("Set Priority"));
    int[][] priorities = {
      {0, Priority.IGNORE.swig()},
      {1, Priority.NORMAL.swig()},
      {2, Priority.TWO.swig()},
      {3, Priority.THREE.swig()},
      {4, Priority.FOUR.swig()},
      {5, Priority.FIVE.swig()},
      {6, Priority.SIX.swig()},
      {7, Priority.SEVEN.swig()},
    };
    for (int[] pair : priorities) {
      int p = pair[0];
      String label = TransferDetailFilesDataLine.priorityToString(p);
      JMenuItem item = new SkinMenuItem(label);
      if (transferItemHolder.priority == p) {
        item.setEnabled(false);
      }
      final int targetPriority = pair[1];
      item.addActionListener(e -> setFilePriority(transferItemHolder, targetPriority));
      priorityMenu.add(item);
    }
    menu.add(priorityMenu);
    return menu;
  }

  @Override
  protected void setDefaultRenderers() {
    super.setDefaultRenderers();
    TABLE.setDefaultRenderer(
        TransferDetailFiles.TransferItemHolder.class, getTransferDetailFileActionsRenderer());
  }

  @Override
  protected void setDefaultEditors() {
    TransferDetailFilesDataLine.ACTIONS_COLUMN.setCellEditor(
        new GenericCellEditor(getTransferDetailFileActionsRenderer()));
    TransferDetailFilesDataLine.ACTIONS_COLUMN.setCellRenderer(
        getTransferDetailFileActionsRenderer());
  }

  @Override
  protected void setupDragAndDrop() {
    DNDUtils.enableDrag(TABLE);
    TABLE.setTransferHandler(new TransferDetailFilesTableTransferHandler(this));
  }
}
