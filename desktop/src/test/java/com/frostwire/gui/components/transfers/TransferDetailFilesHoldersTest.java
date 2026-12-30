/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.bittorrent.BTDownloadItem;
import com.frostwire.mcp.desktop.adapters.TestTransfers;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The rows of the Files tab, rebuilt every few seconds while a torrent downloads. */
class TransferDetailFilesHoldersTest {

  @TempDir Path dir;

  @Test
  void theRowsAskForTheProgressOfAllFilesOnce() throws Exception {
    TestTransfers.Download torrent =
        TestTransfers.download(TestTransfers.torrent(dir, "album", 1_000, 2_000, 3_000), dir);
    torrent.handle().progress = new long[] {1_000, 500, 0};
    torrent.handle().priorities = new int[] {4, 7, 0};

    List<TransferDetailFiles.TransferItemHolder> rows =
        TransferDetailFiles.holders(torrent.download().getItems());

    assertEquals(1, torrent.handle().progressReads);
    assertEquals(List.of(100, 25, 0), rows.stream().map(row -> row.progress).toList());
    assertEquals(List.of(true, false, false), rows.stream().map(row -> row.complete).toList());
    assertEquals(List.of(4, 7, 0), rows.stream().map(row -> row.priority).toList());
    assertTrue(rows.get(2).skipped);
    assertInstanceOf(
        BTDownloadItem.class, rows.get(1).transferItem, "the menu changes this file's priority");
  }

  @Test
  void aFileNobodyTouchedReadsNormalAndTheLowestLevelLow() throws Exception {
    TestTransfers.Download torrent =
        TestTransfers.download(
            TestTransfers.torrent(dir, "album", 1_000, 2_000, 3_000, 4_000), dir);
    torrent.handle().priorities = new int[] {4, 1, 7, 0};

    List<Object> names = new ArrayList<>();
    for (TransferDetailFiles.TransferItemHolder row :
        TransferDetailFiles.holders(torrent.download().getItems())) {
      TransferDetailFilesDataLine line = new TransferDetailFilesDataLine();
      line.initialize(row);
      names.add(line.getValueAt(6));
    }

    assertEquals(List.of("Normal", "Low", "High", "Don't Download"), names);
  }
}
