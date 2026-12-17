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
import javax.swing.*;
import javax.swing.plaf.UIResource;

/** Nimbus push buttons. Keep layout, icons, text and keyboard handling in the Swing delegate. */
final class SkinButtonPainter implements Painter<JComponent> {
  private static final Color BORDER = new Color(0x9CB0BF);
  private static final Color FOCUS = new Color(0x155E8C);

  static void install(UIDefaults defaults) {
    SkinButtonPainter painter = new SkinButtonPainter();
    for (String state :
        new String[] {
          "Disabled",
          "Enabled",
          "MouseOver",
          "Pressed",
          "Focused",
          "Focused+MouseOver",
          "Focused+Pressed",
          "Default",
          "Default+MouseOver",
          "Default+Pressed",
          "Default+Focused",
          "Default+Focused+MouseOver",
          "Default+Focused+Pressed"
        }) {
      defaults.put("Button[" + state + "].backgroundPainter", painter);
    }
  }

  @Override
  public void paint(Graphics2D g, JComponent component, int width, int height) {
    if (!(component instanceof AbstractButton button)
        || !button.isContentAreaFilled()
        || width < 6
        || height < 6) return;
    ButtonModel model = button.getModel();
    boolean focused = button.hasFocus() && button.isFocusPainted();
    boolean primary = button instanceof JButton b && b.isDefaultButton();
    Color fill = button.getBackground();
    Color border = BORDER;
    if (!model.isEnabled()) {
      fill = SkinColors.SCROLL_TRACK;
      border = SkinColors.TABLE_HEADER_BORDER_COLOR;
    } else if (fill == null || fill instanceof UIResource) {
      if (model.isPressed() && model.isArmed()) {
        fill = SkinColors.TABLE_HEADER_PRESSED;
      } else if (model.isRollover()) {
        fill = SkinColors.TABLE_HEADER_HOVER;
      } else {
        fill = primary ? SkinColors.TABLE_HEADER_BACKGROUND : Color.WHITE;
      }
      if (model.isRollover() || primary || model.isPressed()) border = SkinColors.BLUE_ACCENT;
    }
    Graphics2D copy = (Graphics2D) g.create();
    try {
      copy.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      if (focused) {
        copy.setColor(FOCUS);
        copy.drawRoundRect(0, 0, width - 1, height - 1, 10, 10);
      }
      copy.setColor(fill);
      copy.fillRoundRect(2, 2, width - 4, height - 4, 7, 7);
      copy.setColor(border);
      copy.drawRoundRect(2, 2, width - 5, height - 5, 7, 7);
    } finally {
      copy.dispose();
    }
  }
}
