/*
 *     Created by Angel Leon (@gubatron)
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
 * Streaming capability composed into a {@link CompositeFileSearchResult}.
 *
 * @param url the URL the media can be streamed from
 *     <p>Streaming capability metadata composed into FileSearchResult. Represents the optional
 *     streaming capability.
 * @author gubatron
 */
public record StreamingCapability(String url) {
  /** Returns the URL the media can be streamed from. */
  public String getUrl() {
    return url;
  }
}
