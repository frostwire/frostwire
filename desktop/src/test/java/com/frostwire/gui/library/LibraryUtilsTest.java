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

package com.frostwire.gui.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.gui.bittorrent.TorrentUtil;
import java.awt.Component;
import java.awt.event.KeyEvent;
import javax.swing.JPanel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The library's small helpers: refresh keys and magnet links. */
class LibraryUtilsTest {

  @BeforeAll
  static void headless() {
    System.setProperty("java.awt.headless", "true");
  }

  private static KeyEvent key(int code, int modifiers) {
    Component source = new JPanel();
    return new KeyEvent(source, KeyEvent.KEY_PRESSED, 0L, modifiers, code, KeyEvent.CHAR_UNDEFINED);
  }

  @Test
  void f5OrCtrlOrCommandROrAltGraphRRefreshes() {
    assertTrue(LibraryUtils.isRefreshKeyEvent(key(KeyEvent.VK_F5, 0)));
    assertTrue(LibraryUtils.isRefreshKeyEvent(key(KeyEvent.VK_R, KeyEvent.CTRL_DOWN_MASK)));
    assertTrue(LibraryUtils.isRefreshKeyEvent(key(KeyEvent.VK_R, KeyEvent.META_DOWN_MASK)));
    assertTrue(LibraryUtils.isRefreshKeyEvent(key(KeyEvent.VK_R, KeyEvent.ALT_GRAPH_DOWN_MASK)));
    assertFalse(LibraryUtils.isRefreshKeyEvent(key(KeyEvent.VK_R, 0)));
    assertFalse(LibraryUtils.isRefreshKeyEvent(key(KeyEvent.VK_F6, KeyEvent.CTRL_DOWN_MASK)));
  }

  @Test
  void aMagnetLinkIsBuiltFromAHash() {
    assertEquals("magnet:?xt=urn:btih:abc123", TorrentUtil.getMagnet("abc123"));
  }
}
