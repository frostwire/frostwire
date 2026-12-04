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

package com.limegroup.gnutella.gui.search;

import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.tables.DefaultTableBevelledCellRenderer;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.HashMap;
import java.util.Map;
import javax.swing.*;
import javax.swing.table.TableCellRenderer;

/**
 * Renders the Source column: the sanitized source name next to a small icon chosen by the part of
 * the name before the first {@code -} (for example {@code tpb} or {@code archive.org}, otherwise a
 * default), with a hand cursor. Clicking it opens the result's details page. Swing renderer: runs
 * on the EDT.
 *
 * @author gubatron
 * @author aldenml
 * @author AholicKnight
 */
public class SourceRenderer extends DefaultTableBevelledCellRenderer implements TableCellRenderer {
  private static final Map<String, ImageIcon> sourceIcons = new HashMap<>();
  private static volatile boolean iconsLoaded = false;

  /**
   * Loads the source icons on first use. The startup thread preloads them into the theme-image
   * cache (ResourceManager.SEARCH_SOURCE_THEME_IMAGES), so the first paint finds them there instead
   * of reading them from the jar on the EDT (frostwire/frostwire#1509).
   */
  private static synchronized void ensureIconsLoaded() {
    if (iconsLoaded) {
      return;
    }
    try {
      sourceIcons.put("soundcloud", GUIMediator.getThemeImage("soundcloud_off"));
      sourceIcons.put("archive.org", GUIMediator.getThemeImage("archive_source"));
      sourceIcons.put("tpb", GUIMediator.getThemeImage("tpb_source"));
      sourceIcons.put("zooqle", GUIMediator.getThemeImage("zooqle_source"));
      sourceIcons.put("apibay", GUIMediator.getThemeImage("apibay_source"));
      sourceIcons.put("default", GUIMediator.getThemeImage("seeding_small_source"));
      sourceIcons.put(
          "1337x",
          GUIMediator.getThemeImage("1337_source")); // Thank you AholicKnight for the icon.
      iconsLoaded = true;
    } catch (Throwable e) {
      // just print it
      e.printStackTrace();
    }
  }

  private SourceHolder sourceHolder;

  /** Creates the renderer with a hand cursor and the click listener that opens the details page. */
  public SourceRenderer() {
    setCursor(new Cursor(Cursor.HAND_CURSOR));
    initMouseListener();
  }

  @Override
  public Component getTableCellRendererComponent(
      JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int columns) {
    setEnabled(table.isEnabled());
    /* --- colours that match the active Look‑and‑Feel ------------------- */
    if (isSelected) {
      setBackground(table.getSelectionBackground());
      setForeground(table.getSelectionForeground());
    } else {
      //            Color alt = UIManager.getColor("Table.alternateRowColor");
      //            if (alt == null)
      //                alt = table.getBackground().darker();  // fallback shade
      //            setBackground((row & 1) == 1 ? alt : table.getBackground());
      setBackground(table.getBackground());
      setForeground(table.getForeground());
    }
    setOpaque(true); // only after the background has been decided
    updateUI((SourceHolder) value, table);
    return super.getTableCellRendererComponent(
        table, getText(), isSelected, hasFocus, row, columns);
  }

  private void initMouseListener() {
    MouseAdapter mouseAdapter =
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            if (sourceHolder != null) {
              sourceHolder.getUISearchResult().showSearchResultWebPage(true);
              e.consume();
            }
          }
        };
    addMouseListener(mouseAdapter);
  }

  private void updateUI(SourceHolder value, JTable table) {
    sourceHolder = value;
    updateIcon();
    updateLinkLabel(table);
  }

  private void updateIcon() {
    ensureIconsLoaded(); // Ensure icons are loaded on first use
    if (sourceHolder != null) {
      String sourceName = sourceHolder.getSourceName().toLowerCase();
      if (sourceName.contains("-")) {
        sourceName = sourceName.substring(0, sourceName.indexOf("-")).trim();
      }
      ImageIcon icon = sourceIcons.get(sourceName);
      if (icon != null) {
        setIcon(icon);
      } else {
        setIcon(sourceIcons.get("default"));
      }
    }
  }

  private void updateLinkLabel(JTable table) {
    if (sourceHolder != null) {
      setText(sourceHolder.getSourceNameHTML());
      syncFont(table, this);
    }
  }

  private void syncFont(JTable table, JComponent c) {
    Font tableFont = table.getFont();
    if (tableFont != null && !tableFont.equals(c.getFont())) {
      c.setFont(tableFont);
    }
  }
}
