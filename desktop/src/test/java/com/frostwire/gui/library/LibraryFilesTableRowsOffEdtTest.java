/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Rectangle;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.event.TableModelEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Showing a Library folder must not touch the file system on the EDT (GitHub #1345): canonical
 * paths and directory flags are read in the background, and rows are added in batches with one
 * table event each, not one event per file.
 */
class LibraryFilesTableRowsOffEdtTest {

  @TempDir Path tmp;

  /**
   * Records the threads that asked the file system for the canonical path or the directory flag.
   */
  private static final class RecordingFile extends File {
    final Set<String> fileSystemThreads;

    RecordingFile(File file, Set<String> fileSystemThreads) {
      super(file.getPath());
      this.fileSystemThreads = fileSystemThreads;
    }

    @Override
    public String getCanonicalPath() throws IOException {
      fileSystemThreads.add(Thread.currentThread().getName());
      return super.getCanonicalPath();
    }

    @Override
    public boolean isDirectory() {
      fileSystemThreads.add(Thread.currentThread().getName());
      return super.isDirectory();
    }
  }

  @Test
  void rowsAreAddedOnTheEdtWithoutFileSystemCallsAndInOneEvent() throws Exception {
    Set<String> fileSystemThreads = ConcurrentHashMap.newKeySet();
    List<File> files = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      files.add(
          new RecordingFile(
              Files.createFile(tmp.resolve("song" + i + ".mp3")).toFile(), fileSystemThreads));
    }
    files.add(
        new RecordingFile(
            Files.createDirectories(tmp.resolve("folder")).toFile(), fileSystemThreads));

    // what the background loop does
    List<LibraryFilesTableDataLine.ResolvedFile> resolved =
        LibraryFilesTableDataLine.resolveAll(files);
    assertTrue(fileSystemThreads.contains(Thread.currentThread().getName()));
    fileSystemThreads.clear();

    LibraryFilesTableModel model = new LibraryFilesTableModel();
    int[] events = {0};
    String[] edt = {null};
    SwingUtilities.invokeAndWait(
        () -> {
          edt[0] = Thread.currentThread().getName();
          // size and date arrive later from the background as row updates; count the inserts
          model.addTableModelListener(
              e -> {
                if (e.getType() == TableModelEvent.INSERT) {
                  events[0]++;
                }
              });
          model.addResolved(resolved);
          // a second batch with the same files adds nothing and fires nothing
          model.addResolved(resolved);
        });

    assertFalse(
        fileSystemThreads.contains(edt[0]),
        "the file system was read on the EDT while adding rows");
    assertEquals(1, events[0], "one insert event per batch, none for a batch of duplicates");
    assertEquals(files.size(), model.getRowCount());
    for (int row = 0; row < files.size(); row++) {
      assertEquals(row, model.getRow(files.get(row)), "index of " + files.get(row));
    }
  }

  @Test
  void everyPathThatShowsLibraryRowsResolvesFilesInTheBackground() throws Exception {
    Path library = Path.of("src/main/java/com/frostwire/gui/library");
    String mediator = source(library.resolve("LibraryFilesTableMediator.java"));
    assertFalse(mediator.contains("addUnsorted(file)"), "one EDT event per file is back");
    assertTrue(mediator.contains("LibraryFilesTableDataLine.resolveAll(partition)"));
    for (String caller : new String[] {"LibrarySearch.java", "LibraryExplorer.java"}) {
      assertTrue(
          source(library.resolve(caller)).contains("LibraryFilesTableDataLine.resolveAll("),
          caller + " must resolve files before posting them to the EDT");
    }
  }

  /**
   * Switching Library views quickly let the previous folder's pending batches land in the new view
   * (found with GitHub #1345). Every batch, and the background listing itself, checks that its view
   * is still the current one, and clearing the table starts a new view.
   */
  @Test
  void batchesOfAViewTheUserLeftAreDropped() throws Exception {
    String mediator =
        source(Path.of("src/main/java/com/frostwire/gui/library/LibraryFilesTableMediator.java"));
    assertTrue(mediator.contains("finalintview=viewGeneration;"));
    assertTrue(mediator.contains("if(view!=viewGeneration){return;//theusermovedontoanotherview"));
    assertTrue(
        mediator.contains("()->{if(view!=viewGeneration){return;}addResolvedFiles(resolved);"),
        "an EDT batch from another view is added");
    assertTrue(mediator.contains("if(view==viewGeneration){forceResort();listingFinished();}"));
    assertTrue(
        mediator.contains(
            "publicvoidclearTable(){viewGeneration++;emptyHint.setListed(false);super.clearTable();"));
  }

  private static String source(Path path) throws IOException {
    return Files.readString(path).replaceAll("\\s+", "");
  }

  @Test
  void refreshOnlyChecksVisibleIconsAndRepaintsWhenOneArrives() throws Exception {
    List<File> files = new ArrayList<>();
    for (int i = 0; i < 100; i++) {
      files.add(tmp.resolve("file" + i + ".txt").toFile());
    }
    var resolved = LibraryFilesTableDataLine.resolveAll(files);
    SwingUtilities.invokeAndWait(
        () -> {
          List<File> reads = new ArrayList<>();
          Icon placeholder = new ImageIcon();
          Icon loaded = new ImageIcon();
          var available = new HashMap<File, Icon>();
          LibraryFilesTableModel model =
              new LibraryFilesTableModel(
                  file -> {
                    reads.add(file);
                    return available.getOrDefault(file, placeholder);
                  });
          model.addResolved(resolved);
          List<Rectangle> repaints = new ArrayList<>();
          Rectangle viewport = new Rectangle(0, 505, 900, 20);
          JTable table =
              new JTable(model) {
                @Override
                public Rectangle getVisibleRect() {
                  return viewport;
                }

                @Override
                public void repaint(Rectangle rect) {
                  repaints.add(rect);
                }
              };
          table.setRowHeight(10);
          table.setSize(900, 1000);
          int icon = LibraryFilesTableDataLine.ICON_IDX;
          table.moveColumn(icon, 0);
          for (int row = 50; row <= 52; row++) {
            table.getValueAt(row, 0);
          }
          available.put(files.get(51), loaded);
          reads.clear();
          repaints.clear();
          model.refreshVisibleIcons(table);
          assertEquals(files.subList(50, 53), reads);
          assertEquals(List.of(table.getCellRect(51, 0, true)), repaints);
          assertEquals(loaded, ((PlayableIconCell) table.getValueAt(51, 0)).getIcon());
          repaints.clear();
          model.refreshVisibleIcons(table);
          assertTrue(repaints.isEmpty());

          reads.clear();
          viewport.y = 995;
          model.refreshVisibleIcons(table);
          assertEquals(List.of(files.get(99)), reads);
          table.removeColumn(table.getColumnModel().getColumn(0));
          reads.clear();
          model.refreshVisibleIcons(table);
          assertTrue(reads.isEmpty());
        });
  }
}
