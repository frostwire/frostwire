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

import com.frostwire.jlibtorrent.TorrentInfo;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;
import org.junit.jupiter.api.Test;

/**
 * The file selection dialog read its torrent through jlibtorrent on the EDT: two JNI calls per file
 * when built, and the file count on every table row count (Icebase #d83c2b866deb,
 * frostwire/frostwire#1473). It now gets the title and file list read beforehand, off the EDT.
 */
class PartialFilesDialogContentsTest {

  /** A two-file torrent: "pack/a.txt" (3 bytes) and "pack/sub/b.mp3" (5 bytes). */
  private static final String TWO_FILES =
      "d4:infod5:filesld6:lengthi3e4:pathl5:a.txteed6:lengthi5e4:pathl3:sub5:b.mp3eee"
          + "4:name4:pack12:piece lengthi16384e6:pieces20:xxxxxxxxxxxxxxxxxxxxee";

  @Test
  void contentsHoldTheTitleAndEveryFile() {
    TorrentInfo torrent = TorrentInfo.bdecode(TWO_FILES.getBytes(StandardCharsets.US_ASCII));

    PartialFilesDialog.Contents contents = PartialFilesDialog.contentsOf(torrent);

    assertEquals("pack", contents.title());
    assertEquals(2, contents.files().length);
    assertTrue(contents.files()[0].path.endsWith("a.txt"), contents.files()[0].path);
    assertEquals(3, contents.files()[0].size);
    assertTrue(contents.files()[1].path.endsWith("b.mp3"), contents.files()[1].path);
    assertEquals(5, contents.files()[1].size);
    assertTrue(contents.files()[0].selected, "every file starts selected");
    assertTrue(contents.fileWidthCandidates().length > 0);
    assertTrue(contents.fileWidthCandidates().length <= PartialFilesDialog.MAX_WIDTH_CANDIDATES);
    assertTrue(contents.typeWidthCandidates().length > 0);
    assertTrue(contents.typeWidthCandidates().length <= PartialFilesDialog.MAX_WIDTH_CANDIDATES);
  }

  @Test
  void largeTorrentChoosesBoundedWidthCandidatesKeepingLongAndWideNames() {
    TorrentFileInfo[] files = new TorrentFileInfo[10_000];
    for (int i = 0; i < files.length; i++) {
      files[i] = new TorrentFileInfo("pack/file_" + i + ".bin", i + 1L, true);
    }
    String longNarrow = "pack/" + "i".repeat(90) + ".txt";
    String shorterWide = "pack/" + "W".repeat(70) + ".mp3";
    String cjk = "pack/" + "日本語のテスト".repeat(8) + ".mkv";
    files[100] = new TorrentFileInfo(longNarrow, 10L, true);
    files[5_000] = new TorrentFileInfo(shorterWide, 20L, true);
    files[9_500] = new TorrentFileInfo(cjk, 30L, true);

    String[] fileCandidates = PartialFilesDialog.fileWidthCandidates(files);
    String[] typeCandidates = PartialFilesDialog.typeWidthCandidates(files);

    assertTrue(fileCandidates.length <= PartialFilesDialog.MAX_WIDTH_CANDIDATES);
    assertTrue(typeCandidates.length <= PartialFilesDialog.MAX_WIDTH_CANDIDATES);
    List<String> chosen = List.of(fileCandidates);
    assertTrue(chosen.contains(longNarrow), "kept longest narrow name");
    assertTrue(chosen.contains(shorterWide), "kept shorter wide Latin name");
    assertTrue(chosen.contains(cjk), "kept wide ideographic name");
  }

  @Test
  void applyPreferredWidthMeasuresAtMostMaxCandidatesWithoutScanningModel() {
    AtomicInteger modelReads = new AtomicInteger();
    JTable table =
        new JTable(
            new AbstractTableModel() {
              @Override
              public int getRowCount() {
                return 10_000;
              }

              @Override
              public int getColumnCount() {
                return 4;
              }

              @Override
              public Object getValueAt(int rowIndex, int columnIndex) {
                modelReads.incrementAndGet();
                return "row-" + rowIndex;
              }
            });
    String[] tooMany = new String[50];
    for (int i = 0; i < tooMany.length; i++) {
      tooMany[i] = "file_" + i;
    }
    String wide = "W".repeat(40);
    tooMany[0] = wide;
    int expected = Math.min(table.getFontMetrics(table.getFont()).stringWidth(wide), 620) + 10;

    int measured = PartialFilesDialog.applyPreferredWidth(table, 2, tooMany, 620, 10);

    assertEquals(PartialFilesDialog.MAX_WIDTH_CANDIDATES, measured);
    assertEquals(0, modelReads.get(), "width calculation must not scan table rows");
    assertEquals(expected, table.getColumnModel().getColumn(2).getPreferredWidth());
  }

  @Test
  void theDialogKeepsNoTorrentAndBothCallersReadItsContentsFirst() throws IOException {
    String dialog = source("PartialFilesDialog.java");
    assertFalse(dialog.contains("privatefinalTorrentInfo"), "the dialog keeps a TorrentInfo");
    assertTrue(
        dialog.contains("PartialFilesDialog(JFrameframe,Contentscontents,Stringname)"),
        "the dialog is built from Contents");

    String mediator = source("BTDownloadMediator.java");
    String read =
        mediator.substring(
            mediator.indexOf("privatestaticOpenedTorrentFilereadTorrentFile("),
            mediator.indexOf("static<T>voidreadThenShow("));
    assertTrue(read.contains("PartialFilesDialog.contentsOf("), "read on the background queue");

    String fetcher = source("TorrentFetcherDownload.java");
    String download = fetcher.substring(fetcher.indexOf("privatevoiddownloadTorrent("));
    int contents = download.indexOf("PartialFilesDialog.contentsOf(");
    int onEdt = download.indexOf("GUIMediator.safeInvokeLater(");
    assertTrue(contents >= 0 && contents < onEdt, "read on the fetcher's thread, before the EDT");
  }

  @Test
  void tablePaintDoesNotScanAllRowsWithAdjustColumnWidth() throws IOException {
    String dialog = source("PartialFilesDialog.java");
    assertFalse(
        dialog.contains("GUIUtils.adjustColumnWidth("),
        "PartialFilesDialog still scans all rows with GUIUtils.adjustColumnWidth on the EDT");
  }

  private static String source(String file) throws IOException {
    return Files.readString(Path.of("src/main/java/com/frostwire/gui/bittorrent/" + file))
        .replaceAll("\\s+", "");
  }
}
