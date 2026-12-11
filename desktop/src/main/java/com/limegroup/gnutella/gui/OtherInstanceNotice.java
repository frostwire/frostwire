/*
 * Created by Angel Leon (@gubatron)
 * Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.limegroup.gnutella.gui;

import java.awt.GraphicsEnvironment;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * The message box shown when FrostWire is started while another FrostWire is already running on the
 * same computer: only one may run at a time, so the new one explains why it closes instead of
 * disappearing without a word.
 *
 * @author gubatron
 */
public final class OtherInstanceNotice {
  private OtherInstanceNotice() {}

  /**
   * The title of the message box, in the user's language.
   *
   * @return the translated title
   */
  static String title() {
    return I18n.tr("FrostWire is already running");
  }

  /**
   * The text of the message box, in the user's language.
   *
   * @return the translated explanation
   */
  static String message() {
    return I18n.tr(
        "FrostWire is already running on this computer, so this copy will close.\n\n"
            + "Only one FrostWire can run at a time on the same computer. To start a new one, "
            + "first close the FrostWire that is already open, then start FrostWire again.");
  }

  /**
   * Shows the message box and returns once the user closes it. Uses the language chosen in
   * FrostWire's settings, which startup has not applied yet at this point. Does nothing without a
   * display.
   */
  public static void show() {
    if (GraphicsEnvironment.isHeadless()) {
      return;
    }
    try {
      ResourceManager.resetLocaleOptions();
    } catch (Throwable ignored) {
      // the system language is used instead
    }
    Runnable showDialog =
        () -> {
          JOptionPane pane = new JOptionPane(message(), JOptionPane.INFORMATION_MESSAGE);
          JDialog dialog = pane.createDialog(null, title());
          // no drag and drop into a message box (and no native drop target to set up)
          DropTargets.removeAll(dialog);
          // the FrostWire that is already open was just brought to the front: stay above it
          dialog.setAlwaysOnTop(true);
          dialog.setVisible(true);
          dialog.dispose();
        };
    try {
      if (SwingUtilities.isEventDispatchThread()) {
        showDialog.run();
      } else {
        SwingUtilities.invokeAndWait(showDialog);
      }
    } catch (Exception e) {
      System.err.println("OtherInstanceNotice: " + e.getMessage());
    }
  }
}
