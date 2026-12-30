/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.icebridge;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.search.relay.CatalogBrowser;
import com.frostwire.search.relay.DistributedSearchTransport;
import com.frostwire.search.relay.IdentityKeys;
import com.frostwire.search.relay.RemoteIndexFetcher;
import com.frostwire.search.relay.RemoteIndexFetcher.RemoteTorrentEntry;
import com.frostwire.util.Logger;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.GUIUtils;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.search.DesktopSearchEngines;
import java.text.NumberFormat;
import java.util.Collections;
import java.util.List;

/**
 * The torrents a peer shares, as far as this computer could fetch them.
 *
 * @param entries the torrents; empty when the peer shares none, or could not be asked
 * @param complete false when the peer may share more than {@code entries}, or could not be asked
 */
public record PeerCatalog(List<RemoteTorrentEntry> entries, boolean complete) {

  private static final Logger LOG = Logger.getLogger(PeerCatalog.class);
  private static final int FETCH_TIMEOUT_MS = 8000;

  /** An invisible mark that keeps the plus sign after its number in Arabic and Hebrew. */
  private static final String LEFT_TO_RIGHT = "\u200e";

  /**
   * Fetches what {@code peerPub} shares: over the mesh first, which also reaches peers behind a
   * NAT, then from the short index it publishes on the DHT. Blocks; never throws.
   */
  public static PeerCatalog fetch(byte[] peerPub) {
    CatalogBrowser.Catalog answer = browseMesh(peerPub);
    return answer.complete() || !answer.entries().isEmpty()
        ? new PeerCatalog(answer.entries(), answer.complete())
        : new PeerCatalog(fetchFromDht(peerPub), false);
  }

  /** The number of torrents, their files and their size, or that nothing could be fetched. */
  public String summary() {
    if (entries.isEmpty() && !complete) {
      return I18n.tr("Could not fetch peer catalog (peer may be offline)");
    }
    return String.join(
        "  \u00b7  ",
        total(I18n.tr("Shared Torrents"), count(entries.size())),
        total(I18n.tr("Files"), count(totalFiles())),
        total(I18n.tr("Total size"), GUIUtils.getBytesInHuman(totalBytes())));
  }

  private String total(String label, String value) {
    return label + ": " + (complete ? value : LEFT_TO_RIGHT + value + "+" + LEFT_TO_RIGHT);
  }

  private static String count(long number) {
    return NumberFormat.getIntegerInstance(GUIMediator.getLocale()).format(number);
  }

  long totalFiles() {
    return entries.stream().mapToLong(entry -> Math.max(0, entry.fileCount())).sum();
  }

  /** A double, because the sizes come from the peer and could overflow a long. */
  double totalBytes() {
    return entries.stream().mapToDouble(entry -> Math.max(0, entry.sizeBytes())).sum();
  }

  private static CatalogBrowser.Catalog browseMesh(byte[] pub) {
    try {
      DistributedSearchTransport transport = DesktopSearchEngines.distributed().searchTransport();
      IdentityKeys identity = DesktopSearchEngines.distributed().identity();
      if (transport == null || identity == null) {
        return new CatalogBrowser.Catalog(Collections.emptyList(), false);
      }
      return new CatalogBrowser(identity, transport).browse(pub, FETCH_TIMEOUT_MS);
    } catch (Throwable t) {
      LOG.debug("peer catalog mesh fetch failed", t);
      return new CatalogBrowser.Catalog(Collections.emptyList(), false);
    }
  }

  private static List<RemoteTorrentEntry> fetchFromDht(byte[] pub) {
    try {
      RemoteIndexFetcher fetcher =
          new RemoteIndexFetcher(new RemoteIndexFetcher.DhtIndexSource(BTEngine.getInstance()));
      List<RemoteTorrentEntry> entries = fetcher.fetchCatalog(pub);
      return entries == null ? Collections.emptyList() : entries;
    } catch (Throwable t) {
      LOG.debug("peer catalog DHT fetch failed", t);
      return Collections.emptyList();
    }
  }
}
