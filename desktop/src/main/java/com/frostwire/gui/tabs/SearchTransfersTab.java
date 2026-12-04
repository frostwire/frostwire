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

package com.frostwire.gui.tabs;

import com.frostwire.gui.bittorrent.BTDownloadMediator;
import com.frostwire.gui.theme.ThemeMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.settings.UISettings;
import javax.swing.*;

/**
 * Created on 6/15/16.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SearchTransfersTab extends AbstractTab {
  private final SearchTab searchTab;
  private final TransfersTab transfersTab;
  private JSplitPane searchDownloadSplitPane;

  /**
   * Creates the combined tab, titled and iconed like the search tab; the two parts are only placed
   * in the split pane when {@link #getComponent()} is first called.
   *
   * @param searchTab the top part
   * @param transfersTab the bottom part
   */
  public SearchTransfersTab(SearchTab searchTab, TransfersTab transfersTab) {
    // It will look like the SearchTab.
    super(I18n.tr("Search"), I18n.tr("Search and Download Files from the Internet."), "search_tab");
    this.searchTab = searchTab;
    this.transfersTab = transfersTab;
    this.searchDownloadSplitPane = null;
  }

  @Override
  public JComponent getComponent() {
    if (searchDownloadSplitPane == null) {
      searchDownloadSplitPane =
          new JSplitPane(
              JSplitPane.VERTICAL_SPLIT, searchTab.getComponent(), transfersTab.getComponent());
      searchDownloadSplitPane.setBorder(
          BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeMediator.LIGHT_BORDER_COLOR));
      searchDownloadSplitPane.setContinuousLayout(true);
      searchDownloadSplitPane.setResizeWeight(0.6);
      searchDownloadSplitPane.setDividerLocation(
          UISettings.UI_TRANSFERS_DIVIDER_LOCATION.getValue());
      searchDownloadSplitPane.addPropertyChangeListener(
          JSplitPane.LAST_DIVIDER_LOCATION_PROPERTY,
          evt -> {
            JSplitPane splitPane = (JSplitPane) evt.getSource();
            int current = splitPane.getDividerLocation();
            if (splitPane.getSize().height - current < BTDownloadMediator.MIN_HEIGHT) {
              splitPane.setDividerLocation(
                  splitPane.getSize().height - BTDownloadMediator.MIN_HEIGHT);
            }
            UISettings.UI_TRANSFERS_DIVIDER_LOCATION.setValue(splitPane.getDividerLocation());
          });
    }
    return searchDownloadSplitPane;
  }

  /**
   * Moves the divider between search and transfers; does nothing until {@link #getComponent()} has
   * created the split pane.
   *
   * @param newLocation divider position in pixels from the top of the split pane
   */
  public void setDividerLocation(int newLocation) {
    if (searchDownloadSplitPane != null) {
      searchDownloadSplitPane.setDividerLocation(newLocation);
    }
  }
}
