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

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.SessionLimits;
import com.frostwire.jlibtorrent.SettingsPack;
import com.limegroup.gnutella.gui.*;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.settings.ConnectionSettings;
import com.limegroup.gnutella.settings.SharingSettings;
import java.util.function.Consumer;
import javax.swing.*;

/**
 * Options page for BitTorrent connection limits: maximum active downloads, global connections,
 * peers and active seeds, plus the DHT, VPN-drop protection and same-peer-id connection checkboxes.
 */
public final class TorrentConnectionPaneItem extends AbstractPaneItem {
  private static final String TITLE = I18n.tr("BitTorrent Connection Settings");
  private static final String TEXT =
      I18n.tr("Adjust connection settings to make better use of your internet connection");
  private static final String MAX_ACTIVE_DOWNLOADS = I18n.tr("Maximum active downloads");
  private static final String MAX_GLOBAL_NUM_CONNECTIONS =
      I18n.tr("Global maximum number of connections");
  private static final String MAX_PEERS = I18n.tr("Maximum number of peers");
  private static final String MAX_ACTIVE_SEEDS = I18n.tr("Maximum active seeds");
  private static final String ENABLE_DISTRIBUTED_HASH_TABLE =
      I18n.tr("Enable Distributed Hash Table (DHT)");
  private static final String VPN_DROP_PROTECTION =
      I18n.tr("VPN-Drop Protection. Require VPN connection for BitTorrent");
  private static final String ALLOW_MULTIPLE_CONNECTIONS_PER_PID =
      I18n.tr("Allow multiple connections from the same peer ID");
  private final JCheckBox ENABLE_DISTRIBUTED_HASH_TABLE_CHECKBOX_FIELD = new JCheckBox();
  private final JCheckBox VPN_DROP_PROTECTION_CHECKBOX = new JCheckBox();
  private final JCheckBox ALLOW_MULTIPLE_CONNECTIONS_PER_PID_CHECKBOX = new JCheckBox();
  private final WholeNumberField MAX_ACTIVE_DOWNLOADS_FIELD = new SizedWholeNumberField(4);
  private final WholeNumberField MAX_GLOBAL_NUM_CONNECTIONS_FIELD = new SizedWholeNumberField(4);
  private final WholeNumberField MAX_PEERS_FIELD = new SizedWholeNumberField(4);
  private final WholeNumberField MAX_ACTIVE_SEEDS_FIELD = new SizedWholeNumberField(4);

  /**
   * Builds the page with its numeric fields and checkboxes. The VPN-drop protection checkbox is
   * only added when {@code GUIConstants.Feature.VPN_DROP_GUARD} is enabled.
   */
  public TorrentConnectionPaneItem() {
    super(TITLE, TEXT);
    BoxPanel panel = new BoxPanel();
    LabeledComponent comp =
        new LabeledComponent(
            ENABLE_DISTRIBUTED_HASH_TABLE,
            ENABLE_DISTRIBUTED_HASH_TABLE_CHECKBOX_FIELD,
            LabeledComponent.LEFT_GLUE,
            LabeledComponent.LEFT);
    panel.add(comp.getComponent());
    panel.addVerticalComponentGap();
    if (GUIConstants.Feature.VPN_DROP_GUARD.enabled()) {
      comp =
          new LabeledComponent(
              VPN_DROP_PROTECTION,
              VPN_DROP_PROTECTION_CHECKBOX,
              LabeledComponent.LEFT_GLUE,
              LabeledComponent.LEFT);
      panel.add(comp.getComponent());
      panel.addVerticalComponentGap();
    }
    comp =
        new LabeledComponent(
            ALLOW_MULTIPLE_CONNECTIONS_PER_PID,
            ALLOW_MULTIPLE_CONNECTIONS_PER_PID_CHECKBOX,
            LabeledComponent.LEFT_GLUE,
            LabeledComponent.LEFT);
    panel.add(comp.getComponent());
    panel.addVerticalComponentGap();
    comp =
        new LabeledComponent(
            MAX_ACTIVE_DOWNLOADS,
            MAX_ACTIVE_DOWNLOADS_FIELD,
            LabeledComponent.LEFT_GLUE,
            LabeledComponent.LEFT);
    panel.add(comp.getComponent());
    panel.addVerticalComponentGap();
    comp =
        new LabeledComponent(
            MAX_ACTIVE_SEEDS,
            MAX_ACTIVE_SEEDS_FIELD,
            LabeledComponent.LEFT_GLUE,
            LabeledComponent.LEFT);
    panel.add(comp.getComponent());
    panel.addVerticalComponentGap();
    comp =
        new LabeledComponent(
            MAX_GLOBAL_NUM_CONNECTIONS,
            MAX_GLOBAL_NUM_CONNECTIONS_FIELD,
            LabeledComponent.LEFT_GLUE,
            LabeledComponent.LEFT);
    panel.add(comp.getComponent());
    panel.addVerticalComponentGap();
    comp =
        new LabeledComponent(
            MAX_PEERS, MAX_PEERS_FIELD, LabeledComponent.LEFT_GLUE, LabeledComponent.LEFT);
    panel.add(comp.getComponent());
    panel.addVerticalComponentGap();
    add(panel);
  }

  @Override
  public boolean isDirty() {
    // The window closing asks every pane: read the engine's limits from its cache, not from the
    // session, which can take seconds (frostwire/frostwire#1529).
    final SessionLimits limits = BTEngine.getInstance().sessionLimits();
    return limits.dhtRunning() != ENABLE_DISTRIBUTED_HASH_TABLE_CHECKBOX_FIELD.isSelected()
        || ConnectionSettings.VPN_DROP_PROTECTION.getValue()
            != VPN_DROP_PROTECTION_CHECKBOX.isSelected()
        || ConnectionSettings.ALLOW_MULTIPLE_CONNECTIONS_PER_PID.getValue()
            != ALLOW_MULTIPLE_CONNECTIONS_PER_PID_CHECKBOX.isSelected()
        || limits.maxActiveDownloads() != MAX_ACTIVE_DOWNLOADS_FIELD.getValue()
        || limits.maxConnections() != MAX_GLOBAL_NUM_CONNECTIONS_FIELD.getValue()
        || limits.maxPeers() != MAX_PEERS_FIELD.getValue()
        || limits.maxActiveSeeds() != MAX_ACTIVE_SEEDS_FIELD.getValue();
  }

  @Override
  public void initOptions() {
    final SessionLimits limits = BTEngine.getInstance().sessionLimits();
    ENABLE_DISTRIBUTED_HASH_TABLE_CHECKBOX_FIELD.setSelected(
        SharingSettings.ENABLE_DISTRIBUTED_HASH_TABLE.getValue());
    VPN_DROP_PROTECTION_CHECKBOX.setSelected(ConnectionSettings.VPN_DROP_PROTECTION.getValue());
    ALLOW_MULTIPLE_CONNECTIONS_PER_PID_CHECKBOX.setSelected(
        ConnectionSettings.ALLOW_MULTIPLE_CONNECTIONS_PER_PID.getValue());
    MAX_GLOBAL_NUM_CONNECTIONS_FIELD.setValue(limits.maxConnections());
    MAX_PEERS_FIELD.setValue(limits.maxPeers());
    MAX_ACTIVE_DOWNLOADS_FIELD.setValue(limits.maxActiveDownloads());
    MAX_ACTIVE_SEEDS_FIELD.setValue(limits.maxActiveSeeds());
  }

  /**
   * Where the engine's work runs: every call below goes to libtorrent's session, which can take
   * seconds to answer on a busy or starved machine, so it is never made on the EDT (Icebase
   * #f9e9e1f3a2e0: {@code is_dht_running} from the OK button, frostwire/frostwire#1546).
   */
  static Consumer<Runnable> background = BackgroundQueuedExecutorService::schedule;

  @Override
  public boolean applyOptions() {
    // What the user chose is read here, on the EDT; the engine gets it in the background.
    final boolean dht = ENABLE_DISTRIBUTED_HASH_TABLE_CHECKBOX_FIELD.isSelected();
    final boolean vpnDropProtection = VPN_DROP_PROTECTION_CHECKBOX.isSelected();
    final boolean allowMultipleConnections =
        ALLOW_MULTIPLE_CONNECTIONS_PER_PID_CHECKBOX.isSelected();
    final int connections = MAX_GLOBAL_NUM_CONNECTIONS_FIELD.getValue();
    final int peers = MAX_PEERS_FIELD.getValue();
    final int activeDownloads = MAX_ACTIVE_DOWNLOADS_FIELD.getValue();
    final int activeSeeds = MAX_ACTIVE_SEEDS_FIELD.getValue();

    SharingSettings.ENABLE_DISTRIBUTED_HASH_TABLE.setValue(dht);
    ConnectionSettings.VPN_DROP_PROTECTION.setValue(vpnDropProtection);
    ConnectionSettings.ALLOW_MULTIPLE_CONNECTIONS_PER_PID.setValue(allowMultipleConnections);

    background.accept(
        () ->
            applyToEngine(
                BTEngine.getInstance(),
                dht,
                vpnDropProtection,
                allowMultipleConnections,
                connections,
                peers,
                activeDownloads,
                activeSeeds));
    return false;
  }

  private static void applyToEngine(
      BTEngine btEngine,
      boolean dht,
      boolean vpnDropProtection,
      boolean allowMultipleConnections,
      int connections,
      int peers,
      int activeDownloads,
      int activeSeeds) {
    boolean dhtRunning = btEngine.isDhtRunning();
    if (dhtRunning && !dht) {
      btEngine.stopDht();
    } else if (!dhtRunning && dht) {
      btEngine.startDht();
    }
    if (vpnDropProtection && !VPNs.isVPNActive()) {
      btEngine.pause();
    } else if (!vpnDropProtection && btEngine.isPausedCached()) {
      btEngine.resume();
    }
    SettingsPack settings = new SettingsPack();
    settings.allowMultipleConnectionsPerPid(allowMultipleConnections);
    btEngine.applySettings(settings);
    btEngine.maxConnections(connections);
    btEngine.maxPeers(peers);
    btEngine.maxActiveDownloads(activeDownloads);
    btEngine.maxActiveSeeds(activeSeeds);
    GUIMediator.safeInvokeLater(
        () -> {
          GUIMediator.instance().getStatusLine().updateVPNDropProtectionLabelState();
          GUIMediator.instance().getStatusLine().refresh();
        });
  }
}
