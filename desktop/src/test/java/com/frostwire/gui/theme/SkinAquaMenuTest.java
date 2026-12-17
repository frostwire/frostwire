/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.Painter;
import javax.swing.SwingUtilities;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.plaf.MenuItemUI;
import javax.swing.plaf.nimbus.NimbusLookAndFeel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

class SkinAquaMenuTest {
  private static final String[] ITEMS = {"MenuItem", "CheckBoxMenuItem", "RadioButtonMenuItem"};

  /** FlatLaf menu default prefixes: the Nimbus item kinds plus {@code Menu}. */
  private static final String[] FLAT_ITEMS = {
    "MenuItem", "Menu", "CheckBoxMenuItem", "RadioButtonMenuItem"
  };

  @Test
  @EnabledOnOs(OS.MAC)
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
            // The themed hover pill, not the system (headless: navy) text highlight.
            assertEquals(SkinColors.MENU_ITEM_HOVER_BACKGROUND.getRGB(), highlighted);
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

  @Test
  @EnabledOnOs(OS.MAC)
  void aquaCheckItemsAndSubmenusPaintLikeThemedItemsUnderNimbus() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          var oldLookAndFeel = UIManager.getLookAndFeel();
          try {
            UIManager.setLookAndFeel(new ThemeMediator.SkinNimbusLookAndFeel());
            for (boolean radio : new boolean[] {false, true}) {
              JMenuItem checked = checkItem(radio, true);
              JMenuItem unchecked = checkItem(radio, false);
              assertEquals("com.apple.laf.AquaMenuItemUI", checked.getUI().getClass().getName());
              assertTrue(checked.isBorderPainted(), "Aqua paints green when this is false");
              BufferedImage on = render(checked);
              BufferedImage off = render(unchecked);
              assertEquals(SkinColors.POPUP_MENU_BACKGROUND.getRGB(), pixelNearEnd(on));
              assertTrue(differs(on, off), "the selected item shows its check mark");
              checked.setArmed(true);
              assertEquals(
                  SkinColors.MENU_ITEM_HOVER_BACKGROUND.getRGB(), pixelNearEnd(render(checked)));
            }

            var menu = new JMenu("Advanced");
            menu.setUI((MenuItemUI) SkinMenuUI.createUI(menu));
            menu.setSize(menu.getPreferredSize().width + 60, menu.getPreferredSize().height);
            assertTrue(menu.isBorderPainted(), "Aqua paints green when this is false");
            BufferedImage image = render(menu);
            assertTrue(
                hasTextPixel(image, image.getWidth() / 2),
                "the submenu label is painted in a readable color");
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

  private static JMenuItem checkItem(boolean radio, boolean selected) {
    JMenuItem item;
    if (radio) {
      item = new JRadioButtonMenuItem("Sequential download", selected);
      item.setUI((MenuItemUI) SkinRadioButtonMenuItemUI.createUI(item));
    } else {
      item = new JCheckBoxMenuItem("Sequential download", selected);
      item.setUI((MenuItemUI) SkinCheckBoxMenuItemUI.createUI(item));
    }
    item.setSize(item.getPreferredSize().width + 40, item.getPreferredSize().height);
    return item;
  }

  private static BufferedImage render(JMenuItem item) {
    var image = new BufferedImage(item.getWidth(), item.getHeight(), BufferedImage.TYPE_INT_RGB);
    var graphics = image.createGraphics();
    try {
      item.paint(graphics);
    } finally {
      graphics.dispose();
    }
    return image;
  }

  private static int pixelNearEnd(BufferedImage image) {
    return image.getRGB(image.getWidth() - 12, image.getHeight() / 2);
  }

  private static boolean differs(BufferedImage a, BufferedImage b) {
    for (int y = 0; y < a.getHeight(); y++) {
      for (int x = 0; x < a.getWidth(); x++) {
        if (a.getRGB(x, y) != b.getRGB(x, y)) {
          return true;
        }
      }
    }
    return false;
  }

  /** True if some pixel left of {@code limitX} has text contrast (4.5:1) on the popup white. */
  private static boolean hasTextPixel(BufferedImage image, int limitX) {
    for (int y = 0; y < image.getHeight(); y++) {
      for (int x = 0; x < limitX; x++) {
        int rgb = image.getRGB(x, y);
        if (rgb != Color.GREEN.getRGB()
            && contrast(new Color(rgb), SkinColors.POPUP_MENU_BACKGROUND) >= 4.5) {
          return true;
        }
      }
    }
    return false;
  }

  @Test
  void nimbusHoveredAndDisabledMenuTextIsReadable() {
    UIDefaults defaults = new UIDefaults();
    ThemeMediator.installNimbusMenuDefaults(defaults);
    Color pill = SkinColors.MENU_ITEM_HOVER_BACKGROUND;
    Color popup = SkinColors.POPUP_MENU_BACKGROUND;
    for (String item : ITEMS) {
      assertReadable(defaults.getColor(item + "[MouseOver].textForeground"), pill, 4.5);
      assertReadable(defaults.getColor(item + "[Disabled].textForeground"), popup, 3.0);
      assertReadable(defaults.getColor(item + "[Disabled].textForeground"), pill, 3.0);
      assertReadable(
          defaults.getColor(item + ":MenuItemAccelerator[MouseOver].textForeground"), pill, 3.0);
      assertInstanceOf(
          SkinMenuItemBackgroundPainter.class,
          defaults.get(item + "[MouseOver].backgroundPainter"));
    }
    assertReadable(defaults.getColor("Menu[Enabled+Selected].textForeground"), pill, 4.5);
    for (String item : new String[] {"CheckBoxMenuItem", "RadioButtonMenuItem"}) {
      assertReadable(defaults.getColor(item + "[MouseOver+Selected].textForeground"), pill, 4.5);
      assertReadable(defaults.getColor(item + "[Disabled+Selected].textForeground"), popup, 3.0);
    }
  }

  @Test
  void nimbusHoveredCheckMarksAndArrowsReuseTheirVisibleState() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          var oldLookAndFeel = UIManager.getLookAndFeel();
          try {
            UIManager.setLookAndFeel(new NimbusLookAndFeel());
            UIDefaults defaults = UIManager.getLookAndFeelDefaults();
            ThemeMediator.installNimbusMenuDefaults(defaults);
            for (String item : new String[] {"CheckBoxMenuItem", "RadioButtonMenuItem"}) {
              Object visible = defaults.get(item + "[Enabled+Selected].checkIconPainter");
              assertInstanceOf(Painter.class, visible);
              assertSame(visible, defaults.get(item + "[MouseOver+Selected].checkIconPainter"));
            }
            Object arrow = defaults.get("Menu[Enabled].arrowIconPainter");
            assertInstanceOf(Painter.class, arrow);
            assertSame(arrow, defaults.get("Menu[Enabled+Selected].arrowIconPainter"));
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

  @Test
  void flatLafMenuSelectionAndDisabledTextIsReadableInBothThemes() {
    for (boolean dark : new boolean[] {false, true}) {
      UIDefaults defaults = new UIDefaults();
      ThemeMediator.installFlatMenuDefaults(defaults, dark);
      Color surface =
          dark ? SkinColors.DARK_ELEVATED_SURFACE_COLOR : SkinColors.POPUP_MENU_BACKGROUND;
      for (String item : FLAT_ITEMS) {
        Color selection = defaults.getColor(item + ".selectionBackground");
        assertReadable(defaults.getColor(item + ".selectionForeground"), selection, 4.5);
        assertReadable(defaults.getColor(item + ".disabledForeground"), surface, 3.0);
        assertReadable(defaults.getColor(item + ".disabledForeground"), selection, 3.0);
        assertReadable(defaults.getColor(item + ".acceleratorSelectionForeground"), selection, 4.5);
      }
      assertEquals(6, defaults.getInt("MenuItem.selectionArc"));
      assertEquals(
          dark ? SkinColors.DARK_BORDER_COLOR : SkinColors.POPUP_MENU_BORDER_COLOR,
          defaults.getColor("PopupMenu.borderColor"));
    }
  }

  @Test
  void hoverPillPaintsTheThemeTintAndLeavesTheCallersGraphicsAlone() {
    BufferedImage image = new BufferedImage(120, 24, BufferedImage.TYPE_INT_ARGB);
    Graphics2D graphics = image.createGraphics();
    try {
      graphics.setRenderingHint(
          RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
      graphics.setColor(Color.MAGENTA);
      new SkinMenuItemBackgroundPainter(SkinMenuItemBackgroundPainter.State.MouseOver)
          .paint(graphics, null, 120, 24);
      assertEquals(
          RenderingHints.VALUE_ANTIALIAS_OFF,
          graphics.getRenderingHint(RenderingHints.KEY_ANTIALIASING));
      assertEquals(Color.MAGENTA, graphics.getColor());
    } finally {
      graphics.dispose();
    }
    assertEquals(SkinColors.MENU_ITEM_HOVER_BACKGROUND.getRGB(), image.getRGB(60, 12));
    assertEquals(0, image.getRGB(1, 12), "the pill is inset from the item's edges");
  }

  private static void assertReadable(Color text, Color background, double minimum) {
    double ratio = contrast(text, background);
    assertTrue(
        ratio >= minimum,
        String.format("contrast %.2f of %s on %s is below %.1f", ratio, text, background, minimum));
  }

  private static double contrast(Color a, Color b) {
    double la = luminance(a);
    double lb = luminance(b);
    return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
  }

  private static double luminance(Color c) {
    return 0.2126 * channel(c.getRed())
        + 0.7152 * channel(c.getGreen())
        + 0.0722 * channel(c.getBlue());
  }

  private static double channel(int value) {
    double v = value / 255.0;
    return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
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
