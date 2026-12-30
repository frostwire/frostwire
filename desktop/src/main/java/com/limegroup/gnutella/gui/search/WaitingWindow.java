/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.search;

import com.frostwire.util.Logger;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.SwingWorker;

/** Shows a window while something works in the background. */
final class WaitingWindow {
  private static final Logger LOG = Logger.getLogger(WaitingWindow.class);

  private WaitingWindow() {}

  /**
   * Opens a window, does the work off the UI thread, closes that window and delivers the result.
   * Call it on the UI thread, where everything but the work runs.
   *
   * @param open opens the window
   * @param close closes the window that {@code open} returned
   * @param work what to wait for
   * @param onResult gets the result, null when the work failed
   */
  static <W, T> void during(
      Supplier<W> open, Consumer<W> close, Supplier<T> work, Consumer<T> onResult) {
    W window = open.get();
    new SwingWorker<T, Void>() {
      @Override
      protected T doInBackground() {
        return work.get();
      }

      @Override
      protected void done() {
        close.accept(window);
        onResult.accept(result());
      }

      private T result() {
        try {
          return get();
        } catch (InterruptedException | ExecutionException e) {
          LOG.warn("The work of a waiting window failed", e);
          return null;
        }
      }
    }.execute();
  }
}
