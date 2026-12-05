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

package com.frostwire.android.gui.adapters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.Application;
import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.TorrentNetworkMode;
import com.frostwire.transfers.BittorrentDownload;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class TransferListAdapterNetworkTest {

  private final Context context = ApplicationProvider.getApplicationContext();

  private static UIBittorrentDownload download(
      TorrentNetworkMode mode, BTEngine.NetworkHold hold, String hash) {
    UIBittorrentDownload d = mock(UIBittorrentDownload.class);
    when(d.getCachedNetworkMode()).thenReturn(mode);
    when(d.getCachedNetworkHold()).thenReturn(hold);
    when(d.getInfoHash()).thenReturn(hash);
    return d;
  }

  @Test
  public void aTorrentOnTheDefaultNetworkKeepsItsPlainStatus() {
    UIBittorrentDownload d = download(TorrentNetworkMode.MIXED, null, "abc");
    assertEquals("Downloading", TransferListAdapter.withNetworkBadge(context, "Downloading", d));
  }

  @Test
  public void anI2pOnlyTorrentShowsItsNetworkAfterTheStatusAndWhenItIsHeld() {
    assertEquals(
        "Downloading · I2P only",
        TransferListAdapter.withNetworkBadge(
            context, "Downloading", download(TorrentNetworkMode.I2P_ONLY, null, "abc")));
    assertEquals(
        "Paused · I2P only (on hold)",
        TransferListAdapter.withNetworkBadge(
            context,
            "Paused",
            download(TorrentNetworkMode.I2P_ONLY, BTEngine.NetworkHold.I2P_NOT_ENABLED, "abc")));
  }

  @Test
  public void aDownloadThatIsNotATorrentOfOursHasNoBadgeAndNoNetworkChoice() {
    BittorrentDownload other = mock(BittorrentDownload.class);
    assertEquals("Done", TransferListAdapter.withNetworkBadge(context, "Done", other));
    assertFalse(TransferListAdapter.canChooseNetwork(other));
  }

  @Test
  public void theNetworkCanBeChosenOnlyOnceTheTorrentHasAHash() {
    assertTrue(
        TransferListAdapter.canChooseNetwork(download(TorrentNetworkMode.MIXED, null, "abc")));
    assertFalse(TransferListAdapter.canChooseNetwork(download(TorrentNetworkMode.MIXED, null, "")));
    assertFalse(
        TransferListAdapter.canChooseNetwork(download(TorrentNetworkMode.MIXED, null, null)));
  }
}
