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

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Data reference entry ({@code url }) of {@code dref}: where a track's media data is. An entry with
 * no location means the data is in the same file.
 *
 * @author gubatron
 * @author aldenml
 */
public final class DataEntryUrlBox extends FullBox {
  /** The location URL in UTF-8, without the terminating NUL; null if absent. */
  protected byte[] location;

  DataEntryUrlBox() {
    super(url_);
  }

  /** Returns the URL as text, or null when the entry has no location (data in this same file). */
  public String location() {
    return location != null ? Utf8.convert(location) : null;
  }

  /**
   * Sets the location written as a NUL-terminated UTF-8 string.
   *
   * @param value the URL; null writes no location
   */
  public void location(String value) {
    location = value != null ? Utf8.convert(value) : null;
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    super.read(ch, buf);
    int len = payloadLength(4);
    if (len != 0) {
      IO.read(ch, len, buf);
      if (buf.remaining() > 0) {
        location = IO.str(buf);
      }
    }
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    super.write(ch, buf);
    if (location != null) {
      buf.put(location);
      buf.put((byte) 0);
    }
    if (buf.position() > 0) {
      IO.write(ch, buf.position(), buf);
    }
  }

  @Override
  void update() {
    long s = 0;
    s += 4; // full box
    if (location != null) {
      s += location.length + 1;
    }
    length(s);
  }
}
