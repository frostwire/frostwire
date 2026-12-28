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

import com.frostwire.jlibtorrent.SettingsPack;
import com.frostwire.jlibtorrent.swig.settings_pack;
import com.limegroup.gnutella.gui.*;
import com.limegroup.gnutella.gui.GUIUtils.SizePolicy;
import com.limegroup.gnutella.settings.ConnectionSettings;
import com.limegroup.gnutella.settings.IpfsSettings;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import javax.swing.*;

/**
 * This class defines the panel in the options window that allows the user to select a proxy to use.
 */
public final class ProxyPaneItem extends AbstractPaneItem {
  private static final String TITLE = I18n.tr("Proxy Options");
  private static final String LABEL =
      I18n.tr(
          "The proxy is used for torrents only. Searches, video links and other downloads from the web connect without it.");
  private final JRadioButton NO_PROXY_BUTTON = new JRadioButton(I18n.tr("No Proxy"));
  private final JRadioButton SOCKS4_PROXY_BUTTON = new JRadioButton("Socks v4");
  private final JRadioButton SOCKS5_PROXY_BUTTON = new JRadioButton("Socks v5");
  private final JRadioButton HTTP_PROXY_BUTTON = new JRadioButton("HTTP");

  /** Constant `JTextField` instance that holds the ip address to use as a proxy. */
  private final JTextField PROXY_HOST_FIELD = new SizedTextField(12, SizePolicy.RESTRICT_HEIGHT);

  /** Constant `WholeNumberField` instance that holds the port of the proxy. */
  private final WholeNumberField PROXY_PORT_FIELD =
      new SizedWholeNumberField(8080, 5, SizePolicy.RESTRICT_BOTH);

  /** The constructor constructs all of the elements of this `AbstractPaneItem`. */
  public ProxyPaneItem() {
    super(TITLE, LABEL);
    /*
     Constant handle to the check box that enables or disables this feature.
    */
    ButtonGroup BUTTONS = new ButtonGroup();
    BUTTONS.add(NO_PROXY_BUTTON);
    BUTTONS.add(SOCKS4_PROXY_BUTTON);
    BUTTONS.add(SOCKS5_PROXY_BUTTON);
    BUTTONS.add(HTTP_PROXY_BUTTON);
    NO_PROXY_BUTTON.addItemListener(new LocalProxyListener());
    add(NO_PROXY_BUTTON);
    add(SOCKS4_PROXY_BUTTON);
    add(SOCKS5_PROXY_BUTTON);
    add(HTTP_PROXY_BUTTON);
    add(getHorizontalSeparator());
    BoxPanel panel = new BoxPanel(BoxPanel.X_AXIS);
    /*
     Constant for the key of the locale-specific `String` for the
     label on the proxy host field.
    */
    String PROXY_HOST_LABEL_KEY = I18n.tr("Proxy:");
    LabeledComponent comp =
        new LabeledComponent(
            PROXY_HOST_LABEL_KEY,
            PROXY_HOST_FIELD,
            LabeledComponent.NO_GLUE,
            LabeledComponent.LEFT);
    panel.add(comp.getComponent());
    panel.addHorizontalComponentGap();
    /*
     Constant for the key of the locale-specific `String` for the
     label on the port text field.
    */
    String PROXY_PORT_LABEL_KEY = I18n.tr("Port:");
    comp =
        new LabeledComponent(
            PROXY_PORT_LABEL_KEY,
            PROXY_PORT_FIELD,
            LabeledComponent.NO_GLUE,
            LabeledComponent.LEFT);
    panel.add(comp.getComponent());
    add(panel);
  }

  /**
   * Defines the abstract method in `AbstractPaneItem`.
   *
   * <p>Sets the options for the fields in this `PaneItem` when the window is shown.
   */
  public void initOptions() {
    String proxy = ConnectionSettings.PROXY_HOST.getValue();
    int proxyPort = ConnectionSettings.PROXY_PORT.getValue();
    int connectionMethod = ConnectionSettings.CONNECTION_METHOD.getValue();
    PROXY_PORT_FIELD.setValue(proxyPort);
    NO_PROXY_BUTTON.setSelected(connectionMethod == ConnectionSettings.C_NO_PROXY);
    SOCKS4_PROXY_BUTTON.setSelected(connectionMethod == ConnectionSettings.C_SOCKS4_PROXY);
    SOCKS5_PROXY_BUTTON.setSelected(connectionMethod == ConnectionSettings.C_SOCKS5_PROXY);
    HTTP_PROXY_BUTTON.setSelected(connectionMethod == ConnectionSettings.C_HTTP_PROXY);
    PROXY_HOST_FIELD.setText(proxy);
    updateState();
  }

  /**
   * Defines the abstract method in `AbstractPaneItem`.
   *
   * <p>Applies the options currently set in this window, displaying an error message to the user if
   * a setting could not be applied.
   */
  public boolean applyOptions() {
    int connectionMethod = ConnectionSettings.C_NO_PROXY;
    if (SOCKS4_PROXY_BUTTON.isSelected()) {
      connectionMethod = ConnectionSettings.C_SOCKS4_PROXY;
    } else if (SOCKS5_PROXY_BUTTON.isSelected()) {
      connectionMethod = ConnectionSettings.C_SOCKS5_PROXY;
    } else if (HTTP_PROXY_BUTTON.isSelected()) {
      connectionMethod = ConnectionSettings.C_HTTP_PROXY;
    }
    apply(connectionMethod, PROXY_HOST_FIELD.getText(), PROXY_PORT_FIELD.getValue());
    return false;
  }

  /**
   * Saves the page's choices and, only when one of them changed, applies the proxy to the engine in
   * the background, never on the EDT (frostwire/frostwire#1568).
   *
   * <p>libtorrent would ask a proxy for the user's IPFS gateway, so that one is taken out of the
   * transfers before a proxy is used, and looked at again afterwards, which puts it back when the
   * proxy was turned off.
   */
  static void apply(int connectionMethod, String proxyHost, int proxyPort) {
    boolean changed =
        ConnectionSettings.CONNECTION_METHOD.getValue() != connectionMethod
            || !ConnectionSettings.PROXY_HOST.getValue().equals(proxyHost)
            || ConnectionSettings.PROXY_PORT.getValue() != proxyPort;
    if (!changed) {
      return;
    }
    ConnectionSettings.PROXY_PORT.setValue(proxyPort);
    ConnectionSettings.CONNECTION_METHOD.setValue(connectionMethod);
    ConnectionSettings.PROXY_HOST.setValue(proxyHost);
    boolean ipfsGateway = IpfsSettings.USE_GATEWAY.getValue();
    if (ipfsGateway && connectionMethod != ConnectionSettings.C_NO_PROXY) {
      IpfsPaneItem.gatewayChanged.run();
    }
    EngineSettings.apply(ProxyPaneItem::fillProxySettings);
    if (ipfsGateway) {
      EngineSettings.background.accept(
          () -> SwingUtilities.invokeLater(() -> IpfsPaneItem.gatewayChanged.run()));
    }
  }

  /**
   * Fills {@code settings} with the saved proxy and its login. The Proxy and Login Details pages
   * both apply all of it, so the proxy type always matches the saved login, whichever page changed.
   */
  static void fillProxySettings(SettingsPack settings) {
    int connectionMethod = ConnectionSettings.CONNECTION_METHOD.getValue();
    boolean authenticate = ConnectionSettings.PROXY_AUTHENTICATE.getValue();
    settings_pack.proxy_type_t proxyType;
    if (connectionMethod == ConnectionSettings.C_HTTP_PROXY) {
      proxyType =
          authenticate ? settings_pack.proxy_type_t.http_pw : settings_pack.proxy_type_t.http;
    } else if (connectionMethod == ConnectionSettings.C_SOCKS4_PROXY) {
      proxyType = settings_pack.proxy_type_t.socks4;
    } else if (connectionMethod == ConnectionSettings.C_SOCKS5_PROXY) {
      proxyType =
          authenticate ? settings_pack.proxy_type_t.socks5_pw : settings_pack.proxy_type_t.socks5;
    } else {
      proxyType = settings_pack.proxy_type_t.none;
    }
    settings.setInteger(settings_pack.int_types.proxy_type.swigValue(), proxyType.swigValue());
    settings.setString(
        settings_pack.string_types.proxy_hostname.swigValue(),
        ConnectionSettings.PROXY_HOST.getValue());
    settings.setInteger(
        settings_pack.int_types.proxy_port.swigValue(), ConnectionSettings.PROXY_PORT.getValue());
    settings.setString(
        settings_pack.string_types.proxy_username.swigValue(),
        ConnectionSettings.PROXY_USERNAME.getValue());
    settings.setString(
        settings_pack.string_types.proxy_password.swigValue(),
        ConnectionSettings.PROXY_PASS.getValue());
  }

  /**
   * Returns whether the proxy host, port or selected connection method (none, SOCKS4, SOCKS5, HTTP)
   * differs from the saved {@code ConnectionSettings}.
   */
  public boolean isDirty() {
    if (ConnectionSettings.PROXY_PORT.getValue() != PROXY_PORT_FIELD.getValue()) return true;
    if (!ConnectionSettings.PROXY_HOST.getValue().equals(PROXY_HOST_FIELD.getText())) return true;
    switch (ConnectionSettings.CONNECTION_METHOD.getValue()) {
      case ConnectionSettings.C_SOCKS4_PROXY:
        return !SOCKS4_PROXY_BUTTON.isSelected();
      case ConnectionSettings.C_SOCKS5_PROXY:
        return !SOCKS5_PROXY_BUTTON.isSelected();
      case ConnectionSettings.C_HTTP_PROXY:
        return !HTTP_PROXY_BUTTON.isSelected();
      case ConnectionSettings.C_NO_PROXY:
        return !NO_PROXY_BUTTON.isSelected();
      default:
        return true;
    }
  }

  private void updateState() {
    PROXY_HOST_FIELD.setEditable(!NO_PROXY_BUTTON.isSelected());
    PROXY_PORT_FIELD.setEditable(!NO_PROXY_BUTTON.isSelected());
    PROXY_HOST_FIELD.setEnabled(!NO_PROXY_BUTTON.isSelected());
    PROXY_PORT_FIELD.setEnabled(!NO_PROXY_BUTTON.isSelected());
  }

  /**
   * Listener class that responds to the checking and the unchecking of the RadioButton specifying
   * whether or not to use a proxy configuration. It makes the other fields editable or not editable
   * depending on the state of the JRadioButton.
   */
  private class LocalProxyListener implements ItemListener {
    public void itemStateChanged(ItemEvent e) {
      updateState();
    }
  }
}
