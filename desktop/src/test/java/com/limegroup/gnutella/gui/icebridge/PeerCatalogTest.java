/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.icebridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.search.relay.RemoteIndexFetcher.RemoteTorrentEntry;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.GUIUtils;
import java.text.NumberFormat;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The totals shown for the torrents that a peer shares. */
class PeerCatalogTest {

  private static final long GB = 1024L * 1024 * 1024;

  private static RemoteTorrentEntry torrent(long size, int files) {
    return new RemoteTorrentEntry("d8e8fca2dc0f896fd7cb4cb0031ba24900000000", "a", size, files);
  }

  @Test
  void theSummaryAddsUpTheFilesAndSizesOfAllTorrents() {
    PeerCatalog catalog =
        new PeerCatalog(List.of(torrent(20 * GB, 1200), torrent(30 * GB, 34)), true);

    assertEquals(
        "Shared Torrents: 2  \u00b7  Files: "
            + NumberFormat.getIntegerInstance(GUIMediator.getLocale()).format(1234)
            + "  \u00b7  Total size: "
            + GUIUtils.getBytesInHuman(50.0 * GB),
        catalog.summary());
  }

  @Test
  void aListThatMayGoOnShowsItsTotalsAsMinimums() {
    PeerCatalog catalog = new PeerCatalog(List.of(torrent(20 * GB, 3)), false);

    assertEquals(
        "Shared Torrents: 1+  \u00b7  Files: 3+  \u00b7  Total size: "
            + GUIUtils.getBytesInHuman(20.0 * GB)
            + "+",
        catalog.summary().replace("\u200e", ""));
    assertTrue(catalog.summary().endsWith("+\u200e"), "the plus stays after its number");
  }

  @Test
  void aPeerThatSharesNothingIsNotShownAsOffline() {
    assertTrue(new PeerCatalog(List.of(), true).summary().startsWith("Shared Torrents: 0"));
  }

  @Test
  void numbersMadeUpByAPeerDoNotTurnTheTotalsNegative() {
    PeerCatalog catalog =
        new PeerCatalog(
            List.of(
                torrent(Long.MAX_VALUE, Integer.MAX_VALUE),
                torrent(Long.MAX_VALUE, Integer.MAX_VALUE),
                torrent(-5, -5)),
            true);

    assertEquals(2.0 * Long.MAX_VALUE, catalog.totalBytes());
    assertEquals(2L * Integer.MAX_VALUE, catalog.totalFiles());
  }

  @Test
  void withoutTorrentsItSaysThatTheListCouldNotBeFetched() {
    assertEquals(
        "Could not fetch peer catalog (peer may be offline)",
        new PeerCatalog(List.of(), false).summary());
  }
}
