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

package com.frostwire.android.gui.dialogs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.bittorrent.TorrentNetworkMode;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class TorrentNetworkChooserTest {

  @Test
  public void theEngineIsCalledOnTheBackgroundExecutorAndTheCallerIsToldOnTheUiOne() {
    UIBittorrentDownload download = mock(UIBittorrentDownload.class);
    when(download.setNetworkMode(TorrentNetworkMode.I2P_ONLY)).thenReturn(true);
    List<String> order = new ArrayList<>();
    List<Runnable> backgroundQueue = new ArrayList<>();
    List<Runnable> uiQueue = new ArrayList<>();

    TorrentNetworkChooser.apply(
        download,
        TorrentNetworkMode.I2P_ONLY,
        backgroundQueue::add,
        uiQueue::add,
        () -> order.add("changed"));

    // nothing runs before the executors do: the main thread never touches the engine
    assertEquals(1, backgroundQueue.size());
    assertTrue(uiQueue.isEmpty());
    assertTrue(order.isEmpty());
    backgroundQueue.get(0).run();
    assertEquals(1, uiQueue.size());
    assertTrue(order.isEmpty());
    uiQueue.get(0).run();
    assertEquals(List.of("changed"), order);
  }

  @Test
  public void aChoiceTheEngineRefusedIsNotAnnounced() {
    UIBittorrentDownload download = mock(UIBittorrentDownload.class);
    when(download.setNetworkMode(TorrentNetworkMode.I2P_ONLY)).thenReturn(false);
    boolean[] told = new boolean[1];

    TorrentNetworkChooser.apply(
        download, TorrentNetworkMode.I2P_ONLY, Runnable::run, Runnable::run, () -> told[0] = true);

    assertFalse(told[0]);
  }

  @Test
  public void aMissingCallbackIsFine() {
    UIBittorrentDownload download = mock(UIBittorrentDownload.class);
    when(download.setNetworkMode(TorrentNetworkMode.MIXED)).thenReturn(true);

    TorrentNetworkChooser.apply(
        download, TorrentNetworkMode.MIXED, Runnable::run, Runnable::run, null);
  }
}
