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

package com.limegroup.gnutella.gui.dnd;

import com.frostwire.util.Logger;
import com.frostwire.util.OSUtils;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.UIManager;

/**
 * A Transferable that returns a javaFileListFlavor, built up from a list of 'FileTransfer' and
 * 'LazyFileTransfer' items. The lazy items will be retrieved only when the data of the transfer is
 * requested (in response to a getTransferData call).
 */
public class FileTransferable implements Transferable {
  /** Holds the data flavor used on linux desktops for file drags. */
  static final DataFlavor URIFlavor = createURIFlavor();

  static final DataFlavor URIFlavor16 = createURIFlavor16();

  /**
   * Marks a drag whose files are listed in the background ({@link #listedOnDrop}: FrostWire's own
   * transfers), so a drop target can turn it down from its flavors without listing the files on the
   * EDT (GitHub #1511). JVM-local: other applications never see it.
   */
  public static final DataFlavor LISTED_ON_DROP_FLAVOR = createListedOnDropFlavor();

  private static final DataFlavor LOCAL_FILES =
      new DataFlavor(
          DataFlavor.javaJVMLocalObjectMimeType + ";class=" + FileTransferable.class.getName(),
          "FrostWire transfer files");

  /**
   * Capture the local source while the native drop proxy is valid. Only the source can be used
   * after dropComplete. Resolve its pending directory walk and run the consumer on a worker.
   */
  static boolean listInBackground(Transferable drag, Consumer<File[]> consumer)
      throws IOException, UnsupportedFlavorException {
    if (!drag.isDataFlavorSupported(LOCAL_FILES)) {
      return false;
    }
    FileTransferable source = (FileTransferable) drag.getTransferData(LOCAL_FILES);
    source
        .listing
        .thenAcceptAsync(
            files -> consumer.accept(files.toArray(File[]::new)), DesktopParallelExecutor::execute)
        .exceptionally(
            error -> {
              Logger.getLogger(FileTransferable.class)
                  .error("Error importing transfer files", error);
              return null;
            });
    return true;
  }

  private static final List<? extends FileTransfer> EMPTY_FILE_TRANSFER_LiST =
      Collections.emptyList();

  /** Long enough for an ordinary folder after a quick drag, too short to be felt as a freeze. */
  private static final long MAX_EDT_WAIT_MS = 200;

  private final List<File> files;
  private final List<? extends FileTransfer> lazyFiles;
  private CompletableFuture<List<File>> listing;
  private CompletableFuture<String> uris;
  private BooleanSupplier stillComplete;
  private Supplier<List<File>> preview;

  /**
   * Creates a transferable for files that are already known.
   *
   * @param files the files; copied, so the list may be modified afterwards
   */
  public FileTransferable(List<File> files) {
    this(files, EMPTY_FILE_TRANSFER_LiST);
  }

  /**
   * Offers an immutable background listing while keeping the drag image and local drop flavors
   * available immediately. External reads check the supplied completion predicate.
   */
  public static FileTransferable listedOnDrop(
      CompletableFuture<List<File>> listing,
      Supplier<List<File>> preview,
      BooleanSupplier stillComplete) {
    FileTransferable transferable = new FileTransferable(Collections.emptyList());
    transferable.listing = listing;
    transferable.uris =
        listing.thenApplyAsync(FileTransferable::uriList, DesktopParallelExecutor::execute);
    transferable.preview = preview;
    transferable.stillComplete = stillComplete;
    return transferable;
  }

  /** Returns the preview until the background listing succeeds. */
  List<File> filesForDragImage() {
    if (listing == null) {
      return getFiles();
    }
    return listing.state() == Future.State.SUCCESS ? listing.resultNow() : preview.get();
  }

  FileTransferable(List<File> realFiles, List<? extends FileTransfer> lazyFiles) {
    if (realFiles == null) {
      throw new NullPointerException("realFiles must not be null");
    }
    if (lazyFiles == null) {
      throw new NullPointerException("lazyFiles must not be empty");
    }
    // copy, given list might not me mutable
    this.files = new ArrayList<>(realFiles);
    this.lazyFiles = new ArrayList<>(lazyFiles);
  }

  /**
   * Snapshot the selection on the EDT, then write in copy order. On Windows the clipboard
   * canonicalizes every file path inside setContents (Icebase #6acf9944a24e). A busy clipboard
   * fails after the Swing action has returned, so give its usual error feedback on the EDT.
   */
  public static void exportToClipboard(
      Clipboard clipboard,
      int action,
      int supportedActions,
      Supplier<Transferable> selection,
      BiConsumer<Transferable, Integer> done) {
    if ((action != TransferHandler.COPY && action != TransferHandler.MOVE)
        || (action & supportedActions) == 0) {
      done.accept(null, TransferHandler.NONE);
      return;
    }
    Transferable data = selection.get();
    if (data == null) {
      done.accept(null, TransferHandler.NONE);
      return;
    }
    BackgroundQueuedExecutorService.schedule(
        () -> {
          try {
            clipboard.setContents(data, null);
          } catch (IllegalStateException busy) {
            SwingUtilities.invokeLater(
                () -> {
                  done.accept(data, TransferHandler.NONE);
                  UIManager.getLookAndFeel().provideErrorFeedback(null);
                });
            return;
          }
          SwingUtilities.invokeLater(() -> done.accept(data, action));
        });
  }

  private static DataFlavor createURIFlavor() {
    try {
      return new DataFlavor("text/uri-list;class=java.lang.String");
    } catch (ClassNotFoundException cnfe) {
      return null;
    }
  }

  private static DataFlavor createListedOnDropFlavor() {
    return new DataFlavor(
        DataFlavor.javaJVMLocalObjectMimeType + ";class=java.lang.Boolean", "Files listed on drop");
  }

  private static DataFlavor createURIFlavor16() {
    try {
      return new DataFlavor("text/uri-list;representationclass=java.lang.String");
    } catch (ClassNotFoundException cnfe) {
      return null;
    }
  }

  private synchronized List<File> getFiles() {
    if (!lazyFiles.isEmpty()) {
      for (FileTransfer transfer : lazyFiles) {
        File f = transfer.getFile();
        if (f != null) files.add(f);
      }
      lazyFiles.clear();
    }
    return files;
  }

  // JDK DataTransferer.convertData can dispatch native requests to the EDT. A worker waiting
  // for the same listing must never hold the getFiles monitor in front of that request.
  private <T> T export(CompletableFuture<T> prepared) throws IOException {
    try {
      T result =
          prepared.get(
              SwingUtilities.isEventDispatchThread() ? MAX_EDT_WAIT_MS : 30_000,
              TimeUnit.MILLISECONDS);
      if (!stillComplete.getAsBoolean()) {
        throw new IOException("Transfer is no longer complete");
      }
      return result;
    } catch (TimeoutException e) {
      SwingUtilities.invokeLater(() -> UIManager.getLookAndFeel().provideErrorFeedback(null));
      throw new IOException("Transfer files are not ready", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException(e);
    } catch (ExecutionException e) {
      throw new IOException("Could not list transfer files", e.getCause());
    }
  }

  /** One {@code file:} URI per line. {@link File#toURI()} touches the disk. */
  private static String uriList(List<File> files) {
    return files.stream()
        .map(file -> file.toURI().toString())
        .collect(Collectors.joining(System.lineSeparator()));
  }

  /**
   * Returns the dragged files in the requested flavor. For {@code javaFileListFlavor} a {@code
   * List<File>}; for the {@code text/uri-list} flavors one {@code file:} URI per line, separated by
   * the line separator; for {@link #LISTED_ON_DROP_FLAVOR} {@code Boolean.TRUE}. Files that are
   * listed lazily are listed on the first call, which may touch the disk.
   *
   * @param flavor the requested flavor
   * @throws IOException if the transfer files are unavailable
   * @throws UnsupportedFlavorException if the flavor is not offered
   */
  public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException, IOException {
    if (listing != null && flavor.equals(LISTED_ON_DROP_FLAVOR)) {
      return Boolean.TRUE;
    } else if (listing != null && flavor.equals(LOCAL_FILES)) {
      return this;
    } else if (flavor.equals(DataFlavor.javaFileListFlavor)) {
      return listing == null ? getFiles() : export(listing);
    } else if ((URIFlavor != null && URIFlavor.equals(flavor))
        || (URIFlavor16 != null && URIFlavor16.equals(flavor))) {
      return listing == null ? uriList(getFiles()) : export(uris);
    } else {
      throw new UnsupportedFlavorException(flavor);
    }
  }

  /**
   * Returns the offered flavors: the Java file list, the two {@code text/uri-list} flavors except
   * on Windows, and {@link #LISTED_ON_DROP_FLAVOR} for a transferable with a background listing.
   */
  public DataFlavor[] getTransferDataFlavors() {
    List<DataFlavor> flavors = new ArrayList<>();
    flavors.add(DataFlavor.javaFileListFlavor);
    if (!OSUtils.isWindows()) {
      flavors.add(URIFlavor);
      flavors.add(URIFlavor16);
    }
    if (listing != null) {
      flavors.add(LISTED_ON_DROP_FLAVOR);
      flavors.add(LOCAL_FILES);
    }
    return flavors.toArray(new DataFlavor[0]);
  }

  /**
   * Returns whether the flavor is one of the file list, the two {@code text/uri-list} flavors or,
   * for a transferable with a background listing, {@link #LISTED_ON_DROP_FLAVOR}. Unlike {@link
   * #getTransferDataFlavors()} it does not exclude the URI flavors on Windows.
   *
   * @param flavor the flavor to test
   */
  public boolean isDataFlavorSupported(DataFlavor flavor) {
    return (listing != null && (flavor.equals(LISTED_ON_DROP_FLAVOR) || flavor.equals(LOCAL_FILES)))
        || flavor.equals(DataFlavor.javaFileListFlavor)
        || flavor.equals(URIFlavor)
        || flavor.equals(URIFlavor16);
  }
}
