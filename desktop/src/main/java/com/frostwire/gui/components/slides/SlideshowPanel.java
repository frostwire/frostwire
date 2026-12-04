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

package com.frostwire.gui.components.slides;

import javax.swing.*;

/**
 * The panel that displays {@link SlidePanel} slide show
 *
 * @author gubatron
 * @author aldenml
 */
public interface SlideshowPanel {
  /**
   * Registers the object notified when the slideshow advances by itself.
   *
   * @param listener the listener, or null to clear it
   */
  void setListener(SlideshowListener listener);

  /** Returns the index of the slide currently visible, or -1 if none is. */
  int getCurrentSlideIndex();

  /**
   * Shows the slide at {@code slideIndex} and stops the automatic advance; out of range indexes are
   * ignored.
   *
   * @param slideIndex zero-based slide index
   */
  void switchToSlide(int slideIndex);

  /**
   * Returns the number of slides that passed the language, OS and version filters; 0 before any are
   * set.
   */
  int getNumSlides();

  /**
   * Shows or hides the panel (the {@link java.awt.Component} method).
   *
   * @param visible true to show it
   */
  void setVisible(boolean visible);

  /**
   * Tells the slideshow which panel hosts it, so the next/previous controls can be added to it.
   *
   * @param container panel that receives the controls
   * @param useControls whether to add the controls at all
   */
  void setupContainerAndControls(JPanel container, boolean useControls);

  /** Listener of automatic slide changes. */
  interface SlideshowListener {
    /**
     * Called after the slideshow advanced to the next slide on its own timer, from the timer thread
     * (not the EDT).
     */
    void onSlideChanged();
  }
}
