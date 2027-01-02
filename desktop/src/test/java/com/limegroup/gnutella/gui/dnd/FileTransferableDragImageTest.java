/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.dnd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.datatransfer.DataFlavor;
import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Dragging a transfer listed its whole folder tree and asked jlibtorrent for its incomplete files
 * on the EDT as the drag started: the files were only listed on drop, but drawing the drag image
 * asked for them (Icebase #fb9dd9c71f5d, #953a726c625d; GitHub #1459). The drag image now shows a
 * preview that needs no listing.
 */
class FileTransferableDragImageTest {

  @Test
  void theDragImageShowsThePreviewWithoutListingTheFiles() throws Exception {
    CompletableFuture<List<File>> listing = new CompletableFuture<>();
    File folder = new File("album");
    File track = new File("album/01.mp3");
    FileTransferable transferable =
        FileTransferable.listedOnDrop(listing, () -> List.of(folder), () -> true);

    assertEquals(List.of(folder), transferable.filesForDragImage());
    listing.complete(List.of(track));
    @SuppressWarnings("unchecked")
    List<File> dropped = (List<File>) transferable.getTransferData(DataFlavor.javaFileListFlavor);
    assertEquals(List.of(track), dropped);
    assertEquals(List.of(track), transferable.filesForDragImage(), "once listed, the real files");
  }

  /** {@link File#toURI()} asks the disk whether the file is a folder. */
  @Test
  void linksToTheFilesAreMadeOffTheEdt() throws Exception {
    Set<Boolean> askedOnEdt = ConcurrentHashMap.newKeySet();
    File track =
        new File("01.mp3") {
          @Override
          public URI toURI() {
            askedOnEdt.add(SwingUtilities.isEventDispatchThread());
            return super.toURI();
          }
        };
    FileTransferable transferable =
        FileTransferable.listedOnDrop(
            CompletableFuture.completedFuture(List.of(track)), List::of, () -> true);
    AtomicReference<Object> links = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          try {
            links.set(transferable.getTransferData(FileTransferable.URIFlavor));
          } catch (Exception e) {
            links.set(e);
          }
        });
    assertEquals(new File("01.mp3").toURI().toString(), links.get());
    assertEquals(Set.of(false), askedOnEdt);
  }

  @Test
  void transferVisualizerAsksForTheDragImageFiles() throws Exception {
    String source =
        Files.readString(
                Path.of(System.getProperty("user.dir"))
                    .resolve(
                        "src/main/java/com/limegroup/gnutella/gui/dnd/TransferVisualizer.java"),
                StandardCharsets.UTF_8)
            .replaceAll("\\s+", "");
    assertTrue(source.contains(".filesForDragImage()"), "the image must not list pending files");
  }
}
