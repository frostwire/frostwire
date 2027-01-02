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

package com.frostwire.gui.bittorrent;

import com.frostwire.util.Logger;
import com.limegroup.gnutella.gui.dnd.DNDUtils;
import com.limegroup.gnutella.gui.dnd.DropInfo;
import com.limegroup.gnutella.gui.dnd.FileTransferable;
import com.limegroup.gnutella.gui.dnd.LimeTransferHandler;
import com.limegroup.gnutella.gui.search.SearchMediator;
import com.limegroup.gnutella.gui.search.SearchResultDataLine;
import com.limegroup.gnutella.gui.search.SearchResultMediator;
import com.limegroup.gnutella.gui.search.SearchResultTransferable;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import javax.swing.*;

/**
 * @author gubatron
 * @author aldenml
 */
final class BTDownloadTransferHandler extends LimeTransferHandler {
  private static final Logger LOG = Logger.getLogger(BTDownloadTransferHandler.class);

  BTDownloadTransferHandler() {
    super(COPY);
  }

  /**
   * Turns down drags that started on this table: dropping a transfer back on the transfers list
   * does nothing useful, and the default handlers would list the transfer's files on the EDT to
   * find out (Icebase #ea5453ae3ccf, GitHub #1511).
   */
  private static boolean isTransfersDrag(DataFlavor[] flavors) {
    return DNDUtils.contains(flavors, FileTransferable.LISTED_ON_DROP_FLAVOR);
  }

  public boolean canImport(JComponent comp, DataFlavor[] transferFlavors) {
    if (isTransfersDrag(transferFlavors)) {
      return false;
    }
    return DNDUtils.contains(transferFlavors, SearchResultTransferable.dataFlavor)
        || DNDUtils.DEFAULT_TRANSFER_HANDLER.canImport(comp, transferFlavors);
  }

  @Override
  public boolean canImport(JComponent c, DataFlavor[] flavors, DropInfo ddi) {
    return canImport(c, flavors);
  }

  public boolean importData(JComponent comp, Transferable t) {
    if (isTransfersDrag(t.getTransferDataFlavors())) {
      return false;
    }
    if (DNDUtils.contains(t.getTransferDataFlavors(), SearchResultTransferable.dataFlavor)) {
      try {
        SearchResultTransferable srt =
            (SearchResultTransferable) t.getTransferData(SearchResultTransferable.dataFlavor);
        SearchResultMediator rp = srt.getResultPanel();
        SearchResultDataLine[] lines = srt.getTableLines();
        SearchMediator.downloadFromPanel(rp, lines);
        return true;
      } catch (Throwable e) {
        LOG.error("Error importing DnD data", e);
      }
    }
    return DNDUtils.DEFAULT_TRANSFER_HANDLER.importData(comp, t);
  }

  @Override
  public boolean importData(JComponent c, Transferable t, DropInfo ddi) {
    return importData(c, t);
  }

  @Override
  public void exportToClipboard(JComponent source, Clipboard clipboard, int action) {
    FileTransferable.exportToClipboard(
        clipboard,
        action,
        getSourceActions(source),
        () ->
            clipboardFor(
                BTDownloadMediator.instance().getSelectedBTDownloads(),
                TorrentUtil::getIgnorableFiles),
        (data, result) -> exportDone(source, data, result));
  }

  @Override
  protected Transferable createTransferable(JComponent c) {
    return transferableFor(
        BTDownloadMediator.instance().getSelectedBTDownloads(), TorrentUtil::getIgnorableFiles);
  }

  // X11 can request the copy after the transfer has been removed but its files kept.
  FileTransferable clipboardFor(BTDownload[] downloads, Supplier<Set<File>> ignorable) {
    return downloads.length == 0 ? null : new Export(downloads.clone(), ignorable).clipboard();
  }

  // Even with the same selection, completion and other torrents' exclusions can change between
  // gestures. Share the background walk only among requests for the same drag.
  FileTransferable transferableFor(BTDownload[] downloads, Supplier<Set<File>> ignorable) {
    return downloads.length == 0 ? null : new Export(downloads.clone(), ignorable).drag();
  }

  private static final class Export {
    private final BTDownload[] downloads;
    private final CompletableFuture<List<File>> listing;
    private volatile boolean invalid;

    Export(BTDownload[] downloads, Supplier<Set<File>> ignorable) {
      this.downloads = downloads;
      listing =
          CompletableFuture.supplyAsync(
              () -> List.copyOf(listFiles(downloads, ignorable.get())),
              DesktopParallelExecutor::execute);
    }

    FileTransferable clipboard() {
      return FileTransferable.listedOnDrop(listing, () -> saveLocations(downloads), () -> true);
    }

    FileTransferable drag() {
      return FileTransferable.listedOnDrop(
          listing, () -> saveLocations(downloads), this::stillComplete);
    }

    private boolean stillComplete() {
      for (BTDownload download : downloads) {
        if (!download.isCompleted()) {
          invalid = true;
          break;
        }
      }
      return !invalid;
    }
  }

  /** The transfers' own folders or files, for the drag image: known without touching the disk. */
  private static List<File> saveLocations(BTDownload[] downloads) {
    List<File> locations = new ArrayList<>();
    for (BTDownload download : downloads) {
      File saveLocation = download.getSaveLocation();
      if (saveLocation != null) {
        locations.add(saveLocation);
      }
    }
    return locations;
  }

  /**
   * The files to export for {@code downloads}: each save location, with a folder that holds no file
   * of {@code ignore} exported as itself and a folder that does listed entry by entry. Windows
   * resolves every exported path on the EDT when another program reads the copy or the drop, so a
   * torrent of thousands of files listed one by one froze the window for seconds (Icebase
   * 78ce4714a9f8, frostwire/frostwire#1717); a folder also keeps its structure when pasted.
   */
  private static List<File> listFiles(BTDownload[] downloads, Set<File> ignore) {
    Set<File> holdingIgnored = new HashSet<>();
    for (File ignored : ignore) {
      for (File parent = ignored.getParentFile();
          parent != null && holdingIgnored.add(parent);
          parent = parent.getParentFile()) {
        // marks every folder above an ignored file
      }
    }
    List<File> files = new ArrayList<>();
    for (BTDownload download : downloads) {
      File saveLocation = download.getSaveLocation();
      if (saveLocation != null) {
        addFiles(files, saveLocation, ignore, holdingIgnored);
      }
    }
    return files;
  }

  private static void addFiles(
      List<File> files, File location, Set<File> ignore, Set<File> holdingIgnored) {
    if (location.isFile()) {
      if (!ignore.contains(location)) {
        files.add(location);
      }
    } else if (location.isDirectory()) {
      if (!holdingIgnored.contains(location)) {
        files.add(location);
        return;
      }
      File[] listFiles = location.listFiles();
      if (listFiles != null) {
        for (File f : listFiles) {
          addFiles(files, f, ignore, holdingIgnored);
        }
      }
    }
  }
}
