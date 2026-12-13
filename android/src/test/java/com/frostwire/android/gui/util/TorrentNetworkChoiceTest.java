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

package com.frostwire.android.gui.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.res.Resources;
import androidx.test.core.app.ApplicationProvider;
import com.frostwire.android.R;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.TorrentNetworkMode;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class TorrentNetworkChoiceTest {

  private static Resources resources() {
    return ApplicationProvider.getApplicationContext().getResources();
  }

  @Test
  public void theChooserListsEveryModeOnceStartingWithTheDefault() {
    assertEquals(TorrentNetworkMode.DEFAULT, TorrentNetworkChoice.MODES.get(0));
    assertEquals(
        new HashSet<>(java.util.Arrays.asList(TorrentNetworkMode.values())),
        new HashSet<>(TorrentNetworkChoice.MODES));
    assertEquals(TorrentNetworkMode.values().length, TorrentNetworkChoice.MODES.size());
  }

  @Test
  public void everyModeHasItsOwnNonEmptyLabel() {
    Set<String> labels = new HashSet<>();
    for (TorrentNetworkMode mode : TorrentNetworkChoice.MODES) {
      String label = resources().getString(TorrentNetworkChoice.labelRes(mode));
      assertFalse(label.isEmpty());
      labels.add(label);
    }
    assertEquals(TorrentNetworkChoice.MODES.size(), labels.size());
    assertEquals(R.string.network_mixed, TorrentNetworkChoice.labelRes(null));
  }

  @Test
  public void positionsAndModesRoundTripAndBadPositionsAreTheDefault() {
    for (int i = 0; i < TorrentNetworkChoice.MODES.size(); i++) {
      assertEquals(i, TorrentNetworkChoice.indexOf(TorrentNetworkChoice.modeAt(i)));
    }
    assertEquals(0, TorrentNetworkChoice.indexOf(null));
    assertEquals(TorrentNetworkMode.DEFAULT, TorrentNetworkChoice.modeAt(-1));
    assertEquals(TorrentNetworkMode.DEFAULT, TorrentNetworkChoice.modeAt(99));
  }

  @Test
  public void aHoldHasItsOwnExplanationAndNoHoldHasNone() {
    assertEquals(0, TorrentNetworkChoice.holdTextRes(null));
    int off = TorrentNetworkChoice.holdTextRes(BTEngine.NetworkHold.I2P_NOT_ENABLED);
    int bridge = TorrentNetworkChoice.holdTextRes(BTEngine.NetworkHold.BRIDGE_NOT_USABLE);
    assertNotEquals(0, off);
    assertNotEquals(0, bridge);
    assertNotEquals(off, bridge);
    int ready = TorrentNetworkChoice.holdTextRes(BTEngine.NetworkHold.I2P_GETTING_READY);
    assertEquals(R.string.network_hold_i2p_getting_ready, ready);
    assertNotEquals(ready, bridge);
  }

  @Test
  public void theListTagsOnlyTorrentsThatLeftTheDefaultOrAreHeld() {
    assertFalse(TorrentNetworkChoice.showsBadge(TorrentNetworkMode.MIXED, null));
    assertFalse(TorrentNetworkChoice.showsBadge(null, null));
    assertTrue(TorrentNetworkChoice.showsBadge(TorrentNetworkMode.I2P_ONLY, null));
    assertTrue(TorrentNetworkChoice.showsBadge(TorrentNetworkMode.CLEARNET_ONLY, null));
    assertTrue(
        TorrentNetworkChoice.showsBadge(
            TorrentNetworkMode.I2P_ONLY, BTEngine.NetworkHold.I2P_NOT_ENABLED));
  }

  @Test
  public void theBadgeTextIsTheNameAndOnHoldWhenHeld() {
    Resources r = resources();
    assertEquals("", TorrentNetworkChoice.badgeText(r, TorrentNetworkMode.MIXED, null));
    assertEquals("I2P only", TorrentNetworkChoice.badgeText(r, TorrentNetworkMode.I2P_ONLY, null));
    assertEquals(
        "I2P only (on hold)",
        TorrentNetworkChoice.badgeText(
            r, TorrentNetworkMode.I2P_ONLY, BTEngine.NetworkHold.BRIDGE_NOT_USABLE));
  }

  @Test
  public void aChoiceIsRecordedBeforeAddingOnlyWhenItIsNotTheDefault() {
    java.util.List<String> recorded = new java.util.ArrayList<>();
    TorrentNetworkChoice.ModeSink sink =
        (hash, mode) -> {
          recorded.add(hash + ":" + mode);
          return true;
        };

    assertFalse(TorrentNetworkChoice.recordBeforeAdd("abc", TorrentNetworkMode.MIXED, sink));
    assertFalse(TorrentNetworkChoice.recordBeforeAdd("abc", null, sink));
    assertFalse(TorrentNetworkChoice.recordBeforeAdd(null, TorrentNetworkMode.I2P_ONLY, sink));
    assertTrue(recorded.isEmpty());

    assertTrue(TorrentNetworkChoice.recordBeforeAdd("abc", TorrentNetworkMode.I2P_ONLY, sink));
    assertEquals(java.util.List.of("abc:I2P_ONLY"), recorded);
    assertFalse(
        TorrentNetworkChoice.recordBeforeAdd(
            "abc", TorrentNetworkMode.CLEARNET_ONLY, (hash, mode) -> false));
  }
}
