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
 * The {@code moov} container: all the metadata of the presentation, the movie header ({@code
 * mvhd}), the tracks ({@code trak}), movie extends ({@code mvex}) and user data ({@code udta}); the
 * media bytes are in {@code mdat}.
 *
 * @author gubatron
 * @author aldenml
 */
public final class MovieBox extends ContainerBox {
  MovieBox() {
    super(moov);
  }
}
