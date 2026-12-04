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
import javax.swing.plaf.synth.SynthRadioButtonUI;

/**
 * Synth delegate for radio buttons ({@code RadioButtonUI} key). It adds no painting of its own: the
 * look comes from the Nimbus defaults modified in {@link ThemeMediator}, and the class exists so
 * those defaults are bound to a FrostWire delegate whose {@code createUI} enforces creation on the
 * EDT. The icon is drawn by {@link SkinRadioButtonIconPainter}.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinRadioButtonUI extends SynthRadioButtonUI {
  /**
   * Creates the UI delegate for a radio buttons. Not called directly: {@code UIManager} (through
   * {@code UIDefaults.getUI}) looks this method up reflectively when a component's {@code
   * updateUI()} runs, using the class name that {@link ThemeMediator} registers under the {@code
   * RadioButtonUI} key. Fails with a UI-threading violation exception unless called on the EDT, see
   * {@code ThemeMediator.testComponentCreationThreadingViolation()}.
   *
   * @param comp the component the delegate is created for
   * @return a new delegate, one per component
   */
  public static ComponentUI createUI(JComponent comp) {
    ThemeMediator.testComponentCreationThreadingViolation();
    return new SkinRadioButtonUI();
  }
}
