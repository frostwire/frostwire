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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.gui.theme.SkinTreeUI;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Insets;
import java.awt.event.MouseEvent;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;
import javax.swing.plaf.basic.BasicTreeUI;
import javax.swing.tree.DefaultTreeModel;
import org.junit.jupiter.api.Test;

/**
 * The Library's folder tree is a navigation sidebar: rows tall enough for the font, a hover
 * highlight that follows the pointer row by row, and the same padding on every entry.
 */
class LibraryIconTreeTest {

  @Test
  void rowsAreTallerThanTheFontButNeverShorterThanTheSetting() {
    assertEquals(16 + LibraryIconTree.ROW_PADDING, LibraryIconTree.rowHeightFor(16, 22));
    assertEquals(40, LibraryIconTree.rowHeightFor(16, 40));
  }

  @Test
  void theHoverRowFollowsThePointerAndClearsOnExit() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          LibraryIconTree tree = tree();
          int rowHeight = tree.getRowHeight();
          int top = tree.getInsets().top;

          assertEquals(-1, tree.rowAtY(top - 1), "above the first entry");
          assertEquals(0, tree.rowAtY(top));
          assertEquals(1, tree.rowAtY(top + rowHeight + rowHeight / 2));
          assertEquals(-1, tree.rowAtY(top + 3 * rowHeight), "below the last entry");

          dispatch(tree, MouseEvent.MOUSE_MOVED, top + rowHeight + 1);
          assertEquals(1, tree.getHoverRow());
          dispatch(tree, MouseEvent.MOUSE_MOVED, top + 3 * rowHeight + 5);
          assertEquals(-1, tree.getHoverRow(), "the empty space below the entries");
          dispatch(tree, MouseEvent.MOUSE_MOVED, top + 2);
          assertEquals(0, tree.getHoverRow());
          dispatch(tree, MouseEvent.MOUSE_EXITED, top + 2);
          assertEquals(-1, tree.getHoverRow());
        });
  }

  @Test
  void theSidebarStyleUsesTheNavigationSelectionOfEachTheme() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          LibraryIconTree light = tree();
          light.applySidebarStyle(false);
          assertTrue(light.isOpaque());
          assertEquals(LibraryIconTree.LIGHT_SIDEBAR_BACKGROUND, light.getBackground());
          assertEquals(Boolean.TRUE, light.getClientProperty(SkinTreeUI.NAVIGATION_TREE));
          assertEquals(
              LibraryIconTree.LIGHT_FLATLAF_STYLE, light.getClientProperty("FlatLaf.style"));

          LibraryIconTree dark = tree();
          dark.applySidebarStyle(true);
          assertEquals(LibraryIconTree.DARK_SIDEBAR_BACKGROUND, dark.getBackground());
          assertEquals(LibraryIconTree.DARK_FLATLAF_STYLE, dark.getClientProperty("FlatLaf.style"));
        });
  }

  @Test
  void everyEntryGetsTheSamePaddingClearOfTheAccentBar() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          LibraryIconTree tree = tree();
          NodeRenderer renderer = new NodeRenderer();
          Object[] values = {new TextNode("Heading"), "plain", new TextNode("Another")};
          for (int row = 0; row < values.length; row++) {
            Component c =
                renderer.getTreeCellRendererComponent(
                    tree, values[row], row == 1, false, true, row, false);
            assertSame(NodeRenderer.ENTRY_BORDER, ((JComponent) c).getBorder());
          }
          Insets padding = NodeRenderer.ENTRY_BORDER.getBorderInsets(renderer);
          assertTrue(padding.left > LibraryIconTree.ACCENT_BAR_WIDTH);
          assertEquals(NodeRenderer.ICON_TEXT_GAP, renderer.getIconTextGap());
        });
  }

  @Test
  void aThemeChangeRestylesTheTreeAndItsViewportAndKeepsTheSelection() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          boolean dark = LibraryIconTree.isDarkLookAndFeel();
          LibraryIconTree tree = tree();
          JScrollPane scrollPane = new JScrollPane(tree);
          // Styled for the other theme, as if the look and feel had just been switched.
          tree.applySidebarStyle(!dark);
          Border border = tree.getBorder();
          tree.setSelectionRow(1);
          assertEquals(
              background(!dark), scrollPane.getViewport().getBackground(), "viewport in sync");

          SwingUtilities.updateComponentTreeUI(scrollPane);

          assertEquals(background(dark), tree.getBackground());
          assertEquals(background(dark), scrollPane.getViewport().getBackground());
          assertEquals(style(dark), tree.getClientProperty(LibraryIconTree.FLATLAF_STYLE));
          assertEquals(Boolean.TRUE, tree.getClientProperty(SkinTreeUI.NAVIGATION_TREE));
          assertTrue(tree.isOpaque());
          assertSame(border, tree.getBorder());
          assertEquals(1, tree.getMinSelectionRow(), "the selection survives");
          assertEquals(3, tree.getRowCount());
        });
  }

  @Test
  void anUnchangedThemeDoesNotApplyTheStyleAgain() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          LibraryIconTree tree = tree();
          tree.applySidebarStyle(LibraryIconTree.isDarkLookAndFeel());
          int[] styleChanges = {0};
          tree.addPropertyChangeListener(LibraryIconTree.FLATLAF_STYLE, e -> styleChanges[0]++);
          // A theme switch updates every window twice.
          tree.updateUI();
          tree.updateUI();
          assertEquals(0, styleChanges[0]);
        });
  }

  @Test
  void anUnstyledTreeIsLeftToTheLookAndFeel() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          LibraryIconTree tree = tree();
          tree.updateUI();
          assertNull(tree.getClientProperty(LibraryIconTree.FLATLAF_STYLE));
          assertNull(tree.getClientProperty(SkinTreeUI.NAVIGATION_TREE));
        });
  }

  @Test
  void theExpandIconsStayHiddenUnderEveryNewDelegate() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          LibraryIconTree tree = tree();
          tree.updateUI();
          assertTrue(tree.getUI() instanceof BasicTreeUI);
          BasicTreeUI ui = (BasicTreeUI) tree.getUI();
          assertNull(ui.getExpandedIcon());
          assertNull(ui.getCollapsedIcon());
        });
  }

  @Test
  void theRowsFitTheFontOfTheNewTheme() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          LibraryIconTree tree = tree();
          tree.fitRowHeight(22);
          tree.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 40));
          tree.updateUI();
          int fontHeight = tree.getFontMetrics(tree.getFont()).getHeight();
          assertEquals(LibraryIconTree.rowHeightFor(fontHeight, 22), tree.getRowHeight());
          assertTrue(tree.getRowHeight() > 22);
        });
  }

  private static Color background(boolean dark) {
    return dark
        ? LibraryIconTree.DARK_SIDEBAR_BACKGROUND
        : LibraryIconTree.LIGHT_SIDEBAR_BACKGROUND;
  }

  private static String style(boolean dark) {
    return dark ? LibraryIconTree.DARK_FLATLAF_STYLE : LibraryIconTree.LIGHT_FLATLAF_STYLE;
  }

  private static LibraryIconTree tree() {
    TextNode root = new TextNode("root");
    root.add(new TextNode("Audio"));
    root.add(new TextNode("Video"));
    root.add(new TextNode("Torrents"));
    LibraryIconTree tree = new LibraryIconTree(new DefaultTreeModel(root));
    tree.setRootVisible(false);
    tree.setShowsRootHandles(false);
    tree.setRowHeight(LibraryIconTree.rowHeightFor(16, 22));
    tree.setSize(200, 400);
    tree.doLayout();
    return tree;
  }

  private static void dispatch(LibraryIconTree tree, int id, int y) {
    long now = System.currentTimeMillis();
    tree.dispatchEvent(new MouseEvent(tree, id, now, 0, 20, y, 0, false, MouseEvent.NOBUTTON));
  }
}
