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

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JMenuItem;
import org.junit.jupiter.api.Test;

/**
 * The Advanced menu's speed items must not need a lambda: linking the first lambda spins up a
 * hidden class, which froze slow computers on the EDT (Icebase #bd07755e8c59, #60b2f574c3ee).
 */
class BTDownloadMediatorAdvancedMenuFactorySpeedTest {

  private static final class Recorder
      implements BTDownloadMediatorAdvancedMenuFactory.SpeedAdapter {
    final List<String> calls = new ArrayList<>();

    @Override
    public void setUpSpeed(int val) {
      calls.add("up " + val);
    }

    @Override
    public void setDownSpeed(int val) {
      calls.add("down " + val);
    }
  }

  private static ActionEvent clickOn(Object source) {
    return new ActionEvent(source, ActionEvent.ACTION_PERFORMED, "click");
  }

  @Test
  void downloadItemAppliesItsLimitToTheDownSpeed() {
    Recorder recorder = new Recorder();
    JMenuItem item = new JMenuItem();
    item.putClientProperty("maxdl", 51_200);
    new BTDownloadMediatorAdvancedMenuFactory.SpeedItemListener(recorder, true)
        .actionPerformed(clickOn(item));
    assertEquals(List.of("down 51200"), recorder.calls);
  }

  @Test
  void uploadItemAppliesItsLimitToTheUpSpeed() {
    Recorder recorder = new Recorder();
    JMenuItem item = new JMenuItem();
    item.putClientProperty("maxul", 20_480);
    new BTDownloadMediatorAdvancedMenuFactory.SpeedItemListener(recorder, false)
        .actionPerformed(clickOn(item));
    assertEquals(List.of("up 20480"), recorder.calls);
  }

  @Test
  void anItemWithoutALimitMeansNoLimit() {
    Recorder recorder = new Recorder();
    new BTDownloadMediatorAdvancedMenuFactory.SpeedItemListener(recorder, true)
        .actionPerformed(clickOn(new JMenuItem()));
    new BTDownloadMediatorAdvancedMenuFactory.SpeedItemListener(recorder, false)
        .actionPerformed(clickOn(new JMenuItem()));
    assertEquals(List.of("down 0", "up 0"), recorder.calls);
  }

  @Test
  void aClickFromSomethingThatIsNotAMenuItemIsIgnored() {
    Recorder recorder = new Recorder();
    new BTDownloadMediatorAdvancedMenuFactory.SpeedItemListener(recorder, true)
        .actionPerformed(clickOn("not an item"));
    assertEquals(List.of(), recorder.calls);
  }

  @Test
  void theListenerIsANamedClassNotALambda() {
    Object listener =
        new BTDownloadMediatorAdvancedMenuFactory.SpeedItemListener(new Recorder(), true);
    assertFalse(listener.getClass().isSynthetic());
    assertFalse(listener.getClass().getName().contains("$$Lambda"));
  }
}
