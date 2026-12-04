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

package com.limegroup.gnutella.gui.search;

import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;

/**
 * A Search Result transferable. Contains the ResultPanel and TableLines that are being transferred.
 */
public class SearchResultTransferable implements Transferable {
  /**
   * Flavor identifying a search result drag: a local object of this class, described as {@code
   * "FrostWire Search Result"}.
   */
  public static final DataFlavor dataFlavor =
      new DataFlavor(SearchResultTransferable.class, "FrostWire Search Result");

  private final SearchResultMediator panel;
  private final SearchResultDataLine[] lines;

  /**
   * Creates a transferable for a drag of result rows.
   *
   * @param panel the results tab the rows come from
   * @param lines the dragged rows
   */
  public SearchResultTransferable(SearchResultMediator panel, SearchResultDataLine[] lines) {
    this.panel = panel;
    this.lines = lines;
  }

  /** Returns the results tab the dragged rows come from. */
  public SearchResultMediator getResultPanel() {
    return panel;
  }

  /** Returns the dragged rows, not a copy. */
  public SearchResultDataLine[] getTableLines() {
    return lines;
  }

  /** Returns an array holding only {@link #dataFlavor}. */
  public DataFlavor[] getTransferDataFlavors() {
    return new DataFlavor[] {dataFlavor};
  }

  /** Returns whether {@code flavor} is {@link #dataFlavor}. */
  public boolean isDataFlavorSupported(DataFlavor flavor) {
    return flavor.equals(dataFlavor);
  }

  /**
   * Returns this transferable itself, which carries the tab and the rows.
   *
   * @throws UnsupportedFlavorException if {@code flavor} is not {@link #dataFlavor}
   */
  public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
    if (!isDataFlavorSupported(flavor)) throw new UnsupportedFlavorException(flavor);
    else return this;
  }
}
