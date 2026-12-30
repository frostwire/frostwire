/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2026, FrostWire(R). All rights reserved.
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

package com.limegroup.gnutella.gui.tables;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.event.TableModelEvent;
import javax.swing.table.TableModel;

/**
 * A sort put the rows of a table in another order. Listeners that don't know it see an ordinary
 * table-data-changed event.
 */
final class RowsReorderedEvent extends TableModelEvent {
  private static final long serialVersionUID = 1L;

  private final transient List<?> before;
  private final transient List<?> after;

  /**
   * @param source the model whose rows moved
   * @param before its lines in the former order
   * @param after its lines in the new order
   */
  RowsReorderedEvent(TableModel source, List<?> before, List<?> after) {
    super(source);
    this.before = before;
    this.after = after;
  }

  /** Returns where the line of this former row is now, or -1 if there is none. */
  int rowNow(int formerRow) {
    return rowsNow(new int[] {formerRow})[0];
  }

  /**
   * Returns where the lines of these different former rows are now, in the same order; -1 for one
   * gone.
   */
  int[] rowsNow(int[] formerRows) {
    int[] now = new int[formerRows.length];
    Arrays.fill(now, -1);
    if (formerRows.length == 0) {
      return now;
    }
    Map<Object, Integer> wanted = new IdentityHashMap<>();
    for (int i = 0; i < formerRows.length; i++) {
      if (formerRows[i] >= 0 && formerRows[i] < before.size()) {
        wanted.put(before.get(formerRows[i]), i);
      }
    }
    for (int row = 0; row < after.size(); row++) {
      Integer i = wanted.get(after.get(row));
      if (i != null) {
        now[i] = row;
      }
    }
    return now;
  }
}
