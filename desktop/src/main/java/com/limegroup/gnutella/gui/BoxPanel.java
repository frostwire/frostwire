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

package com.limegroup.gnutella.gui;

import java.awt.*;
import javax.swing.*;

/**
 * This class is simply a JPanel that uses a BoxLayout with the orientation specified in the
 * constructor. The default constructor creates a panel oriented along the y axis.
 */
public class BoxPanel extends JPanel {
  /**
   * Constant for specifying that the underlying `BoxLayout` should be oriented along the x axis.
   */
  public static final int X_AXIS = BoxLayout.X_AXIS;

  /**
   * Constant for specifying that the underlying `BoxLayout` should be oriented along the y axis.
   */
  public static final int Y_AXIS = BoxLayout.Y_AXIS;

  private static final Dimension HORIZONTAL_COMPONENT_GAP = new Dimension(6, 0);
  private static final Dimension VERTICAL_COMPONENT_GAP = new Dimension(0, 6);

  /** Creates a default `BoxPanel` with a `BoxLayout` oriented along the y axis. */
  public BoxPanel() {
    setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
  }

  /**
   * Creates a `BoxPanel` with a `BoxLayout` that uses the specified orientation.
   *
   * @param orientation the orientation to use for the layout, which should be either
   *     BoxPanel.X_AXIS or BoxPanel.Y_AXIS
   * @throws IllegalArgumentException if the `orientation` is not a valid `BoxPanel` orientation
   */
  public BoxPanel(int orientation) {
    if (orientation != X_AXIS && orientation != Y_AXIS)
      throw new IllegalArgumentException("Illegal BoxPanel orientation");
    setLayout(new BoxLayout(this, orientation));
  }

  /**
   * Sets the orientation that the panel uses for laying out components.
   *
   * @param orientation the orientation to use for the layout, which should be either
   *     BoxPanel.X_AXIS or BoxPanel.Y_AXIS
   * @throws IllegalArgumentException if the `orientation` is not a valid `BoxPanel` orientation
   */
  void setOrientation(@SuppressWarnings("SameParameterValue") int orientation) {
    if (orientation != X_AXIS && orientation != Y_AXIS)
      throw new IllegalArgumentException("Illegal BoxPanel orientation");
    setLayout(new BoxLayout(this, orientation));
  }

  /**
   * Appends a rigid, invisible spacer of {@code HORIZONTAL_COMPONENT_GAP} to this panel, to
   * separate two components laid out left to right.
   */
  public void addHorizontalComponentGap() {
    add(Box.createRigidArea(BoxPanel.HORIZONTAL_COMPONENT_GAP));
  }

  /**
   * Appends a rigid, invisible spacer of {@code VERTICAL_COMPONENT_GAP} to this panel, to separate
   * two components stacked top to bottom.
   */
  public void addVerticalComponentGap() {
    add(Box.createRigidArea(BoxPanel.VERTICAL_COMPONENT_GAP));
  }

  void addRight(JComponent component) {
    component.setAlignmentX(Component.LEFT_ALIGNMENT);
    super.add(component);
  }
}
