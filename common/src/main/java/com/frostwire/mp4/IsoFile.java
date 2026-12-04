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
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.util.LinkedList;

/**
 * Whole-file helpers over {@link IsoMedia}: read just the header boxes of an MP4, count boxes, or
 * blank out boxes in place. All methods take a seekable file and rewind it to offset 0 when done.
 *
 * @author gubatron
 * @author aldenml
 */
public final class IsoFile {
  private IsoFile() {}

  /**
   * Reads the top-level boxes of the file up to and including the {@code mdat} box header, without
   * reading the media data, so the result is typically {@code ftyp}, {@code moov} and an empty
   * {@code mdat} shell. Child boxes hang off their parents.
   *
   * @param in the MP4 file; positioned at 0 before and after
   * @param buf scratch buffer used for reading
   * @return the top-level boxes in file order
   * @throws IOException if the file is not a well-formed box sequence
   */
  public static LinkedList<Box> head(RandomAccessFile in, ByteBuffer buf) throws IOException {
    in.seek(0);
    final InputChannel ch = new InputChannel(in.getChannel());
    final LinkedList<Box> boxes = new LinkedList<>();
    IsoMedia.read(
        ch,
        buf,
        new IsoMedia.OnBoxListener() {
          @Override
          public boolean onBox(Box b) {
            if (b.parent == null) {
              boxes.add(b);
            }
            return b.type != Box.mdat;
          }
        });
    in.seek(0);
    return boxes;
  }

  /**
   * Counts the boxes of one type anywhere in the box tree of the file.
   *
   * @param in the MP4 file; positioned at 0 before and after
   * @param type a four-character code such as {@link Box#moov}, or 0 to count every box
   * @param buf scratch buffer used for reading
   * @return the number of boxes found
   * @throws IOException if the file is not a well-formed box sequence
   */
  public static int count(RandomAccessFile in, final int type, ByteBuffer buf) throws IOException {
    in.seek(0);
    final InputChannel ch = new InputChannel(in.getChannel());
    final Int32 n = new Int32(0);
    IsoMedia.read(
        ch,
        buf,
        new IsoMedia.OnBoxListener() {
          @Override
          public boolean onBox(Box b) {
            if (b.type == type || type == 0) {
              n.increment();
            }
            return true;
          }
        });
    in.seek(0);
    return n.get();
  }

  /**
   * This method replace the boxes with type {@code type} with a free space box only in the header.
   *
   * @param in
   * @param type
   * @param buf
   * @throws IOException
   */
  public static void free(RandomAccessFile in, final int type, final ByteBuffer buf)
      throws IOException {
    in.seek(0);
    final InputChannel ch = new InputChannel(in.getChannel());
    final LinkedList<Box> boxes = new LinkedList<>();
    IsoMedia.read(
        ch,
        buf,
        new IsoMedia.OnBoxListener() {
          @Override
          public boolean onBox(Box b) throws IOException {
            if (b.parent == null) {
              boxes.add(b);
            }
            if (b.type == type) {
              if (b.parent != null) {
                b.parent.boxes.remove(b);
                b.parent.boxes.add(FreeSpaceBox.free(b.length()));
                IO.skip(ch, b.length(), buf);
              }
            }
            return b.type != Box.mdat;
          }
        });
    in.seek(0);
    OutputChannel out = new OutputChannel(in.getChannel());
    IsoMedia.write(out, boxes, buf, IsoMedia.OnBoxListener.ALL);
    in.seek(0);
  }
}
