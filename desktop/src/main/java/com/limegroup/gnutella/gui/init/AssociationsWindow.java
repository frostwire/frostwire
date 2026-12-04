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

package com.limegroup.gnutella.gui.init;

import com.limegroup.gnutella.gui.DialogOption;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.Line;
import com.limegroup.gnutella.gui.shell.FrostAssociations;
import com.limegroup.gnutella.gui.shell.LimeAssociationOption;
import com.limegroup.gnutella.gui.shell.ShellAssociationManager;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.settings.QuestionsHandler;
import java.awt.*;
import java.util.HashMap;
import java.util.Map;
import javax.swing.*;

/**
 * Setup wizard page where the user picks which file types and protocols (for example {@code
 * .torrent} files and {@code magnet:} links) FrostWire should open, and what to do on startup when
 * one of them is no longer associated. All supported associations start checked and the "always
 * take" choice starts selected.
 */
public class AssociationsWindow extends SetupWindow {
  /** a mapping of checkboxes to associations */
  private final Map<JCheckBox, LimeAssociationOption> associations = new HashMap<>();

  /** Check box to check associations on startup. */
  private JRadioButton always;

  private JRadioButton never;

  AssociationsWindow(SetupManager manager) {
    super(
        manager,
        I18n.tr("File & Protocol Associations"),
        I18n.tr("What type of resources should FrostWire open?"));
  }

  /**
   * Builds the page: a checkbox per supported association, a separator and the always, ask or
   * ignore radio buttons for missing associations.
   */
  protected void createWindow() {
    super.createWindow();
    // Similar to the options window, except that the radio buttons default to
    // "always" and all supported associations are allowed.
    JPanel panel = new JPanel(new GridBagLayout());
    GridBagConstraints gbc = new GridBagConstraints();
    gbc.anchor = GridBagConstraints.NORTHWEST;
    gbc.fill = GridBagConstraints.NONE;
    gbc.gridwidth = GridBagConstraints.REMAINDER;
    gbc.insets = new Insets(1, 4, 1, 0);
    for (LimeAssociationOption option : FrostAssociations.getSupportedAssociations()) {
      JCheckBox box = new JCheckBox(option.getDescription());
      box.setSelected(true);
      associations.put(box, option);
      panel.add(box, gbc);
    }
    gbc.insets = new Insets(9, 3, 9, 3);
    gbc.fill = GridBagConstraints.HORIZONTAL;
    panel.add(new Line(), gbc);
    gbc.fill = GridBagConstraints.NONE;
    gbc.insets = new Insets(1, 0, 2, 0);
    panel.add(
        new JLabel(I18n.tr("What should FrostWire do with the selected associations on startup?")),
        gbc);
    int value = QuestionsHandler.GRAB_ASSOCIATIONS.getValue();
    always =
        new JRadioButton(
            I18n.tr("Always take the selected associations."),
            DialogOption.parseInt(value) == DialogOption.YES);
    never =
        new JRadioButton(
            I18n.tr("Ignore all missing associations."),
            DialogOption.parseInt(value) == DialogOption.NO);
    JRadioButton ask =
        new JRadioButton(
            I18n.tr("Ask me what to do when an association is missing."),
            DialogOption.parseInt(value) != DialogOption.YES
                && DialogOption.parseInt(value) != DialogOption.NO);
    ButtonGroup grabGroup = new ButtonGroup();
    grabGroup.add(always);
    grabGroup.add(ask);
    grabGroup.add(never);
    always.setSelected(true);
    gbc.insets = new Insets(1, 4, 1, 0);
    panel.add(always, gbc);
    panel.add(ask, gbc);
    panel.add(never, gbc);
    gbc.weightx = 1;
    gbc.weighty = 1;
    gbc.fill = GridBagConstraints.BOTH;
    gbc.insets = new Insets(0, 0, 0, 0);
    gbc.gridheight = GridBagConstraints.REMAINDER;
    panel.add(Box.createGlue(), gbc);
    setSetupComponent(panel);
  }

  /**
   * Applies the choices: registers the checked associations and unregisters the unchecked ones
   * through the background queue, because registry access must stay off the EDT, and stores always,
   * ask or never as the {@code GRAB_ASSOCIATIONS} answer.
   *
   * @param loadCoreComponents unused by this page
   */
  public void applySettings(boolean loadCoreComponents) {
    // The registry work runs off the EDT (frostwire/frostwire#1378).
    Map<LimeAssociationOption, Boolean> choices = new HashMap<>();
    for (Map.Entry<JCheckBox, LimeAssociationOption> entry : associations.entrySet()) {
      choices.put(entry.getValue(), entry.getKey().isSelected());
    }
    ShellAssociationManager.applyChoices(choices, BackgroundQueuedExecutorService::schedule);
    DialogOption value = DialogOption.INVALID;
    if (always.isSelected()) value = DialogOption.YES;
    else if (never.isSelected()) value = DialogOption.NO;
    QuestionsHandler.GRAB_ASSOCIATIONS.setValue(value.toInt());
  }
}
