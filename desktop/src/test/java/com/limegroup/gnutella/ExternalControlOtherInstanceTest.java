/*
 * Created by Angel Leon (@gubatron)
 * Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.limegroup.gnutella;

import static org.junit.jupiter.api.Assertions.*;

import com.frostwire.util.OSUtils;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Starting FrostWire while another one runs on the same computer used to end the new one without a
 * word (it looked like a crash on macOS); now the user is told why it closes.
 */
class ExternalControlOtherInstanceTest {

  private static ExternalControl control(boolean otherIsRunning, List<String> events) {
    ExternalControl c = new ExternalControl(null);
    c.otherInstanceProbe = arg -> otherIsRunning;
    c.otherInstanceNotice = () -> events.add("notice");
    c.exit = status -> events.add("exit " + status);
    return c;
  }

  @Test
  void aPlainStartWhileAnotherRunsExplainsThenExits() {
    List<String> events = new ArrayList<>();
    control(true, events).checkForActiveFrostWire();
    assertEquals(List.of("notice", "exit 0"), events);
  }

  @Test
  void nothingHappensWhenNoOtherFrostWireRuns() {
    List<String> events = new ArrayList<>();
    control(false, events).checkForActiveFrostWire();
    assertEquals(List.of(), events);
    control(false, events).checkForActiveFrostWire("magnet:?xt=urn:btih:abc");
    assertEquals(List.of(), events);
  }

  @Test
  void aLinkHandedToTheRunningFrostWireNeedsNoMessage() {
    if (!(OSUtils.isWindows() || OSUtils.isLinux())) {
      return; // links reach a running FrostWire through the system on macOS
    }
    List<String> events = new ArrayList<>();
    control(true, events).checkForActiveFrostWire("magnet:?xt=urn:btih:abc");
    assertEquals(List.of("exit 0"), events);
    events.clear();
    control(true, events).checkForActiveFrostWire("-some-option");
    assertEquals(List.of("notice", "exit 0"), events);
  }

  @Test
  void downloadRequestsAreLinksAndTorrentFiles() {
    assertTrue(ExternalControl.isDownloadRequest("magnet:?xt=urn:btih:abc"));
    assertTrue(ExternalControl.isDownloadRequest("https://example.com/a.torrent"));
    assertTrue(ExternalControl.isDownloadRequest("/tmp/file.torrent"));
    assertTrue(ExternalControl.isDownloadRequest("/tmp/FILE.TORRENT"));
    assertFalse(ExternalControl.isDownloadRequest(null));
    assertFalse(ExternalControl.isDownloadRequest("-startup"));
  }
}
