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

import com.frostwire.gui.theme.IconRepainter;
import com.frostwire.gui.theme.ThemeMediator;
import com.limegroup.gnutella.gui.GUIMediator;
import java.awt.*;
import java.util.MissingResourceException;
import javax.swing.*;

/**
 * The "kill" icon displayed in the search tabs. Every proxy paints the icon shared by its style, so
 * a theme switch that reloads the shared icons ({@link #refreshIfThemeChanged()}) restyles the
 * close buttons of the tabs already open without rebuilding them.
 */
final class CancelSearchIconProxy implements Icon {
  private static final int PLAIN = 0;
  private static final int SELECTED = 1;
  private static Icon PLAIN_ICON;
  private static Icon SELECTED_ICON;

  /** The theme the shared icons were built for, or {@code null} before {@link #updateTheme()}. */
  private static ThemeMediator.ThemeEnum iconsTheme;

  /** The style of this icon. */
  private final int style;

  /** The x position of the icon within its tab. */
  private int _x;

  /** The y position of the icon within its tab. */
  private int _y;

  private CancelSearchIconProxy(int style) {
    this.style = style;
  }

  static CancelSearchIconProxy createPlain() {
    return new CancelSearchIconProxy(PLAIN);
  }

  static CancelSearchIconProxy createSelected() {
    return new CancelSearchIconProxy(SELECTED);
  }

  /**
   * Builds the shared icons for the current theme. The images come from the theme-image cache the
   * startup preload fills (ResourceManager.SEARCH_TAB_THEME_IMAGES), and IconRepainter keeps one
   * brightened copy per image, so this reads nothing from the jar.
   */
  static void updateTheme() {
    GUIMediator.safeInvokeAndWait(CancelSearchIconProxy::loadIcons);
  }

  /**
   * Rebuilds the shared icons if they were built for another theme, and does nothing before the
   * first {@link #updateTheme()}: the Search tab loads them when it is first shown. EDT only;
   * called when the look and feel changes.
   */
  static void refreshIfThemeChanged() {
    if (iconsTheme != null && iconsTheme != ThemeMediator.getCurrentTheme()) {
      loadIcons();
    }
  }

  private static void loadIcons() {
    PLAIN_ICON = IconRepainter.brightenIfDarkTheme(GUIMediator.getThemeImage("kill"), 3f);
    try {
      SELECTED_ICON = IconRepainter.brightenIfDarkTheme(GUIMediator.getThemeImage("kill_on"), 3.5f);
    } catch (MissingResourceException mre) {
      SELECTED_ICON = PLAIN_ICON;
    }
    iconsTheme = ThemeMediator.getCurrentTheme();
  }

  /** The shared icon of this proxy's style, or {@code null} before the icons are loaded. */
  private Icon icon() {
    return style == SELECTED ? SELECTED_ICON : PLAIN_ICON;
  }

  /**
   * implements Icon interface. Gets the width of the icon.
   *
   * @return the width in pixels of this icon
   */
  public int getIconWidth() {
    Icon icon = icon();
    return icon != null ? icon.getIconWidth() : 0;
  }

  /**
   * implements Icon interface. Gets the height of the icon.
   *
   * @return the height in pixels of this icon
   */
  public int getIconHeight() {
    Icon icon = icon();
    return icon != null ? icon.getIconHeight() : 0;
  }

  /**
   * implements Icon interface. forwards the call to the proxied Icon object and stores the x and y
   * coordinates of the icon.
   */
  public void paintIcon(Component c, Graphics g, int x, int y) {
    _x = x;
    _y = y;
    Icon icon = icon();
    if (icon != null) {
      icon.paintIcon(c, g, x, y);
    }
  }

  /**
   * Determines whether or not a click at the given x, y position is a "hit" on the kill search
   * icon.
   *
   * @param x the x location of the mouse event
   * @param y the y location of the mouse event
   * @return `true` if the mouse event occurred within the bounding rectangle of the icon, `false`
   *     otherwise.
   */
  boolean shouldKill(int x, int y) {
    int xMax = _x + getIconWidth();
    int yMax = _y + getIconHeight();
    if (!((x >= _x) && (x <= xMax))) return false;
    return (y >= _y) && (y <= yMax);
  }
}
