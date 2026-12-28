/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.options.panes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.limegroup.gnutella.settings.IpfsSettings;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JCheckBox;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.limewire.setting.Setting;

/** Options &gt; IPFS. */
class IpfsPaneItemTest {
  private static final Setting[] TOUCHED = {
    IpfsSettings.USE_GATEWAY,
    IpfsSettings.GATEWAY_ADDRESS,
    IpfsSettings.ONLY_LOCAL_GATEWAY,
    IpfsSettings.ADD_TO_NODE,
    IpfsSettings.NODE_ADDRESS
  };
  private static final int USE_GATEWAY = 0;
  private static final int ONLY_LOCAL = 1;
  private static final int ADD_TO_NODE = 2;

  private final Runnable saved = IpfsPaneItem.gatewayChanged;
  private final AtomicInteger gatewayChanges = new AtomicInteger();

  @BeforeEach
  void defaults() {
    IpfsPaneItem.gatewayChanged = gatewayChanges::incrementAndGet;
    revert();
  }

  @AfterEach
  void restore() {
    IpfsPaneItem.gatewayChanged = saved;
    revert();
  }

  private static void revert() {
    for (Setting setting : TOUCHED) {
      setting.revertToDefault();
    }
  }

  private static IpfsPaneItem open() throws Exception {
    IpfsPaneItem pane = PaneSupport.onEdt(IpfsPaneItem::new);
    pane.initOptions();
    return pane;
  }

  private static JCheckBox box(IpfsPaneItem pane, int index) {
    return PaneSupport.all(pane.getContainer(), JCheckBox.class).get(index);
  }

  private static JTextField gateway(IpfsPaneItem pane) {
    return PaneSupport.all(pane.getContainer(), JTextField.class).get(0);
  }

  private static JTextField node(IpfsPaneItem pane) {
    return PaneSupport.all(pane.getContainer(), JTextField.class).get(1);
  }

  @Test
  void everythingIsOffAtFirstAndTheUsualAddressesAreThere() throws Exception {
    IpfsPaneItem pane = open();
    for (JCheckBox box : PaneSupport.all(pane.getContainer(), JCheckBox.class)) {
      assertFalse(box.isSelected(), box.getText());
    }
    assertEquals("http://127.0.0.1:8080", gateway(pane).getText());
    assertEquals("http://127.0.0.1:5001", node(pane).getText());
    assertFalse(gateway(pane).isEnabled());
    assertFalse(box(pane, ONLY_LOCAL).isEnabled());
    assertFalse(node(pane).isEnabled());
    assertFalse(pane.isDirty());
  }

  @Test
  void thePageSaysThatWhatIsAddedIsPublic() throws Exception {
    assertTrue(
        PaneSupport.all(open().getContainer(), JTextArea.class).stream()
            .anyMatch(note -> note.getText().contains("becomes public: anyone can find it")));
  }

  @Test
  void eachPartOpensItsOwnFields() throws Exception {
    IpfsPaneItem pane = open();
    box(pane, USE_GATEWAY).setSelected(true);
    assertTrue(gateway(pane).isEnabled());
    assertTrue(box(pane, ONLY_LOCAL).isEnabled());
    assertFalse(node(pane).isEnabled());
    box(pane, ADD_TO_NODE).setSelected(true);
    assertTrue(node(pane).isEnabled());
  }

  @Test
  void whatIsAppliedIsSavedAndShownAgain() throws Exception {
    IpfsPaneItem pane = open();
    box(pane, USE_GATEWAY).setSelected(true);
    box(pane, ONLY_LOCAL).setSelected(true);
    box(pane, ADD_TO_NODE).setSelected(true);
    gateway(pane).setText(" localhost:9090/ ");
    node(pane).setText("https://nas.lan:5001");
    assertTrue(pane.isDirty());

    assertFalse(pane.applyOptions(), "no restart needed");

    assertFalse(pane.isDirty());
    assertEquals(1, gatewayChanges.get());
    IpfsPaneItem again = open();
    for (JCheckBox box : PaneSupport.all(again.getContainer(), JCheckBox.class)) {
      assertTrue(box.isSelected(), box.getText());
    }
    assertEquals("http://127.0.0.1:9090", gateway(again).getText());
    assertEquals("https://nas.lan:5001", node(again).getText());
    assertFalse(again.isDirty());
  }

  @Test
  void theTransfersHearOnlyAboutTheGateway() throws Exception {
    IpfsPaneItem pane = open();
    box(pane, ADD_TO_NODE).setSelected(true);
    assertTrue(pane.isDirty());
    pane.applyOptions();
    pane.applyOptions();
    assertEquals(0, gatewayChanges.get());
    node(pane).setText("http://127.0.0.1:5002");
    assertTrue(pane.isDirty());
  }

  @Test
  void anotherKindOfAddressIsRefusedAndNothingIsSaved() throws Exception {
    for (String bad : new String[] {"", "file:///tmp", "ftp://127.0.0.1", "http://u:p@host"}) {
      IpfsPaneItem pane = open();
      box(pane, ADD_TO_NODE).setSelected(true);
      try (PaneSupport.Errors errors = new PaneSupport.Errors()) {
        gateway(pane).setText(bad);
        assertFalse(pane.applyOptions());
        gateway(pane).setText("http://127.0.0.1:8080");
        node(pane).setText(bad);
        assertFalse(pane.applyOptions());
        assertEquals(
            List.of(
                "The IPFS address must look like http://127.0.0.1:8080",
                "The IPFS address must look like http://127.0.0.1:5001"),
            errors.shown);
      }
      assertFalse(IpfsSettings.ADD_TO_NODE.getValue());
    }
  }
}
