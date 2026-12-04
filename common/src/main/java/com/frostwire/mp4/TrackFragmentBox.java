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

/**
 * The {@code traf} container: the samples of one track within a movie fragment ({@code tfhd},
 * {@code trun}, and optionally {@code sdtp}, {@code sbgp}, {@code subs}).
 *
 * @author gubatron
 * @author aldenml
 */
public final class TrackFragmentBox extends ContainerBox {
  TrackFragmentBox() {
    super(traf);
  }
}
