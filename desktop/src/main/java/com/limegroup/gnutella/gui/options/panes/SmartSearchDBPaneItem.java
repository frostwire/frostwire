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

import com.frostwire.gui.theme.PlatformFonts;
import com.limegroup.gnutella.gui.DialogOption;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.LabeledComponent;
import com.limegroup.gnutella.gui.search.SearchMediator;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import com.limegroup.gnutella.settings.SearchSettings;
import java.awt.*;
import javax.swing.*;

/**
 * Options page for the Smart Search database: an enable checkbox, the number of torrents the
 * database has learned about, and a button that erases that data.
 */
public final class SmartSearchDBPaneItem extends AbstractPaneItem {
  /** Title of the page's titled border. */
  public static final String TITLE = I18n.tr("Smart Search");

  /** Explanatory text shown at the top of the page. */
  public static final String LABEL =
      I18n.tr(
          "The Smart Search database is used to speed up individual file searches, it's how FrostWire remembers information about .torrent contents.");

  private final JLabel _numTorrentsLabel;
  private final JCheckBox smartSearchEnabled;
  private long _numTorrents = 0;

  /** The constructor constructs all of the elements of this `AbstractPaneItem`. */
  public SmartSearchDBPaneItem() {
    super(TITLE, LABEL);
    Font font = PlatformFonts.dialog(Font.BOLD, 12);
    _numTorrentsLabel = new JLabel();
    _numTorrentsLabel.setFont(font);
    smartSearchEnabled =
        new JCheckBox(
            I18n.tr("Enable Smart Search"), SearchSettings.SMART_SEARCH_ENABLED.getValue());
    LabeledComponent numTorrentsComp =
        new LabeledComponent(I18n.tr("Total torrents indexed"), _numTorrentsLabel);
    add(getVerticalSeparator());
    JButton resetButton = new JButton(I18n.tr("Reset Smart Search Database"));
    resetButton.addActionListener(
        e ->
            GUIMediator.safeInvokeLater(
                () -> {
                  resetSmartSearchDB();
                  initOptions();
                }));
    add(smartSearchEnabled);
    add(getVerticalSeparator());
    add(numTorrentsComp.getComponent());
    add(getVerticalSeparator());
    add(resetButton);
  }

  /**
   * Asks the user to confirm and, only on YES, clears the search cache through {@code
   * SearchMediator.clearCache()}. Shows a modal confirmation dialog, so it runs on the EDT from the
   * button.
   */
  protected void resetSmartSearchDB() {
    DialogOption showConfirmDialog =
        GUIMediator.showYesNoMessage(
            I18n.tr(
                "If you continue you will erase all the information related to\n{0} torrents that FrostWire has learned to speed up your search results.\nDo you wish to continue?",
                _numTorrents),
            I18n.tr("Are you sure?"),
            JOptionPane.QUESTION_MESSAGE);
    if (showConfirmDialog == DialogOption.YES) {
      SearchMediator.instance().clearCache();
    }
  }

  /**
   * Defines the abstract method in `AbstractPaneItem`.
   *
   * <p>
   *
   * <p>Sets the options for the fields in this `PaneItem` when the window is shown.
   */
  public void initOptions() {
    _numTorrentsLabel.setText("...");
    DesktopParallelExecutor.execute(
        () -> {
          _numTorrents = SearchMediator.instance().getTotalTorrents();
          GUIMediator.safeInvokeLater(
              () -> {
                _numTorrentsLabel.setText(String.valueOf(_numTorrents));
                smartSearchEnabled.setSelected(SearchSettings.SMART_SEARCH_ENABLED.getValue());
              });
        });
  }

  /**
   * Defines the abstract method in `AbstractPaneItem`.
   *
   * <p>
   *
   * <p>Applies the options currently set in this window, displaying an error message to the user if
   * a setting could not be applied.
   */
  public boolean applyOptions() {
    SearchSettings.SMART_SEARCH_ENABLED.setValue(smartSearchEnabled.isSelected());
    return false;
  }

  /**
   * Returns whether the checkbox differs from the saved {@code
   * SearchSettings.SMART_SEARCH_ENABLED}.
   */
  public boolean isDirty() {
    return SearchSettings.SMART_SEARCH_ENABLED.getValue() != smartSearchEnabled.isSelected();
  }
}
