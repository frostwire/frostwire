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
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.gui.theme.SkinMenu;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.awt.EventQueue;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import org.junit.jupiter.api.Test;

/**
 * The Advanced menu's speed items must not need a lambda: linking the first lambda spins up a
 * hidden class, which froze slow computers on the EDT (Icebase #bd07755e8c59, #60b2f574c3ee).
 */
class BTDownloadMediatorAdvancedMenuFactorySpeedTest {

  @Test
  void speedWriteRunsOffTheEdtAheadOfTheQueuedRead() throws Exception {
    List<String> calls = new ArrayList<>();
    EventQueue.invokeAndWait(
        () ->
            BTDownloadMediatorAdvancedMenuFactory.changeSpeed(
                () -> calls.add(EventQueue.isDispatchThread() ? "EDT write" : "worker write"),
                () -> {
                  assertTrue(EventQueue.isDispatchThread(), "prefetch reads the table selection");
                  BackgroundQueuedExecutorService.schedule(() -> calls.add("read"));
                }));
    BackgroundQueuedExecutorService.submit(() -> null).get(10, TimeUnit.SECONDS);
    assertEquals(List.of("worker write", "read"), calls);
  }

  @Test
  void speedLabelsUseThePrefetchedFormatAndKeepTheirLimits() throws Exception {
    Locale previous = Locale.getDefault(Locale.Category.FORMAT);
    try {
      Locale.setDefault(Locale.Category.FORMAT, Locale.GERMANY);
      var limits =
          new BTDownloadMediatorAdvancedMenuFactory.SpeedLimits(null, 1500, 2500, 10000, 0);
      // Make an accidental DecimalFormat construction on the EDT observable.
      Locale.setDefault(Locale.Category.FORMAT, Locale.US);
      EventQueue.invokeAndWait(
          () -> {
            SkinMenu menu = new SkinMenu();
            Recorder recorder = new Recorder();
            BTDownloadMediatorAdvancedMenuFactory.addSpeedMenus(menu, limits, recorder);
            JMenu down = (JMenu) menu.getItem(0);
            JMenu up = (JMenu) menu.getItem(1);
            assertEquals("1,5 kB/s", down.getItem(0).getText());
            assertEquals("2,5 kB/s", up.getItem(0).getText());
            assertEquals(25, down.getItemCount());
            assertEquals(25, up.getItemCount());
            assertEquals(0, down.getItem(2).getClientProperty("maxdl"));
            assertEquals("22,0 kB/s", down.getItem(3).getText());
            assertEquals(22000, down.getItem(3).getClientProperty("maxdl"));
            assertEquals("104,9 kB/s", up.getItem(24).getText());
            assertEquals(104857, up.getItem(24).getClientProperty("maxul"));
            down.getItem(3).doClick(0);
            up.getItem(24).doClick(0);
            up.getItem(2).doClick(0);
            assertEquals(List.of("down 22000", "up 104857", "up 0"), recorder.calls);
          });
    } finally {
      Locale.setDefault(Locale.Category.FORMAT, previous);
    }
  }

  /** Each row added selects the selected torrent again (frostwire/frostwire#1760). */
  @Test
  void theSameTorrentIsNotReadAgainForEachRowThatIsAdded() {
    var once = new BTDownloadMediatorAdvancedMenuFactory.OncePerSecond();
    Object torrent = "a torrent";
    long start = -5; // nanoTime can be negative

    assertTrue(once.isDue(torrent, start));
    assertFalse(once.isDue(torrent, start + 1));
    assertFalse(once.isDue(torrent, start + 999_999_999L));
    assertTrue(once.isDue("another", start + 999_999_999L));
    assertTrue(once.isDue(torrent, start + 999_999_999L), "selected again after another one");
    assertTrue(once.isDue(torrent, start + 2_000_000_000L), "its limits can have changed");
  }

  @Test
  void speedPresetsKeepTheFallbackRangesForBothDirections() throws Exception {
    var unset = new BTDownloadMediatorAdvancedMenuFactory.SpeedLimits(null, -1, 0, 0, 10000);
    var limited = new BTDownloadMediatorAdvancedMenuFactory.SpeedLimits(null, 3072, 2048, 0, 10000);
    EventQueue.invokeAndWait(
        () -> {
          SkinMenu menu = new SkinMenu();
          BTDownloadMediatorAdvancedMenuFactory.addSpeedMenus(menu, unset, new Recorder());
          BTDownloadMediatorAdvancedMenuFactory.addSpeedMenus(menu, limited, new Recorder());
          assertEquals(104857, ((JMenu) menu.getItem(0)).getItem(24).getClientProperty("maxdl"));
          assertEquals(20480, ((JMenu) menu.getItem(1)).getItem(24).getClientProperty("maxul"));
          assertEquals(1228, ((JMenu) menu.getItem(2)).getItem(24).getClientProperty("maxdl"));
          assertEquals(819, ((JMenu) menu.getItem(3)).getItem(24).getClientProperty("maxul"));
        });
  }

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
