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

package com.frostwire.android.gui.views;

/**
 * One page of the first-run wizard ({@code WizardActivity}). The activity flips between pages that
 * are views implementing this interface, asks each whether to show the Previous and Next buttons,
 * and calls {@link #load()} when the page is shown and {@link #finish()} when the user presses Next
 * on it. All calls are made on the main thread.
 *
 * @author gubatron
 * @author aldenml
 */
public interface WizardPageView {

  /**
   * Returns whether the Previous button is shown on this page. If false, going back from the page
   * shuts the app down.
   */
  boolean hasPrevious();

  /**
   * Returns whether there is a page after this one. On the last page ({@code false}) the Next
   * button reads Finish and pressing it completes the wizard.
   */
  boolean hasNext();

  /**
   * Called each time the page becomes the current one. Initializes the page's controls from the
   * saved settings and reports whether the page is already complete through the {@link
   * OnCompleteListener}.
   */
  void load();

  /**
   * Called when the user presses Next (or Finish) on this page, before moving on. Saves the choices
   * made on the page to the settings.
   */
  void finish();

  /**
   * Sets the listener told whether the page is complete, which the activity uses to enable or
   * disable the Next button.
   *
   * @param listener the listener
   */
  void setOnCompleteListener(OnCompleteListener listener);

  /** Listener of a page's completion state. */
  interface OnCompleteListener {
    /**
     * Called when the page's validity changes.
     *
     * @param pageView the page reporting
     * @param complete true if the user may continue to the next page
     */
    void onComplete(WizardPageView pageView, boolean complete);
  }
}
