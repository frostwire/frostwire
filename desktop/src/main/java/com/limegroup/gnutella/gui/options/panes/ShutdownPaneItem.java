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

import com.frostwire.util.OSUtils;
import com.limegroup.gnutella.gui.BoxPanel;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.ResourceManager;
import com.limegroup.gnutella.settings.ApplicationSettings;
import javax.swing.*;

/**
 * This class defines the panel in the options window that allows the user to select the default
 * shutdown behavior.
 */
public class ShutdownPaneItem extends AbstractPaneItem {
  /** Title of the page's titled border. */
  public static final String TITLE = I18n.tr("Shutdown Behavior");

  /** Explanatory text shown at the top of the page. */
  public static final String LABEL = I18n.tr("You can choose the default shutdown behavior.");

  /** RadioButton for selecting immediate shutdown */
  private final JRadioButton shutdownImmediately;

  /**
   * RadioButton for selecting the minimize to tray option. This option is only displayed on systems
   * that support the tray.
   */
  private final JRadioButton minimizeToTray;

  private final JCheckBox _checkBoxShowHideExitDialog;

  /** Creates new ShutdownOptionsPaneItem */
  public ShutdownPaneItem() {
    super(TITLE, LABEL);
    BoxPanel buttonPanel = new BoxPanel();
    String immediateLabel = I18n.tr("Shutdown Immediately");
    String minimizeLabel = I18n.tr("Minimize to System Tray");
    shutdownImmediately = new JRadioButton(I18n.tr(immediateLabel));
    minimizeToTray = new JRadioButton(I18n.tr(minimizeLabel));
    String showHideExitDialogLabel = I18n.tr("Show dialog to ask before close");
    _checkBoxShowHideExitDialog = new JCheckBox(showHideExitDialogLabel);
    ButtonGroup bg = new ButtonGroup();
    buttonPanel.add(shutdownImmediately);
    bg.add(shutdownImmediately);
    if (trayOffered()) {
      buttonPanel.add(minimizeToTray);
      bg.add(minimizeToTray);
    }
    BoxPanel mainPanel = new BoxPanel(BoxPanel.X_AXIS);
    mainPanel.add(buttonPanel);
    mainPanel.add(Box.createHorizontalGlue());
    mainPanel.add(_checkBoxShowHideExitDialog);
    mainPanel.add(Box.createHorizontalGlue());
    add(mainPanel);
  }

  /** Applies the options currently set in this `PaneItem`. */
  public boolean applyOptions() {
    if (minimizeToTray.isSelected()) {
      ApplicationSettings.MINIMIZE_TO_TRAY.setValue(true);
    } else { // if(shutdownImmediately.isSelected())
      ApplicationSettings.MINIMIZE_TO_TRAY.setValue(false);
    }
    ApplicationSettings.SHOW_HIDE_EXIT_DIALOG.setValue(_checkBoxShowHideExitDialog.isSelected());
    return false;
  }

  /** Sets the options for the fields in this `PaneItem` when the window is shown. */
  public void initOptions() {
    if (effectiveMinimizeToTray()) {
      minimizeToTray.setSelected(true);
    } else {
      shutdownImmediately.setSelected(true);
    }
    _checkBoxShowHideExitDialog.setSelected(ApplicationSettings.SHOW_HIDE_EXIT_DIALOG.getValue());
  }

  /**
   * Returns whether the minimize-to-tray or exit-immediately radio, or the show-exit-dialog
   * checkbox, differs from the saved {@code ApplicationSettings}.
   */
  public boolean isDirty() {
    boolean minimized = effectiveMinimizeToTray();
    return minimizeToTray.isSelected() != minimized
        || shutdownImmediately.isSelected() == minimized
        || _checkBoxShowHideExitDialog.isSelected()
            != ApplicationSettings.SHOW_HIDE_EXIT_DIALOG.getValue();
  }

  /** Whether the minimize to tray radio is offered on this system. */
  static boolean trayOffered() {
    return OSUtils.supportsTray() && ResourceManager.instance().isTrayIconAvailable();
  }

  /**
   * The stored choice as this pane can show it: a stored "minimize to tray" falls back to "shutdown
   * immediately" when the system cannot offer the tray.
   */
  private static boolean effectiveMinimizeToTray() {
    return ApplicationSettings.MINIMIZE_TO_TRAY.getValue() && trayOffered();
  }
}
