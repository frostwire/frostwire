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

package com.frostwire.gui.theme;

import java.util.Comparator;
import javax.swing.*;

/**
 * Describes one column of the file chooser's details view: title, width, alignment, visibility and
 * sort comparator. Derived from the JDK's internal class of the same name and filled in by {@code
 * ShellFolderManager.getFolderColumns}; {@link FilePane} reads it to build the details table's
 * column model and its row sorter.
 */
public class ShellFolderColumnInfo {
  private String title;
  private Integer width;
  private boolean visible;

  /**
   * Allowed values are {@link SwingConstants#LEFT}, {@link SwingConstants#RIGHT}, {@link
   * SwingConstants#LEADING}, {@link SwingConstants#TRAILING}, {@link SwingConstants#CENTER}
   */
  private final Integer alignment;

  private Comparator<Object> comparator;

  /**
   * <code>false</code> (default) if the comparator expects folders as arguments, and <code>true
   * </code> if folder's column values. The first option is used default for comparison on Windows
   * and also for separating files from directories when sorting using ShellFolderManager's inner
   * comparator.
   */
  private final boolean compareByColumn;

  ShellFolderColumnInfo(
      String title,
      Integer width,
      Integer alignment,
      boolean visible,
      Comparator<Object> comparator,
      boolean compareByColumn) {
    this.title = title;
    this.width = width;
    this.alignment = alignment;
    this.visible = visible;
    this.comparator = comparator;
    this.compareByColumn = compareByColumn;
  }

  ShellFolderColumnInfo(
      String title,
      Integer width,
      Integer alignment,
      boolean visible,
      Comparator<Object> comparator) {
    this(title, width, alignment, visible, comparator, false);
  }

  /**
   * Returns the column header text, or a {@code FileChooser.*HeaderText} resource key that {@code
   * FilePane} resolves through {@code UIManager}.
   *
   * @return the title or key
   */
  public String getTitle() {
    return title;
  }

  /**
   * Replaces the header title or resource key.
   *
   * @param title the new title
   */
  public void setTitle(String title) {
    this.title = title;
  }

  /**
   * Returns the preferred column width in pixels.
   *
   * @return the width, or null to let the {@code JTable} decide
   */
  public Integer getWidth() {
    return width;
  }

  /**
   * Sets the preferred column width.
   *
   * @param width pixels, or null for the table's choice
   */
  public void setWidth(Integer width) {
    this.width = width;
  }

  /**
   * Returns the cell alignment, one of the {@code SwingConstants} LEFT, RIGHT, LEADING, TRAILING or
   * CENTER.
   *
   * @return the alignment constant
   */
  public Integer getAlignment() {
    return alignment;
  }

  /**
   * Returns whether the column is shown in the details view; hidden columns are filtered out when
   * the details model is built.
   *
   * @return {@code true} if shown
   */
  public boolean isVisible() {
    return visible;
  }

  /**
   * Shows or hides the column.
   *
   * @param visible {@code true} to show it
   */
  public void setVisible(boolean visible) {
    this.visible = visible;
  }

  /**
   * Returns the comparator used to sort rows by this column; its arguments are folders or column
   * values depending on {@code isCompareByColumn()}.
   *
   * @return the comparator, may be null for an unsortable column
   */
  public Comparator<Object> getComparator() {
    return comparator;
  }

  /**
   * Sets the sort comparator.
   *
   * @param comparator the comparator, or null
   */
  public void setComparator(Comparator<Object> comparator) {
    this.comparator = comparator;
  }

  boolean isCompareByColumn() {
    return compareByColumn;
  }
}
