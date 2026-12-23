/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.frostwire.gui.bittorrent.TransferDetailFilesActionsRenderer;
import com.limegroup.gnutella.gui.tables.LimeJTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Only the table of a transfer's files draws the per-file buttons, so it registers their renderer
 * itself: the other tables no longer build it (frostwire/frostwire#1740).
 */
class TransferDetailFilesRendererTest {

  private static final class FilesTable extends TransferDetailFilesTableMediator {
    LimeJTable table() {
      return TABLE;
    }
  }

  @Test
  void theFilesTableDrawsTheFileButtons() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          LimeJTable table = new FilesTable().table();
          assertInstanceOf(
              TransferDetailFilesActionsRenderer.class,
              table.getDefaultRenderer(TransferDetailFiles.TransferItemHolder.class));
        });
  }
}
