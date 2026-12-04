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

/**
 * Callback of {@link FrostwireInputDialog}, told how the dialog ended. Exactly one method is
 * called, after the dialog has been disposed, from the EDT event handler that finished it; closing
 * the window with the title bar button calls neither.
 *
 * @author gubatron
 * @author aldenml
 */
public interface DialogFinishedListener {
  /** The user dismissed the dialog with the Cancel button or the Escape key. */
  void onDialogCancelled();

  /**
   * The user confirmed with the Ok button or Enter.
   *
   * @param inputValue the text in the input field at that moment, possibly empty, never null
   */
  void onDialogOk(String inputValue);
}
