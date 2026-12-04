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

package com.frostwire.licenses;

/**
 * A software or content license identified by its display name and the URL of its text. Equality is
 * by name only; see {@link Licenses} for the known instances.
 *
 * @author gubatron
 * @author aldenml
 */
public class License {
  private final String name;
  private final String url;

  License(String name, String url) {
    this.name = name;
    this.url = url;
  }

  /**
   * Returns the human-readable license name, which is also its identity for equals and hashCode and
   * the result of toString.
   */
  public String getName() {
    return name;
  }

  /** Returns the URL of the license text. */
  public String getUrl() {
    return url;
  }

  @Override
  public boolean equals(Object o) {
    if (!(o instanceof License)) {
      return false;
    }
    return name.equals(((License) o).name);
  }

  @Override
  public int hashCode() {
    return name.hashCode();
  }

  @Override
  public String toString() {
    return name;
  }
}
