/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import com.frostwire.bittorrent.BTDownload;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.mcp.desktop.adapters.TransferAdapter;
import com.frostwire.search.relay.IdentityKeys;
import com.frostwire.search.relay.IndexAnnouncementPublisher;
import com.frostwire.search.relay.LocalIndex;
import com.frostwire.search.relay.ShareVisibilityPolicy;
import com.frostwire.transfers.TransferState;
import com.limegroup.gnutella.settings.SearchEnginesSettings;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Public shares must still be active, non-private transfers with full metadata. Local history
 * preferences never authorize publication to peers.
 */
public final class BtTransferShareVisibility implements ShareVisibilityPolicy {

  /**
   * The policy wired to the live settings (IceBridge enabled, public catalog on) and to the
   * libtorrent transfers of the running engine.
   */
  public static final BtTransferShareVisibility INSTANCE =
      new BtTransferShareVisibility(
          SearchEnginesSettings.ICEBRIDGE_ENABLED::getValue,
          SearchEnginesSettings.ICEBRIDGE_PUBLIC_CATALOG::getValue,
          BtTransferShareVisibility::transferStatus,
          BtTransferShareVisibility::seedingHashes,
          BtTransferShareVisibility::registeredStatus);

  /**
   * Policy for the public catalog announcements: a torrent is visible only while it is {@code
   * SEEDING}, not paused, not private, has valid metadata, and both IceBridge and the public
   * catalog setting are on.
   */
  public static final ShareVisibilityPolicy CATALOG = INSTANCE.catalog;

  /**
   * Policy for local search: every torrent is visible when the "include inactive" setting is on,
   * otherwise only active transfers (downloading or seeding, not paused, not private, valid
   * metadata).
   */
  public static final ShareVisibilityPolicy LOCAL =
      infoHashHex ->
          SearchEnginesSettings.LOCAL_SEARCH_INCLUDE_INACTIVE.getValue()
              || isActiveTransfer(transferStatus(infoHashHex));

  private final ShareVisibilityPolicy catalog;
  private final BooleanSupplier enabled;
  private final BooleanSupplier publicCatalog;
  private final Function<String, TransferStatus> transfers;

  <T> BtTransferShareVisibility(
      BooleanSupplier enabled,
      BooleanSupplier publicCatalog,
      Function<String, TransferStatus> transfers,
      Supplier<Map<String, T>> seeds,
      Function<T, TransferStatus> recheck) {
    this.enabled = enabled;
    this.publicCatalog = publicCatalog;
    this.transfers = transfers;
    this.catalog =
        ShareVisibilityPolicy.catalog(
            this::isCatalogVisible,
            () -> {
              if (!enabled.getAsBoolean() || !publicCatalog.getAsBoolean())
                return new Catalog(Set.of(), this::isCatalogVisible);
              Map<String, T> live = seeds.get();
              return new Catalog(
                  live.keySet(),
                  hash -> isVisible(hash, true, key -> recheck.apply(live.get(key))));
            });
  }

  /** Shared by startup and behavioral tests; consent is read again on every publication. */
  public IndexAnnouncementPublisher createCatalogPublisher(
      LocalIndex index, IdentityKeys identity) {
    return new IndexAnnouncementPublisher(index, identity, catalog);
  }

  @Override
  public boolean isVisible(String infoHashHex) {
    return isVisible(infoHashHex, false, transfers);
  }

  boolean isCatalogVisible(String infoHashHex) {
    return isVisible(infoHashHex, true, transfers);
  }

  private boolean isVisible(
      String infoHashHex, boolean catalog, Function<String, TransferStatus> lookup) {
    try {
      if (infoHashHex == null
          || infoHashHex.isEmpty()
          || !enabled.getAsBoolean()
          || (catalog && !publicCatalog.getAsBoolean())) {
        return false;
      }
      TransferStatus status = lookup.apply(infoHashHex);
      return (catalog ? isCatalogSeed(status) : isActiveTransfer(status))
          && enabled.getAsBoolean()
          && (!catalog || publicCatalog.getAsBoolean());
    } catch (Throwable unavailable) {
      return false;
    }
  }

  private static boolean isCatalogSeed(TransferStatus status) {
    return isActiveTransfer(status) && status.state() == TransferState.SEEDING;
  }

  private static Map<String, BTDownload> seedingHashes() {
    var seeds = new HashMap<String, BTDownload>();
    for (BTDownload dl : TransferAdapter.getAllDownloads()) {
      if (!isCatalogSeed(transferStatus(dl))) continue;
      String hash = dl.getV1InfoHash();
      if (hash != null) seeds.put(hash.toLowerCase(Locale.ROOT), dl);
    }
    return seeds;
  }

  private static TransferStatus registeredStatus(BTDownload dl) {
    TransferStatus status = transferStatus(dl);
    return status != null && TransferAdapter.isRegistered(dl) ? status : null;
  }

  private static boolean isActiveTransfer(TransferStatus status) {
    return status != null
        && !status.paused()
        && status.metadataValid()
        && !status.privateTorrent()
        && (status.state() == TransferState.SEEDING || status.state() == TransferState.DOWNLOADING);
  }

  record TransferStatus(
      TransferState state, boolean paused, boolean metadataValid, boolean privateTorrent) {}

  private static TransferStatus transferStatus(String infoHashHex) {
    if (infoHashHex == null || infoHashHex.isEmpty()) {
      return null;
    }
    try {
      BTDownload dl = TransferAdapter.findDownload(infoHashHex);
      TransferStatus status = transferStatus(dl);
      return status != null && TransferAdapter.findDownload(infoHashHex) == dl ? status : null;
    } catch (Throwable unavailable) {
      return null;
    }
  }

  private static TransferStatus transferStatus(BTDownload dl) {
    try {
      if (dl == null) {
        return null;
      }
      // Must have full .torrent / info-dict in session.
      TorrentHandle th = dl.getTorrentHandle();
      if (th == null || !th.isValid()) {
        return null;
      }
      TorrentInfo ti = th.torrentFile();
      if (ti == null) {
        return null;
      }
      return new TransferStatus(dl.getState(), dl.isPaused(), ti.isValid(), ti.isPrivate());
    } catch (Throwable t) {
      return null;
    }
  }
}
