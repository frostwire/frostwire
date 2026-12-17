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

import com.frostwire.gui.theme.ThemeMediator;
import java.awt.*;
import java.awt.geom.Path2D;
import javax.swing.*;

/** Compact, keyboard-accessible link to the FrostWire donation page. */
class DonationButtons extends JPanel {
  DonationButtons() {
    super(new BorderLayout());
    setOpaque(false);
    JButton donate = new JButton(new HeartIcon());
    donate.setPreferredSize(new Dimension(28, 22));
    donate.setBorder(BorderFactory.createEmptyBorder());
    donate.setContentAreaFilled(false);
    donate.setOpaque(false);
    donate.setRolloverEnabled(true);
    donate.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    donate.getAccessibleContext().setAccessibleName(I18n.tr("Donate"));
    donate.setToolTipText(I18n.tr("Support FrostWire development with a donation"));
    donate.addActionListener(e -> GUIMediator.openURL("https://www.frostwire.com/give"));
    add(donate);
  }

  /** Same 24-unit outline as Android's ic_donate_heart, scaled by Swing for HiDPI. */
  private static final class HeartIcon implements Icon {
    private static final int SIZE = 18;
    private final Path2D heart = new Path2D.Double();

    HeartIcon() {
      heart.moveTo(12, 21);
      heart.curveTo(10.5, 20, 2, 14.25, 2, 8.5);
      heart.curveTo(2, 3.2, 8.5, 1.4, 12, 6);
      heart.curveTo(15.5, 1.4, 22, 3.2, 22, 8.5);
      heart.curveTo(22, 14.25, 13.5, 20, 12, 21);
      heart.closePath();
    }

    @Override
    public int getIconWidth() {
      return SIZE;
    }

    @Override
    public int getIconHeight() {
      return SIZE;
    }

    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
      Graphics2D graphics = (Graphics2D) g.create();
      try {
        graphics.translate(x, y);
        graphics.scale(SIZE / 24.0, SIZE / 24.0);
        graphics.setRenderingHint(
            RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setColor(
            ThemeMediator.isDarkLafThemeOn() ? new Color(0xFF749B) : new Color(0xEF1651));
        graphics.setStroke(new BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        if (c instanceof AbstractButton button
            && (button.getModel().isRollover()
                || button.getModel().isPressed()
                || button.hasFocus())) {
          graphics.fill(heart);
        }
        graphics.draw(heart);
      } finally {
        graphics.dispose();
      }
    }
  }
}
