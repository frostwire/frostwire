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

import java.nio.ByteBuffer;

/**
 * The {@code mdat} box: the media samples themselves. This class has no fields, the payload is
 * never loaded into memory; readers skip it and writers write only its header, then stream the
 * data.
 *
 * @author gubatron
 * @author aldenml
 */
public final class MediaDataBox extends Box {
  MediaDataBox() {
    super(mdat);
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) {}

  @Override
  void write(OutputChannel ch, ByteBuffer buf) {}

  @Override
  void update() {}
}
