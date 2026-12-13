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
import com.frostwire.gui.theme.ThemeMediator;
import com.frostwire.i2p.I2pRouterProbe;
import com.frostwire.i2p.I2pSamProbe;
import com.frostwire.util.InMemoryImageIO;
import com.limegroup.gnutella.gui.*;
import com.limegroup.gnutella.gui.GUIUtils.SizePolicy;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.settings.ConnectionSettings;
import java.awt.Component;
import java.awt.Container;
import java.io.IOException;
import java.util.function.Consumer;
import javax.swing.*;

/** Options &gt; I2P &gt; Router: FrostWire's built-in I2P router and an external one. */
public final class I2PRouterPaneItem extends AbstractPaneItem {
  private static final String TITLE = I18n.tr("Router");
  private static final String LABEL =
      I18n.tr(
          "FrostWire has its own I2P router built in: start it from the I2P badge in the status bar or from here, there is nothing else to install.");
  private static final String SAM_CLIENT_CONFIGURATION = "http://127.0.0.1:7657/configclients";

  private final I2pRouterPanel routerPanel = new I2pRouterPanel();
  private final BoxPanel page = new BoxPanel(BoxPanel.Y_AXIS);
  private final JRadioButton BUILTIN_RADIO =
      new JRadioButton(I18n.tr("Use FrostWire's built-in I2P router"));
  private final JRadioButton EXTERNAL_RADIO = new JRadioButton(I18n.tr("Use another I2P router"));
  private final JTextField I2P_HOST_FIELD = new SizedTextField(12, SizePolicy.RESTRICT_HEIGHT);
  private final WholeNumberField I2P_PORT_FIELD =
      new SizedWholeNumberField(
          ConnectionSettings.I2P_PORT.getDefaultValue(), 5, SizePolicy.RESTRICT_BOTH);

  private final BoxPanel builtInSection = section(I18n.tr("Built-in I2P Router Settings"));
  private final BoxPanel externalSection = section(I18n.tr("External Router Settings"));
  private final JButton testButton = new JButton(I18n.tr("Test connection"));
  private final JTextArea testResult = TorrentNetworkChoice.plainNote("");
  private final BoxPanel samHelp = new BoxPanel(BoxPanel.Y_AXIS);
  private final JLabel samExample = new JLabel();
  private boolean testingConnection;
  private final Consumer<Runnable> background;
  private final I2pProbe probe;

  /** Runs one probe of an external router's SAM bridge; tests replace it. */
  @FunctionalInterface
  interface I2pProbe {
    I2pSamProbe.Result run(String host, int port);
  }

  /** Seconds the test waits for the router. */
  private static final int PROBE_TIMEOUT_MS = 4000;

  /** Builds the page. */
  public I2PRouterPaneItem() {
    this(
        BackgroundQueuedExecutorService::schedule,
        (host, port) -> I2pSamProbe.probe(host, port, PROBE_TIMEOUT_MS));
  }

  I2PRouterPaneItem(Consumer<Runnable> background, I2pProbe probe) {
    super(TITLE, LABEL);
    this.background = background;
    this.probe = probe;

    // Either FrostWire's router or the user's own, never both: the two choices sit side by side
    ButtonGroup group = new ButtonGroup();
    group.add(BUILTIN_RADIO);
    group.add(EXTERNAL_RADIO);
    BoxPanel choice = new BoxPanel(BoxPanel.X_AXIS);
    choice.add(BUILTIN_RADIO);
    choice.addHorizontalComponentGap();
    choice.add(EXTERNAL_RADIO);
    addRow(choice);
    add(getVerticalSeparator());
    add(
        TorrentNetworkChoice.plainNote(
            I18n.tr(
                "Choosing your own router stops the built-in one when you press Apply, and starting the built-in router switches this choice off.")));
    add(Box.createVerticalStrut(21));

    // The built-in router's settings, in a box of their own
    GUIUtils.restrictSize(routerPanel, SizePolicy.RESTRICT_HEIGHT);
    builtInSection.add(leftAligned(routerPanel));
    builtInSection.add(
        leftAligned(
            TorrentNetworkChoice.plainNote(
                I18n.tr("It starts and stops at once; you do not need to press Apply."))));
    add(builtInSection);

    // The settings of a router the user runs, in a box of their own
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
    externalSection.add(leftAligned(bridgePanel));
    externalSection.addVerticalComponentGap();
    testButton.addActionListener(e -> testConnection());
    JButton restoreDefaults = new JButton(I18n.tr("Restore Defaults"));
    restoreDefaults.addActionListener(
        e -> {
          I2P_HOST_FIELD.setText(ConnectionSettings.I2P_HOSTNAME.getDefaultValue());
          I2P_PORT_FIELD.setValue(ConnectionSettings.I2P_PORT.getDefaultValue());
          testResult.setText("");
          samHelp.setVisible(false);
        });
    BoxPanel testPanel = new BoxPanel(BoxPanel.X_AXIS);
    testPanel.add(testButton);
    testPanel.addHorizontalComponentGap();
    testPanel.add(restoreDefaults);
    GUIUtils.restrictSize(testPanel, SizePolicy.RESTRICT_HEIGHT);
    externalSection.add(leftAligned(testPanel));
    externalSection.add(Box.createVerticalStrut(8));
    externalSection.add(leftAligned(testResult));
    addSamHelp();
    add(externalSection);

    JButton openConsole = new JButton(I18n.tr("Open I2P console"));
    openConsole.addActionListener(e -> I2PConsoleWindow.showConsole());
    BoxPanel consoleRow = new BoxPanel(BoxPanel.X_AXIS);
    consoleRow.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
    consoleRow.add(openConsole);
    consoleRow.add(Box.createHorizontalGlue());
    GUIUtils.restrictSize(consoleRow, SizePolicy.RESTRICT_HEIGHT);
    page.add(leftAligned(consoleRow));
    page.add(Box.createVerticalStrut(10));
    page.add(leftAligned((JComponent) super.getContainer()));

    BUILTIN_RADIO.setSelected(true);
    EXTERNAL_RADIO.addItemListener(e -> updateState());
    updateState();
  }

  /** Returns the router settings page, with the console shortcut above the settings. */
  @Override
  public Container getContainer() {
    return page;
  }

  /** A vertical box with a titled border: one group of settings. */
  private static BoxPanel section(String title) {
    BoxPanel box = new BoxPanel(BoxPanel.Y_AXIS);
    box.setBorder(
        BorderFactory.createCompoundBorder(
            BorderFactory.createTitledBorder(
                ThemeMediator.createTitledBorder("").getBorder(), title),
            BorderFactory.createEmptyBorder(4, 8, 8, 8)));
    return leftAligned(box);
  }

  private static <T extends JComponent> T leftAligned(T c) {
    c.setAlignmentX(Component.LEFT_ALIGNMENT);
    return c;
  }

  private void addSamHelp() {
    // Use the same placeholder translators can move in the sentence, then put a plain Swing
    // link in its place rather than creating and laying out an HTML document.
    String[] introduction = I18n.tr("In the I2P router's {0}:").split("\\{0}", 2);
    BoxPanel linkRow = new BoxPanel(BoxPanel.X_AXIS);
    linkRow.add(new JLabel(introduction[0]));
    linkRow.add(new URLLabel(SAM_CLIENT_CONFIGURATION, I18n.tr("configuration")));
    if (introduction.length == 2) {
      linkRow.add(new JLabel(introduction[1]));
    }
    GUIUtils.restrictSize(linkRow, SizePolicy.RESTRICT_HEIGHT);
    samHelp.add(leftAligned(linkRow));
    samHelp.add(
        leftAligned(
            TorrentNetworkChoice.plainNote(
                I18n.tr(
                    "Start the SAM application bridge (net.i2p.sam.SAMBridge), tick \"Run at Startup\", and then click \"Save Client Configuration\"."))));
    samExample
        .getAccessibleContext()
        .setAccessibleName(I18n.tr("Example of the SAM application bridge settings"));
    samHelp.addVerticalComponentGap();
    samHelp.add(leftAligned(samExample));
    samHelp.setVisible(false);
    externalSection.add(leftAligned(samHelp));
  }

  private static ImageIcon loadSamExample() {
    var screenshot =
        I2PRouterPaneItem.class.getResource("/com/frostwire/i2p/sam-client-configuration.png");
    if (screenshot != null) {
      try {
        var image = InMemoryImageIO.read(screenshot);
        if (image != null) {
          return new ImageIcon(image);
        }
      } catch (IOException ignored) {
        // The text and configuration link are useful without the example.
      }
    }
    return null;
  }

  /**
   * Checks the address and port typed here (saved or not) against a router's SAM bridge, off the
   * EDT, and shows what was found.
   */
  void testConnection() {
    final String host = I2P_HOST_FIELD.getText().trim();
    final int port = I2P_PORT_FIELD.getValue();
    testingConnection = true;
    testButton.setEnabled(false);
    testResult.setText(I18n.tr("Testing..."));
    samHelp.setVisible(false);
    background.accept(
        () -> {
          I2pSamProbe.Result result = probe.run(host, port);
          boolean samOff = result.outcome() == I2pSamProbe.Outcome.SAM_OFF_CONSOLE_UP;
          String text =
              samOff
                  ? I18n.tr("The I2P router is running, but its SAM bridge is off.")
                  : I2pRouterProbe.describe(result, host, port);
          ImageIcon example = samOff ? loadSamExample() : null;
          SwingUtilities.invokeLater(
              () -> {
                testingConnection = false;
                boolean current =
                    host.equals(I2P_HOST_FIELD.getText().trim())
                        && port == I2P_PORT_FIELD.getValue();
                testResult.setText(current ? text : "");
                samExample.setIcon(example);
                samExample.setVisible(example != null);
                samHelp.setVisible(current && samOff);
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
    builtInSection.setVisible(!external);
    routerPanel.setAllowed(!external);
    externalSection.setVisible(external);
    testButton.setEnabled(external && !testingConnection);
  }
}
