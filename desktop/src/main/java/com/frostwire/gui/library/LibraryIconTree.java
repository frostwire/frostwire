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

package com.frostwire.gui.library;

import com.formdev.flatlaf.FlatLaf;
import com.frostwire.gui.theme.SkinTreeUI;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.*;
import javax.swing.plaf.TreeUI;
import javax.swing.plaf.basic.BasicTreeUI;
import javax.swing.tree.TreeModel;

/**
 * The Library's folder tree, styled as a navigation sidebar: one background, the theme's navigation
 * selection colors, a full-width highlight under the pointer and an accent bar on the selected
 * entry.
 *
 * <p>The tree is flat (every entry is a child of the hidden root) and its rows have a fixed height,
 * so a row's strip is found by arithmetic: hovering allocates nothing and repaints only the two
 * strips that change.
 *
 * @author gubatron
 * @author aldenml
 */
class LibraryIconTree extends JTree {
  /** Width of the bar painted at the left edge of the selected entry. */
  static final int ACCENT_BAR_WIDTH = 3;

  /** Pixels added to the font height for an entry's row. */
  static final int ROW_PADDING = 14;

  static final Color LIGHT_SIDEBAR_BACKGROUND = Color.WHITE;
  static final Color DARK_SIDEBAR_BACKGROUND = new Color(0x232D37);
  private static final Color LIGHT_ACCENT = new Color(0x147DB6);
  private static final Color DARK_ACCENT = new Color(0x77DFFF);
  private static final Color LIGHT_HOVER = new Color(0x14, 0x7D, 0xB6, 0x1C);
  private static final Color DARK_HOVER = new Color(0x77, 0xDF, 0xFF, 0x1A);

  /** The same navigation colors as the Options tree, so both sidebars look alike. */
  static final String LIGHT_FLATLAF_STYLE =
      "selectionBackground: #C7DFEE; selectionInactiveBackground: #DCEAF4;"
          + " selectionForeground: #184061";

  static final String DARK_FLATLAF_STYLE =
      "selectionBackground: #23516B; selectionInactiveBackground: #214359;"
          + " selectionForeground: #FFFFFF";

  static final String FLATLAF_STYLE = "FlatLaf.style";

  /** Reused for the insets, so painting and hovering don't allocate. */
  private final Insets insets = new Insets(0, 0, 0, 0);

  private int hoverRow = -1;

  // The fields below are first set by the updateUI() that JTree's constructor runs, before this
  // class's field initializers: they have none, so those values stay.

  /** True once {@link #applySidebarStyle} styled the tree; updateUI() then restyles it. */
  private boolean sidebar;

  /** The user's table row height given to {@link #fitRowHeight}, 0 until then. */
  private int configuredRowHeight;

  /** Colors of the hover highlight and the accent bar, picked per look and feel in updateUI(). */
  private Color hoverColor;

  private Color accentColor;

  LibraryIconTree(TreeModel dataModel) {
    super(dataModel);
    setOpaque(false);
    MouseAdapter hoverTracker =
        new MouseAdapter() {
          @Override
          public void mouseMoved(MouseEvent e) {
            setHoverRow(rowAtY(e.getY()));
          }

          @Override
          public void mouseExited(MouseEvent e) {
            setHoverRow(-1);
          }
        };
    addMouseListener(hoverTracker);
    addMouseMotionListener(hoverTracker);
    // The look and feel repaints only the selected entry's label; the accent bar and the hover
    // highlight span the whole row.
    addTreeSelectionListener(
        e -> {
          repaintRow(getRowForPath(e.getOldLeadSelectionPath()));
          repaintRow(getRowForPath(e.getNewLeadSelectionPath()));
        });
  }

  /**
   * Styles the tree as a navigation sidebar for the current theme: one opaque background, the
   * navigation selection of {@link SkinTreeUI} in the default theme and the Options tree's
   * selection colors in FlatLaf, and some room above the first and below the last entry.
   *
   * @param dark true for the FlatLaf dark theme
   */
  void applySidebarStyle(boolean dark) {
    sidebar = true;
    setOpaque(true);
    putClientProperty(SkinTreeUI.NAVIGATION_TREE, Boolean.TRUE);
    putClientProperty(FLATLAF_STYLE, dark ? DARK_FLATLAF_STYLE : LIGHT_FLATLAF_STYLE);
    setBorder(BorderFactory.createEmptyBorder(6, 0, 6, 0));
    applySidebarColors(dark);
  }

  /**
   * Whether the installed look and feel is a dark FlatLaf. Read from the look and feel rather than
   * the saved theme: a theme switch updates the open windows before it records the new theme.
   *
   * @return true for FlatLaf Dark
   */
  static boolean isDarkLookAndFeel() {
    LookAndFeel laf = UIManager.getLookAndFeel();
    return laf instanceof FlatLaf && ((FlatLaf) laf).isDark();
  }

  /**
   * Restyles the tree for the look and feel being installed, so switching themes at runtime leaves
   * no colors of the previous one: the sidebar background (and its viewport's), the FlatLaf
   * selection style, the hover and accent colors and the row height for the new font. The
   * expand/collapse icons stay hidden, as each new delegate installs them again.
   */
  @Override
  public void updateUI() {
    boolean dark = isDarkLookAndFeel();
    if (sidebar) {
      // Before the new delegate installs, so it applies the style once. An unchanged style fires no
      // event, so the second pass of a theme switch costs nothing.
      putClientProperty(FLATLAF_STYLE, dark ? DARK_FLATLAF_STYLE : LIGHT_FLATLAF_STYLE);
    }
    super.updateUI();
    TreeUI ui = getUI();
    if (ui instanceof BasicTreeUI) {
      ((BasicTreeUI) ui).setExpandedIcon(null);
      ((BasicTreeUI) ui).setCollapsedIcon(null);
    }
    if (sidebar) {
      applySidebarColors(dark);
    } else {
      applyPaintColors(dark);
    }
    if (configuredRowHeight > 0) {
      fitRowHeight(configuredRowHeight);
    }
  }

  private void applySidebarColors(boolean dark) {
    applyPaintColors(dark);
    setBackground(dark ? DARK_SIDEBAR_BACKGROUND : LIGHT_SIDEBAR_BACKGROUND);
    syncViewportBackground();
  }

  /** Picks the hover and accent colors once per theme, so painting reads no theme state. */
  private void applyPaintColors(boolean dark) {
    hoverColor = dark ? DARK_HOVER : LIGHT_HOVER;
    accentColor = dark ? DARK_ACCENT : LIGHT_ACCENT;
  }

  /**
   * Gives the viewport the tree's background, so the space below the last entry matches the
   * sidebar. The viewport keeps an explicit color across updateUI(), so this runs again on each
   * theme change; the viewport is updated before the tree it holds.
   */
  void syncViewportBackground() {
    Container parent = getParent();
    if (parent instanceof JViewport) {
      parent.setBackground(getBackground());
    }
  }

  /**
   * Sets the row height from the tree's font (see {@link #rowHeightFor}) and keeps the setting, so
   * a theme change with another font fits the rows again.
   *
   * @param configuredRowHeight the user's table row height
   */
  void fitRowHeight(int configuredRowHeight) {
    this.configuredRowHeight = configuredRowHeight;
    Font font = getFont();
    if (font != null) {
      setRowHeight(rowHeightFor(getFontMetrics(font).getHeight(), configuredRowHeight));
    }
  }

  /**
   * The row height for the tree's entries: the font height plus {@link #ROW_PADDING}, never less
   * than the configured table row height.
   *
   * @param fontHeight height of the tree's font, in pixels
   * @param configuredRowHeight the user's table row height
   * @return the row height in pixels
   */
  static int rowHeightFor(int fontHeight, int configuredRowHeight) {
    return Math.max(configuredRowHeight, fontHeight + ROW_PADDING);
  }

  /** The row under the pointer, -1 for none. */
  int getHoverRow() {
    return hoverRow;
  }

  /**
   * The row whose strip contains {@code y}, -1 above the first and below the last entry.
   *
   * @param y vertical position in the tree's coordinates
   * @return the row, or -1
   */
  int rowAtY(int y) {
    int rowHeight = getRowHeight();
    int rowCount = getRowCount();
    if (rowHeight <= 0 || rowCount == 0) {
      return -1;
    }
    int offset = y - getInsets(insets).top;
    if (offset < 0) {
      return -1;
    }
    int row = offset / rowHeight;
    return row < rowCount ? row : -1;
  }

  void setHoverRow(int row) {
    if (row == hoverRow) {
      return;
    }
    int old = hoverRow;
    hoverRow = row;
    repaintRow(old);
    repaintRow(row);
  }

  private void repaintRow(int row) {
    int rowHeight = getRowHeight();
    if (row >= 0 && rowHeight > 0) {
      repaint(0, getInsets(insets).top + row * rowHeight, getWidth(), rowHeight);
    }
  }

  @Override
  protected void paintComponent(Graphics g) {
    super.paintComponent(g);
    int rowHeight = getRowHeight();
    int rowCount = getRowCount();
    if (rowHeight <= 0 || rowCount == 0) {
      return;
    }
    int top = getInsets(insets).top;
    int hover = hoverRow;
    if (hover >= 0 && hover < rowCount && !isRowSelected(hover)) {
      // Translucent over the painted row, so it shows in every theme: the default theme's tree UI
      // fills each row's background itself.
      g.setColor(hoverColor);
      g.fillRect(0, top + hover * rowHeight, getWidth(), rowHeight);
    }
    int selected = getMinSelectionRow();
    if (selected >= 0 && selected < rowCount) {
      int inset = rowHeight >= 20 ? 5 : 2;
      g.setColor(accentColor);
      g.fillRect(0, top + selected * rowHeight + inset, ACCENT_BAR_WIDTH, rowHeight - 2 * inset);
    }
  }
}
