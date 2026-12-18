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

package com.limegroup.gnutella.gui.dnd;

import static org.junit.jupiter.api.Assertions.*;

import com.frostwire.gui.components.transfers.TransferDetailFilesTableTransferHandler;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.ClipboardOwner;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.io.File;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.swing.*;
import org.junit.jupiter.api.Test;

class FileClipboardTest {
  @Test
  void snapshotsOnEdtAndWritesFilesOffEdt() throws Exception {
    checkExport(false);
  }

  @Test
  void busyClipboardCompletesWithNoAction() throws Exception {
    checkExport(true);
  }

  @Test
  void unsupportedMoveAndMissingSelectionCompleteWithoutWriting() throws Exception {
    Clipboard clipboard = new Clipboard("test");
    SwingUtilities.invokeAndWait(
        () -> {
          JTable table = new JTable();
          List<Integer> results = new java.util.ArrayList<>();
          TransferHandler handler =
              new TransferDetailFilesTableTransferHandler(null) {
                @Override
                protected Transferable createTransferable(JComponent source) {
                  assertEquals(List.of(NONE), results, "only COPY may read the selection");
                  return null;
                }

                @Override
                protected void exportDone(JComponent source, Transferable data, int action) {
                  assertNull(data);
                  results.add(action);
                }
              };
          handler.exportToClipboard(table, clipboard, TransferHandler.MOVE);
          handler.exportToClipboard(table, clipboard, TransferHandler.COPY);
          assertEquals(List.of(TransferHandler.NONE, TransferHandler.NONE), results);
          assertNull(clipboard.getContents(null));
        });
  }

  private static void checkExport(boolean busy) throws Exception {
    CompletableFuture<Boolean> writeOnEdt = new CompletableFuture<>();
    CompletableFuture<Integer> done = new CompletableFuture<>();
    FileTransferable files = new FileTransferable(List.of(new File("track")));
    Clipboard clipboard =
        new Clipboard("test") {
          @Override
          public void setContents(Transferable data, ClipboardOwner owner) {
            writeOnEdt.complete(SwingUtilities.isEventDispatchThread());
            if (busy) throw new IllegalStateException("busy");
            super.setContents(data, owner);
          }
        };
    SwingUtilities.invokeAndWait(
        () -> {
          JTable table = new JTable();
          TransferHandler handler =
              new TransferDetailFilesTableTransferHandler(null) {
                @Override
                protected Transferable createTransferable(JComponent source) {
                  assertSame(table, source);
                  assertTrue(SwingUtilities.isEventDispatchThread());
                  return files;
                }

                @Override
                protected void exportDone(JComponent source, Transferable data, int action) {
                  if (source != table || data != files || !SwingUtilities.isEventDispatchThread()) {
                    done.completeExceptionally(new AssertionError("wrong export context"));
                  }
                  done.complete(action);
                }
              };
          handler.exportToClipboard(table, clipboard, TransferHandler.COPY);
        });
    assertFalse(writeOnEdt.get(5, TimeUnit.SECONDS));
    assertEquals(busy ? TransferHandler.NONE : TransferHandler.COPY, done.get(5, TimeUnit.SECONDS));
    if (!busy) {
      assertEquals(List.of(new File("track")), clipboard.getData(DataFlavor.javaFileListFlavor));
    }
  }
}
