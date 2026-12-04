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

import static com.limegroup.gnutella.settings.ConnectionSettings.PORT_RANGE_0;
import static com.limegroup.gnutella.settings.ConnectionSettings.PORT_RANGE_1;

import com.limegroup.gnutella.gui.*;
import com.limegroup.gnutella.gui.GUIUtils.SizePolicy;
import com.limegroup.gnutella.settings.ConnectionSettings;
import java.awt.*;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.io.IOException;
import javax.swing.*;
import org.limewire.util.NetworkUtils;

/**
 * This class defines the panel in the options window that allows the user to force their ip address
 * to the specified value.
 */
public final class RouterConfigurationPaneItem extends AbstractPaneItem {
  private static final String TITLE = I18n.tr("Router Configuration");
  private static final String LABEL =
      I18n.tr(
          "FrostWire can configure itself to work from behind a firewall or router. Using Universal Plug \'n Play (UPnP) and other NAT traversal techniques FrostWire can automatically configure your router or firewall for optimal performance. If your router does not support UPnP, FrostWire can be set to advertise an external port manually. (You may also have to configure your router if you choose manual configuration, but FrostWire will try its best so you don't have to.)");

  /** Constant `WholeNumberField` instance that holds the port to force to. */
  private final WholeNumberField PORT_0_FIELD = new SizedWholeNumberField();

  private final WholeNumberField PORT_1_FIELD = new SizedWholeNumberField();
  private final JTextField NATPMP_GATEWAY_FIELD =
      new SizedTextField(12, SizePolicy.RESTRICT_HEIGHT);
  private final WholeNumberField NATPMP_LEASE_DURATION_FIELD =
      new SizedWholeNumberField(3600, 6, SizePolicy.RESTRICT_BOTH);
  private final JRadioButton RANDOM_PORT =
      new JRadioButton(I18n.tr("Use random port (Recommended)"));
  private final JRadioButton MANUAL_PORT = new JRadioButton(I18n.tr("Manual port range"));
  private final JLabel _labelPort0;
  private final JLabel _labelPort1;
  private static final int PORT_RANGE_MIN = PORT_RANGE_0.getDefaultValue();
  private static final int PORT_RANGE_MAX = PORT_RANGE_1.getDefaultValue();

  /** The constructor constructs all of the elements of this `AbstractPaneItem`. */
  public RouterConfigurationPaneItem() {
    super(TITLE, LABEL);
    /*
     Constant handle to the check box that enables or disables this feature.
    */
    ButtonGroup BUTTONS = new ButtonGroup();
    BUTTONS.add(RANDOM_PORT);
    BUTTONS.add(MANUAL_PORT);
    MANUAL_PORT.addItemListener(new LocalPortListener());
    JPanel panel = new JPanel(new GridBagLayout());
    GridBagConstraints c = new GridBagConstraints();
    c.gridwidth = GridBagConstraints.REMAINDER;
    c.anchor = GridBagConstraints.WEST;
    c.insets = new Insets(0, 0, 0, 6);
    panel.add(RANDOM_PORT, c);
    c.gridwidth = GridBagConstraints.REMAINDER;
    panel.add(MANUAL_PORT, c);
    _labelPort0 = new JLabel(I18n.tr("TCP port start:"));
    c = new GridBagConstraints();
    c.gridwidth = GridBagConstraints.RELATIVE;
    c.insets = new Insets(0, 10, 0, 5);
    panel.add(_labelPort0, c);
    c = new GridBagConstraints();
    c.gridwidth = GridBagConstraints.REMAINDER;
    c.anchor = GridBagConstraints.WEST;
    panel.add(PORT_0_FIELD, c);
    _labelPort1 = new JLabel(I18n.tr("TCP port end:"));
    c = new GridBagConstraints();
    c.gridwidth = GridBagConstraints.RELATIVE;
    c.insets = new Insets(0, 10, 0, 5);
    panel.add(_labelPort1, c);
    c = new GridBagConstraints();
    c.gridwidth = GridBagConstraints.REMAINDER;
    c.anchor = GridBagConstraints.WEST;
    panel.add(PORT_1_FIELD, c);
    JLabel natpmpLabel = new JLabel(I18n.tr("NAT-PMP Settings (Advanced):"));
    c = new GridBagConstraints();
    c.gridwidth = GridBagConstraints.REMAINDER;
    c.anchor = GridBagConstraints.WEST;
    c.insets = new Insets(8, 0, 2, 6);
    panel.add(natpmpLabel, c);
    JLabel natpmpGatewayLabel = new JLabel(I18n.tr("Gateway override:"));
    c = new GridBagConstraints();
    c.gridwidth = GridBagConstraints.RELATIVE;
    c.insets = new Insets(0, 10, 0, 5);
    panel.add(natpmpGatewayLabel, c);
    c = new GridBagConstraints();
    c.gridwidth = GridBagConstraints.REMAINDER;
    c.anchor = GridBagConstraints.WEST;
    panel.add(NATPMP_GATEWAY_FIELD, c);
    JLabel natpmpLeaseDurationLabel = new JLabel(I18n.tr("Lease duration (seconds):"));
    c = new GridBagConstraints();
    c.gridwidth = GridBagConstraints.RELATIVE;
    c.insets = new Insets(0, 10, 0, 5);
    panel.add(natpmpLeaseDurationLabel, c);
    c = new GridBagConstraints();
    c.gridwidth = GridBagConstraints.REMAINDER;
    c.anchor = GridBagConstraints.WEST;
    panel.add(NATPMP_LEASE_DURATION_FIELD, c);
    c.weightx = 1;
    c.weighty = 1;
    c.fill = GridBagConstraints.BOTH;
    panel.add(Box.createGlue(), c);
    GUIUtils.restrictSize(panel, SizePolicy.RESTRICT_HEIGHT);
    add(panel);
  }

  private void updateState() {
    _labelPort0.setEnabled(MANUAL_PORT.isSelected());
    _labelPort1.setEnabled(MANUAL_PORT.isSelected());
    PORT_0_FIELD.setEnabled(MANUAL_PORT.isSelected());
    PORT_1_FIELD.setEnabled(MANUAL_PORT.isSelected());
  }

  /**
   * Defines the abstract method in `AbstractPaneItem`.
   *
   * <p>
   *
   * <p>Sets the options for the fields in this `PaneItem` when the window is shown.
   */
  public void initOptions() {
    RANDOM_PORT.setSelected(!ConnectionSettings.MANUAL_PORT_RANGE.getValue());
    MANUAL_PORT.setSelected(ConnectionSettings.MANUAL_PORT_RANGE.getValue());
    PORT_0_FIELD.setValue(ConnectionSettings.PORT_RANGE_0.getValue());
    PORT_1_FIELD.setValue(ConnectionSettings.PORT_RANGE_1.getValue());
    NATPMP_GATEWAY_FIELD.setText(ConnectionSettings.NATPMP_GATEWAY.getValue());
    NATPMP_LEASE_DURATION_FIELD.setValue(ConnectionSettings.NATPMP_LEASE_DURATION.getValue());
    updateState();
  }

  /**
   * Defines the abstract method in `AbstractPaneItem`.
   *
   * <p>
   *
   * <p>Applies the options currently set in this window, displaying an error message to the user if
   * a setting could not be applied.
   *
   * @throws IOException if the options could not be applied for some reason
   */
  public boolean applyOptions() throws IOException {
    boolean manualPort = !RANDOM_PORT.isSelected();
    int tcpRangeStart = PORT_0_FIELD.getValue();
    int tcpRangeEnd = PORT_1_FIELD.getValue();
    if (manualPort) {
      if (!NetworkUtils.isValidPort(tcpRangeStart, PORT_RANGE_MIN, PORT_RANGE_MAX)) {
        reportError(
            I18n.tr(
                "You must enter a port between {0} and {1} when manually forcing port.",
                PORT_RANGE_MIN, PORT_RANGE_MAX));
        throw new IOException("bad port: " + tcpRangeStart);
      }

      if (tcpRangeStart < 0 || tcpRangeEnd < tcpRangeStart) {
        reportError(I18n.tr("You must enter a valid port range."));
        throw new IOException("bad port: " + tcpRangeEnd);
      }
    }
    String natpmpGateway = NATPMP_GATEWAY_FIELD.getText().trim();
    int natpmpLeaseDuration = NATPMP_LEASE_DURATION_FIELD.getValue();
    if (natpmpLeaseDuration <= 0) {
      reportError(I18n.tr("NAT-PMP lease duration must be greater than 0 seconds."));
      throw new IOException("bad NAT-PMP lease duration: " + natpmpLeaseDuration);
    }
    apply(manualPort, tcpRangeStart, tcpRangeEnd, natpmpGateway, natpmpLeaseDuration);
    return false;
  }

  /**
   * Saves the page's choices and applies to the engine only what changed, in the background, never
   * on the EDT (frostwire/frostwire#1568): the NAT-PMP settings, and a rebind of the listen sockets
   * when the port range changed.
   */
  static void apply(
      boolean manualPort,
      int tcpRangeStart,
      int tcpRangeEnd,
      String natpmpGateway,
      int natpmpLeaseDuration) {
    boolean portChanged =
        ConnectionSettings.MANUAL_PORT_RANGE.getValue() != manualPort
            || manualPort
                && (ConnectionSettings.PORT_RANGE_0.getValue() != tcpRangeStart
                    || ConnectionSettings.PORT_RANGE_1.getValue() != tcpRangeEnd);
    boolean natpmpChanged =
        !ConnectionSettings.NATPMP_GATEWAY.getValue().equals(natpmpGateway)
            || ConnectionSettings.NATPMP_LEASE_DURATION.getValue() != natpmpLeaseDuration;
    ConnectionSettings.MANUAL_PORT_RANGE.setValue(manualPort);
    if (manualPort) {
      ConnectionSettings.PORT_RANGE_0.setValue(tcpRangeStart);
      ConnectionSettings.PORT_RANGE_1.setValue(tcpRangeEnd);
    }
    ConnectionSettings.NATPMP_GATEWAY.setValue(natpmpGateway);
    ConnectionSettings.NATPMP_LEASE_DURATION.setValue(natpmpLeaseDuration);
    if (natpmpChanged) {
      EngineSettings.apply(
          settings -> {
            settings.natpmpGateway(natpmpGateway);
            settings.natpmpLeaseDuration(natpmpLeaseDuration);
          });
    }
    if (portChanged) {
      EngineSettings.rebindListenInterface();
    }
  }

  /**
   * Returns whether the random/manual port choice, the NAT-PMP gateway or lease duration, or (only
   * when manual ports are chosen) the port range differs from the saved {@code ConnectionSettings}.
   */
  public boolean isDirty() {
    if (ConnectionSettings.MANUAL_PORT_RANGE.getValue() != MANUAL_PORT.isSelected()) {
      return true;
    }
    return !ConnectionSettings.NATPMP_GATEWAY
            .getValue()
            .equals(NATPMP_GATEWAY_FIELD.getText().trim())
        || ConnectionSettings.NATPMP_LEASE_DURATION.getValue()
            != NATPMP_LEASE_DURATION_FIELD.getValue()
        || MANUAL_PORT.isSelected()
            && (PORT_0_FIELD.getValue() != ConnectionSettings.PORT_RANGE_0.getValue()
                || PORT_1_FIELD.getValue() != ConnectionSettings.PORT_RANGE_1.getValue());
  }

  /**
   * Listener class that responds to the checking and the unchecking of the check box specifying
   * whether or not to use a local ip configuration. It makes the other fields editable or not
   * editable depending on the state of the check box.
   */
  private class LocalPortListener implements ItemListener {
    public void itemStateChanged(ItemEvent e) {
      updateState();
    }
  }
}
