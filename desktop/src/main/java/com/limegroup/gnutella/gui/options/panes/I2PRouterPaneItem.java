/*
 *     Created by Angel Leon (@gubatron)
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

import com.frostwire.gui.bittorrent.TorrentNetworkChoice;
import com.limegroup.gnutella.gui.*;
import com.limegroup.gnutella.gui.GUIUtils.SizePolicy;
import com.limegroup.gnutella.settings.ConnectionSettings;
import javax.swing.*;

/** Options &gt; I2P &gt; Router: FrostWire's built-in I2P router and an external one. */
public final class I2PRouterPaneItem extends AbstractPaneItem {
  private static final String TITLE = I18n.tr("Router");
  private static final String LABEL =
      I18n.tr(
          "FrostWire has its own I2P router built in: start it from the I2P badge in the status bar or from here, there is nothing else to install.");

  private final I2pRouterPanel routerPanel = new I2pRouterPanel();
  private final JCheckBox I2P_ENABLED_CHECKBOX =
      new JCheckBox(I18n.tr("Use my own I2P router instead (external)"));
  private final JTextField I2P_HOST_FIELD = new SizedTextField(12, SizePolicy.RESTRICT_HEIGHT);
  private final WholeNumberField I2P_PORT_FIELD =
      new SizedWholeNumberField(7656, 5, SizePolicy.RESTRICT_BOTH);

  /** Builds the page. */
  public I2PRouterPaneItem() {
    super(TITLE, LABEL);

    JLabel builtinTitle = new JLabel(I18n.tr("Built-in I2P router"));
    builtinTitle.setFont(builtinTitle.getFont().deriveFont(java.awt.Font.BOLD));
    add(builtinTitle);
    add(routerPanel);
    add(
        TorrentNetworkChoice.plainNote(
            I18n.tr("It starts and stops at once; you do not need to press Apply.")));
    add(getHorizontalSeparator());

    JLabel externalTitle = new JLabel(I18n.tr("External I2P router"));
    externalTitle.setFont(externalTitle.getFont().deriveFont(java.awt.Font.BOLD));
    add(externalTitle);

    I2P_ENABLED_CHECKBOX.addItemListener(e -> updateState());
    add(I2P_ENABLED_CHECKBOX);
    add(getHorizontalSeparator());

    BoxPanel bridgePanel = new BoxPanel(BoxPanel.X_AXIS);
    bridgePanel.add(
        new LabeledComponent(
                I18n.tr("External router address (SAM bridge):"),
                I2P_HOST_FIELD,
                LabeledComponent.NO_GLUE,
                LabeledComponent.LEFT)
            .getComponent());
    bridgePanel.addHorizontalComponentGap();
    bridgePanel.add(
        new LabeledComponent(
                I18n.tr("Port:"), I2P_PORT_FIELD, LabeledComponent.NO_GLUE, LabeledComponent.LEFT)
            .getComponent());
    add(bridgePanel);
    // What happens when both routers exist (BuiltinI2pRouter: the built-in one wins while it runs)
    add(
        TorrentNetworkChoice.plainNote(
            I18n.tr(
                "If the built-in router is running, FrostWire uses it. When you turn it off, FrostWire goes back to the external router set here, if there is one.")));
  }

  @Override
  public void initOptions() {
    I2P_ENABLED_CHECKBOX.setSelected(ConnectionSettings.I2P_ENABLED.getValue());
    I2P_HOST_FIELD.setText(ConnectionSettings.I2P_HOSTNAME.getValue());
    I2P_PORT_FIELD.setValue(ConnectionSettings.I2P_PORT.getValue());
    updateState();
  }

  @Override
  public boolean applyOptions() {
    I2PSettings.applyRouter(
        I2P_ENABLED_CHECKBOX.isSelected(), I2P_HOST_FIELD.getText(), I2P_PORT_FIELD.getValue());
    return false;
  }

  /** Whether the external router's choices differ from what is saved. */
  public boolean isDirty() {
    return ConnectionSettings.I2P_ENABLED.getValue() != I2P_ENABLED_CHECKBOX.isSelected()
        || !ConnectionSettings.I2P_HOSTNAME.getValue().equals(I2P_HOST_FIELD.getText())
        || ConnectionSettings.I2P_PORT.getValue() != I2P_PORT_FIELD.getValue();
  }

  private void updateState() {
    boolean enabled = I2P_ENABLED_CHECKBOX.isSelected();
    I2P_HOST_FIELD.setEnabled(enabled);
    I2P_PORT_FIELD.setEnabled(enabled);
  }
}
