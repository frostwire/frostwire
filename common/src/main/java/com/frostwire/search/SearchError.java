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

package com.frostwire.search;

/**
 * An error reported to a {@link SearchListener}: a numeric code and a message. {@link
 * SearchPerformer} uses code {@code -1} for unexpected exceptions.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SearchError {
  private final int code;
  private final String message;

  /**
   * Creates an error.
   *
   * @param code error code, {@code -1} when there is no specific one
   * @param message description of what failed
   */
  public SearchError(int code, String message) {
    this.code = code;
    this.message = message;
  }

  /** Returns the error code. */
  public int code() {
    return code;
  }

  /** Returns the description of the failure. */
  public String message() {
    return message;
  }
}
