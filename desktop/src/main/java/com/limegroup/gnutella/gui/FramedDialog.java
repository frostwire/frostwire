/*
 *     Created by Angel Leon (@gubatron)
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

import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.awt.*;
import java.util.List;
import javax.swing.*;

/**
 * A {@code JDialog} that is a top-level window of its own: it has the FrostWire icon and a taskbar
 * button, and no owner. {@code SetupManager} uses it for the setup wizard, which appears before the
 * main window; it is shown with {@link #showDialog(Runnable)}.
 *
 * <p>The dialog's owner must stay null. Windows gives a taskbar button only to a window without an
 * owner, so the wizard used to show a second, invisible frame to own it and to hold that button.
 * Showing that extra window froze slow machines (frostwire/frostwire#1739).
 */
public class FramedDialog {
  // The cast picks the constructor that keeps a null owner: a null Frame means Swing's shared,
  // hidden owner frame, and the dialog would have no taskbar button.
  private final JDialog dialog = new JDialog((Window) null);

  /**
   * Creates the dialog, not yet visible, and loads its icon in the background.
   *
   * @throws HeadlessException if the environment has no display
   */
  public FramedDialog() throws HeadlessException {
    // Scaling the icons and loading the image is off the EDT; only setIconImages runs on it.
    BackgroundQueuedExecutorService.schedule(
        () -> {
          List<Image> images = WindowIconImages.get();
          SwingUtilities.invokeLater(() -> dialog.setIconImages(images));
        });
  }

  /**
   * Shows the dialog modally on the EDT and disposes it once it has closed.
   *
   * <p>Returns before the dialog is shown, from a later EDT event; {@code onClosed} runs on the EDT
   * once the dialog has closed (or failed to show), after it is disposed.
   */
  public void showDialog(Runnable onClosed) {
    // Takes no drops: no drag-and-drop registration with the OS when realized (#1471).
    DropTargets.removeAll(dialog);
    dialog.pack();
    SwingUtilities.invokeLater(
        () -> {
          try {
            dialog.setVisible(true); // blocks (nested event loop) while the dialog is modal
          } finally {
            dialog.dispose();
            onClosed.run();
          }
        });
  }

  /** Returns the dialog, for callers to fill with content before {@link #showDialog(Runnable)}. */
  public JDialog getDialog() {
    return dialog;
  }
}
