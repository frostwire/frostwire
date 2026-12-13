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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.res.Resources;
import androidx.test.core.app.ApplicationProvider;
import com.frostwire.android.R;
import com.frostwire.i2p.I2pEventLog;
import com.frostwire.i2p.I2pSamProbe;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class I2pSettingsTextTest {

  @Test
  public void everyTestOutcomeHasItsOwnSentence() {
    Set<Integer> seen = new HashSet<>();
    for (I2pSamProbe.Outcome outcome : I2pSamProbe.Outcome.values()) {
      seen.add(I2pSettingsText.testResultRes(outcome));
    }
    assertEquals(I2pSamProbe.Outcome.values().length, seen.size());
    assertEquals(R.string.i2p_test_unreachable, I2pSettingsText.testResultRes(null));
    assertEquals(R.string.i2p_test_ok, I2pSettingsText.testResultRes(I2pSamProbe.Outcome.SAM_OK));
  }

  @Test
  public void aSamBridgeThatIsOffSaysToTurnItOn() {
    Resources res = ApplicationProvider.getApplicationContext().getResources();
    String text =
        res.getString(I2pSettingsText.testResultRes(I2pSamProbe.Outcome.SAM_OFF_CONSOLE_UP));
    assertTrue(text, text.contains("Turn on the SAM bridge"));
  }

  @Test
  public void theLogShowsTheNewestLinesFirstAndNoMoreThanAsked() {
    List<I2pEventLog.Entry> entries = new ArrayList<>();
    for (int i = 1; i <= 5; i++) {
      entries.add(
          new I2pEventLog.Entry(
              i, 1_000L * i, I2pEventLog.Source.ENGINE, I2pEventLog.Level.INFO, "line " + i));
    }
    String text = I2pSettingsText.log(entries, 3);
    String[] lines = text.split("\n");
    assertEquals(3, lines.length);
    assertTrue(lines[0], lines[0].endsWith("line 5"));
    assertTrue(lines[2], lines[2].endsWith("line 3"));
  }

  @Test
  public void anEmptyLogIsEmptyText() {
    assertEquals("", I2pSettingsText.log(new ArrayList<>(), 10));
    assertEquals("", I2pSettingsText.log(null, 10));
    assertNotEquals(0, I2pSettingsText.MAX_LOG_LINES);
  }
}
