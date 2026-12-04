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

import com.limegroup.gnutella.gui.BoxPanel;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.LabeledComponent;
import com.limegroup.gnutella.settings.SearchSettings;
import javax.swing.*;

/**
 * Options page with a checkbox for opening a result's details web page when a download starts
 * ({@code SearchSettings.SHOW_DETAIL_PAGE_AFTER_DOWNLOAD_START}).
 *
 * @author gubatron
 * @author aldenml
 */
public class DetailsPaneItem extends AbstractPaneItem {
  private final JCheckBox DETAILS_CHECK_BOX = new JCheckBox();
  private static final String TITLE = I18n.tr("Details Page");
  private static final String DETAILS = I18n.tr("Show details web page after a download starts.");

  /** Builds the page with its checkbox; the value is loaded by {@link #initOptions()}. */
  public DetailsPaneItem() {
    super(TITLE, "");
    BoxPanel panel = new BoxPanel();
    LabeledComponent comp =
        new LabeledComponent(
            I18n.tr(DETAILS), DETAILS_CHECK_BOX, LabeledComponent.LEFT_GLUE, LabeledComponent.LEFT);
    panel.add(comp.getComponent());
    add(panel);
  }

  @Override
  public boolean applyOptions() {
    SearchSettings.SHOW_DETAIL_PAGE_AFTER_DOWNLOAD_START.setValue(DETAILS_CHECK_BOX.isSelected());
    return false;
  }

  @Override
  public void initOptions() {
    DETAILS_CHECK_BOX.setSelected(SearchSettings.SHOW_DETAIL_PAGE_AFTER_DOWNLOAD_START.getValue());
  }

  @Override
  public boolean isDirty() {
    return SearchSettings.SHOW_DETAIL_PAGE_AFTER_DOWNLOAD_START.getValue()
        != DETAILS_CHECK_BOX.isSelected();
  }
}
