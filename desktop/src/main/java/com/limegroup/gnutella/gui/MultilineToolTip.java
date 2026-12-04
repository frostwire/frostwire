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

import com.frostwire.gui.theme.SkinMultilineToolTipUI;
import javax.swing.*;

/**
 * A tooltip that shows several lines of text, set with {@link #setTipArray(String[])}. With a Synth
 * look and feel it uses {@code SkinMultilineToolTipUI}; otherwise the look and feel's own tooltip
 * UI.
 *
 * @author gubatron
 * @author aldenml
 */
public final class MultilineToolTip extends JToolTip {
  /** Creates an empty tooltip. */
  public MultilineToolTip() {}

  /**
   * Sets the tooltip text to the given lines, one per array element, joined with the platform line
   * separator. Unlike {@link #setTipText(String)}, which this class ignores, this is the way to
   * change the text.
   *
   * @param arr the lines; must not be null
   */
  public void setTipArray(String[] arr) {
    super.setTipText(join(arr));
  }

  @Override
  public void setTipText(String tipText) {
    // avoid not allowed change
  }

  @Override
  public void updateUI() {
    if (UIManager.getLookAndFeel() instanceof javax.swing.plaf.synth.SynthLookAndFeel) {
      setUI(new SkinMultilineToolTipUI());
    } else {
      setUI(UIManager.getUI(this)); // FlatLaf, Metal, etc.
    }
  }

  private String join(String[] arr) {
    StringBuilder sb = new StringBuilder();
    int size = arr.length;
    if (size - 1 > -1) {
      for (int i = 0; i < size - 1; i++) {
        sb.append(arr[i]);
        sb.append(System.lineSeparator());
      }
      sb.append(arr[size - 1]);
    }
    return sb.toString();
  }
}
