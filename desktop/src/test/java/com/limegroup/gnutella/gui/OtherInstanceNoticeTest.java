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

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Locale;
import org.junit.jupiter.api.Test;

class OtherInstanceNoticeTest {

  @Test
  void theMessageSaysWhyItClosesAndWhatToDo() {
    String m = OtherInstanceNotice.message();
    assertTrue(m.contains("already running"), m);
    assertTrue(m.contains("Only one FrostWire"), m);
    assertTrue(m.contains("first close"), m);
    assertFalse(OtherInstanceNotice.title().isBlank());
  }

  /** The texts exist in the catalogs: Spanish gets Spanish, not the English source. */
  @Test
  void theTextsAreTranslated() {
    Locale es = Locale.of("es");
    assertNotEquals("FrostWire is already running", I18n.trl("FrostWire is already running", es));
  }
}
