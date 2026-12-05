/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.TorrentNetworkMode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * frostwire/frostwire#1304: Transfer Details' Network row, without a display. The row never calls
 * the engine: the panel reads the mode off the EDT and shows it, and runs the user's choice on a
 * background thread.
 */
class TransferNetworkRowTest {

  @Test
  void itStartsDisabledAndMixedUntilATorrentIsShown() {
    TransferNetworkRow row = new TransferNetworkRow();

    assertFalse(row.isChoiceEnabled());
    assertEquals(TorrentNetworkMode.MIXED, row.mode());
    assertEquals("", row.holdText());
  }

  @Test
  void aTorrentIsShownWithItsModeAndTheReasonItIsHeld() {
    TransferNetworkRow row = new TransferNetworkRow();

    row.show(TorrentNetworkMode.I2P_ONLY, BTEngine.NetworkHold.I2P_NOT_ENABLED);

    assertTrue(row.isChoiceEnabled());
    assertEquals(TorrentNetworkMode.I2P_ONLY, row.mode());
    assertTrue(row.holdText().contains("router is off"), row.holdText());

    row.show(TorrentNetworkMode.I2P_ONLY, null); // I2P came up
    assertEquals("", row.holdText());
  }

  @Test
  void aRefreshIsNotAChoiceButTheUsersPickIs() {
    TransferNetworkRow row = new TransferNetworkRow();
    List<TorrentNetworkMode> chosen = new ArrayList<>();
    row.onUserChange(chosen::add);

    row.show(TorrentNetworkMode.CLEARNET_ONLY, null);
    row.show(TorrentNetworkMode.MIXED, null);
    assertTrue(chosen.isEmpty(), "the 1 s refresh must not write the mode back");
  }

  /**
   * The refresh reads the mode before the background write of the user's pick has run: it must not
   * snap the combo back to the old mode for a tick.
   */
  @Test
  void aRefreshWithTheOldModeDoesNotUndoTheUsersPick() {
    TransferNetworkRow row = new TransferNetworkRow();
    List<TorrentNetworkMode> chosen = new ArrayList<>();
    row.onUserChange(chosen::add);
    row.show(TorrentNetworkMode.MIXED, null);

    row.pick(TorrentNetworkMode.I2P_ONLY);
    row.show(TorrentNetworkMode.MIXED, null); // read before the write ran

    assertEquals(List.of(TorrentNetworkMode.I2P_ONLY), chosen);
    assertEquals(TorrentNetworkMode.I2P_ONLY, row.mode(), "the pick stays on screen");

    row.show(TorrentNetworkMode.I2P_ONLY, null); // the engine caught up
    row.show(TorrentNetworkMode.CLEARNET_ONLY, null); // changed elsewhere: shown again
    assertEquals(TorrentNetworkMode.CLEARNET_ONLY, row.mode());
  }

  @Test
  void aPickTheEngineNeverReportsIsGivenUpAfterAWhile() {
    TransferNetworkRow row = new TransferNetworkRow();
    row.onUserChange(m -> {});
    row.show(TorrentNetworkMode.MIXED, null);
    row.pick(TorrentNetworkMode.I2P_ONLY);

    row.ageThePick(TransferNetworkRow.PICK_GRACE_NANOS + 1);
    row.show(TorrentNetworkMode.MIXED, null); // the write failed: show the truth

    assertEquals(TorrentNetworkMode.MIXED, row.mode());
  }

  @Test
  void clearingShowsNothingChosenAndNothingToChange() {
    TransferNetworkRow row = new TransferNetworkRow();
    row.show(TorrentNetworkMode.I2P_ONLY, BTEngine.NetworkHold.BRIDGE_NOT_USABLE);

    row.clear();

    assertFalse(row.isChoiceEnabled());
    assertEquals(TorrentNetworkMode.MIXED, row.mode());
    assertEquals("", row.holdText());
  }

  @Test
  void thePanelChangesTheModeInTheBackgroundNotOnTheEdt() throws Exception {
    String source =
        TransferDetailRevalidationTest.readSource("TransferDetailGeneral.java")
            .replaceAll("\\s+", "");

    assertTrue(
        source.contains(
            "BackgroundQueuedExecutorService.schedule(()->target.setNetworkMode(mode))"),
        "the choice must be applied on the background queue");
    assertTrue(source.contains("networkRow.onUserChange(this::onNetworkChosen)"));
    assertTrue(source.contains("networkRow.show(networkMode,networkHold)"));
  }
}
