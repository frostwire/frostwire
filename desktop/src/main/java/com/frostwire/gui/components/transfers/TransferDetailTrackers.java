/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.gui.components.transfers;

import com.frostwire.gui.bittorrent.BittorrentDownload;
import com.frostwire.jlibtorrent.AnnounceEndpoint;
import com.frostwire.jlibtorrent.AnnounceEntry;
import com.frostwire.jlibtorrent.PeerInfo;
import com.frostwire.jlibtorrent.TorrentFlags;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.TorrentStatus;
import com.frostwire.jlibtorrent.swig.announce_endpoint;
import com.frostwire.jlibtorrent.swig.announce_infohash;
import com.frostwire.jlibtorrent.swig.torrent_flags_t;
import com.frostwire.util.Logger;
import com.frostwire.util.SafeText;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import net.miginfocom.swing.MigLayout;

/**
 * Trackers card of the transfer detail pane: a table of the torrent's trackers, with seeds, peers
 * and download counts, and the DHT, LSD and PEX announce sources. Read from libtorrent off the EDT.
 */
public final class TransferDetailTrackers extends JPanel
    implements TransferDetailComponent.TransferDetailPanel {
  private static final Logger LOG = Logger.getLogger(TransferDetailTrackers.class);
  private TransferDetailTrackersTableMediator tableMediator;

  TransferDetailTrackers() {
    super(new MigLayout("fillx, gap 0 0, insets 0 0 0 0"));
    // Defer table mediator creation to avoid EDT violation
    // JTable initialization triggers expensive UI updates (>2 second EDT block)
    SwingUtilities.invokeLater(
        () -> {
          tableMediator = new TransferDetailTrackersTableMediator();
          add(tableMediator.getComponent(), "growx, growy");
          revalidate();
          repaint();
        });
  }

  /**
   * Refreshes the trackers table for {@code btDownload}. Must be called off the EDT because it
   * reads libtorrent JNI state before posting the UI update to Swing.
   *
   * @param btDownload the selected torrent transfer, or {@code null}
   */
  @Override
  public void updateData(BittorrentDownload btDownload) {
    if (tableMediator == null || btDownload == null || btDownload.getDl() == null) {
      return;
    }
    try {
      TorrentHandle torrentHandle = btDownload.getDl().getTorrentHandle();
      if (torrentHandle == null) {
        return;
      }
      // Gather all JNI data off EDT
      TorrentStatus status = torrentHandle.status();
      List<PeerInfo> peerInfos = torrentHandle.peerInfo();
      List<AnnounceEntry> items = torrentHandle.trackers();
      TorrentInfo torrentInfo = torrentHandle.torrentFile();
      boolean isPrivate = torrentInfo != null && torrentInfo.isPrivate();
      boolean sessionOrTorrentPaused = btDownload.getDl().isPaused();

      // Build data holders off EDT
      List<TrackerItemHolder> announceEntries = new ArrayList<>();
      if (items != null && items.size() > 0) {
        int i = 0;
        for (AnnounceEntry item : items) {
          announceEntries.add(new TransferDetailTrackers.TrackerItemHolder(i++, item));
        }
      }
      int specialBaseOffset = announceEntries.size();
      TrackerItemHolder dhtTrackerItemHolder =
          getSpecialAnnounceEntry(
              SpecialAnnounceEntryType.DHT,
              status,
              peerInfos,
              sessionOrTorrentPaused,
              isPrivate,
              specialBaseOffset);
      TrackerItemHolder lsdTrackerItemHolder =
          getSpecialAnnounceEntry(
              SpecialAnnounceEntryType.LSD,
              status,
              peerInfos,
              sessionOrTorrentPaused,
              isPrivate,
              specialBaseOffset);
      TrackerItemHolder pexTrackerItemHolder =
          getSpecialAnnounceEntry(
              SpecialAnnounceEntryType.PEX,
              status,
              peerInfos,
              sessionOrTorrentPaused,
              isPrivate,
              specialBaseOffset);

      // Update table on EDT
      SwingUtilities.invokeLater(
          () -> {
            try {
              tableMediator.clearTable();
              for (TrackerItemHolder holder : announceEntries) {
                tableMediator.add(holder);
              }
              // gotta add them last and in reverse order so they appear at the top by default
              tableMediator.add(pexTrackerItemHolder);
              tableMediator.add(lsdTrackerItemHolder);
              tableMediator.add(dhtTrackerItemHolder);
            } catch (Throwable e) {
              LOG.error("Error updating trackers table UI: " + e.getMessage());
            }
          });
    } catch (Throwable e) {
      LOG.error("Error updating data: " + e.getMessage());
    }
  }

  /**
   * Builds a {@link TrackerItemHolder} row for one of the special peer-discovery sources (DHT, LSD,
   * or PEX).
   *
   * <p>The {@code isActive} state reflects whether the source is actually enabled and running for
   * the torrent (not paused at either the torrent or session level, not checking files/resume data
   * or finished/unknown; for PEX, non-private and without {@link TorrentFlags#DISABLE_PEX}), rather
   * than requiring a currently connected peer discovered through that source. The seed, peer, and
   * downloaded counters still tally currently connected peers attributed to that source.
   *
   * @param entryType which special source row to build (DHT, LSD, or PEX); must not be {@code null}
   * @param status the torrent's current libtorrent status snapshot, or {@code null}
   * @param peerInfosCopy snapshot of currently connected peers, or {@code null}
   * @param sessionPaused {@code true} if the torrent or BitTorrent session is paused
   * @param isPrivate {@code true} if the torrent's metadata marks it private (BEP 27)
   * @param baseOffset starting table row offset past the torrent's tracker entries
   * @return immutable row snapshot for the trackers table
   */
  static TrackerItemHolder getSpecialAnnounceEntry(
      SpecialAnnounceEntryType entryType,
      TorrentStatus status,
      List<PeerInfo> peerInfosCopy,
      boolean sessionPaused,
      boolean isPrivate,
      int baseOffset) {
    Objects.requireNonNull(entryType, "entryType");
    int seeds = 0;
    int peers = 0;
    long downloaded = 0;
    int trackerOffset = baseOffset;
    if (entryType == SpecialAnnounceEntryType.DHT) {
      trackerOffset += 2;
    } else if (entryType == SpecialAnnounceEntryType.LSD) {
      trackerOffset += 1;
    }
    if (peerInfosCopy != null && !peerInfosCopy.isEmpty()) {
      for (PeerInfo peer : peerInfosCopy) {
        byte PEER_SOURCE_FLAG_DHT = 2;
        boolean entryDHTMatchesSource =
            entryType == SpecialAnnounceEntryType.DHT
                && (peer.source() & PEER_SOURCE_FLAG_DHT) == PEER_SOURCE_FLAG_DHT;
        byte PEER_SOURCE_FLAG_LSD = 8;
        boolean entryLSDMatchesSource =
            entryType == SpecialAnnounceEntryType.LSD
                && (peer.source() & PEER_SOURCE_FLAG_LSD) == PEER_SOURCE_FLAG_LSD;
        byte PEER_SOURCE_FLAG_PEX = 4;
        boolean entryPEXMatchesSource =
            entryType == SpecialAnnounceEntryType.PEX
                && (peer.source() & PEER_SOURCE_FLAG_PEX) == PEER_SOURCE_FLAG_PEX;
        if (entryDHTMatchesSource || entryLSDMatchesSource || entryPEXMatchesSource) {
          int PEER_FLAG_SEED = 1024;
          if ((peer.flags() & PEER_FLAG_SEED) == PEER_FLAG_SEED) {
            seeds++;
          } else {
            peers++;
          }
          downloaded += peer.totalDownload();
        }
      }
    }
    boolean isActive = false;
    if (status != null) {
      torrent_flags_t flags = status.flags();
      boolean paused = sessionPaused || hasFlag(flags, TorrentFlags.PAUSED);
      boolean pexDisabled =
          entryType == SpecialAnnounceEntryType.PEX && hasFlag(flags, TorrentFlags.DISABLE_PEX);
      isActive =
          isSpecialAnnounceActive(
              entryType,
              status.state(),
              paused,
              status.announcingToDht(),
              status.announcingToLsd(),
              pexDisabled,
              isPrivate);
    }
    return new TrackerItemHolder(
        trackerOffset, isActive, seeds, peers, downloaded, entryType.name());
  }

  private static boolean hasFlag(torrent_flags_t flags, torrent_flags_t mask) {
    if (flags == null || mask == null) {
      return false;
    }
    torrent_flags_t masked = flags.and_(mask);
    try {
      return masked.nonZero();
    } finally {
      masked.delete();
    }
  }

  /**
   * Returns whether the given special announce source (DHT, LSD, or PEX) is active for a torrent
   * with the supplied status flags.
   */
  static boolean isSpecialAnnounceActive(
      SpecialAnnounceEntryType entryType,
      TorrentStatus.State state,
      boolean paused,
      boolean announcingToDht,
      boolean announcingToLsd,
      boolean pexDisabled,
      boolean isPrivate) {
    if (entryType == null
        || state == null
        || state == TorrentStatus.State.CHECKING_FILES
        || state == TorrentStatus.State.CHECKING_RESUME_DATA
        || state == TorrentStatus.State.FINISHED
        || state == TorrentStatus.State.UNKNOWN
        || paused) {
      return false;
    }
    switch (entryType) {
      case DHT:
        return announcingToDht;
      case LSD:
        return announcingToLsd;
      case PEX:
        return !isPrivate && !pexDisabled;
      default:
        return false;
    }
  }

  enum SpecialAnnounceEntryType {
    DHT,
    LSD,
    PEX
  }

  /**
   * Immutable snapshot of one tracker row, copied from libtorrent so the table never calls it.
   * {@code trackerOffset} is the tracker's position in the torrent's tracker list.
   */
  public static final class TrackerItemHolder {
    final int trackerOffset;
    final boolean isActive;
    final int seeds;
    final int peers;
    final long downloaded;
    final String url;

    TrackerItemHolder(
        int trackerOffset, boolean isActive, int seeds, int peers, long downloaded, String url) {
      this.trackerOffset = trackerOffset;
      this.isActive = isActive;
      this.seeds = seeds;
      this.peers = peers;
      this.downloaded = downloaded;
      this.url = SafeText.sanitize(url);
    }

    TrackerItemHolder(int trackerOffset, AnnounceEntry announceEntry) {
      int s = 0;
      int p = 0;
      long d = 0;
      boolean a = false;

      for (AnnounceEndpoint endPoint : announceEntry.endpoints()) {
        announce_endpoint announceEndpoint = endPoint.swig();

        announce_infohash infohashV1 = announceEndpoint.get_infohash_v1();
        announce_infohash infohashV2 = announceEndpoint.get_infohash_v2();

        if (infohashV1 != null) {
          s = Math.max(infohashV1.getScrape_complete(), s);
          p = Math.max(infohashV1.getScrape_incomplete(), p);
          d = Math.max(infohashV1.getScrape_downloaded(), d);
        }
        if (infohashV2 != null) {
          s = Math.max(infohashV2.getScrape_complete(), s);
          p = Math.max(infohashV2.getScrape_incomplete(), p);
          d = Math.max(infohashV2.getScrape_downloaded(), d);
        }

        if (!a && announceEndpoint.getEnabled()) {
          boolean v1IsWorking = infohashV1.getFails() == 0;
          boolean v2IsWorking = infohashV2.getFails() == 0;
          a = v1IsWorking || v2IsWorking;
        }
      }
      this.trackerOffset = trackerOffset;
      this.url = SafeText.sanitize(announceEntry.url());
      this.seeds = s;
      this.peers = p;
      this.downloaded = d;
      this.isActive = a;
    }

    @Override
    public int hashCode() {
      return trackerOffset;
    }

    @Override
    public boolean equals(Object obj) {
      return obj instanceof TrackerItemHolder
          && ((TrackerItemHolder) obj).trackerOffset == trackerOffset;
    }
  }
}
