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

package com.frostwire.gui.tabs;

import com.limegroup.gnutella.gui.GUIMediator;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import javax.swing.*;

/**
 * This class provided a rudimentary implementation of key functions for any tab in the primary
 * window. Public for being accesed from frostwiregroup
 */
public abstract class AbstractTab implements Tab {
  /** PropertyChangeSupport. */
  private final PropertyChangeSupport propertyChangeSupport;

  /** Constant for the title of this tab. */
  private String title;

  /** Constant for the tool tip for this tab. */
  private String toolTip;

  /** `Icon` instance to use for this tab. */
  private Icon icon;

  /** Icon name for lazy loading to avoid EDT blocking with file I/O */
  private String iconName;

  /** Constructs the elements of the tab - defers icon loading to avoid EDT blocking. */
  AbstractTab(String title, String tooltip, String icon) {
    this.title = title;
    this.toolTip = tooltip;
    this.iconName = icon;
    this.icon = null; // Will be lazily loaded on first getIcon() call
    this.propertyChangeSupport = new PropertyChangeSupport(this);
  }

  /** Returns the Swing component shown when the tab is selected; use it on the EDT. */
  public abstract JComponent getComponent();

  /** Returns the translated title shown on the tab, fixed at construction. */
  public String getTitle() {
    return title;
  }

  /** Returns the translated tool tip of the tab, fixed at construction. */
  public String getToolTip() {
    return toolTip;
  }

  /**
   * Returns the tab icon, loading the themed image on the first call (not at construction, to keep
   * file I/O off the EDT); null if it could not be loaded.
   */
  public Icon getIcon() {
    // Lazy load icon on first access to avoid EDT blocking with file I/O during construction
    if (icon == null && iconName != null) {
      try {
        icon = GUIMediator.getThemeImage(iconName);
      } catch (Exception e) {
        // Log error but don't crash if icon loading fails
        e.printStackTrace();
      }
    }
    return icon;
  }

  /** Returns the title followed by " tab", for logs and debugging. */
  public String toString() {
    return title + " tab";
  }

  /**
   * Registers a listener on this tab's property change support.
   *
   * @param listener the listener to add
   */
  public void addPropertyChangeListener(PropertyChangeListener listener) {
    propertyChangeSupport.addPropertyChangeListener(listener);
  }
}
