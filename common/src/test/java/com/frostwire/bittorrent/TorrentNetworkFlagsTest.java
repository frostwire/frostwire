/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.jlibtorrent.PeerNetworks;
import com.frostwire.jlibtorrent.TorrentFlags;
import org.junit.jupiter.api.Test;

/** How the modes are expressed to libtorrent, and when a running torrent must be added again. */
class TorrentNetworkFlagsTest {

  @Test
  void eachModeMapsToItsNetworksAndMixedIsTheAutomaticPolicy() {
    assertEquals(
        PeerNetworks.I2P_ONLY, TorrentNetworkFlags.networksFor(TorrentNetworkMode.I2P_ONLY));
    assertEquals(
        PeerNetworks.CLEARNET_ONLY,
        TorrentNetworkFlags.networksFor(TorrentNetworkMode.CLEARNET_ONLY));
    assertEquals(PeerNetworks.AUTO, TorrentNetworkFlags.networksFor(TorrentNetworkMode.MIXED));
    assertEquals(PeerNetworks.AUTO, TorrentNetworkFlags.networksFor(null));
  }

  @Test
  void overridingKeepsEveryOtherFlagAndReplacesTheNetworkOnes() {
    var resumed =
        TorrentFlags.PAUSED.or_(TorrentFlags.SEQUENTIAL_DOWNLOAD).or_(PeerNetworks.MIXED.flags());

    var clearnet = TorrentNetworkFlags.overrideIn(resumed, TorrentNetworkMode.CLEARNET_ONLY);
    var auto = TorrentNetworkFlags.overrideIn(resumed, TorrentNetworkMode.MIXED);

    assertEquals(PeerNetworks.CLEARNET_ONLY, PeerNetworks.fromFlags(clearnet));
    assertEquals(PeerNetworks.AUTO, PeerNetworks.fromFlags(auto), "a stale flag does not stay");
    for (var kept : java.util.List.of(clearnet, auto)) {
      assertTrue(TorrentFlags.has(kept, TorrentFlags.PAUSED));
      assertTrue(TorrentFlags.has(kept, TorrentFlags.SEQUENTIAL_DOWNLOAD));
    }
    assertEquals(PeerNetworks.MIXED, PeerNetworks.fromFlags(resumed), "the input is not changed");
  }

  @Test
  void aRunningTorrentIsAddedAgainOnlyWhenItsNetworksDoNotFitItsMode() {
    for (PeerNetworks current : PeerNetworks.values()) {
      assertEquals(
          current != PeerNetworks.I2P_ONLY,
          TorrentNetworkFlags.needsReAdd(TorrentNetworkMode.I2P_ONLY, current));
      assertEquals(
          current != PeerNetworks.CLEARNET_ONLY,
          TorrentNetworkFlags.needsReAdd(TorrentNetworkMode.CLEARNET_ONLY, current));
    }
    assertFalse(TorrentNetworkFlags.needsReAdd(TorrentNetworkMode.MIXED, PeerNetworks.AUTO));
    assertFalse(TorrentNetworkFlags.needsReAdd(TorrentNetworkMode.MIXED, PeerNetworks.MIXED));
    assertTrue(TorrentNetworkFlags.needsReAdd(TorrentNetworkMode.MIXED, PeerNetworks.I2P_ONLY));
    assertTrue(
        TorrentNetworkFlags.needsReAdd(TorrentNetworkMode.MIXED, PeerNetworks.CLEARNET_ONLY));
    assertFalse(TorrentNetworkFlags.needsReAdd(null, PeerNetworks.AUTO));
  }

  @Test
  void aRunningTorrentIsReadBackAsTheModeItIsIn() {
    assertEquals(TorrentNetworkMode.I2P_ONLY, TorrentNetworkFlags.modeOf(PeerNetworks.I2P_ONLY));
    assertEquals(
        TorrentNetworkMode.CLEARNET_ONLY, TorrentNetworkFlags.modeOf(PeerNetworks.CLEARNET_ONLY));
    assertEquals(TorrentNetworkMode.MIXED, TorrentNetworkFlags.modeOf(PeerNetworks.AUTO));
    assertEquals(TorrentNetworkMode.MIXED, TorrentNetworkFlags.modeOf(PeerNetworks.MIXED));
    assertEquals(TorrentNetworkMode.MIXED, TorrentNetworkFlags.modeOf(null));
  }

  @Test
  void theClearnetIsAllowedAsLibtorrentDecidesIt() {
    for (boolean i2p : new boolean[] {true, false}) {
      for (boolean mixed : new boolean[] {true, false}) {
        assertFalse(TorrentNetworkFlags.clearnetAllowed(PeerNetworks.I2P_ONLY, i2p, mixed));
        assertTrue(TorrentNetworkFlags.clearnetAllowed(PeerNetworks.CLEARNET_ONLY, i2p, mixed));
        assertTrue(TorrentNetworkFlags.clearnetAllowed(PeerNetworks.MIXED, i2p, mixed));
        assertEquals(
            !i2p || mixed, TorrentNetworkFlags.clearnetAllowed(PeerNetworks.AUTO, i2p, mixed));
      }
    }
  }
}
