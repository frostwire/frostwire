/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.options.panes;

import com.frostwire.gui.bittorrent.DesktopIpfs;
import com.frostwire.gui.bittorrent.TorrentNetworkChoice;
import com.frostwire.ipfs.IpfsAddress;
import com.limegroup.gnutella.gui.BoxPanel;
import com.limegroup.gnutella.gui.GUIUtils.SizePolicy;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.LabeledComponent;
import com.limegroup.gnutella.gui.SizedTextField;
import com.limegroup.gnutella.settings.IpfsSettings;
import javax.swing.JCheckBox;
import javax.swing.JTextField;

/**
 * Options &gt; IPFS: whether IPFS web seeds go through the user's own gateway, and whether finished
 * downloads are added to the user's own node (frostwire/frostwire#996, #997).
 */
public final class IpfsPaneItem extends AbstractPaneItem {
  private static final int ADDRESS_COLUMNS = 24;

  /** Tells the transfers that the gateway changed; tests replace it. */
  static Runnable gatewayChanged = DesktopIpfs::updateWebSeeds;

  private final JCheckBox useGateway =
      new JCheckBox(I18n.tr("Get IPFS web seeds through my local IPFS gateway"));
  private final JTextField gatewayAddress =
      new SizedTextField(ADDRESS_COLUMNS, SizePolicy.RESTRICT_HEIGHT);
  private final JCheckBox onlyLocalGateway =
      new JCheckBox(I18n.tr("Use only my gateway, not the public ones, when it has the file"));
  private final JCheckBox addToNode =
      new JCheckBox(I18n.tr("Add finished downloads to my IPFS node"));
  private final JTextField nodeAddress =
      new SizedTextField(ADDRESS_COLUMNS, SizePolicy.RESTRICT_HEIGHT);

  /** Builds the page. */
  public IpfsPaneItem() {
    super(
        I18n.tr("IPFS"),
        I18n.tr(
            "FrostWire can use an IPFS node you already run, such as IPFS Desktop. It does not install or start one."));
    add(useGateway);
    addAddress(I18n.tr("Gateway address:"), gatewayAddress);
    add(onlyLocalGateway);
    add(getVerticalSeparator());
    add(addToNode);
    addAddress(I18n.tr("Node RPC address:"), nodeAddress);
    add(
        TorrentNetworkChoice.plainNote(
            I18n.tr(
                "Everything you add to IPFS becomes public: anyone can find it and download it, and it cannot be taken back. Torrents set to I2P only are never added.")));
    useGateway.addItemListener(e -> enableFields());
    addToNode.addItemListener(e -> enableFields());
  }

  private void addAddress(String label, JTextField field) {
    BoxPanel row = new BoxPanel(BoxPanel.X_AXIS);
    row.add(
        new LabeledComponent(label, field, LabeledComponent.NO_GLUE, LabeledComponent.LEFT)
            .getComponent());
    addRow(row);
  }

  private void enableFields() {
    gatewayAddress.setEnabled(useGateway.isSelected());
    onlyLocalGateway.setEnabled(useGateway.isSelected());
    nodeAddress.setEnabled(addToNode.isSelected());
  }

  @Override
  public void initOptions() {
    useGateway.setSelected(IpfsSettings.USE_GATEWAY.getValue());
    gatewayAddress.setText(IpfsSettings.GATEWAY_ADDRESS.getValue());
    onlyLocalGateway.setSelected(IpfsSettings.ONLY_LOCAL_GATEWAY.getValue());
    addToNode.setSelected(IpfsSettings.ADD_TO_NODE.getValue());
    nodeAddress.setText(IpfsSettings.NODE_ADDRESS.getValue());
    enableFields();
  }

  /**
   * Saves the page and updates the web seeds of the current transfers when the gateway changed. An
   * address that isn't a plain http or https one is reported and nothing is saved.
   *
   * @return false in every case: no restart is needed
   */
  @Override
  public boolean applyOptions() {
    IpfsAddress gateway = IpfsAddress.parse(gatewayAddress.getText());
    IpfsAddress node = IpfsAddress.parse(nodeAddress.getText());
    if (gateway == null || node == null) {
      reportError(
          I18n.tr(
              "The IPFS address must look like {0}",
              gateway == null ? IpfsAddress.DEFAULT_GATEWAY : IpfsAddress.DEFAULT_RPC));
      return false;
    }
    boolean changed = isGatewayDirty();
    IpfsSettings.USE_GATEWAY.setValue(useGateway.isSelected());
    IpfsSettings.GATEWAY_ADDRESS.setValue(gateway.toString());
    IpfsSettings.ONLY_LOCAL_GATEWAY.setValue(onlyLocalGateway.isSelected());
    IpfsSettings.ADD_TO_NODE.setValue(addToNode.isSelected());
    IpfsSettings.NODE_ADDRESS.setValue(node.toString());
    gatewayAddress.setText(gateway.toString());
    nodeAddress.setText(node.toString());
    if (changed) {
      gatewayChanged.run();
    }
    return false;
  }

  private boolean isGatewayDirty() {
    return IpfsSettings.USE_GATEWAY.getValue() != useGateway.isSelected()
        || IpfsSettings.ONLY_LOCAL_GATEWAY.getValue() != onlyLocalGateway.isSelected()
        || !IpfsSettings.GATEWAY_ADDRESS.getValue().equals(gatewayAddress.getText().trim());
  }

  /** Returns whether anything on the page differs from what is saved. */
  @Override
  public boolean isDirty() {
    return isGatewayDirty()
        || IpfsSettings.ADD_TO_NODE.getValue() != addToNode.isSelected()
        || !IpfsSettings.NODE_ADDRESS.getValue().equals(nodeAddress.getText().trim());
  }
}
