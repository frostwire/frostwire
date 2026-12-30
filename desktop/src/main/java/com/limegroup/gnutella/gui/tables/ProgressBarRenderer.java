/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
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

package com.limegroup.gnutella.gui.tables;

import java.awt.*;
import javax.swing.*;
import javax.swing.table.TableCellRenderer;

/**
 * This class handles rendering a `JProgressBar` for improved performance in tables.
 *
 * @author gubatron
 * @author aldenml
 */
class ProgressBarRenderer extends JProgressBar implements TableCellRenderer {
  private static final Color BLUE = new Color(0x147DB6);
  private static final Color CYAN = new Color(0x62D6FB);
  private static final Color LIGHT_TRACK = new Color(255, 255, 255, 48);
  private static final Color DARK_TRACK = new Color(23, 61, 87, 36);

  private static final String[] PERCENTAGES = new String[101];

  static {
    for (int i = 0; i < PERCENTAGES.length; i++) PERCENTAGES[i] = i + " %";
  }

  ProgressBarRenderer() {
    setStringPainted(true);
    setBorderPainted(false);
    setOpaque(true);
  }

  @Override
  public Component getTableCellRendererComponent(
      JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
    // progress value & text -------------------------------------------------
    int pct = value == null ? 0 : (Integer) value;
    setValue(Math.min(100, pct));
    setString(pct < 0 ? "--" : pct <= 100 ? PERCENTAGES[pct] : pct + " %");

    // font sync -------------------------------------------------------------
    setFont(table.getFont());
    if (getComponentOrientation() != table.getComponentOrientation()) {
      setComponentOrientation(table.getComponentOrientation());
    }

    // background / foreground colours ---------------------------------------
    Color rowBg;
    if (isSelected) {
      rowBg = table.getSelectionBackground(); // full-row highlight
    } else {
      Color alt = UIManager.getColor("Table.alternateRowColor");
      if (alt == null) alt = table.getBackground();
      rowBg = (row & 1) == 0 ? table.getBackground() : alt;
    }

    setForeground(isSelected ? table.getSelectionForeground() : table.getForeground());
    setBackground(rowBg);

    return this;
  }

  /** Keep percentages aligned and readable regardless of where the fill ends. */
  @Override
  protected void paintComponent(Graphics g) {
    int w = getWidth();
    int h = getHeight();
    g.setColor(getBackground());
    g.fillRect(0, 0, w, h);
    FontMetrics fm = g.getFontMetrics(getFont());
    String label = getString();
    int textWidth = fm.stringWidth(label);
    int labelWidth = Math.max(textWidth, fm.stringWidth("100 %"));
    int trackWidth = w - labelWidth - 24;
    int textX = (w - textWidth) / 2;
    if (trackWidth >= 24) {
      boolean ltr = getComponentOrientation().isLeftToRight();
      textX = ltr ? w - textWidth - 8 : 8 + labelWidth - textWidth;
      int x = ltr ? 8 : w - trackWidth - 8;
      int height = Math.min(6, h);
      int y = (h - height) / 2;
      int fill = Math.round(trackWidth * (getValue() / 100f));
      Color background = getBackground();
      boolean dark =
          0.2126 * background.getRed()
                  + 0.7152 * background.getGreen()
                  + 0.0722 * background.getBlue()
              < 128;
      Graphics2D bar = (Graphics2D) g.create();
      try {
        bar.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        // Finished/seeding rows need only the foreground. Queued rows need only the track.
        if (fill < trackWidth) {
          bar.setColor(dark ? LIGHT_TRACK : DARK_TRACK);
          bar.fillRoundRect(x, y, trackWidth, height, height, height);
        }
        if (fill > 0) {
          bar.setColor(dark ? CYAN : BLUE);
          bar.fillRoundRect(ltr ? x : x + trackWidth - fill, y, fill, height, height, height);
        }
      } finally {
        bar.dispose();
      }
    }
    g.setColor(getForeground());
    g.setFont(getFont());
    g.drawString(label, textX, (h - fm.getHeight()) / 2 + fm.getAscent());
  }

  /**
   * Overridden for performance reasons. See the <a href="#override">Implementation Note</a> for
   * more information.
   */
  public boolean isOpaque() {
    Color back = getBackground();
    Component p = getParent();
    if (p != null) {
      p = p.getParent();
    }
    JComponent jp = (JComponent) p;
    // p should now be the JTable.
    boolean colorMatch =
        (back != null) && (p != null) && back.equals(p.getBackground()) && jp.isOpaque();
    return !colorMatch && super.isOpaque();
  }

  /**
   * Overridden for performance reasons. See the <a href="#override">Implementation Note</a> for
   * more information.
   */
  public void validate() {}

  /**
   * Overridden for performance reasons. See the <a href="#override">Implementation Note</a> for
   * more information.
   */
  public void revalidate() {}

  /**
   * Overridden for performance reasons. See the <a href="#override">Implementation Note</a> for
   * more information.
   */
  public void repaint(long tm, int x, int y, int width, int height) {}

  /**
   * Overridden for performance reasons. See the <a href="#override">Implementation Note</a> for
   * more information.
   */
  public void repaint(Rectangle r) {}

  /**
   * Overridden for performance reasons. See the <a href="#override">Implementation Note</a> for
   * more information.
   */
  protected void firePropertyChange(String propertyName, Object oldValue, Object newValue) {
    // Strings get interned...
    if (propertyName.equals("text")) {
      super.firePropertyChange(propertyName, oldValue, newValue);
    }
  }
}
