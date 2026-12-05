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

import com.frostwire.bittorrent.TorrentNetworkMode;
import com.frostwire.gui.bittorrent.TorrentNetworkChoice;
import com.frostwire.i2p.BuiltinI2pRouter;
import com.limegroup.gnutella.gui.*;
import com.limegroup.gnutella.gui.GUIUtils.SizePolicy;
import com.limegroup.gnutella.settings.ConnectionSettings;
import java.util.function.BooleanSupplier;
import javax.swing.*;

/**
 * This class defines the panel in the options window that allows the user to configure I2P
 * (Invisible Internet Project) settings for anonymous torrenting.
 */
public final class I2PPaneItem extends AbstractPaneItem {
  private static final String TITLE = I18n.tr("I2P Options");
  private static final String LABEL =
      I18n.tr(
          "FrostWire has its own I2P router built in: start it from the I2P badge in the status bar or from here, there is nothing else to install.");

  /**
   * Whether the engine is on the built-in router, read on the engine's thread; tests replace it.
   */
  static BooleanSupplier builtinRunning = BuiltinI2pRouter::isEngineOnBuiltin;

  private final I2pRouterPanel routerPanel = new I2pRouterPanel();
  private final JCheckBox I2P_ENABLED_CHECKBOX =
      new JCheckBox(I18n.tr("Use my own I2P router instead (external)"));
  private final JCheckBox I2P_ALLOW_MIXED_CHECKBOX =
      new JCheckBox(I18n.tr("Allow mixed mode (I2P + regular peers)"));

  /** What torrents and magnets are added as when the user does not choose (#1304). */
  private final TorrentNetworkChoice.NetworkCombo defaultNetworkCombo =
      new TorrentNetworkChoice.NetworkCombo();

  private final JTextField I2P_HOST_FIELD = new SizedTextField(12, SizePolicy.RESTRICT_HEIGHT);
  private final WholeNumberField I2P_PORT_FIELD =
      new SizedWholeNumberField(7656, 5, SizePolicy.RESTRICT_BOTH);

  // Tunnel configuration
  private final WholeNumberField I2P_INBOUND_QUANTITY_FIELD =
      new SizedWholeNumberField(3, 2, SizePolicy.RESTRICT_BOTH);
  private final WholeNumberField I2P_OUTBOUND_QUANTITY_FIELD =
      new SizedWholeNumberField(3, 2, SizePolicy.RESTRICT_BOTH);
  private final WholeNumberField I2P_INBOUND_LENGTH_FIELD =
      new SizedWholeNumberField(3, 2, SizePolicy.RESTRICT_BOTH);
  private final WholeNumberField I2P_OUTBOUND_LENGTH_FIELD =
      new SizedWholeNumberField(3, 2, SizePolicy.RESTRICT_BOTH);

  /** The constructor constructs all of the elements of this AbstractPaneItem. */
  public I2PPaneItem() {
    super(TITLE, LABEL);

    // FrostWire's own router: starts and stops at once, nothing to apply
    JLabel builtinTitle = new JLabel(I18n.tr("Built-in I2P router"));
    builtinTitle.setFont(builtinTitle.getFont().deriveFont(java.awt.Font.BOLD));
    add(builtinTitle);
    add(routerPanel);
    add(
        TorrentNetworkChoice.plainNote(
            I18n.tr("It starts and stops at once; you do not need to press Apply.")));
    add(getHorizontalSeparator());

    // An I2P router the user already runs
    JLabel externalTitle = new JLabel(I18n.tr("External I2P router"));
    externalTitle.setFont(externalTitle.getFont().deriveFont(java.awt.Font.BOLD));
    add(externalTitle);

    // Main enable checkbox
    I2P_ENABLED_CHECKBOX.addItemListener(e -> updateState());
    add(I2P_ENABLED_CHECKBOX);
    add(getHorizontalSeparator());

    // SAM Bridge settings
    BoxPanel bridgePanel = new BoxPanel(BoxPanel.X_AXIS);
    String hostLabelKey = I18n.tr("External router address (SAM bridge):");
    LabeledComponent comp =
        new LabeledComponent(
            hostLabelKey, I2P_HOST_FIELD, LabeledComponent.NO_GLUE, LabeledComponent.LEFT);
    bridgePanel.add(comp.getComponent());
    bridgePanel.addHorizontalComponentGap();

    String portLabelKey = I18n.tr("Port:");
    comp =
        new LabeledComponent(
            portLabelKey, I2P_PORT_FIELD, LabeledComponent.NO_GLUE, LabeledComponent.LEFT);
    bridgePanel.add(comp.getComponent());
    add(bridgePanel);
    // What happens when both routers exist (BuiltinI2pRouter: the built-in one wins while it runs)
    add(
        TorrentNetworkChoice.plainNote(
            I18n.tr(
                "If the built-in router is running, FrostWire uses it. When you turn it off, FrostWire goes back to the external router set here, if there is one.")));

    // Mixed mode checkbox
    add(I2P_ALLOW_MIXED_CHECKBOX);
    // What the per-torrent Network choice does to it (frostwire/frostwire#1304), plain text
    add(TorrentNetworkChoice.plainNote(TorrentNetworkChoice.mixedModeNote()));
    add(TorrentNetworkChoice.plainNote(TorrentNetworkChoice.clearnetNote()));
    add(getHorizontalSeparator());

    // The network of torrents and magnets nobody chose one for, metadata download included
    BoxPanel defaultNetworkPanel = new BoxPanel(BoxPanel.X_AXIS);
    defaultNetworkPanel.add(
        new LabeledComponent(
                I18n.tr("Default network for new torrents:"),
                defaultNetworkCombo,
                LabeledComponent.NO_GLUE,
                LabeledComponent.LEFT)
            .getComponent());
    add(defaultNetworkPanel);
    add(TorrentNetworkChoice.plainNote(TorrentNetworkChoice.newTorrentDefaultNote()));
    add(TorrentNetworkChoice.plainNote(TorrentNetworkChoice.newTorrentDefaultLimitNote()));
    add(getHorizontalSeparator());

    // Tunnel settings
    JLabel tunnelLabel = new JLabel(I18n.tr("Tunnel Settings (Advanced):"));
    add(tunnelLabel);

    BoxPanel tunnelPanel1 = new BoxPanel(BoxPanel.X_AXIS);
    String inboundQtyLabel = I18n.tr("Inbound Tunnels:");
    comp =
        new LabeledComponent(
            inboundQtyLabel,
            I2P_INBOUND_QUANTITY_FIELD,
            LabeledComponent.NO_GLUE,
            LabeledComponent.LEFT);
    tunnelPanel1.add(comp.getComponent());
    tunnelPanel1.addHorizontalComponentGap();

    String outboundQtyLabel = I18n.tr("Outbound Tunnels:");
    comp =
        new LabeledComponent(
            outboundQtyLabel,
            I2P_OUTBOUND_QUANTITY_FIELD,
            LabeledComponent.NO_GLUE,
            LabeledComponent.LEFT);
    tunnelPanel1.add(comp.getComponent());
    add(tunnelPanel1);

    BoxPanel tunnelPanel2 = new BoxPanel(BoxPanel.X_AXIS);
    String inboundLenLabel = I18n.tr("Inbound Hops:");
    comp =
        new LabeledComponent(
            inboundLenLabel,
            I2P_INBOUND_LENGTH_FIELD,
            LabeledComponent.NO_GLUE,
            LabeledComponent.LEFT);
    tunnelPanel2.add(comp.getComponent());
    tunnelPanel2.addHorizontalComponentGap();

    String outboundLenLabel = I18n.tr("Outbound Hops:");
    comp =
        new LabeledComponent(
            outboundLenLabel,
            I2P_OUTBOUND_LENGTH_FIELD,
            LabeledComponent.NO_GLUE,
            LabeledComponent.LEFT);
    tunnelPanel2.add(comp.getComponent());
    add(tunnelPanel2);

    // Info label
    JLabel infoLabel =
        new JLabel(
            "<html><i>"
                + I18n.tr(
                    "Note: Tunnels [1-16], Hops [0-7]. Higher values = more anonymity, slower speed.")
                + "</i></html>");
    add(infoLabel);
  }

  /**
   * Defines the abstract method in AbstractPaneItem. Sets the options for the fields in this
   * PaneItem when the window is shown.
   */
  public void initOptions() {
    I2P_ENABLED_CHECKBOX.setSelected(ConnectionSettings.I2P_ENABLED.getValue());
    I2P_HOST_FIELD.setText(ConnectionSettings.I2P_HOSTNAME.getValue());
    I2P_PORT_FIELD.setValue(ConnectionSettings.I2P_PORT.getValue());
    I2P_ALLOW_MIXED_CHECKBOX.setSelected(ConnectionSettings.I2P_ALLOW_MIXED.getValue());
    defaultNetworkCombo.setModeQuietly(TorrentNetworkChoice.newTorrentDefault());
    I2P_INBOUND_QUANTITY_FIELD.setValue(ConnectionSettings.I2P_INBOUND_QUANTITY.getValue());
    I2P_OUTBOUND_QUANTITY_FIELD.setValue(ConnectionSettings.I2P_OUTBOUND_QUANTITY.getValue());
    I2P_INBOUND_LENGTH_FIELD.setValue(ConnectionSettings.I2P_INBOUND_LENGTH.getValue());
    I2P_OUTBOUND_LENGTH_FIELD.setValue(ConnectionSettings.I2P_OUTBOUND_LENGTH.getValue());
    updateState();
  }

  /**
   * Defines the abstract method in AbstractPaneItem. Applies the options currently set in this
   * window.
   */
  public boolean applyOptions() {
    final boolean i2pEnabled = I2P_ENABLED_CHECKBOX.isSelected();
    final String i2pHost = I2P_HOST_FIELD.getText();
    final int i2pPort = I2P_PORT_FIELD.getValue();
    final boolean i2pAllowMixed = I2P_ALLOW_MIXED_CHECKBOX.isSelected();
    final int inboundQty = I2P_INBOUND_QUANTITY_FIELD.getValue();
    final int outboundQty = I2P_OUTBOUND_QUANTITY_FIELD.getValue();
    final int inboundLen = I2P_INBOUND_LENGTH_FIELD.getValue();
    final int outboundLen = I2P_OUTBOUND_LENGTH_FIELD.getValue();

    // Validate tunnel settings
    if (inboundQty < 1 || inboundQty > 16 || outboundQty < 1 || outboundQty > 16) {
      reportError(I18n.tr("Tunnel quantities must be between 1 and 16"));
      return false;
    }
    if (inboundLen < 0 || inboundLen > 7 || outboundLen < 0 || outboundLen > 7) {
      reportError(I18n.tr("Tunnel hop lengths must be between 0 and 7"));
      return false;
    }

    // Read at every add, so there is no engine to tell: it applies to the next torrent
    applyDefaultNetwork(defaultNetworkCombo.getMode());
    apply(
        i2pEnabled,
        i2pHost,
        i2pPort,
        i2pAllowMixed,
        inboundQty,
        outboundQty,
        inboundLen,
        outboundLen);
    return false;
  }

  /** Saves the default network of new torrents; the engine reads it when a torrent is added. */
  static void applyDefaultNetwork(TorrentNetworkMode mode) {
    ConnectionSettings.I2P_DEFAULT_NETWORK_MODE.setValue(
        (mode == null ? TorrentNetworkMode.DEFAULT : mode).persistedName());
  }

  /**
   * Saves the page's choices and, only when one of them changed, applies them to the engine in the
   * background, never on the EDT (frostwire/frostwire#1568).
   */
  static void apply(
      boolean i2pEnabled,
      String i2pHost,
      int i2pPort,
      boolean i2pAllowMixed,
      int inboundQty,
      int outboundQty,
      int inboundLen,
      int outboundLen) {
    boolean changed =
        ConnectionSettings.I2P_ENABLED.getValue() != i2pEnabled
            || !ConnectionSettings.I2P_HOSTNAME.getValue().equals(i2pHost)
            || ConnectionSettings.I2P_PORT.getValue() != i2pPort
            || ConnectionSettings.I2P_ALLOW_MIXED.getValue() != i2pAllowMixed
            || ConnectionSettings.I2P_INBOUND_QUANTITY.getValue() != inboundQty
            || ConnectionSettings.I2P_OUTBOUND_QUANTITY.getValue() != outboundQty
            || ConnectionSettings.I2P_INBOUND_LENGTH.getValue() != inboundLen
            || ConnectionSettings.I2P_OUTBOUND_LENGTH.getValue() != outboundLen;
    if (!changed) {
      return;
    }
    ConnectionSettings.I2P_ENABLED.setValue(i2pEnabled);
    ConnectionSettings.I2P_HOSTNAME.setValue(i2pHost);
    ConnectionSettings.I2P_PORT.setValue(i2pPort);
    ConnectionSettings.I2P_ALLOW_MIXED.setValue(i2pAllowMixed);
    ConnectionSettings.I2P_INBOUND_QUANTITY.setValue(inboundQty);
    ConnectionSettings.I2P_OUTBOUND_QUANTITY.setValue(outboundQty);
    ConnectionSettings.I2P_INBOUND_LENGTH.setValue(inboundLen);
    ConnectionSettings.I2P_OUTBOUND_LENGTH.setValue(outboundLen);
    EngineSettings.apply(
        settings -> {
          if (builtinRunning.getAsBoolean()) {
            // The built-in router is in use: it keeps the engine, with the mixed mode and tunnel
            // options just applied. The external settings are saved and take over when it stops.
            EngineSettings.fillI2p(
                settings,
                true,
                "127.0.0.1",
                ConnectionSettings.I2P_BUILTIN_SAM_PORT.getValue(),
                i2pAllowMixed,
                inboundQty,
                outboundQty,
                inboundLen,
                outboundLen);
          } else {
            EngineSettings.fillI2p(
                settings,
                i2pEnabled,
                i2pHost,
                i2pPort,
                i2pAllowMixed,
                inboundQty,
                outboundQty,
                inboundLen,
                outboundLen);
          }
        });
  }

  /**
   * Returns whether any I2P control (enabled, host, port, allow-mixed, tunnel quantities and
   * lengths) differs from its saved {@code ConnectionSettings} value.
   */
  public boolean isDirty() {
    if (ConnectionSettings.I2P_ENABLED.getValue() != I2P_ENABLED_CHECKBOX.isSelected()) return true;
    if (!ConnectionSettings.I2P_HOSTNAME.getValue().equals(I2P_HOST_FIELD.getText())) return true;
    if (ConnectionSettings.I2P_PORT.getValue() != I2P_PORT_FIELD.getValue()) return true;
    if (ConnectionSettings.I2P_ALLOW_MIXED.getValue() != I2P_ALLOW_MIXED_CHECKBOX.isSelected())
      return true;
    if (TorrentNetworkChoice.newTorrentDefault() != defaultNetworkCombo.getMode()) return true;
    if (ConnectionSettings.I2P_INBOUND_QUANTITY.getValue() != I2P_INBOUND_QUANTITY_FIELD.getValue())
      return true;
    if (ConnectionSettings.I2P_OUTBOUND_QUANTITY.getValue()
        != I2P_OUTBOUND_QUANTITY_FIELD.getValue()) return true;
    if (ConnectionSettings.I2P_INBOUND_LENGTH.getValue() != I2P_INBOUND_LENGTH_FIELD.getValue())
      return true;
    if (ConnectionSettings.I2P_OUTBOUND_LENGTH.getValue() != I2P_OUTBOUND_LENGTH_FIELD.getValue())
      return true;
    return false;
  }

  private void updateState() {
    boolean enabled = I2P_ENABLED_CHECKBOX.isSelected();
    // Only the external router's address depends on the checkbox; the mixed mode and tunnel
    // options apply to the built-in router too.
    I2P_HOST_FIELD.setEnabled(enabled);
    I2P_PORT_FIELD.setEnabled(enabled);
  }
}
