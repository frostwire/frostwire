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

import com.frostwire.android.R;
import com.frostwire.i2p.I2pEventLog;
import com.frostwire.i2p.I2pSamProbe;
import java.util.List;

/**
 * The text of the I2P settings that is not a fixed string: what a Test connection found, and the
 * I2P log as the user reads and copies it. Pure, so it is tested without a screen.
 */
public final class I2pSettingsText {

  /** The most log lines the I2P log dialog shows (the newest ones). */
  public static final int MAX_LOG_LINES = 300;

  private I2pSettingsText() {}

  /**
   * The sentence for a Test connection result: what was found and what to do about it.
   *
   * @param outcome what the SAM probe found; null reads as unreachable
   * @return a string resource
   */
  public static int testResultRes(I2pSamProbe.Outcome outcome) {
    if (outcome == null) {
      return R.string.i2p_test_unreachable;
    }
    switch (outcome) {
      case SAM_OK:
        return R.string.i2p_test_ok;
      case SAM_OFF_CONSOLE_UP:
        return R.string.i2p_test_sam_off;
      case CLOSED:
        return R.string.i2p_test_closed;
      case NOT_SAM:
        return R.string.i2p_test_not_sam;
      default:
        return R.string.i2p_test_unreachable;
    }
  }

  /**
   * The I2P log, newest line first, at most {@code maxLines} lines.
   *
   * @param entries the log, oldest first (as {@link I2pEventLog#snapshot()} gives it)
   * @param maxLines how many of the newest lines to keep
   * @return the lines joined by newlines; empty when there are none
   */
  public static String log(List<I2pEventLog.Entry> entries, int maxLines) {
    if (entries == null || entries.isEmpty() || maxLines <= 0) {
      return "";
    }
    StringBuilder text = new StringBuilder();
    int shown = 0;
    for (int i = entries.size() - 1; i >= 0 && shown < maxLines; i--, shown++) {
      if (shown > 0) {
        text.append('\n');
      }
      text.append(entries.get(i).format());
    }
    return text.toString();
  }
}
