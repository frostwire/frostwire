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

import com.limegroup.gnutella.gui.*;
import com.limegroup.gnutella.gui.GUIUtils.SizePolicy;
import com.limegroup.gnutella.settings.ConnectionSettings;
import javax.swing.*;

/** Options &gt; I2P &gt; Tunnels: how many tunnels the router builds and how long they are. */
public final class I2PTunnelsPaneItem extends AbstractPaneItem {
  private static final String TITLE = I18n.tr("Tunnels");

  private final WholeNumberField I2P_INBOUND_QUANTITY_FIELD =
      new SizedWholeNumberField(3, 2, SizePolicy.RESTRICT_BOTH);
  private final WholeNumberField I2P_OUTBOUND_QUANTITY_FIELD =
      new SizedWholeNumberField(3, 2, SizePolicy.RESTRICT_BOTH);
  private final WholeNumberField I2P_INBOUND_LENGTH_FIELD =
      new SizedWholeNumberField(3, 2, SizePolicy.RESTRICT_BOTH);
  private final WholeNumberField I2P_OUTBOUND_LENGTH_FIELD =
      new SizedWholeNumberField(3, 2, SizePolicy.RESTRICT_BOTH);

  /** Builds the page. */
  public I2PTunnelsPaneItem() {
    super(
        TITLE,
        I18n.tr("Note: Tunnels [1-16], Hops [0-7]. Higher values = more anonymity, slower speed."));
    addRow(
        pair(
            I18n.tr("Inbound Tunnels:"),
            I2P_INBOUND_QUANTITY_FIELD,
            I18n.tr("Outbound Tunnels:"),
            I2P_OUTBOUND_QUANTITY_FIELD));
    addRow(
        pair(
            I18n.tr("Inbound Hops:"),
            I2P_INBOUND_LENGTH_FIELD,
            I18n.tr("Outbound Hops:"),
            I2P_OUTBOUND_LENGTH_FIELD));
  }

  private static BoxPanel pair(
      String label1, WholeNumberField f1, String label2, WholeNumberField f2) {
    BoxPanel panel = new BoxPanel(BoxPanel.X_AXIS);
    panel.add(
        new LabeledComponent(label1, f1, LabeledComponent.NO_GLUE, LabeledComponent.LEFT)
            .getComponent());
    panel.addHorizontalComponentGap();
    panel.add(
        new LabeledComponent(label2, f2, LabeledComponent.NO_GLUE, LabeledComponent.LEFT)
            .getComponent());
    return panel;
  }

  @Override
  public void initOptions() {
    I2P_INBOUND_QUANTITY_FIELD.setValue(ConnectionSettings.I2P_INBOUND_QUANTITY.getValue());
    I2P_OUTBOUND_QUANTITY_FIELD.setValue(ConnectionSettings.I2P_OUTBOUND_QUANTITY.getValue());
    I2P_INBOUND_LENGTH_FIELD.setValue(ConnectionSettings.I2P_INBOUND_LENGTH.getValue());
    I2P_OUTBOUND_LENGTH_FIELD.setValue(ConnectionSettings.I2P_OUTBOUND_LENGTH.getValue());
  }

  @Override
  public boolean applyOptions() {
    final int inboundQty = I2P_INBOUND_QUANTITY_FIELD.getValue();
    final int outboundQty = I2P_OUTBOUND_QUANTITY_FIELD.getValue();
    final int inboundLen = I2P_INBOUND_LENGTH_FIELD.getValue();
    final int outboundLen = I2P_OUTBOUND_LENGTH_FIELD.getValue();
    if (inboundQty < 1 || inboundQty > 16 || outboundQty < 1 || outboundQty > 16) {
      reportError(I18n.tr("Tunnel quantities must be between 1 and 16"));
      return false;
    }
    if (inboundLen < 0 || inboundLen > 7 || outboundLen < 0 || outboundLen > 7) {
      reportError(I18n.tr("Tunnel hop lengths must be between 0 and 7"));
      return false;
    }
    I2PSettings.applyTunnels(inboundQty, outboundQty, inboundLen, outboundLen);
    return false;
  }

  /** Whether any tunnel option differs from what is saved. */
  public boolean isDirty() {
    return ConnectionSettings.I2P_INBOUND_QUANTITY.getValue()
            != I2P_INBOUND_QUANTITY_FIELD.getValue()
        || ConnectionSettings.I2P_OUTBOUND_QUANTITY.getValue()
            != I2P_OUTBOUND_QUANTITY_FIELD.getValue()
        || ConnectionSettings.I2P_INBOUND_LENGTH.getValue() != I2P_INBOUND_LENGTH_FIELD.getValue()
        || ConnectionSettings.I2P_OUTBOUND_LENGTH.getValue()
            != I2P_OUTBOUND_LENGTH_FIELD.getValue();
  }
}
