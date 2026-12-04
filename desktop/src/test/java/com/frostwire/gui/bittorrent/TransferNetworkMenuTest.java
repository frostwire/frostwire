/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.bittorrent.TorrentNetworkMode;
import com.frostwire.gui.bittorrent.TransferNetworkMenu.Model;
import com.frostwire.gui.bittorrent.TransferNetworkMenu.Torrent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

/**
 * The model of the Transfers menu's I2P submenu, without a display or an engine: which selections
 * enable it, what is checked, and that a choice reaches every selected torrent through the shared
 * write path, off the calling (EDT) thread.
 */
class TransferNetworkMenuTest {

  private static final class FakeTorrent implements Torrent {
    final TorrentNetworkMode stored;
    final List<TorrentNetworkMode> written = new ArrayList<>();
    final List<Thread> writers = new ArrayList<>();
    boolean accept = true;

    FakeTorrent(TorrentNetworkMode stored) {
      this.stored = stored;
    }

    @Override
    public TorrentNetworkMode readMode() {
      return stored;
    }

    @Override
    public boolean writeMode(TorrentNetworkMode mode) {
      written.add(mode);
      writers.add(Thread.currentThread());
      return accept;
    }
  }

  private static Model model(Map<Torrent, TorrentNetworkMode> known, Torrent... torrents) {
    return new Model(List.of(torrents), known);
  }

  @Test
  void onlyABitTorrentDownloadInTheSelectionEnablesTheMenu() {
    FakeTorrent torrent = new FakeTorrent(TorrentNetworkMode.MIXED);
    Object cloud = new Object();
    Object telluride = new Object();
    java.util.function.Function<Object, Torrent> resolver =
        o -> o == torrent ? torrent : null; // cloud and Telluride transfers are not torrents

    assertFalse(
        new Model(Model.torrentsOf(new Object[] {cloud, telluride}, resolver), Map.of())
            .isEnabled());
    assertFalse(new Model(Model.torrentsOf(new Object[0], resolver), Map.of()).isEnabled());
    Model mixedSelection =
        new Model(Model.torrentsOf(new Object[] {cloud, torrent, telluride}, resolver), Map.of());
    assertTrue(mixedSelection.isEnabled());
  }

  @Test
  void theCurrentChoiceIsCheckedWhenEverySelectedTorrentHasIt() {
    FakeTorrent a = new FakeTorrent(null);
    FakeTorrent b = new FakeTorrent(null);
    Map<Torrent, TorrentNetworkMode> known = new ConcurrentHashMap<>();
    known.put(a, TorrentNetworkMode.I2P_ONLY);
    known.put(b, TorrentNetworkMode.I2P_ONLY);

    assertEquals(TorrentNetworkMode.I2P_ONLY, model(known, a, b).checked());
    assertEquals(TorrentNetworkMode.I2P_ONLY, model(known, a).checked());
  }

  @Test
  void differentChoicesOrUnreadTorrentsCheckNothing() {
    FakeTorrent a = new FakeTorrent(null);
    FakeTorrent b = new FakeTorrent(null);
    FakeTorrent unread = new FakeTorrent(null);
    Map<Torrent, TorrentNetworkMode> known = new ConcurrentHashMap<>();
    known.put(a, TorrentNetworkMode.MIXED);
    known.put(b, TorrentNetworkMode.CLEARNET_ONLY);

    assertNull(model(known, a, b).checked(), "mixed selection");
    assertNull(model(known, a, unread).checked(), "one not read yet");
    assertNull(model(known).checked(), "empty selection");
  }

  @Test
  void readingFillsTheModesTheMenuShows() {
    FakeTorrent a = new FakeTorrent(TorrentNetworkMode.CLEARNET_ONLY);
    Map<Torrent, TorrentNetworkMode> known = new ConcurrentHashMap<>();
    Model model = model(known, a);
    assertNull(model.checked());

    model.read();

    assertEquals(TorrentNetworkMode.CLEARNET_ONLY, model.checked());
  }

  @Test
  void aChoiceIsAppliedToEveryTorrentInTheBackgroundNotByTheCaller() throws Exception {
    FakeTorrent a = new FakeTorrent(null);
    FakeTorrent b = new FakeTorrent(null);
    Map<Torrent, TorrentNetworkMode> known = new ConcurrentHashMap<>();
    Model model = model(known, a, b);
    List<Runnable> queued = new ArrayList<>();

    model.apply(TorrentNetworkMode.I2P_ONLY, queued::add);

    assertTrue(a.written.isEmpty() && b.written.isEmpty(), "the caller (EDT) must not write");
    assertEquals(1, queued.size());
    assertEquals(TorrentNetworkMode.I2P_ONLY, model.checked(), "the menu shows the choice at once");

    Thread worker = new Thread(queued.get(0));
    worker.start();
    worker.join();
    assertEquals(List.of(TorrentNetworkMode.I2P_ONLY), a.written);
    assertEquals(List.of(TorrentNetworkMode.I2P_ONLY), b.written);
    assertEquals(worker, a.writers.get(0));
    assertNotEquals(Thread.currentThread(), b.writers.get(0));
  }

  @Test
  void aRefusedWriteIsNotShownAsChosen() {
    FakeTorrent a = new FakeTorrent(null);
    a.accept = false;
    Map<Torrent, TorrentNetworkMode> known = new HashMap<>();
    Model model = new Model(List.of(a), known);

    model.apply(TorrentNetworkMode.CLEARNET_ONLY, Runnable::run);

    assertEquals(List.of(TorrentNetworkMode.CLEARNET_ONLY), a.written);
    assertNull(model.checked());
  }

  @Test
  void nothingIsWrittenWhenTheMenuIsDisabled() {
    List<Runnable> queued = new ArrayList<>();
    model(new HashMap<>()).apply(TorrentNetworkMode.I2P_ONLY, queued::add);
    assertTrue(queued.isEmpty());
  }
}
