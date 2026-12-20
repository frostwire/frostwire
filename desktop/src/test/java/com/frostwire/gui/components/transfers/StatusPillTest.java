/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.transfers.TransferState;
import com.frostwire.transfers.speed.SpeedEvent;
import com.frostwire.transfers.speed.TransferStatusCategory;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StatusPillTest {

  @Test
  void everyCategoryHasItsOwnColor() {
    Set<Integer> colors = new HashSet<>();
    for (TransferStatusCategory c : TransferStatusCategory.values()) {
      colors.add(StatusPill.background(c).getRGB());
    }
    assertEquals(TransferStatusCategory.values().length, colors.size());
  }

  @Test
  void colorsReadAsTheirMeaning() {
    Color seeding = StatusPill.background(TransferStatusCategory.SEEDING);
    assertTrue(seeding.getGreen() > seeding.getRed() && seeding.getGreen() > seeding.getBlue());
    Color downloading = StatusPill.background(TransferStatusCategory.DOWNLOADING);
    assertTrue(downloading.getBlue() > downloading.getRed());
    Color error = StatusPill.background(TransferStatusCategory.ERROR);
    assertTrue(error.getRed() > error.getGreen() && error.getRed() > error.getBlue());
    Color paused = StatusPill.background(TransferStatusCategory.PAUSED);
    assertEquals(paused.getRed(), paused.getBlue());
    Color i2p = StatusPill.background(TransferStatusCategory.WAITING_FOR_I2P);
    assertTrue(i2p.getRed() > i2p.getGreen() && i2p.getBlue() > i2p.getGreen());
    Color pending = StatusPill.background(TransferStatusCategory.PENDING);
    assertTrue(pending.getRed() > pending.getBlue() && pending.getGreen() > pending.getBlue());
  }

  @Test
  void textContrastsWithTheBadge() {
    for (TransferStatusCategory c : TransferStatusCategory.values()) {
      boolean darkBadge = SpeedGraphGeometry.isDark(StatusPill.background(c));
      boolean darkText = SpeedGraphGeometry.isDark(StatusPill.foreground(c));
      assertNotEquals(darkBadge, darkText, c.name());
    }
  }

  @Test
  void everyStateHasBadgeText() {
    for (TransferState s : TransferState.values()) {
      String text = StatusPill.text(s);
      assertFalse(text == null || text.isEmpty(), s.name());
    }
    assertEquals("Seeding", StatusPill.text(TransferState.SEEDING));
    assertEquals("Waiting for I2P", StatusPill.text(TransferState.WAITING_FOR_I2P));
  }

  @Test
  void theDotIsAShapeNotAGlyphFromAFallbackFont() {
    // Icebase aa4a9e3d8a4d, bf4b8976bf43, 9d595760e766 (#1695): measuring "\u25CF" made Windows
    // load a fallback font file on the EDT, since its UI fonts have no such character.
    StatusPill pill = new StatusPill();
    for (TransferState s : TransferState.values()) {
      pill.setState(s);
      assertEquals(StatusPill.text(s), pill.drawnText(), s.name());
      assertFalse(pill.drawnText().contains("\u25CF"), s.name());
    }
    pill.setState(TransferState.SEEDING);
    int textOnly = pill.getFontMetrics(pill.getFont()).stringWidth("Seeding");
    assertTrue(pill.getPreferredSize().width > textOnly + 2 * 8, "room for the dot");
  }

  @Test
  void setStateUpdatesTextAndPaints() {
    StatusPill pill = new StatusPill();
    assertEquals(0, pill.getPreferredSize().width);
    pill.setState(TransferState.SEEDING);
    assertEquals(TransferState.SEEDING, pill.state());
    assertEquals("Seeding", pill.text());
    assertEquals("Seeding", pill.getToolTipText());
    assertTrue(pill.getPreferredSize().width > 20);
    pill.setSize(pill.getPreferredSize());
    BufferedImage img =
        new BufferedImage(pill.getWidth(), pill.getHeight(), BufferedImage.TYPE_INT_ARGB);
    pill.paint(img.getGraphics());
    int center = img.getRGB(3 + pill.getHeight() / 2, pill.getHeight() / 2);
    assertTrue((center >>> 24) > 0, "the badge is painted");
    pill.setState(null);
    assertEquals("", pill.text());
    assertNull(pill.getToolTipText());
  }

  @Test
  void markersUseTheColorOfTheStateTheyLeadTo() {
    assertEquals(
        StatusPill.background(TransferStatusCategory.SEEDING),
        SpeedGraph.markerColor(SpeedEvent.FINISHED));
    assertEquals(
        StatusPill.background(TransferStatusCategory.ERROR),
        SpeedGraph.markerColor(SpeedEvent.ERROR));
    for (SpeedEvent e : SpeedEvent.values()) {
      assertFalse(SpeedGraph.markerText(e).isEmpty());
    }
    assertEquals("Paused", SpeedGraph.markerText(SpeedEvent.PAUSED));
  }
}
