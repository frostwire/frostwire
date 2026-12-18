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

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import javax.swing.JLabel;
import org.junit.jupiter.api.Test;

/** The donation heart: outlined on the status bar, filled with a white edge on colored bars. */
class HeartIconTest {
  private static BufferedImage paint(HeartIcon icon) {
    BufferedImage image =
        new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
    Graphics2D graphics = image.createGraphics();
    try {
      icon.paintIcon(new JLabel(), graphics, 0, 0);
    } finally {
      graphics.dispose();
    }
    return image;
  }

  @Test
  void bothKindsHaveTheRequestedSize() {
    assertEquals(14, HeartIcon.filled(14).getIconWidth());
    assertEquals(14, HeartIcon.filled(14).getIconHeight());
    assertEquals(18, HeartIcon.outline(18).getIconWidth());
  }

  @Test
  void theFilledHeartIsPinkInsideOnAnyComponent() {
    BufferedImage image = paint(HeartIcon.filled(24));
    assertEquals(HeartIcon.DARK_THEME_COLOR.getRGB(), image.getRGB(12, 12), "filled in the middle");
    assertEquals(0, image.getRGB(1, 22), "transparent outside the heart");
  }

  @Test
  void theOutlineStaysEmptyInsideOutsideAButton() {
    BufferedImage image = paint(HeartIcon.outline(24));
    assertEquals(0, image.getRGB(12, 12), "only the outline is drawn");
    assertNotEquals(0, image.getRGB(12, 6), "the outline passes through the top notch");
    assertNotEquals(Color.WHITE.getRGB(), image.getRGB(12, 6));
  }
}
