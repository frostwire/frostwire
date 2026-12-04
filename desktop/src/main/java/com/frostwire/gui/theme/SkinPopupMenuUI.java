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

import com.apple.laf.AquaPopupMenuUI;
import com.frostwire.util.OSUtils;
import javax.swing.*;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.synth.SynthPopupMenuUI;

/**
 * Popup menu delegate ({@code PopupMenuUI} key). On macOS a popup that is not a {@link
 * SkinPopupMenu} gets the Aqua delegate; every other popup gets a plain Synth popup menu UI,
 * painted by {@link SkinPopupMenuBackgroundPainter}.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinPopupMenuUI extends SynthPopupMenuUI {
  /**
   * Creates the UI delegate for a popup menu. Not called directly: {@code UIManager} (through
   * {@code UIDefaults.getUI}) looks this method up reflectively when a component's {@code
   * updateUI()} runs, using the class name that {@link ThemeMediator} registers under the {@code
   * PopupMenuUI} key. Fails with a UI-threading violation exception unless called on the EDT, see
   * {@code ThemeMediator.testComponentCreationThreadingViolation()}. On macOS it returns the Aqua
   * delegate ({@code AquaPopupMenuUI}) for any component that is not a {@link SkinPopupMenu};
   * otherwise a plain {@code SynthPopupMenuUI} (not an instance of this class).
   *
   * @param comp the component the delegate is created for
   * @return a new delegate, one per component
   */
  public static ComponentUI createUI(JComponent comp) {
    ThemeMediator.testComponentCreationThreadingViolation();
    if (OSUtils.isMacOSX() && !(comp instanceof SkinPopupMenu)) {
      return AquaPopupMenuUI.createUI(comp);
    } else {
      return new SynthPopupMenuUI();
    }
  }
}
