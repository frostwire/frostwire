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

/** Compact, keyboard-accessible link to the FrostWire donation page. */
class DonationButtons extends JPanel {
  DonationButtons() {
    super(new BorderLayout());
    setOpaque(false);
    JButton donate = new JButton(HeartIcon.outline(18));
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
}
