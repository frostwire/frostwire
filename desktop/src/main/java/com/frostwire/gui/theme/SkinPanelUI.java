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

package com.frostwire.gui.theme;

import java.awt.*;
import java.beans.PropertyChangeEvent;
import javax.swing.*;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.synth.SynthPanelUI;

/**
 * Panel delegate ({@code PanelUI} key). Panels are transparent (background set to the transparent
 * color, not opaque) unless they carry the client property {@link
 * ThemeMediator#SKIN_PROPERTY_DARK_BOX_BACKGROUND} set to {@code TRUE}; those are opaque and
 * painted with the dark box color, as a rounded rectangle when their border is a {@link
 * SkinTitledBorder}. The property is watched, so toggling it updates the panel.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinPanelUI extends SynthPanelUI {
  /**
   * Creates the UI delegate for a panel. Not called directly: {@code UIManager} (through {@code
   * UIDefaults.getUI}) looks this method up reflectively when a component's {@code updateUI()}
   * runs, using the class name that {@link ThemeMediator} registers under the {@code PanelUI} key.
   * Fails with a UI-threading violation exception unless called on the EDT, see {@code
   * ThemeMediator.testComponentCreationThreadingViolation()}.
   *
   * @param comp the component the delegate is created for
   * @return a new delegate, one per component
   */
  public static ComponentUI createUI(JComponent comp) {
    ThemeMediator.testComponentCreationThreadingViolation();
    return new SkinPanelUI();
  }

  @Override
  public void installUI(JComponent c) {
    super.installUI(c);
    updateOpaque(c);
  }

  private void updateOpaque(JComponent c) {
    if (Boolean.TRUE.equals(c.getClientProperty(ThemeMediator.SKIN_PROPERTY_DARK_BOX_BACKGROUND))) {
      c.setOpaque(true);
    } else {
      c.setBackground(SkinColors.TRANSPARENT_COLOR);
      c.setOpaque(false);
    }
  }

  @Override
  public void update(Graphics g, JComponent c) {
    paint(g, c);
  }

  @Override
  public void paint(Graphics g, JComponent c) {
    if (c.isOpaque()) {
      if (Boolean.TRUE.equals(
          c.getClientProperty(ThemeMediator.SKIN_PROPERTY_DARK_BOX_BACKGROUND))) {
        g.setColor(SkinColors.DARK_BOX_BACKGROUND_COLOR);
        if (c.getBorder() instanceof SkinTitledBorder) {
          g.fillRoundRect(0, 0, c.getWidth() - 1, c.getHeight() - 2, 14, 14);
        } else {
          g.fillRect(0, 0, c.getWidth(), c.getHeight());
        }
      } else {
        g.setColor(c.getBackground());
        g.fillRect(0, 0, c.getWidth(), c.getHeight());
      }
    }
    super.paint(g, c);
  }

  @Override
  public void propertyChange(PropertyChangeEvent pce) {
    super.propertyChange(pce);
    if (ThemeMediator.SKIN_PROPERTY_DARK_BOX_BACKGROUND.equals(pce.getPropertyName())) {
      if (pce.getSource() instanceof JComponent) {
        updateOpaque((JComponent) pce.getSource());
      }
    }
  }
}
