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

import javax.swing.*;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.synth.SynthTabbedPaneUI;

/**
 * Synth delegate for tabbed panes ({@code TabbedPaneUI} key). It adds no behavior; tab and tab-area
 * painting come from {@link SkinTabbedPaneTabBackgroundPainter} and {@link
 * SkinTabbedPaneTabAreaBackgroundPainter}, margins from {@link ThemeMediator}.
 *
 * @author gubatron
 * @author aldenml
 */
public class SkinTabbedPaneUI extends SynthTabbedPaneUI {
  /** Creates the delegate; use {@code createUI} through {@code UIManager} instead. */
  public SkinTabbedPaneUI() {}

  /**
   * Creates the UI delegate for a tabbed pane. Not called directly: {@code UIManager} (through
   * {@code UIDefaults.getUI}) looks this method up reflectively when a component's {@code
   * updateUI()} runs, using the class name that {@link ThemeMediator} registers under the {@code
   * TabbedPaneUI} key. Fails with a UI-threading violation exception unless called on the EDT, see
   * {@code ThemeMediator.testComponentCreationThreadingViolation()}.
   *
   * @param comp the component the delegate is created for
   * @return a new delegate, one per component
   */
  public static ComponentUI createUI(JComponent comp) {
    ThemeMediator.testComponentCreationThreadingViolation();
    return new SkinTabbedPaneUI();
  }
}
