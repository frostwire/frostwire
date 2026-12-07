/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.options.panes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.bittorrent.TorrentNetworkMode;
import com.frostwire.gui.bittorrent.TorrentNetworkChoice;
import com.frostwire.jlibtorrent.swig.settings_pack;
import com.limegroup.gnutella.gui.TitledPaddedPanel;
import com.limegroup.gnutella.gui.URLLabel;
import com.limegroup.gnutella.gui.WholeNumberField;
import com.limegroup.gnutella.gui.options.panes.PaneSupport.FakeEngine;
import com.limegroup.gnutella.settings.ConnectionSettings;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.JCheckBox;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.limewire.setting.Setting;

/** Options &gt; I2P &gt; Router, Torrents and Tunnels, built for real, headless. */
class I2PPanesTest {
  private static final Setting[] TOUCHED = {
    ConnectionSettings.I2P_ENABLED,
    ConnectionSettings.I2P_HOSTNAME,
    ConnectionSettings.I2P_PORT,
    ConnectionSettings.I2P_ALLOW_MIXED,
    ConnectionSettings.I2P_DEFAULT_NETWORK_MODE,
    ConnectionSettings.I2P_INBOUND_QUANTITY,
    ConnectionSettings.I2P_OUTBOUND_QUANTITY,
    ConnectionSettings.I2P_INBOUND_LENGTH,
    ConnectionSettings.I2P_OUTBOUND_LENGTH,
    ConnectionSettings.I2P_BUILTIN_SAM_PORT,
  };

  private static final String EXTERNAL = "Use another I2P router";
  private static final String MIXED = "Allow mixed mode (I2P + regular peers)";

  private FakeEngine engine;

  @BeforeEach
  void fakeTheEngine() {
    for (Setting s : TOUCHED) {
      s.revertToDefault();
    }
    engine = new FakeEngine();
  }

  @AfterEach
  void restore() {
    engine.close();
    I2PSettings.builtinRunning = com.frostwire.i2p.BuiltinI2pRouter::isEngineOnBuiltin;
    I2PSettings.stopBuiltin = () -> com.frostwire.i2p.BuiltinI2pRouter.instance().turnOff();
    for (Setting s : TOUCHED) {
      s.revertToDefault();
    }
  }

  private static <T extends AbstractPaneItem> T open(Supplier<T> constructor) throws Exception {
    T pane = PaneSupport.onEdt(constructor::get);
    pane.initOptions();
    return pane;
  }

  private static I2PRouterPaneItem router() throws Exception {
    return open(I2PRouterPaneItem::new);
  }

  private static I2PTorrentsPaneItem torrents() throws Exception {
    return open(I2PTorrentsPaneItem::new);
  }

  private static I2PTunnelsPaneItem tunnels() throws Exception {
    return open(I2PTunnelsPaneItem::new);
  }

  private static List<WholeNumberField> numbers(AbstractPaneItem pane) {
    return PaneSupport.all(pane.getContainer(), WholeNumberField.class);
  }

  private static JTextField host(AbstractPaneItem pane) {
    return PaneSupport.all(pane.getContainer(), JTextField.class).stream()
        .filter(f -> !(f instanceof WholeNumberField))
        .findFirst()
        .orElseThrow();
  }

  private static JCheckBox box(AbstractPaneItem pane, String text) {
    return PaneSupport.all(pane.getContainer(), JCheckBox.class).stream()
        .filter(b -> b.getText().equals(text))
        .findFirst()
        .orElseThrow();
  }

  private static javax.swing.JRadioButton radio(AbstractPaneItem pane, String text) {
    return PaneSupport.all(pane.getContainer(), javax.swing.JRadioButton.class).stream()
        .filter(b -> b.getText().equals(text))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void eachPageHoldsOnlyItsOwnControls() throws Exception {
    Container r = router().getContainer();
    assertEquals(1, PaneSupport.all(r, WholeNumberField.class).size(), "the external port only");
    assertTrue(
        PaneSupport.all(r, JCheckBox.class).stream().noneMatch(b -> b.getText().equals(MIXED)));

    I2PTorrentsPaneItem t = torrents();
    assertTrue(numbers(t).isEmpty());
    assertEquals(
        1, PaneSupport.all(t.getContainer(), TorrentNetworkChoice.NetworkCombo.class).size());
    box(t, MIXED);

    I2PTunnelsPaneItem u = tunnels();
    assertEquals(4, numbers(u).size());
    assertTrue(PaneSupport.all(u.getContainer(), JCheckBox.class).isEmpty());
  }

  @Test
  void onlyTheSelectedRouterSectionIsVisible() throws Exception {
    I2PRouterPaneItem pane = router();
    var sections = routerSections(pane);
    var builtin = sections.get("Built-in I2P Router Settings");
    var external = sections.get("External Router Settings");
    assertFalse(radio(pane, EXTERNAL).isSelected());
    assertTrue(builtin.isVisible());
    assertFalse(external.isVisible());
    assertFalse(pane.isDirty());

    radio(pane, EXTERNAL).setSelected(true);
    assertFalse(builtin.isVisible());
    assertTrue(external.isVisible());
    assertTrue(pane.isDirty());

    host(pane).setText("sam.example");
    numbers(pane).getFirst().setValue(7000);
    radio(pane, "Use FrostWire's built-in I2P router").setSelected(true);
    assertTrue(builtin.isVisible());
    assertFalse(external.isVisible());
    radio(pane, EXTERNAL).setSelected(true);
    assertEquals("sam.example", host(pane).getText());
    assertEquals(7000, numbers(pane).getFirst().getValue());
  }

  @Test
  void restoringExternalDefaultsOnlyEditsThePendingAddressAndPort() throws Exception {
    ConnectionSettings.I2P_ENABLED.setValue(true);
    ConnectionSettings.I2P_HOSTNAME.setValue("sam.example");
    ConnectionSettings.I2P_PORT.setValue(7000);
    I2PRouterPaneItem pane = router();

    PaneSupport.onEdt(
        () -> {
          PaneSupport.all(pane.getContainer(), javax.swing.JButton.class).stream()
              .filter(button -> button.getText().equals("Restore Defaults"))
              .findFirst()
              .orElseThrow()
              .doClick(0);
          return null;
        });

    assertTrue(radio(pane, EXTERNAL).isSelected());
    assertEquals("127.0.0.1", host(pane).getText());
    assertEquals(7656, numbers(pane).get(0).getValue());
    assertEquals("sam.example", ConnectionSettings.I2P_HOSTNAME.getValue());
    assertEquals(7000, ConnectionSettings.I2P_PORT.getValue());
    assertTrue(engine.applied.isEmpty());
    assertTrue(pane.isDirty());

    pane.applyOptions();

    assertEquals("127.0.0.1", ConnectionSettings.I2P_HOSTNAME.getValue());
    assertEquals(7656, ConnectionSettings.I2P_PORT.getValue());
    assertFalse(pane.isDirty());
  }

  @Test
  void theDefaultNetworkOfNewTorrentsIsMixedUntilTheUserChangesItAndNeedsNoEngine()
      throws Exception {
    I2PTorrentsPaneItem pane = torrents();
    var combo =
        PaneSupport.all(pane.getContainer(), TorrentNetworkChoice.NetworkCombo.class).get(0);
    assertEquals(TorrentNetworkMode.MIXED, combo.getMode());
    assertFalse(pane.isDirty());

    PaneSupport.onEdt(
        () -> {
          combo.setSelectedItem(TorrentNetworkMode.I2P_ONLY);
          return null;
        });
    assertTrue(pane.isDirty(), "a changed default is a pending change");
    assertEquals("MIXED", ConnectionSettings.I2P_DEFAULT_NETWORK_MODE.getValue(), "not yet saved");

    pane.applyOptions();

    assertEquals("I2P_ONLY", ConnectionSettings.I2P_DEFAULT_NETWORK_MODE.getValue());
    assertEquals(TorrentNetworkMode.I2P_ONLY, TorrentNetworkChoice.newTorrentDefault());
    assertTrue(engine.applied.isEmpty(), "read at every add: the engine is not touched");
    assertFalse(pane.isDirty());
  }

  @Test
  void mixedModeIsSavedAndAppliedWithoutTouchingTheRouterChoices() throws Exception {
    ConnectionSettings.I2P_ENABLED.setValue(true);
    ConnectionSettings.I2P_HOSTNAME.setValue("sam.example");
    ConnectionSettings.I2P_PORT.setValue(7000);
    I2PTorrentsPaneItem pane = torrents();
    box(pane, MIXED).setSelected(!box(pane, MIXED).isSelected());
    assertTrue(pane.isDirty());

    pane.applyOptions();

    assertEquals(box(pane, MIXED).isSelected(), ConnectionSettings.I2P_ALLOW_MIXED.getValue());
    assertTrue(ConnectionSettings.I2P_ENABLED.getValue());
    assertEquals("sam.example", ConnectionSettings.I2P_HOSTNAME.getValue());
    assertEquals(7000, ConnectionSettings.I2P_PORT.getValue());
    assertEquals(1, engine.applied.size());
    assertEquals(
        "sam.example",
        engine.applied.get(0).getString(settings_pack.string_types.i2p_hostname.swigValue()));
  }

  @Test
  void applyingWhileTheBuiltInRouterRunsKeepsTheEngineOnIt() throws Exception {
    I2PSettings.builtinRunning = () -> true;
    ConnectionSettings.I2P_BUILTIN_SAM_PORT.revertToDefault();
    I2PTunnelsPaneItem pane = tunnels(); // external checkbox off
    numbers(pane).get(0).setValue(5); // a tunnel option changes

    assertFalse(pane.applyOptions());

    assertEquals(5, ConnectionSettings.I2P_INBOUND_QUANTITY.getValue(), "saved");
    assertFalse(ConnectionSettings.I2P_ENABLED.getValue());
    assertEquals(1, engine.applied.size());
    assertEquals(
        "127.0.0.1",
        engine.applied.get(0).getString(settings_pack.string_types.i2p_hostname.swigValue()),
        "I2P must not be turned off under the running built-in router");
    assertEquals(
        ConnectionSettings.I2P_BUILTIN_SAM_PORT.getValue(),
        engine.applied.get(0).getInteger(settings_pack.int_types.i2p_port.swigValue()));
    assertEquals(
        5,
        engine.applied.get(0).getInteger(settings_pack.int_types.i2p_inbound_quantity.swigValue()));
  }

  @Test
  void choosingTheExternalRouterWhileTheBuiltInOneRunsStopsTheBuiltInOne() throws Exception {
    I2PSettings.builtinRunning = () -> true;
    int[] stops = {0};
    I2PSettings.stopBuiltin = () -> stops[0]++;
    I2PRouterPaneItem pane = router();
    radio(pane, EXTERNAL).setSelected(true);
    host(pane).setText("sam.example");
    numbers(pane).get(0).setValue(7000);

    pane.applyOptions();

    assertEquals(1, stops[0], "either one router or the other, never both");
    assertTrue(ConnectionSettings.I2P_ENABLED.getValue(), "saved before the built-in one stops");
    assertEquals("sam.example", ConnectionSettings.I2P_HOSTNAME.getValue());
    assertTrue(
        engine.applied.isEmpty(),
        "stopping the built-in router points the engine at the saved one");
  }

  @Test
  void theBuiltInRoutersButtonWaitsWhileTheExternalRouterIsChosen() throws Exception {
    I2PRouterPaneItem pane = router();
    var start = PaneSupport.all(pane.getContainer(), javax.swing.JButton.class);
    var builtinButton =
        start.stream().filter(b -> b.getText().contains("Start")).findFirst().orElseThrow();
    assertTrue(builtinButton.isEnabled());
    PaneSupport.onEdt(
        () -> {
          radio(pane, EXTERNAL).setSelected(true);
          return null;
        });
    assertFalse(builtinButton.isEnabled(), "it excludes the external router");
    PaneSupport.onEdt(
        () -> {
          radio(pane, "Use FrostWire's built-in I2P router").setSelected(true);
          return null;
        });
    assertTrue(builtinButton.isEnabled());
  }

  @Test
  void theSavedSettingsAreShownOnOpen() throws Exception {
    ConnectionSettings.I2P_ENABLED.setValue(true);
    ConnectionSettings.I2P_HOSTNAME.setValue("sam.example");
    ConnectionSettings.I2P_PORT.setValue(7000);
    ConnectionSettings.I2P_ALLOW_MIXED.setValue(true);
    ConnectionSettings.I2P_INBOUND_QUANTITY.setValue(5);
    ConnectionSettings.I2P_OUTBOUND_QUANTITY.setValue(6);
    ConnectionSettings.I2P_INBOUND_LENGTH.setValue(1);
    ConnectionSettings.I2P_OUTBOUND_LENGTH.setValue(2);
    I2PRouterPaneItem r = router();
    assertEquals("sam.example", host(r).getText());
    assertEquals(7000, numbers(r).get(0).getValue());
    assertFalse(r.isDirty());
    I2PTorrentsPaneItem t = torrents();
    assertTrue(box(t, MIXED).isSelected());
    assertFalse(t.isDirty());
    I2PTunnelsPaneItem u = tunnels();
    assertEquals(List.of(5, 6, 1, 2), numbers(u).stream().map(WholeNumberField::getValue).toList());
    assertFalse(u.isDirty());
  }

  @Test
  void enablingTheExternalRouterAndApplyingSavesItAndConfiguresTheEngine() throws Exception {
    I2PRouterPaneItem pane = router();
    radio(pane, EXTERNAL).setSelected(true);
    host(pane).setText("127.0.0.1");
    numbers(pane).get(0).setValue(7657);

    assertFalse(pane.applyOptions());
    assertTrue(ConnectionSettings.I2P_ENABLED.getValue());
    assertEquals("127.0.0.1", ConnectionSettings.I2P_HOSTNAME.getValue());
    assertEquals(7657, ConnectionSettings.I2P_PORT.getValue());
    assertFalse(pane.isDirty());
    assertEquals(1, engine.applied.size());
    assertEquals(
        "127.0.0.1",
        engine.applied.get(0).getString(settings_pack.string_types.i2p_hostname.swigValue()));
    assertEquals(
        7657, engine.applied.get(0).getInteger(settings_pack.int_types.i2p_port.swigValue()));
  }

  @Test
  void zeroHopsIsAllowed() throws Exception {
    I2PTunnelsPaneItem pane = tunnels();
    numbers(pane).get(2).setValue(0);
    assertFalse(pane.applyOptions());
    assertEquals(0, ConnectionSettings.I2P_INBOUND_LENGTH.getValue());
    assertFalse(pane.isDirty());
  }

  @Test
  void disablingTheExternalRouterClearsTheEngineHostname() throws Exception {
    ConnectionSettings.I2P_ENABLED.setValue(true);
    ConnectionSettings.I2P_HOSTNAME.setValue("127.0.0.1");
    I2PRouterPaneItem pane = router();
    radio(pane, "Use FrostWire's built-in I2P router").setSelected(true);
    pane.applyOptions();
    assertFalse(ConnectionSettings.I2P_ENABLED.getValue());
    assertEquals(1, engine.applied.size());
    assertEquals(
        "", engine.applied.get(0).getString(settings_pack.string_types.i2p_hostname.swigValue()));
  }

  @Test
  void tunnelQuantitiesOutsideOneToSixteenAreRefused() throws Exception {
    for (int[] bad : new int[][] {{0, 3}, {17, 3}, {3, 0}, {3, 17}}) {
      I2PTunnelsPaneItem pane = tunnels();
      numbers(pane).get(0).setValue(bad[0]);
      numbers(pane).get(1).setValue(bad[1]);
      try (PaneSupport.Errors errors = new PaneSupport.Errors()) {
        assertFalse(pane.applyOptions());
        assertEquals(List.of("Tunnel quantities must be between 1 and 16"), errors.shown);
      }
      assertEquals(3, ConnectionSettings.I2P_INBOUND_QUANTITY.getValue(), "nothing was saved");
    }
    assertTrue(engine.applied.isEmpty());
  }

  @Test
  void tunnelHopsOutsideZeroToSevenAreRefused() throws Exception {
    for (int[] bad : new int[][] {{8, 3}, {3, 8}}) {
      I2PTunnelsPaneItem pane = tunnels();
      numbers(pane).get(2).setValue(bad[0]);
      numbers(pane).get(3).setValue(bad[1]);
      try (PaneSupport.Errors errors = new PaneSupport.Errors()) {
        assertFalse(pane.applyOptions());
        assertEquals(List.of("Tunnel hop lengths must be between 0 and 7"), errors.shown);
      }
      assertEquals(3, ConnectionSettings.I2P_INBOUND_LENGTH.getValue());
    }
    assertTrue(engine.applied.isEmpty());
  }

  @Test
  void theTestButtonProbesTheTypedAddressOffTheEdtAndShowsWhatItFound() throws Exception {
    var background = new ArrayList<Runnable>();
    String[] probed = new String[1];
    Thread[] probeThread = new Thread[1];
    I2PRouterPaneItem pane =
        PaneSupport.onEdt(
            () ->
                new I2PRouterPaneItem(
                    background::add,
                    (host, port) -> {
                      probed[0] = host + ":" + port;
                      probeThread[0] = Thread.currentThread();
                      return new com.frostwire.i2p.I2pRouterProbe.Result(
                          com.frostwire.i2p.I2pRouterProbe.Outcome.SAM_OFF_CONSOLE_UP, "");
                    }));
    pane.initOptions();
    PaneSupport.onEdt(
        () -> {
          radio(pane, EXTERNAL).setSelected(true);
          return null;
        });
    host(pane).setText("127.0.0.2");
    numbers(pane).get(0).setValue(7000);
    var configurationLink = PaneSupport.all(pane.getContainer(), URLLabel.class).getFirst();
    var samHelp = configurationLink.getParent().getParent();
    assertFalse(samHelp.isVisible(), "the extra guidance is hidden until it is needed");

    PaneSupport.onEdt(
        () -> {
          pane.testButton().doClick();
          return null;
        });
    assertNull(probed[0], "clicking Test connection queues the probe");
    background.removeFirst().run();
    PaneSupport.onEdt(() -> null); // let the result reach the EDT

    assertEquals("127.0.0.2:7000", probed[0], "the typed values, saved or not");
    assertEquals(Thread.currentThread(), probeThread[0], "the worker ran outside the EDT");
    assertEquals("The I2P router is running, but its SAM bridge is off.", pane.testResultText());
    assertEquals("configuration", configurationLink.getText());
    assertEquals("http://127.0.0.1:7657/configclients", configurationLink.getToolTipText());
    assertTrue(samHelp.isVisible());
    assertTrue(
        PaneSupport.all(samHelp, javax.swing.JTextArea.class).stream()
            .anyMatch(note -> note.getText().contains("\"Save Client Configuration\"")));
    assertTrue(
        PaneSupport.all(samHelp, javax.swing.JLabel.class).stream()
            .anyMatch(label -> label.getIcon() != null));
    assertTrue(pane.testButton().isEnabled());
    assertTrue(engine.applied.isEmpty(), "testing never touches the engine");
    assertEquals("7656", String.valueOf(ConnectionSettings.I2P_PORT.getValue()), "nothing saved");
  }

  @Test
  void theStatusBadgeOpensTheRouterPageUnderTheI2PGroup() throws Exception {
    String source =
        java.nio.file.Files.readString(
                java.nio.file.Path.of(
                    System.getProperty("user.dir"),
                    "src/main/java/com/limegroup/gnutella/gui/options/OptionsConstructor.java"))
            .replaceAll("\\s+", "");
    assertTrue(
        source.contains(
            "addOption(I2P_GROUP_KEY,I2P_KEY,I18n.tr(\"Router\"),I2PRouterPaneItem.class)"));
    assertTrue(
        source.contains(
            "addGroupTreeNode(OptionsMediator.ROOT_NODE_KEY,I2P_GROUP_KEY,I18n.tr(\"I2P\"))"));
    assertFalse(
        source.contains("addOption(ADVANCED_KEY,I2P_KEY"), "I2P is no longer under Advanced");
  }

  private static void layoutTree(Container c) {
    c.doLayout();
    for (java.awt.Component child : c.getComponents()) {
      if (child instanceof Container) {
        layoutTree((Container) child);
      }
    }
  }

  /**
   * Lays a page out in a window as tall as the Options dialog and returns its controls' heights.
   */
  private static void laidOutTall(AbstractPaneItem pane) throws Exception {
    PaneSupport.onEdt(
        () -> {
          Container c = pane.getContainer();
          c.setSize(900, 620);
          layoutTree(c);
          return null;
        });
  }

  @Test
  void noControlIsStretchedToTheHeightOfThePage() throws Exception {
    I2PTorrentsPaneItem torrents = torrents();
    laidOutTall(torrents);
    var combo =
        PaneSupport.all(torrents.getContainer(), TorrentNetworkChoice.NetworkCombo.class).get(0);
    assertTrue(combo.getHeight() < 60, "the combo box is " + combo.getHeight() + " px tall");

    I2PRouterPaneItem router = router();
    laidOutTall(router);
    for (javax.swing.JButton b :
        PaneSupport.all(router.getContainer(), javax.swing.JButton.class)) {
      assertTrue(b.getHeight() < 60, b.getText() + " is " + b.getHeight() + " px tall");
    }
    for (WholeNumberField f : numbers(router)) {
      assertTrue(f.getHeight() < 60, "the port field is " + f.getHeight() + " px tall");
    }

    I2PTunnelsPaneItem tunnels = tunnels();
    laidOutTall(tunnels);
    for (WholeNumberField f : numbers(tunnels)) {
      assertTrue(f.getHeight() < 60, "a tunnel field is " + f.getHeight() + " px tall");
    }
  }

  @Test
  void consoleShortcutSitsAboveTheRouterSettingsAndWorksInEitherMode() throws Exception {
    I2PRouterPaneItem pane = router();
    laidOutTall(pane);
    var settings = PaneSupport.all(pane.getContainer(), TitledPaddedPanel.class).getFirst();
    var console =
        PaneSupport.all(pane.getContainer(), javax.swing.JButton.class).stream()
            .filter(button -> button.getText().equals("Open I2P console"))
            .findFirst()
            .orElseThrow();

    assertFalse(SwingUtilities.isDescendingFrom(console, settings));
    assertTrue(settings.getY() > console.getParent().getY() + console.getParent().getHeight());
    assertEquals(console.getParent().getX(), settings.getX());
    assertEquals(pane.getContainer().getWidth(), settings.getWidth());
    assertTrue(console.isEnabled());
    radio(pane, EXTERNAL).setSelected(true);
    assertTrue(console.isEnabled());
  }

  @Test
  void theTwoRouterChoicesSitSideBySideAboveTheirSettings() throws Exception {
    I2PRouterPaneItem pane = router();
    laidOutTall(pane);
    var builtin = radio(pane, "Use FrostWire's built-in I2P router");
    var external = radio(pane, EXTERNAL);
    int rowOf = builtin.getParent().getY() + builtin.getY();
    assertEquals(rowOf, external.getParent().getY() + external.getY(), "one row");
    assertTrue(external.getX() > builtin.getX());
    assertTrue(external.getX() - (builtin.getX() + builtin.getWidth()) < 80, "close together");
    var boxes = routerSections(pane);
    var builtInSection = boxes.get("Built-in I2P Router Settings");
    var externalSection = boxes.get("External Router Settings");
    var note =
        PaneSupport.all(pane.getContainer(), javax.swing.JTextArea.class).stream()
            .filter(area -> area.getText().startsWith("Choosing your own router"))
            .findFirst()
            .orElseThrow();
    assertTrue(note.getY() - (rowOf + builtin.getHeight()) >= 5, "gap below the router choices");
    int settingsY = builtInSection.getY();
    assertTrue(settingsY - (note.getY() + note.getHeight()) >= 21, "room above the settings");

    external.setSelected(true);
    laidOutTall(pane);
    assertEquals(settingsY, externalSection.getY(), "both sections start at the same height");
  }

  private static java.util.Map<String, javax.swing.JComponent> routerSections(
      I2PRouterPaneItem pane) {
    java.util.Map<String, javax.swing.JComponent> boxes = new java.util.HashMap<>();
    for (javax.swing.JPanel p : PaneSupport.all(pane.getContainer(), javax.swing.JPanel.class)) {
      if (p.getBorder() instanceof javax.swing.border.CompoundBorder cb
          && cb.getOutsideBorder() instanceof javax.swing.border.TitledBorder tb) {
        boxes.put(tb.getTitle(), p);
      }
    }
    assertTrue(boxes.containsKey("Built-in I2P Router Settings"), boxes.keySet().toString());
    assertTrue(boxes.containsKey("External Router Settings"), boxes.keySet().toString());
    return boxes;
  }

  @Test
  void aNoteIsNoTallerThanItsText() throws Exception {
    javax.swing.JTextArea note =
        PaneSupport.onEdt(() -> TorrentNetworkChoice.plainNote("A short note."));
    PaneSupport.onEdt(
        () -> {
          note.setSize(400, 10);
          return null;
        });
    assertEquals(note.getPreferredSize().height, note.getMaximumSize().height);
    assertFalse(note.isOpaque());
    assertEquals(
        0, note.getBackground().getAlpha(), "the page shows through, as it does behind labels");
  }
}
