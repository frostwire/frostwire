/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class FilesJsonTest {

  @Test
  void singleFileSkipsNameField() {
    String json = FilesJson.minimal(1, 1024);
    assertEquals("[{\"size\":1024}]", json);
  }

  @Test
  void multiFileIncludesNameField() {
    String json = FilesJson.minimal(2, 1000);
    assertEquals("[{\"size\":500,\"path\":\"a.bin\"}]", json);
  }

  @Test
  void zeroOrNegativeFileCountIsClampedToOne() {
    assertEquals("[{\"size\":0}]", FilesJson.minimal(0, 0));
    assertEquals("[{\"size\":0}]", FilesJson.minimal(-3, 0));
  }

  @Test
  void aListCutOffAfterTheLastFileItMayReturnKeepsThem() {
    String two = "[{\"path\":\"a\",\"size\":1},{\"path\":\"b\",\"size\":2}";
    List<FilesJson.FileEntry> files =
        List.of(new FilesJson.FileEntry("a", 1), new FilesJson.FileEntry("b", 2));
    for (String tail :
        List.of("", "]", ",", "}", ",{\"path\":", ",{\"path\":\"c\"}]", "] garbage")) {
      assertEquals(files, FilesJson.parse(two + tail, 2), "tail: " + tail);
    }
    assertEquals(List.of(), FilesJson.parse(two, 3), "cut off before the cap");
    assertEquals(files, FilesJson.parse(two + "]", 3));
  }
}
