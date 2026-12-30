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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.gui.components.transfers.TransferDetailTrackers.SpecialAnnounceEntryType;
import com.frostwire.gui.components.transfers.TransferDetailTrackers.TrackerItemHolder;
import com.frostwire.jlibtorrent.PeerInfo;
import com.frostwire.jlibtorrent.TorrentFlags;
import com.frostwire.jlibtorrent.TorrentStatus;
import com.frostwire.jlibtorrent.swig.peer_info;
import com.frostwire.jlibtorrent.swig.torrent_flags_t;
import com.frostwire.jlibtorrent.swig.torrent_status;
import com.limegroup.gnutella.gui.I18n;
import java.awt.Color;
import java.util.List;
import java.util.stream.IntStream;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Regression tests for {@link TransferDetailTrackers#getSpecialAnnounceEntry}: verifies that the
 * PEX row reflects whether PEX is actually enabled on the torrent rather than requiring a currently
 * connected peer discovered via PEX, and checks DHT/LSD/paused/session-paused/private/checking edge
 * cases and peer-source counting.
 */
class TransferDetailTrackersTest {

  @Test
  void trackerStatusKeepsSortableLabelsAndReusesThemedBadges() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          TransferDetailTrackersDataLine.installStatusRenderer();
          var line = new TransferDetailTrackersDataLine();
          var renderer = line.getColumn(1).getCellRenderer();
          JTable table = new JTable(1, 2);
          for (Color background : new Color[] {Color.WHITE, Color.DARK_GRAY}) {
            table.setBackground(background);
            for (boolean active : new boolean[] {true, false}) {
              line.initialize(new TrackerItemHolder(0, active, 0, 0, 0, "DHT"));
              Object label = line.getValueAt(1);
              assertEquals(active ? I18n.tr("Active") : I18n.tr("Inactive"), label);
              var cell = renderer.getTableCellRendererComponent(table, label, !active, false, 0, 1);
              Color ink = cell.getForeground();
              assertEquals(active, ink.getGreen() > ink.getBlue());
            }
          }
        });
  }

  /** The rows were made again every few seconds, which lost the selection. */
  @Test
  void theSelectedTrackerStaysSelectedWhileItsNumbersChange() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          var mediator = new Mediator();
          mediator.showTrackers(trackers(1, "udp://a", "udp://b", "DHT"));
          assertEquals(List.of("DHT", "udp://b", "udp://a"), urls(mediator));
          mediator.table().setRowSelectionInterval(1, 1);

          mediator.showTrackers(trackers(2, "udp://a", "udp://b", "DHT"));

          assertEquals(1, mediator.table().getSelectedRow());
          assertEquals(List.of("DHT", "udp://b", "udp://a"), urls(mediator));
          assertEquals(2, mediator.table().getValueAt(1, 2));

          mediator.showTrackers(trackers(1, "udp://c", "udp://b", "DHT"));

          assertEquals(-1, mediator.table().getSelectedRow(), "other trackers");
          assertEquals(List.of("DHT", "udp://b", "udp://c"), urls(mediator));

          mediator.showTrackers(trackers(1, "udp://c", "udp://b", "udp://b", "DHT"));

          assertEquals(List.of("DHT", "udp://b", "udp://b", "udp://c"), urls(mediator));
        });
  }

  private static final class Mediator extends TransferDetailTrackersTableMediator {
    Mediator() {
      super("TRANSFER_DETAIL_TRACKERS_TEST");
    }

    JTable table() {
      return TABLE;
    }
  }

  private static List<TrackerItemHolder> trackers(int seeds, String... urls) {
    return IntStream.range(0, urls.length)
        .mapToObj(i -> new TrackerItemHolder(i, true, seeds, 0, 0, urls[i]))
        .toList();
  }

  private static List<Object> urls(Mediator mediator) {
    JTable table = mediator.table();
    return IntStream.range(0, table.getRowCount())
        .mapToObj(row -> table.getValueAt(row, 0))
        .toList();
  }

  private static final class ManagedStatus implements AutoCloseable {
    final torrent_status raw;
    final TorrentStatus status;
    private final torrent_flags_t ownedFlags;

    ManagedStatus(
        torrent_status.state_t state,
        torrent_flags_t borrowedFlags,
        boolean announcingToDht,
        boolean announcingToLsd) {
      this.raw = new torrent_status();
      this.raw.setState(state);
      if (borrowedFlags != null) {
        this.ownedFlags = null;
        this.raw.setFlags(borrowedFlags);
      } else {
        this.ownedFlags = new torrent_flags_t();
        this.raw.setFlags(this.ownedFlags);
      }
      this.raw.setAnnouncing_to_dht(announcingToDht);
      this.raw.setAnnouncing_to_lsd(announcingToLsd);
      this.status = new TorrentStatus(this.raw);
    }

    @Override
    public void close() {
      raw.delete();
      if (ownedFlags != null) {
        ownedFlags.delete();
      }
    }
  }

  /**
   * Regression test: a seeding public torrent with 0 connected peers must still report PEX as
   * active when {@link TorrentFlags#DISABLE_PEX} is not set.
   */
  @Test
  void pexIsActiveForSeedingPublicTorrentWithZeroConnectedPeers() {
    try (ManagedStatus seeding =
        new ManagedStatus(torrent_status.state_t.seeding, null, true, true)) {
      TrackerItemHolder pex =
          TransferDetailTrackers.getSpecialAnnounceEntry(
              SpecialAnnounceEntryType.PEX, seeding.status, List.of(), false, false, 3);

      assertEquals("PEX", pex.url);
      assertEquals(3, pex.trackerOffset);
      assertTrue(
          pex.isActive, "PEX must be active for an unpaused public torrent even with 0 peers");
      assertEquals(0, pex.seeds);
      assertEquals(0, pex.peers);
    }
  }

  @Test
  void pexIsInactiveWhenDisablePexFlagIsSetEvenWithConnectedPexPeers() {
    peer_info rawPeer = new peer_info();
    try (ManagedStatus disabled =
        new ManagedStatus(torrent_status.state_t.seeding, TorrentFlags.DISABLE_PEX, true, true)) {
      rawPeer.setSource(peer_info.pex);
      rawPeer.setTotal_download(4096L);
      PeerInfo pexPeer = new PeerInfo(rawPeer);

      TrackerItemHolder pex =
          TransferDetailTrackers.getSpecialAnnounceEntry(
              SpecialAnnounceEntryType.PEX, disabled.status, List.of(pexPeer), false, false, 0);

      assertFalse(pex.isActive, "PEX must be inactive when TorrentFlags.DISABLE_PEX is set");
      assertEquals(1, pex.peers, "peer counter still tallies PEX-sourced peers");
      assertEquals(4096L, pex.downloaded);
    } finally {
      rawPeer.delete();
    }
  }

  @Test
  void pexIsInactiveForPrivateTorrents() {
    try (ManagedStatus seeding =
        new ManagedStatus(torrent_status.state_t.seeding, null, false, false)) {
      TrackerItemHolder pex =
          TransferDetailTrackers.getSpecialAnnounceEntry(
              SpecialAnnounceEntryType.PEX, seeding.status, List.of(), false, true, 0);

      assertFalse(pex.isActive, "PEX must be inactive for BEP 27 private torrents");
    }
  }

  @Test
  void pexDhtAndLsdAreInactiveWhenTorrentOrSessionIsPaused() {
    try (ManagedStatus torrentPaused =
            new ManagedStatus(torrent_status.state_t.downloading, TorrentFlags.PAUSED, true, true);
        ManagedStatus sessionPaused =
            new ManagedStatus(torrent_status.state_t.seeding, null, true, true)) {
      for (SpecialAnnounceEntryType type : SpecialAnnounceEntryType.values()) {
        assertFalse(
            TransferDetailTrackers.getSpecialAnnounceEntry(
                    type, torrentPaused.status, List.of(), false, false, 0)
                .isActive,
            type + " must be inactive when TorrentFlags.PAUSED is set");
        assertFalse(
            TransferDetailTrackers.getSpecialAnnounceEntry(
                    type, sessionPaused.status, List.of(), true, false, 0)
                .isActive,
            type + " must be inactive when the BitTorrent session is paused");
      }
    }
  }

  @Test
  void pexDhtAndLsdAreInactiveWhenCheckingFinishedUnknownOrNullStatus() {
    try (ManagedStatus checkingFiles =
            new ManagedStatus(torrent_status.state_t.checking_files, null, false, false);
        ManagedStatus checkingResume =
            new ManagedStatus(torrent_status.state_t.checking_resume_data, null, false, false);
        ManagedStatus finished =
            new ManagedStatus(torrent_status.state_t.finished, null, true, true)) {
      for (SpecialAnnounceEntryType type : SpecialAnnounceEntryType.values()) {
        assertFalse(
            TransferDetailTrackers.getSpecialAnnounceEntry(
                    type, checkingFiles.status, List.of(), false, false, 0)
                .isActive,
            type + " must be inactive during CHECKING_FILES");
        assertFalse(
            TransferDetailTrackers.getSpecialAnnounceEntry(
                    type, checkingResume.status, List.of(), false, false, 0)
                .isActive,
            type + " must be inactive during CHECKING_RESUME_DATA");
        assertFalse(
            TransferDetailTrackers.getSpecialAnnounceEntry(
                    type, finished.status, List.of(), false, false, 0)
                .isActive,
            type + " must be inactive when torrent is FINISHED");
      }
      assertFalse(
          TransferDetailTrackers.isSpecialAnnounceActive(
              SpecialAnnounceEntryType.PEX,
              TorrentStatus.State.UNKNOWN,
              false,
              true,
              true,
              false,
              false));
    }

    TrackerItemHolder nullPex =
        TransferDetailTrackers.getSpecialAnnounceEntry(
            SpecialAnnounceEntryType.PEX, null, null, false, false, 4);
    TrackerItemHolder nullLsd =
        TransferDetailTrackers.getSpecialAnnounceEntry(
            SpecialAnnounceEntryType.LSD, null, null, false, false, 4);
    TrackerItemHolder nullDht =
        TransferDetailTrackers.getSpecialAnnounceEntry(
            SpecialAnnounceEntryType.DHT, null, null, false, false, 4);
    assertFalse(nullPex.isActive);
    assertFalse(nullLsd.isActive);
    assertFalse(nullDht.isActive);
    assertEquals(4, nullPex.trackerOffset);
    assertEquals(5, nullLsd.trackerOffset);
    assertEquals(6, nullDht.trackerOffset);
    assertThrows(
        NullPointerException.class,
        () -> TransferDetailTrackers.getSpecialAnnounceEntry(null, null, null, false, false, 0));
  }

  @Test
  void dhtAndLsdFollowLibtorrentAnnouncingFlagsAndKeepDistinctOffsets() {
    try (ManagedStatus downloading =
        new ManagedStatus(torrent_status.state_t.downloading, null, true, false)) {
      TrackerItemHolder dht =
          TransferDetailTrackers.getSpecialAnnounceEntry(
              SpecialAnnounceEntryType.DHT, downloading.status, List.of(), false, false, 5);
      TrackerItemHolder lsd =
          TransferDetailTrackers.getSpecialAnnounceEntry(
              SpecialAnnounceEntryType.LSD, downloading.status, List.of(), false, false, 5);
      TrackerItemHolder pex =
          TransferDetailTrackers.getSpecialAnnounceEntry(
              SpecialAnnounceEntryType.PEX, downloading.status, List.of(), false, false, 5);

      assertTrue(dht.isActive);
      assertFalse(lsd.isActive);
      assertTrue(pex.isActive);
      assertEquals(7, dht.trackerOffset);
      assertEquals(6, lsd.trackerOffset);
      assertEquals(5, pex.trackerOffset);
    }
  }
}
