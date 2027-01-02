/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;
import javax.swing.border.CompoundBorder;
import javax.swing.border.MatteBorder;
import javax.swing.plaf.basic.BasicLabelUI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The status bar's indicators keep their width when a reading gets shorter, so the indicators to
 * their right stay put, and its dividers follow the theme.
 */
class StatusLineIndicatorTest {

  @Test
  void sizingVpnDropProtectionDoesNotMeasureItsLabels() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          VPNDropProtectionCheckbox indicator = new VPNDropProtectionCheckbox();
          for (Component child : indicator.getComponents()) {
            if (child instanceof JLabel label) {
              label.setUI(
                  new BasicLabelUI() {
                    @Override
                    public Dimension getMinimumSize(JComponent component) {
                      throw new AssertionError("Status bar measured a VPN label");
                    }
                  });
            }
          }
          assertEquals(indicator.getPreferredSize(), indicator.getMinimumSize());
        });
  }

  /**
   * A fresh VM keeps earlier theme tests from hiding FlatLaf initialization (Icebase 2dd33d40872d).
   */
  @Test
  void checkingTheDefaultThemeDoesNotInitializeFlatLaf(@TempDir Path dir) throws Exception {
    Path output = dir.resolve("startup.txt");
    Process probe =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Djava.awt.headless=true",
                "-Dswing.defaultlaf=javax.swing.plaf.metal.MetalLookAndFeel",
                "-Xlog:class+init=info:stdout",
                "-cp",
                System.getProperty("java.class.path"),
                ThemeProbe.class.getName())
            .redirectErrorStream(true)
            .redirectOutput(output.toFile())
            .start();
    try {
      assertTrue(probe.waitFor(30, TimeUnit.SECONDS));
      assertEquals(0, probe.exitValue());
      String log = Files.readString(output);
      assertTrue(log.contains("Initializing 'com/limegroup/gnutella/gui/StatusLine'"));
      assertFalse(log.contains("Initializing 'com/formdev/flatlaf/FlatLaf'"));
    } finally {
      probe.destroyForcibly();
    }
  }

  public static final class ThemeProbe {
    public static void main(String[] args) throws Exception {
      SwingUtilities.invokeAndWait(() -> assertFalse(StatusLine.darkUi()));
    }
  }

  private static StatusLine.SteadyLabel label() {
    StatusLine.SteadyLabel label = new StatusLine.SteadyLabel(null);
    label.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12)); // equal-width characters
    return label;
  }

  @Test
  void aShorterReadingKeepsTheWidth() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          StatusLine.SteadyLabel label = label();
          label.setText("12 @ 1.4 MB/s");
          int wide = label.getPreferredSize().width;
          label.setText("0 @ 0 B/s");
          assertEquals(wide, label.getPreferredSize().width);
          assertEquals(label.getPreferredSize(), label.getMaximumSize());
        });
  }

  @Test
  void aLongerReadingWidensTheLabel() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          StatusLine.SteadyLabel label = label();
          label.setText("0 @ 0 B/s");
          int narrow = label.getPreferredSize().width;
          label.setText("123 @ 1,234.5 MB/s");
          assertTrue(label.getPreferredSize().width > narrow);
        });
  }

  /** The bandwidth labels change every second: a shorter reading must not lay the bar out again. */
  @Test
  void aShorterReadingDoesNotRequestLayout() throws Exception {
    int requests =
        CountingRepaintManager.layoutRequestsDuring(
            () -> {
              JPanel parent = new JPanel();
              StatusLine.SteadyLabel label = label();
              label.setMinimumSize(new Dimension(110, 20)); // as the status bar sets it
              parent.add(label);
              label.setText("12 @ 1.4 MB/s");
              label.getPreferredSize(); // the layout reads it
              CountingRepaintManager.reset();
              label.setText("0 @ 0 B/s");
              label.setText("3 @ 9 KB/s");
            });
    assertEquals(0, requests);
  }

  /** An explicit maximum (the connection meter sets one) is kept. */
  @Test
  void anExplicitMaximumIsKept() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          StatusLine.SteadyLabel label = label();
          label.setMaximumSize(new Dimension(90, 30));
          label.setText("Turbo-Charged");
          assertEquals(new Dimension(90, 30), label.getMaximumSize());
        });
  }

  @Test
  void theLightThemesKeepTheirDivider() {
    assertEquals(new Color(128, 149, 166, 104), StatusLine.dividerColor(false));
  }

  /** The light themes' slate divider disappears into the dark theme's background. */
  @Test
  void theDarkThemeDividerIsALightTranslucentLine() {
    Color dark = StatusLine.dividerColor(true);
    assertNotEquals(StatusLine.dividerColor(false), dark);
    assertTrue(dark.getRed() > 200 && dark.getGreen() > 200 && dark.getBlue() > 200, "" + dark);
    assertTrue(dark.getAlpha() > 0 && dark.getAlpha() < 128, "" + dark);
  }

  /** The bar's top line is drawn in the theme's divider color, one shared border per theme. */
  @Test
  void theTopLineFollowsTheTheme() {
    for (boolean dark : new boolean[] {false, true}) {
      Border border = StatusLine.statusPanelBorder(dark);
      assertSame(border, StatusLine.statusPanelBorder(dark));
      MatteBorder line = (MatteBorder) ((CompoundBorder) border).getOutsideBorder();
      assertEquals(StatusLine.dividerColor(dark), line.getMatteColor());
      assertEquals(new Insets(1, 0, 0, 0), line.getBorderInsets());
    }
  }

  /**
   * A theme switch recolors the top line and the dividers already on the bar, and leaves struts,
   * indicators and the bar's children as they are.
   */
  @Test
  void aThemeSwitchRecolorsTheTopLineAndDividersOnly() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          JPanel bar = new JPanel();
          bar.setBorder(StatusLine.statusPanelBorder(false));
          Component divider = StatusLine.createSeparator(false);
          Component strut = Box.createHorizontalStrut(4);
          JLabel indicator = new JLabel("0 @ 0 B/s");
          Border indicatorBorder = BorderFactory.createEmptyBorder(1, 1, 1, 1);
          indicator.setBorder(indicatorBorder);
          bar.add(divider);
          bar.add(strut);
          bar.add(indicator);

          StatusLine.retint(bar, true);
          assertSame(StatusLine.statusPanelBorder(true), bar.getBorder());
          assertSame(StatusLine.dividerLine(true), ((JComponent) divider).getBorder());
          assertNull(((JComponent) strut).getBorder());
          assertSame(indicatorBorder, indicator.getBorder());
          assertEquals(3, bar.getComponentCount());

          StatusLine.retint(bar, false);
          assertSame(StatusLine.statusPanelBorder(false), bar.getBorder());
          assertSame(StatusLine.dividerLine(false), ((JComponent) divider).getBorder());
        });
  }

  /** The glyphs are drawn once and shared, so a theme switch never draws them again. */
  @Test
  void theGlyphsAreDrawnOnce() {
    assertSame(StatusGlyph.rasterize(), StatusGlyph.rasterize());
  }

  @Test
  void theGlyphsAreNeverDrawnOnTheEdt() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> assertThrows(IllegalStateException.class, StatusGlyph::rasterize));
  }
}
