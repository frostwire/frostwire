/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.awt.Color;
import java.awt.image.BufferedImage;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.MenuItemUI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

@EnabledOnOs(OS.MAC)
class SkinAquaMenuTest {
  @Test
  void aquaMenuItemHasANeutralBackgroundAndAVisibleHighlightUnderNimbus() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          var oldLookAndFeel = UIManager.getLookAndFeel();
          try {
            UIManager.setLookAndFeel(new ThemeMediator.SkinNimbusLookAndFeel());
            var item = new JMenuItem("Copy Public Key");
            item.setUI((MenuItemUI) SkinMenuItemUI.createUI(item));
            item.setSize(item.getPreferredSize());
            assertEquals("com.apple.laf.AquaMenuItemUI", item.getUI().getClass().getName());

            int normal = backgroundPixel(item);
            assertNotEquals(Color.GREEN.getRGB(), normal);
            assertEquals(item.getBackground().getRGB(), normal);
            item.setArmed(true);
            int highlighted = backgroundPixel(item);
            assertNotEquals(Color.BLACK.getRGB(), highlighted);
            assertNotEquals(normal, highlighted);
          } catch (javax.swing.UnsupportedLookAndFeelException e) {
            throw new AssertionError(e);
          } finally {
            try {
              UIManager.setLookAndFeel(oldLookAndFeel);
            } catch (javax.swing.UnsupportedLookAndFeelException e) {
              throw new AssertionError(e);
            }
          }
        });
  }

  private static int backgroundPixel(JMenuItem item) {
    var image = new BufferedImage(item.getWidth(), item.getHeight(), BufferedImage.TYPE_INT_RGB);
    var graphics = image.createGraphics();
    try {
      item.paint(graphics);
    } finally {
      graphics.dispose();
    }
    return image.getRGB(item.getWidth() - 12, item.getHeight() / 2);
  }
}
