/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.search;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The row of each search result, and what adding one costs. */
class TableRowFilteredModelRowsTest {

  private final AtomicBoolean onlyEven = new AtomicBoolean();
  private final TableRowFilteredModel model =
      new TableRowFilteredModel(line -> !onlyEven.get() || line.getSeeds() % 2 == 0);

  @BeforeAll
  static void headless() {
    System.setProperty("java.awt.headless", "true");
  }

  private static StubUISearchResult result(int i) {
    return new StubUISearchResult(i + ".mp3", "mp3", 1, i, "Archive");
  }

  private static void assertRows(TableRowFilteredModel model) {
    for (int row = 0; row < model.getRowCount(); row++) {
      assertEquals(row, model.getRow(model.get(row)));
    }
  }

  @Test
  void addingAResultLeavesTheOthersAlone() {
    List<StubUISearchResult> results = new ArrayList<>();
    for (int i = 0; i < 300; i++) {
      StubUISearchResult result = result(i);
      model.add(result.line(), 0);
      results.forEach(other -> other.hashReads = 0);
      model.add(result(1_000 + i).line(), 0);
      assertEquals(0, results.stream().mapToInt(other -> other.hashReads).sum(), "result " + i);
      results.add(result);
    }
  }

  @Test
  void everyLineIsFoundAtItsRowWhateverHappens() {
    List<SearchResultDataLine> lines = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      lines.add(result(i).line());
      model.add(lines.get(i), i / 2);
    }
    assertRows(model);

    SearchResultDataLine removed = model.get(7);
    model.remove(7);
    assertEquals(-1, model.getRow(removed));
    assertEquals(19, model.getTotalResults());
    assertRows(model);

    model.addSorted(removed);
    model.sort(SearchTableColumns.COUNT_IDX);
    model.filtersChanged(); // sorts at once, the line above only in the background
    for (int i = 0; i < 20; i++) {
      assertEquals(i, model.getRow(lines.get(i)), "sorted by seeds");
    }

    onlyEven.set(true);
    model.filtersChanged();
    assertEquals(10, model.getRowCount());
    assertEquals(20, model.getTotalResults(), "hidden results count");
    assertRows(model);
    assertEquals(-1, model.getRow(lines.get(3)), "a hidden line has no row");
    assertArrayEquals(
        new int[] {2, -1, 0}, model.getRows(List.of(lines.get(4), lines.get(3), lines.get(0))));
  }

  @Test
  void anEmptiedTableHasNoResults() {
    onlyEven.set(true);
    model.add(result(1).line(), 0);
    model.add(result(2).line(), 0);
    assertEquals(2, model.getTotalResults());
    model.clear();
    assertEquals(0, model.getTotalResults());
  }
}
