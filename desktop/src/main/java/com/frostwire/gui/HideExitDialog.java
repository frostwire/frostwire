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

package com.frostwire.gui;

import com.limegroup.gnutella.gui.DropTargets;
import com.limegroup.gnutella.gui.GUIUtils;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.settings.ApplicationSettings;
import java.awt.*;
import java.awt.event.ActionEvent;
import javax.swing.*;

/**
 * Modal dialog asking whether closing the main window should hide FrostWire to the tray or exit.
 * With "Don't show this again" checked (the default) the choice is stored in {@code
 * ApplicationSettings.MINIMIZE_TO_TRAY} and the dialog is disabled via {@code
 * SHOW_HIDE_EXIT_DIALOG}. Swing component: create and show it on the EDT.
 *
 * @author gubatron
 * @author aldenml
 */
public class HideExitDialog extends JDialog {
  /** Result before the user pressed a button, or when the dialog was closed without choosing. */
  public static final int NONE = 0;

  /** Result when the user pressed Hide: keep running in the background. */
  public static final int HIDE = 1;

  private static final int EXIT = 2;
  private JCheckBox _checkBox;
  private int _result;

  /**
   * Builds the dialog, centered on {@code frame}; it is shown by the caller, and being application
   * modal it blocks until closed.
   *
   * @param frame the owner window
   */
  public HideExitDialog(JFrame frame) {
    super(frame, I18n.tr("Do you want to hide FrostWire?"));
    _result = NONE;
    setupUI();
    setLocationRelativeTo(frame);
  }

  /**
   * The message, one plain label per line. An HTML label built here made Swing load its HTML kit
   * and lay out the text on the EDT during the window-close event (frostwire/frostwire#1394).
   */
  static JLabel[] messageLabels() {
    return new JLabel[] {
      new JLabel(I18n.tr("Closing the FrostWire window will only hide the application")),
      new JLabel(I18n.tr("This way file transfers may continue in the background."))
    };
  }

  private void setupUI() {
    setResizable(false);
    getContentPane().setLayout(new GridBagLayout());
    GridBagConstraints c;
    JPanel _label = new JPanel();
    _label.setOpaque(false);
    _label.setLayout(new BoxLayout(_label, BoxLayout.Y_AXIS));
    for (JLabel line : messageLabels()) {
      _label.add(line);
    }
    c = new GridBagConstraints();
    c.gridwidth = GridBagConstraints.REMAINDER;
    c.anchor = GridBagConstraints.WEST;
    c.insets = new Insets(5, 5, 5, 5);
    getContentPane().add(_label, c);
    _checkBox = new JCheckBox(I18n.tr("Don't show this again"));
    _checkBox.setSelected(true);
    c = new GridBagConstraints();
    c.gridwidth = GridBagConstraints.REMAINDER;
    c.anchor = GridBagConstraints.WEST;
    c.insets = new Insets(5, 5, 5, 5);
    getContentPane().add(_checkBox, c);
    // hide button
    JButton _buttonHide = new JButton(I18n.tr("Hide"));
    _buttonHide.addActionListener(this::buttonHide_actionPerformed);
    c = new GridBagConstraints();
    c.insets = new Insets(4, 430, 8, 4);
    c.fill = GridBagConstraints.NONE;
    c.gridwidth = GridBagConstraints.RELATIVE;
    c.anchor = GridBagConstraints.EAST;
    c.ipadx = 20;
    getContentPane().add(_buttonHide, c);
    // exit button
    JButton _buttonExit = new JButton(I18n.tr("Exit"));
    _buttonExit.addActionListener(this::buttonExit_actionPerformed);
    c = new GridBagConstraints();
    c.insets = new Insets(4, 0, 8, 6);
    c.fill = GridBagConstraints.NONE;
    c.gridwidth = GridBagConstraints.REMAINDER;
    c.anchor = GridBagConstraints.EAST;
    c.ipadx = 18;
    getContentPane().add(_buttonExit, c);
    // Takes no drops: no drag-and-drop registration with the OS when realized (#1471).
    DropTargets.removeAll(this);
    pack();
    setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
    setModalityType(ModalityType.APPLICATION_MODAL);
    getRootPane().setDefaultButton(_buttonHide);
    GUIUtils.addHideAction((JComponent) getContentPane());
  }

  private void buttonHide_actionPerformed(ActionEvent e) {
    _result = HIDE;
    if (_checkBox.isSelected()) {
      ApplicationSettings.MINIMIZE_TO_TRAY.setValue(true);
      ApplicationSettings.SHOW_HIDE_EXIT_DIALOG.setValue(false);
    }
    GUIUtils.getDisposeAction().actionPerformed(e);
  }

  private void buttonExit_actionPerformed(ActionEvent e) {
    _result = EXIT;
    if (_checkBox.isSelected()) {
      ApplicationSettings.MINIMIZE_TO_TRAY.setValue(false);
      ApplicationSettings.SHOW_HIDE_EXIT_DIALOG.setValue(false);
    }
    GUIUtils.getDisposeAction().actionPerformed(e);
  }

  /**
   * Returns {@link #NONE}, {@link #HIDE}, or 2 when the user pressed Exit (that value is private).
   */
  public int getResult() {
    return _result;
  }
}
