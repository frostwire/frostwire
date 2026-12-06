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
import com.frostwire.i2p.I2pRouterProbe;
import com.limegroup.gnutella.gui.*;
import com.limegroup.gnutella.gui.GUIUtils.SizePolicy;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.settings.ConnectionSettings;
import java.util.function.Consumer;
import javax.swing.*;

/** Options &gt; I2P &gt; Router: FrostWire's built-in I2P router and an external one. */
public final class I2PRouterPaneItem extends AbstractPaneItem {
  private static final String TITLE = I18n.tr("Router");
  private static final String LABEL =
      I18n.tr(
          "FrostWire has its own I2P router built in: start it from the I2P badge in the status bar or from here, there is nothing else to install.");

  private final I2pRouterPanel routerPanel = new I2pRouterPanel();
  private final JRadioButton BUILTIN_RADIO =
      new JRadioButton(I18n.tr("Use FrostWire's built-in I2P router"));
  private final JRadioButton EXTERNAL_RADIO =
      new JRadioButton(I18n.tr("Use my own I2P router (external)"));
  private final JTextField I2P_HOST_FIELD = new SizedTextField(12, SizePolicy.RESTRICT_HEIGHT);
  private final WholeNumberField I2P_PORT_FIELD =
      new SizedWholeNumberField(7656, 5, SizePolicy.RESTRICT_BOTH);

  private final JButton testButton = new JButton(I18n.tr("Test connection"));
  private final JTextArea testResult = TorrentNetworkChoice.plainNote("");
  private final Consumer<Runnable> background;
  private final I2pProbe probe;

  /** Runs one probe of an external router's SAM bridge; tests replace it. */
  @FunctionalInterface
  interface I2pProbe {
    I2pRouterProbe.Result run(String host, int port);
  }

  /** Seconds the test waits for the router. */
  private static final int PROBE_TIMEOUT_MS = 4000;

  /** Builds the page. */
  public I2PRouterPaneItem() {
    this(
        BackgroundQueuedExecutorService::schedule,
        (host, port) -> I2pRouterProbe.probe(host, port, PROBE_TIMEOUT_MS));
  }

  I2PRouterPaneItem(Consumer<Runnable> background, I2pProbe probe) {
    super(TITLE, LABEL);
    this.background = background;
    this.probe = probe;

    // Either FrostWire's router or the user's own, never both: the two choices sit side by side
    ButtonGroup group = new ButtonGroup();
    group.add(BUILTIN_RADIO);
    group.add(EXTERNAL_RADIO);
    BUILTIN_RADIO.addItemListener(e -> updateState());
    EXTERNAL_RADIO.addItemListener(e -> updateState());
    BoxPanel choice = new BoxPanel(BoxPanel.X_AXIS);
    choice.add(BUILTIN_RADIO);
    choice.addHorizontalComponentGap();
    choice.add(EXTERNAL_RADIO);
    addRow(choice);
    add(
        TorrentNetworkChoice.plainNote(
            I18n.tr(
                "Choosing your own router stops the built-in one when you press Apply, and starting the built-in router switches this choice off.")));
    add(getVerticalSeparator());

    // The built-in router's settings, in a box of their own
    BoxPanel builtIn = section(I18n.tr("Built-in I2P Router Settings"));
    GUIUtils.restrictSize(routerPanel, SizePolicy.RESTRICT_HEIGHT);
    leftAligned(routerPanel);
    builtIn.add(routerPanel);
    builtIn.add(
        leftAligned(
            TorrentNetworkChoice.plainNote(
                I18n.tr("It starts and stops at once; you do not need to press Apply."))));
    add(builtIn);
    add(getVerticalSeparator());

    // The settings of a router the user runs, in a box of their own
    BoxPanel external = section(I18n.tr("External Router Settings"));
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
    GUIUtils.restrictSize(bridgePanel, SizePolicy.RESTRICT_HEIGHT);
    external.add(leftAligned(bridgePanel));
    testButton.addActionListener(e -> testConnection());
    BoxPanel testPanel = new BoxPanel(BoxPanel.X_AXIS);
    testPanel.add(testButton);
    GUIUtils.restrictSize(testPanel, SizePolicy.RESTRICT_HEIGHT);
    external.add(leftAligned(testPanel));
    external.add(leftAligned(testResult));
    JButton openConsole = new JButton(I18n.tr("Open I2P console"));
    openConsole.addActionListener(e -> I2PConsoleWindow.showConsole());
    BoxPanel consoleRow = new BoxPanel(BoxPanel.X_AXIS);
    consoleRow.add(openConsole);
    GUIUtils.restrictSize(consoleRow, SizePolicy.RESTRICT_HEIGHT);
    external.add(leftAligned(consoleRow));
    add(external);
  }

  /** A vertical box with a titled border: one group of settings. */
  private static BoxPanel section(String title) {
    BoxPanel box = new BoxPanel(BoxPanel.Y_AXIS);
    box.setBorder(
        BorderFactory.createCompoundBorder(
            BorderFactory.createTitledBorder(title), BorderFactory.createEmptyBorder(2, 6, 6, 6)));
    box.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
    return box;
  }

  private static <T extends JComponent> T leftAligned(T c) {
    c.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
    return c;
  }

  /**
   * Checks the address and port typed here (saved or not) against a router's SAM bridge, off the
   * EDT, and shows what was found.
   */
  void testConnection() {
    final String host = I2P_HOST_FIELD.getText().trim();
    final int port = I2P_PORT_FIELD.getValue();
    testButton.setEnabled(false);
    testResult.setText(I18n.tr("Testing..."));
    background.accept(
        () -> {
          I2pRouterProbe.Result result = probe.run(host, port);
          String text = I2pRouterProbe.describe(result, host, port);
          SwingUtilities.invokeLater(
              () -> {
                testResult.setText(text);
                testButton.setEnabled(EXTERNAL_RADIO.isSelected());
              });
        });
  }

  /** The text under the test button. */
  String testResultText() {
    return testResult.getText();
  }

  /** The test button. */
  JButton testButton() {
    return testButton;
  }

  @Override
  public void initOptions() {
    EXTERNAL_RADIO.setSelected(ConnectionSettings.I2P_ENABLED.getValue());
    BUILTIN_RADIO.setSelected(!ConnectionSettings.I2P_ENABLED.getValue());
    I2P_HOST_FIELD.setText(ConnectionSettings.I2P_HOSTNAME.getValue());
    I2P_PORT_FIELD.setValue(ConnectionSettings.I2P_PORT.getValue());
    updateState();
  }

  @Override
  public boolean applyOptions() {
    I2PSettings.applyRouter(
        EXTERNAL_RADIO.isSelected(), I2P_HOST_FIELD.getText(), I2P_PORT_FIELD.getValue());
    return false;
  }

  /** Whether the external router's choices differ from what is saved. */
  public boolean isDirty() {
    return ConnectionSettings.I2P_ENABLED.getValue() != EXTERNAL_RADIO.isSelected()
        || !ConnectionSettings.I2P_HOSTNAME.getValue().equals(I2P_HOST_FIELD.getText())
        || ConnectionSettings.I2P_PORT.getValue() != I2P_PORT_FIELD.getValue();
  }

  private void updateState() {
    boolean external = EXTERNAL_RADIO.isSelected();
    I2P_HOST_FIELD.setEnabled(external);
    I2P_PORT_FIELD.setEnabled(external);
    testButton.setEnabled(external);
    routerPanel.setAllowed(!external);
  }
}
