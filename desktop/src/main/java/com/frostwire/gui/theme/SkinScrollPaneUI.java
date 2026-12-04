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
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.synth.SynthScrollPaneUI;

/**
 * Synth delegate for scroll panes ({@code ScrollPaneUI} key). On install it gives the vertical
 * scroll bar a preferred size of 18 by 100 pixels, matching the 18-pixel buttons of the skinned
 * scroll bar.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinScrollPaneUI extends SynthScrollPaneUI {
  /**
   * Creates the UI delegate for a scroll pane. Not called directly: {@code UIManager} (through
   * {@code UIDefaults.getUI}) looks this method up reflectively when a component's {@code
   * updateUI()} runs, using the class name that {@link ThemeMediator} registers under the {@code
   * ScrollPaneUI} key. Fails with a UI-threading violation exception unless called on the EDT, see
   * {@code ThemeMediator.testComponentCreationThreadingViolation()}.
   *
   * @param comp the component the delegate is created for
   * @return a new delegate, one per component
   */
  public static ComponentUI createUI(JComponent comp) {
    ThemeMediator.testComponentCreationThreadingViolation();
    return new SkinScrollPaneUI();
  }

  @Override
  protected void installDefaults(JScrollPane scrollpane) {
    super.installDefaults(scrollpane);
    JScrollBar scrollBar = scrollpane.getVerticalScrollBar();
    if (scrollBar != null) {
      scrollBar.setPreferredSize(new Dimension(18, 100));
    }
  }
}
