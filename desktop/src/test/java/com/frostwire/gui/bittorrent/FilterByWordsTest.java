/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.gui.tabs.TransfersTab;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import org.junit.jupiter.api.Test;

/** The filter boxes of the transfers and of the files of a torrent find what the user means. */
class FilterByWordsTest {

  @Test
  void transfersAreFoundWithoutTheirAccents() {
    assertTrue(showsTransfer("cancion"));
    assertTrue(showsTransfer("ALEGRE cancion "));
    assertFalse(showsTransfer("cancion triste"));
  }

  @Test
  void anEmptyBoxOrItsHintShowsEveryTransfer() {
    assertTrue(showsTransfer(null));
    assertTrue(showsTransfer(""));
    assertTrue(showsTransfer(TransfersTab.FILTER_TEXT_HINT));
  }

  @Test
  void filesOfATorrentAreFoundWithoutTheirAccents() {
    assertTrue(showsFile("cancion"));
    assertTrue(showsFile("mp3 CANCIÓN"));
    assertFalse(showsFile("cancion flac"));
  }

  @Test
  void aRefreshUsesTheTextThatIsInTheBoxNow() {
    AtomicReference<String> box = new AtomicReference<>("mp3");
    TableRowSorter<DefaultTableModel> files = filesFilteredBy(box::get);
    assertEquals(1, files.getViewRowCount());

    box.set("flac"); // pasted with the mouse
    files.allRowsChanged();

    assertEquals(0, files.getViewRowCount());
  }

  private static boolean showsTransfer(String typed) {
    BTDownloadMediator.TransfersFilter filter = new BTDownloadMediator.TransfersFilter();
    filter.update(typed);
    BTDownloadDataLine line = new BTDownloadDataLine();
    line.setInitializeObject(named("Canción alegre"));
    return filter.allow(line);
  }

  private static boolean showsFile(String typed) {
    return filesFilteredBy(() -> typed).getViewRowCount() == 1;
  }

  private static TableRowSorter<DefaultTableModel> filesFilteredBy(Supplier<String> typed) {
    DefaultTableModel files =
        new DefaultTableModel(new Object[][] {{true, null, "Canción.mp3"}}, new Object[3]);
    TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(files);
    sorter.setRowFilter(PartialFilesDialog.filesNamed(typed));
    return sorter;
  }

  private static BTDownload named(String name) {
    return (BTDownload)
        Proxy.newProxyInstance(
            BTDownload.class.getClassLoader(),
            new Class<?>[] {BTDownload.class},
            (proxy, method, args) -> method.getName().equals("getDisplayName") ? name : null);
  }
}
