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
import com.limegroup.gnutella.settings.ConnectionSettings;
import javax.swing.*;

/** Options &gt; I2P &gt; Torrents: mixed mode and the network new torrents start on. */
public final class I2PTorrentsPaneItem extends AbstractPaneItem {
  private static final String TITLE = I18n.tr("Torrents");
  private final JCheckBox I2P_ALLOW_MIXED_CHECKBOX =
      new JCheckBox(I18n.tr("Allow mixed mode (I2P + regular peers)"));

  /** What torrents and magnets are added as when the user does not choose (#1304). */
  private final TorrentNetworkChoice.NetworkCombo defaultNetworkCombo =
      new TorrentNetworkChoice.NetworkCombo();

  /** Builds the page. */
  public I2PTorrentsPaneItem() {
    super(TITLE, TorrentNetworkChoice.newTorrentDefaultNote());

    BoxPanel defaultNetworkPanel = new BoxPanel(BoxPanel.X_AXIS);
    defaultNetworkPanel.add(
        new LabeledComponent(
                I18n.tr("Default network for new torrents:"),
                defaultNetworkCombo,
                LabeledComponent.NO_GLUE,
                LabeledComponent.LEFT)
            .getComponent());
    addRow(defaultNetworkPanel);
    add(TorrentNetworkChoice.plainNote(TorrentNetworkChoice.newTorrentDefaultLimitNote()));
    add(getHorizontalSeparator());

    add(I2P_ALLOW_MIXED_CHECKBOX);
    // What the per-torrent Network choice does to it (frostwire/frostwire#1304), plain text
    add(TorrentNetworkChoice.plainNote(TorrentNetworkChoice.mixedModeNote()));
  }

  @Override
  public void initOptions() {
    I2P_ALLOW_MIXED_CHECKBOX.setSelected(ConnectionSettings.I2P_ALLOW_MIXED.getValue());
    defaultNetworkCombo.setModeQuietly(TorrentNetworkChoice.newTorrentDefault());
  }

  @Override
  public boolean applyOptions() {
    // Read at every add, so there is no engine to tell: it applies to the next torrent
    I2PSettings.applyDefaultNetwork(defaultNetworkCombo.getMode());
    I2PSettings.applyMixedMode(I2P_ALLOW_MIXED_CHECKBOX.isSelected());
    return false;
  }

  /** Whether mixed mode or the default network differ from what is saved. */
  public boolean isDirty() {
    return ConnectionSettings.I2P_ALLOW_MIXED.getValue() != I2P_ALLOW_MIXED_CHECKBOX.isSelected()
        || TorrentNetworkChoice.newTorrentDefault() != defaultNetworkCombo.getMode();
  }
}
