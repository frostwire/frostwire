/*
 * Created by Angel Leon (@gubatron)
 * Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 * Licensed under GPL v3. See LICENSE.txt.
 */
package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import javax.swing.*;
import org.junit.jupiter.api.Test;

class DonationButtonsTest {
  @Test
  void compactHeartHasAnAccessibleNameAndFillsOnHover() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          DonationButtons panel = new DonationButtons();
          JButton button = (JButton) panel.getComponent(0);
          assertTrue(panel.getPreferredSize().width <= 30);
          assertTrue(button.getText() == null || button.getText().isEmpty());
          assertEquals(I18n.tr("Donate"), button.getAccessibleContext().getAccessibleName());
          assertFalse(button.getToolTipText().isBlank());
          assertTrue(button.isFocusable());
          assertEquals(1, button.getActionListeners().length);
          Icon icon = button.getIcon();
          BufferedImage image = new BufferedImage(18, 18, BufferedImage.TYPE_INT_ARGB);
          var graphics = image.createGraphics();
          try {
            icon.paintIcon(button, graphics, 0, 0);
            assertEquals(0, image.getRGB(9, 9));
            assertNotEquals(0, image.getRGB(2, 6));
            button.getModel().setRollover(true);
            icon.paintIcon(button, graphics, 0, 0);
            assertNotEquals(0, image.getRGB(9, 9));
          } finally {
            graphics.dispose();
          }
        });
  }
}
