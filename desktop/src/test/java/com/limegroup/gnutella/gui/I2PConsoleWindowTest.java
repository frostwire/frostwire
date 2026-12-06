/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.i2p.I2pEventLog;
import javax.swing.JTextArea;
import org.junit.jupiter.api.Test;

class I2PConsoleWindowTest {
  private static I2pEventLog.Entry entry(long id, String text) {
    return new I2pEventLog.Entry(
        id, 1_000L * id, I2pEventLog.Source.ENGINE, I2pEventLog.Level.INFO, text);
  }

  @Test
  void theNewestLineIsOnTopAndTheCaretStaysThereSoNothingNeedsScrolling() {
    JTextArea area = new JTextArea();
    for (int i = 1; i <= 3; i++) {
      I2PConsoleWindow.prepend(area, entry(i, "line " + i), 10_000);
    }
    String[] lines = area.getText().split("\n");
    assertTrue(lines[0].endsWith("line 3"), area.getText());
    assertTrue(lines[2].endsWith("line 1"), area.getText());
    assertEquals(0, area.getCaretPosition());
  }

  @Test
  void theOldestLinesAtTheBottomAreTheOnesDropped() {
    JTextArea area = new JTextArea();
    for (int i = 1; i <= 50; i++) {
      I2PConsoleWindow.prepend(area, entry(i, "line " + i), 400);
    }
    assertTrue(area.getText().length() <= 400);
    assertTrue(area.getText().split("\n")[0].endsWith("line 50"));
    assertTrue(!area.getText().contains("line 1\n"), "the oldest are gone");
  }
}
