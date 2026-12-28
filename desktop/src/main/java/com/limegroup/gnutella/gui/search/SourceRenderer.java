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

import com.frostwire.util.Logger;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.PlainText;
import com.limegroup.gnutella.gui.tables.DefaultTableBevelledCellRenderer;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.HashMap;
import java.util.Locale;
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
  private static final Logger LOG = Logger.getLogger(SourceRenderer.class);
  private static final Color LINK_LIGHT = new Color(0x16689E);
  private static final Color LINK_DARK = new Color(0x7FD4FF);

  /** Source names seen so far, at most this many, before {@link #iconByName} starts over. */
  private static final int MAX_CACHED_NAMES = 256;

  /**
   * The source icons by key, loaded when the first cell is painted, by the JVM's class
   * initialization instead of a synchronized check on every paint. The startup thread preloads them
   * into the theme-image cache (ResourceManager.SEARCH_SOURCE_THEME_IMAGES), so the first paint
   * finds them there instead of reading them from the jar on the EDT (frostwire/frostwire#1509).
   */
  private static final class Icons {
    static final Map<String, ImageIcon> BY_KEY = load();
    static final ImageIcon DEFAULT = BY_KEY.get("default");

    private static Map<String, ImageIcon> load() {
      Map<String, ImageIcon> icons = new HashMap<>();
      try {
        icons.put("soundcloud", GUIMediator.getThemeImage("soundcloud_off"));
        icons.put("archive.org", GUIMediator.getThemeImage("archive_source"));
        icons.put("tpb", GUIMediator.getThemeImage("tpb_source"));
        icons.put("zooqle", GUIMediator.getThemeImage("zooqle_source"));
        icons.put("apibay", GUIMediator.getThemeImage("apibay_source"));
        icons.put("default", GUIMediator.getThemeImage("seeding_small_source"));
        icons.put(
            "1337x",
            GUIMediator.getThemeImage("1337_source")); // Thank you AholicKnight for the icon.
      } catch (Throwable e) {
        LOG.warn("Could not load search source icons", e);
      }
      return icons;
    }
  }

  /**
   * The icon resolved for each raw source name, so a repaint is one lookup of a string whose hash
   * is cached, not a lowercase copy and a substring per cell. Only the EDT reads and writes it.
   */
  private final Map<String, ImageIcon> iconByName = new HashMap<>();

  private SourceHolder sourceHolder;

  /** Creates the renderer with a hand cursor and the click listener that opens the details page. */
  public SourceRenderer() {
    setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    setIconTextGap(6);
    PlainText.only(this);
    initMouseListener();
  }

  @Override
  public Component getTableCellRendererComponent(
      JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int columns) {
    updateUI((SourceHolder) value, table);
    super.getTableCellRendererComponent(table, getText(), isSelected, hasFocus, row, columns);
    setEnabled(table.isEnabled());
    /* --- colours that match the active Look-and-Feel ------------------- */
    if (isSelected) {
      setBackground(table.getSelectionBackground());
      setForeground(table.getSelectionForeground());
    } else {
      Color bg = table.getBackground();
      if ((row & 1) == 1) {
        Color alt = UIManager.getColor("Table.alternateRowColor");
        if (alt != null) {
          bg = alt;
        }
      }
      setBackground(bg);
      boolean dark = bg != null && bg.getGreen() < 128;
      setForeground(dark ? LINK_DARK : LINK_LIGHT);
    }
    setOpaque(true); // only after the background has been decided
    return this;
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
    Icon icon = sourceHolder != null ? iconFor(sourceHolder.getSourceName()) : null;
    if (getIcon() != icon) {
      setIcon(icon);
    }
  }

  private ImageIcon iconFor(String raw) {
    String key = raw != null ? raw : "";
    ImageIcon icon = iconByName.get(key);
    if (icon == null) {
      icon = resolveIcon(key);
      if (iconByName.size() >= MAX_CACHED_NAMES) {
        iconByName.clear();
      }
      if (icon != null) {
        iconByName.put(key, icon);
      }
    }
    return icon;
  }

  /**
   * The icon for the part of {@code raw} before the first {@code -}, lowercased, or the default.
   */
  static ImageIcon resolveIcon(String raw) {
    String sourceName = raw.toLowerCase(Locale.ROOT);
    int dash = sourceName.indexOf('-');
    if (dash >= 0) {
      sourceName = sourceName.substring(0, dash).trim();
    }
    ImageIcon icon = Icons.BY_KEY.get(sourceName);
    return icon != null ? icon : Icons.DEFAULT;
  }

  private void updateLinkLabel(JTable table) {
    if (sourceHolder != null) {
      setText(sourceHolder.getSourceNameHTML());
      syncFont(table, this);
    } else {
      setText("");
    }
  }

  private void syncFont(JTable table, JComponent c) {
    Font tableFont = table.getFont();
    if (tableFont != null && !tableFont.equals(c.getFont())) {
      c.setFont(tableFont);
    }
  }
}
