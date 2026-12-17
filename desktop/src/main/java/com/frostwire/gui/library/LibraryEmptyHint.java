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

package com.frostwire.gui.library;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Rectangle;
import javax.swing.JTable;

/**
 * The one line of muted text the Library's files table paints in its empty viewport once a folder
 * has been listed and holds no files for the current view.
 *
 * <p>It only says so when it knows: while a folder is being listed, and after the table is cleared
 * for any other reason (a search, for one, which reports no end), nothing is painted. It reads no
 * disk, starts no timer and adds no component, so the table keeps its drop target, header sorting
 * and keyboard focus. The text is also the table's accessible description while it shows. EDT only.
 */
final class LibraryEmptyHint {
  /** Space kept between the text and the viewport's left and top edges. */
  static final int PADDING = 12;

  /** Muted text on light backgrounds; keeps readable contrast on the light themes. */
  static final Color LIGHT_MUTED_FOREGROUND = new Color(0x52677A);

  /** Muted text on dark backgrounds; keeps readable contrast on the dark theme. */
  static final Color DARK_MUTED_FOREGROUND = new Color(0xA9BDCE);

  private final String message;

  /** True once a folder listing finished for the view the table shows now. */
  private boolean listed;

  /** True while the message is the table's accessible description. */
  private boolean described;

  /**
   * @param message the translated text to show, e.g. "The folder you selected is empty."
   */
  LibraryEmptyHint(String message) {
    this.message = message;
  }

  /** The text this hint paints. */
  String message() {
    return message;
  }

  /**
   * Records whether the folder listing for the current view has finished. Pass false when the table
   * is cleared or a listing starts, true when the listing's last rows are in.
   */
  void setListed(boolean listed) {
    this.listed = listed;
  }

  /** True when the hint should show for a table with {@code rowCount} rows. */
  boolean isShowing(int rowCount) {
    return listed && rowCount == 0;
  }

  /**
   * Makes the table's accessible description match the hint, touching it only when that changes, so
   * a screen reader hears the same guidance the viewport shows.
   */
  void syncAccessibility(JTable table) {
    boolean show = isShowing(table.getRowCount());
    if (show == described) {
      return;
    }
    described = show;
    table.getAccessibleContext().setAccessibleDescription(show ? message : null);
  }

  /**
   * Paints the hint over an empty table, centered across the visible width a third of the way down.
   * Returns at once when the table has rows or the hint should not show, so painting a full table
   * costs one comparison.
   */
  void paint(JTable table, Graphics g) {
    if (!isShowing(table.getRowCount())) {
      return;
    }
    Rectangle visible = table.getVisibleRect();
    if (visible.width <= 0 || visible.height <= 0) {
      return;
    }
    Font oldFont = g.getFont();
    Color oldColor = g.getColor();
    try {
      g.setFont(table.getFont());
      g.setColor(mutedForeground(table.getBackground()));
      FontMetrics fm = g.getFontMetrics();
      int x = visible.x + Math.max(PADDING, (visible.width - fm.stringWidth(message)) / 2);
      int y = visible.y + Math.max(PADDING + fm.getAscent(), visible.height / 3);
      g.drawString(message, x, y);
    } finally {
      g.setFont(oldFont);
      g.setColor(oldColor);
    }
  }

  /**
   * The theme's muted text color for a table painted on {@code background}: the dark palette's on a
   * dark background, the light one's otherwise.
   */
  static Color mutedForeground(Color background) {
    return isDark(background) ? DARK_MUTED_FOREGROUND : LIGHT_MUTED_FOREGROUND;
  }

  /** True when {@code c}'s perceived brightness is below the middle (null counts as light). */
  static boolean isDark(Color c) {
    if (c == null) {
      return false;
    }
    int luma = (299 * c.getRed() + 587 * c.getGreen() + 114 * c.getBlue()) / 1000;
    return luma < 128;
  }
}
