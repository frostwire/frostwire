/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.search.FileSearchResult;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/**
 * A torrent found both by a regular search engine and by a distributed-search peer keeps one row,
 * and that row takes the peer's signed copy: only it names the peer the download endorses when it
 * finishes. Regular engines answer first, so the peer's copy used to be the one dropped, and no
 * download from search endorsed anyone.
 */
class TableRowFilteredModelDistributedSourceTest {

  private static final String HASH = "a918ba3a87a918ba3a87a918ba3a87a918ba3a87";
  private static final String PEER = "1b863b4eb26e66e88c53589c";

  @Test
  void aShownRowTakesThePeersCopy() {
    TableRowFilteredModel model = new TableRowFilteredModel(line -> true);
    SearchResultDataLine line = add(model, result(HASH, null));
    int[] events = {0};
    model.addTableModelListener(e -> events[0]++);

    UISearchResult peers = result(HASH, PEER);
    assertTrue(model.preferDistributedSource(HASH, peers));

    assertSame(peers, line.getInitializeObject());
    assertEquals(1, model.getRowCount(), "still one row");
    assertEquals(1, events[0], "the row is repainted");
  }

  @Test
  void aFilteredOutRowTakesThePeersCopyToo() {
    AtomicBoolean shown = new AtomicBoolean(false);
    TableRowFilteredModel model = new TableRowFilteredModel(line -> shown.get());
    SearchResultDataLine line = new SearchResultDataLine(model.getColumns());
    line.initialize(result(HASH, null));
    model.add(line, 0);
    assertEquals(0, model.getRowCount());

    UISearchResult peers = result(HASH, PEER);
    assertTrue(model.preferDistributedSource(HASH, peers));
    assertSame(peers, line.getInitializeObject());

    shown.set(true);
    model.filtersChanged();
    assertSame(peers, model.get(0).getInitializeObject(), "shown again as the peer's copy");
  }

  @Test
  void aRowThatAlreadyNamesAPeerKeepsIt() {
    TableRowFilteredModel model = new TableRowFilteredModel(line -> true);
    UISearchResult first = result(HASH, PEER);
    SearchResultDataLine line = add(model, first);

    assertFalse(model.preferDistributedSource(HASH, result(HASH, "ff00ff00")));
    assertSame(first, line.getInitializeObject(), "the first peer keeps the credit");
  }

  @Test
  void anotherTorrentIsLeftAlone() {
    TableRowFilteredModel model = new TableRowFilteredModel(line -> true);
    UISearchResult other = result("0000000000000000000000000000000000000000", null);
    SearchResultDataLine line = add(model, other);

    assertFalse(model.preferDistributedSource(HASH, result(HASH, PEER)));
    assertSame(other, line.getInitializeObject());
  }

  @Test
  void aCopyWithoutAPeerReplacesNothing() {
    TableRowFilteredModel model = new TableRowFilteredModel(line -> true);
    UISearchResult first = result(HASH, null);
    SearchResultDataLine line = add(model, first);

    assertFalse(model.preferDistributedSource(HASH, result(HASH, null)));
    assertSame(first, line.getInitializeObject());
  }

  @Test
  void hashesMatchWhateverTheirCase() {
    TableRowFilteredModel model = new TableRowFilteredModel(line -> true);
    SearchResultDataLine line = add(model, result(HASH.toUpperCase(), null));

    UISearchResult peers = result(HASH, PEER);
    assertTrue(model.preferDistributedSource(HASH, peers));
    assertSame(peers, line.getInitializeObject());
    // Sorting looks the selected rows up again: -1 threw when a Lite search ended
    assertEquals(0, model.getRow(line), "the row is still found");
  }

  private static SearchResultDataLine add(TableRowFilteredModel model, UISearchResult result) {
    SearchResultDataLine line = new SearchResultDataLine(model.getColumns());
    line.initialize(result);
    model.add(line, model.getRowCount());
    return line;
  }

  /** A torrent result with info hash {@code hash}, from peer {@code peerHex} or from an engine. */
  private static UISearchResult result(String hash, String peerHex) {
    FileSearchResult file =
        (FileSearchResult)
            Proxy.newProxyInstance(
                FileSearchResult.class.getClassLoader(),
                new Class<?>[] {FileSearchResult.class},
                (proxy, method, args) -> defaultValue(method.getReturnType()));
    return (UISearchResult)
        Proxy.newProxyInstance(
            UISearchResult.class.getClassLoader(),
            new Class<?>[] {UISearchResult.class},
            (proxy, method, args) -> {
              switch (method.getName()) {
                case "getSearchResult":
                  return file;
                case "getHash":
                  return hash;
                case "getDistributedSourcePeerHex":
                  return peerHex;
                case "getFilename":
                case "getDisplayName":
                  return "file.mp4";
                case "getExtension":
                  return "mp4";
                case "equals":
                  return proxy == args[0];
                case "hashCode":
                  return System.identityHashCode(proxy);
                case "toString":
                  return hash + "/" + peerHex;
                default:
                  break;
              }
              return defaultValue(method.getReturnType());
            });
  }

  private static Object defaultValue(Class<?> type) {
    if (type == boolean.class) {
      return false;
    }
    if (type == int.class) {
      return 0;
    }
    if (type == long.class) {
      return 0L;
    }
    if (type == double.class) {
      return 0d;
    }
    if (type == float.class) {
      return 0f;
    }
    return null;
  }
}
