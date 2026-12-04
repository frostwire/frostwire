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

package com.frostwire.android.core.player;

import android.content.Context;
import com.frostwire.android.core.FWFileDescriptor;

/**
 * Player abstraction used by the app to play a {@link Playlist} of local files and to ask what is
 * playing. The implementation is {@code ApolloMediaPlayer}, backed by the music playback service.
 *
 * @author gubatron
 * @author aldenml
 */
public interface CoreMediaPlayer {

  /** Starts playing the playlist, beginning at its current item. An empty playlist does nothing. */
  void play(Playlist playlist);

  /** Stops playback if the music playback service is running. */
  void stop();

  /** Returns true while the music player is playing. */
  boolean isPlaying();

  /**
   * The current file the media player is playing.
   *
   * @return
   */
  FWFileDescriptor getCurrentFD(final Context context);

  /**
   * The current file the simple media player is playing.
   *
   * @return
   */
  FWFileDescriptor getSimplePlayerCurrentFD(final Context context);
}
