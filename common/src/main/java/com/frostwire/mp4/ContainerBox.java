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
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedList;

/**
 * A box whose payload is only other boxes (for example {@code moov}, {@code trak}, {@code stbl});
 * the children are in the inherited {@code boxes} list. On update it first sorts the children into
 * the order the ISO base media format expects for the container's type, then sums their sizes.
 *
 * @author gubatron
 * @author aldenml
 */
public class ContainerBox extends Box {
  private static final HashMap<Integer, int[]> mapping = buildMapping();

  ContainerBox(int type) {
    super(type);
    boxes = new LinkedList<>();
  }

  static long length(LinkedList<Box> boxes) {
    long s = 0;
    for (Box b : boxes) {
      b.update();
      if (b.size == 1) {
        s = s + b.largesize;
      } else if (b.size == 0) {
        throw new UnsupportedOperationException();
      } else {
        s = s + b.size;
      }
    }
    return s;
  }

  static void sort(LinkedList<Box> boxes, final int[] list) {
    Collections.sort(
        boxes,
        new Comparator<Box>() {
          @Override
          public int compare(Box o1, Box o2) {
            int x = Integer.MAX_VALUE;
            int y = Integer.MAX_VALUE;
            for (int i = 0; i < list.length; i++) {
              if (list[i] == o1.type) {
                x = i;
              }
              if (list[i] == o2.type) {
                y = i;
              }
            }
            return Integer.compare(x, y);
          }
        });
  }

  private static HashMap<Integer, int[]> buildMapping() {
    HashMap<Integer, int[]> map = new HashMap<>();
    map.put(moov, new int[] {mvhd, trak, mvex, ipmc, udta, meta});
    map.put(trak, new int[] {tkhd, tref, edts, mdia, udta, meta});
    map.put(edts, new int[] {elst});
    map.put(mdia, new int[] {mdhd, hdlr, minf});
    map.put(minf, new int[] {vmhd, smhd, hmhd, nmhd, dinf, stbl});
    map.put(dinf, new int[] {dref});
    map.put(
        stbl,
        new int[] {
          stsd, stts, ctts, stsc, stsz, stz2, stco, co64, stss, stsh, padb, stdp, sdtp, sbgp, sgpd,
          subs
        });
    map.put(mvex, new int[] {mehd, trex});
    map.put(moof, new int[] {mfhd, traf});
    map.put(traf, new int[] {tfhd, trun, sdtp, sbgp, subs});
    map.put(mfra, new int[] {tfra, mfro});
    map.put(udta, new int[] {cprt, meta});
    map.put(meta, new int[] {hdlr, dinf, ipmc, iloc, ipro, iinf, xml_, bxml, pitm, ilst});
    map.put(ipro, new int[] {sinf});
    map.put(sinf, new int[] {frma, imif, schm, schi});
    map.put(ilst, new int[] {Cnam, CART, aART, Calb, Cgen, gnre, Cday, trkn, stik, covr});
    return map;
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {}

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {}

  @Override
  final void update() {
    int[] list = mapping.get(type);
    if (list != null) {
      sort(boxes, list);
    }
    long s = 0;
    s += length(boxes);
    length(s);
  }
}
