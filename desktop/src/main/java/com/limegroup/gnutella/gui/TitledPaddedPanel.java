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
import javax.swing.*;

/** A settings section with a heading above its description and controls. */
public class TitledPaddedPanel extends JPanel {
  private final BoxPanel body = new BoxPanel();
  private final JLabel heading = new JLabel();

  /** Creates an empty settings section. */
  public TitledPaddedPanel() {
    setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
    setBorder(
        BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(128, 149, 166, 70)),
            BorderFactory.createEmptyBorder(14, 20, 16, 20)));
    heading.setFont(heading.getFont().deriveFont(Font.BOLD, heading.getFont().getSize2D() + 2));
    heading.setForeground(
        ThemeMediator.isDarkLafThemeOn() ? new Color(0x8BDAFA) : new Color(0x265C80));
    heading.setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));
    body.addRight(heading);
    super.add(body);
  }

  /** Sets the visible heading and accessible name. */
  public void setTitle(String title) {
    heading.setText(title);
    heading.setVisible(title != null && !title.isBlank());
    getAccessibleContext().setAccessibleName(title);
  }

  @Override
  public Component add(Component comp) {
    body.addRight((JComponent) comp);
    return comp;
  }
}
