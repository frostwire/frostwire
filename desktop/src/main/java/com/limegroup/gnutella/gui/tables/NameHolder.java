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

import com.frostwire.gui.LocaleLabel.LocaleString;
import javax.swing.Icon;

/**
 * Table cell value for a name: it holds the display text as a {@link LocaleString} so the renderer
 * can lay it out for the text's locale, and sorts by that text. Subclasses may add an icon by
 * overriding {@link #getIcon()}.
 *
 * @author gubatron
 * @author aldenml
 */
public class NameHolder implements Comparable<NameHolder> {
  private final String displayName;
  private final LocaleString localeString;

  /**
   * Creates a holder.
   *
   * @param str the text to display
   */
  public NameHolder(String str) {
    this.displayName = str;
    this.localeString = new LocaleString(str);
  }

  /**
   * Orders holders by their text through {@link AbstractTableMediator#compare(Object, Object)},
   * which ignores case and accents.
   */
  public int compareTo(NameHolder o) {
    return AbstractTableMediator.compare(displayName, o.displayName);
  }

  /** Returns the text wrapped for display by a {@code LocaleLabel}. */
  public LocaleString getLocaleString() {
    return localeString;
  }

  /** Optional icon shown before the name; none by default. */
  public Icon getIcon() {
    return null;
  }

  /** Returns the plain display text. */
  public String toString() {
    return displayName;
  }
}
