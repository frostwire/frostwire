/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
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

package com.frostwire.mp4;

import java.util.LinkedList;

/**
 * The {@code meta} box: a full box (version and flags) that contains the metadata boxes, such as
 * the handler and the iTunes {@code ilst} item list. Its children are read as regular boxes after
 * the 4-byte header.
 *
 * @author gubatron
 * @author aldenml
 */
public final class MetaBox extends FullBox {
  MetaBox() {
    super(meta);
    boxes = new LinkedList<>();
  }

  @Override
  void update() {
    long s = 0;
    s += 4; // full box
    s += ContainerBox.length(boxes);
    length(s);
  }
}
