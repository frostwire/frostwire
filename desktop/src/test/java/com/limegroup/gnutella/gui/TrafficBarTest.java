/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TrafficBarTest {
  @Test
  void ratesAndTotalsAreShownInHumanUnitsAndAMessageReplacesThem() throws Exception {
    TrafficBar bar = new TrafficBar("rates", "totals");
    bar.update(2048, 1024, 3L * 1024 * 1024, 1024, new double[] {1, 2}, new double[] {2, 1});
    assertEquals(GUIUtils.getBytesInHuman(2048) + "/s", bar.receivedText());
    assertTrue(bar.totalsText().contains(GUIUtils.getBytesInHuman(3L * 1024 * 1024)));
    assertTrue(bar.totalsText().contains(I18n.tr("Total")));

    bar.showMessage("The router is off");
    assertEquals("The router is off", bar.receivedText());
    assertEquals(" ", bar.totalsText(), "no totals without a router");
  }
}
