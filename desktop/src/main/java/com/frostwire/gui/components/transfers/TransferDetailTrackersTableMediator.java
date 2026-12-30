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

import com.limegroup.gnutella.gui.PaddedPanel;
import com.limegroup.gnutella.gui.tables.AbstractTableMediator;
import com.limegroup.gnutella.gui.tables.LimeJTable;
import java.util.List;
import javax.swing.*;

/**
 * Mediator of the Trackers table: read-only, with no popup menu and no selection handling. Table
 * work happens on the EDT.
 */
public class TransferDetailTrackersTableMediator
    extends AbstractTableMediator<
        TransferDetailTrackersModel,
        TransferDetailTrackersDataLine,
        TransferDetailTrackers.TrackerItemHolder> {
  private List<String> shown = List.of();

  TransferDetailTrackersTableMediator() {
    this("TRANSFER_DETAIL_TRACKERS_TABLE_MEDIATOR");
  }

  /** The settings of a table can be made once per {@code id}, so a test needs its own. */
  TransferDetailTrackersTableMediator(String id) {
    super(id);
  }

  /**
   * Shows exactly {@code trackers}, the last one on top. While they are the same trackers, each row
   * stays in place and only its numbers change.
   */
  void showTrackers(List<TransferDetailTrackers.TrackerItemHolder> trackers) {
    List<String> urls = trackers.stream().map(tracker -> tracker.url).toList();
    if (!urls.equals(shown)) {
      clearTable();
      shown = urls;
    }
    KeyedRowSync.sync(DATA_MODEL, trackers, tracker -> tracker.trackerOffset);
  }

  @Override
  protected void setDefaultRenderers() {
    super.setDefaultRenderers();
    TransferDetailTrackersDataLine.installStatusRenderer();
  }

  @Override
  protected void updateSplashScreen() {}

  @Override
  protected void setupConstants() {
    MAIN_PANEL = new PaddedPanel();
    DATA_MODEL = new TransferDetailTrackersModel();
    TABLE = new LimeJTable(DATA_MODEL);
    TABLE.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
  }

  @Override
  protected JPopupMenu createPopupMenu() {
    return null;
  }

  @Override
  public void handleActionKey() {}

  @Override
  public void handleSelection(int row) {}

  @Override
  public void handleNoSelection() {}
}
