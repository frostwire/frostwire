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

package com.frostwire.gui.library;

import com.frostwire.gui.bittorrent.TorrentUtil;
import com.frostwire.gui.library.tags.TagsData;
import com.frostwire.gui.library.tags.TagsReader;
import com.frostwire.util.HistoHashMap;
import com.frostwire.util.Logger;
import com.frostwire.util.PlaybackUtil;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.util.WarmExecutors;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.List;
import java.util.Map.Entry;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import org.limewire.util.FileUtils;

/**
 * Helpers of the Library: a worker for reading files and tags off the EDT, folder scans for audio,
 * the time format of the table and parsing of lyrics.
 *
 * @author gubatron
 * @author aldenml
 */
public class LibraryUtils {
  @SuppressWarnings("unused")
  private static final Logger LOG = Logger.getLogger(LibraryUtils.class);

  /**
   * Runs the library's file and tag reads off the EDT. The EDT feeds it on selections (lyrics, a
   * transfer's media flags), so its worker never times out and feeding it never starts a thread.
   */
  private static final ExecutorService executor =
      WarmExecutors.serialQueue("LibraryUtils-Executor");

  // Zero behavior change unless you start with -Dfw.debug.assertNoEdtIO=true
  private static final boolean ASSERT_NO_EDT_IO = Boolean.getBoolean("fw.debug.assertNoEdtIO");

  /**
   * Returns the single-thread queue that runs the Library's file and tag reads in order, off the
   * EDT.
   */
  public static ExecutorService getExecutor() {
    return executor;
  }

  /**
   * Formats a duration as {@code MM:SS}, {@code HH:MM:SS} once it reaches an hour, or as a number
   * of days ({@code "2 days"}) from 24 hours on. Negative values count as 0.
   *
   * @param s the duration in seconds
   */
  public static String getSecondsInDDHHMMSS(int s) {
    if (s < 0) {
      s = 0;
    }
    StringBuilder result = new StringBuilder();
    String DD;
    String HH;
    String MM;
    String SS;
    // math
    int days = s / 86400;
    int r = s % 86400;
    int hours = r / 3600;
    r = s % 3600;
    int minutes = r / 60;
    int seconds = r % 60;
    // padding
    DD = String.valueOf(days);
    HH = (hours < 10) ? "0" + hours : String.valueOf(hours);
    MM = (minutes < 10) ? "0" + minutes : String.valueOf(minutes);
    SS = (seconds < 10) ? "0" + seconds : String.valueOf(seconds);
    // lazy formatting
    if (days > 0) {
      result.append(DD);
      result.append(" day");
      if (days > 1) {
        result.append("s");
      }
      return result.toString();
    }
    if (hours > 0) {
      result.append(HH);
      result.append(":");
    }
    result.append(MM);
    result.append(":");
    result.append(SS);
    return result.toString();
  }

  /**
   * Tells whether a folder holds a playable file, looking up to 4 levels deep and skipping files of
   * running torrents that are incomplete. It reads the disk and so returns false right away when
   * called on the EDT.
   *
   * @param directory the folder to search; null or a non-folder gives false
   */
  public static boolean directoryContainsPlayableExtensions(File directory) {
    if (EventQueue.isDispatchThread()) {
      return false;
    }
    return directoryContainsAudio(directory);
  }

  /**
   * Tells whether a folder holds a playable audio file, with the same search as {@link
   * #directoryContainsPlayableExtensions}. Returns false right away when called on the EDT.
   *
   * @param directory the folder to search; null or a non-folder gives false
   */
  public static boolean directoryContainsAudio(File directory) {
    if (EventQueue.isDispatchThread()) {
      return false;
    }
    Set<File> ignore = TorrentUtil.getIgnorableFiles();
    return directoryContainsExtension(directory, 4, ignore, PlaybackUtil.getPlayableExtensions());
  }

  /**
   * Tells whether a folder holds a file with the given extension, looking up to 4 levels deep and
   * skipping files of running torrents that are incomplete. It reads the disk, so call it off the
   * EDT; it throws {@link IllegalStateException} on the EDT when started with {@code
   * -Dfw.debug.assertNoEdtIO=true}.
   *
   * @param directory the folder to search; null or a non-folder gives false
   * @param extensionWithoutDot the extension to match, such as {@code "mp3"}
   */
  @SuppressWarnings("SameParameterValue")
  public static boolean directoryContainsExtension(File directory, String extensionWithoutDot) {
    // Optional safety net to prevent future EDT misuse (off by default)
    if (ASSERT_NO_EDT_IO && EventQueue.isDispatchThread()) {
      throw new IllegalStateException("directoryContainsExtension called on EDT");
    }
    Set<File> ignore = TorrentUtil.getIgnorableFiles();
    return directoryContainsExtension(directory, 4, ignore, extensionWithoutDot);
  }

  private static boolean directoryContainsExtension(
      File directory, int depth, Set<File> ignore, String... extensionWithoutDot) {
    try {
      if (directory == null || !directory.isDirectory()) {
        return false;
      }
      File[] files = directory.listFiles();
      if (files == null || files.length == 0) {
        return false;
      }
      for (File childFile : files) {
        if (!childFile.isDirectory()) {
          if (FileUtils.hasExtension(childFile.getAbsolutePath(), extensionWithoutDot)
              && !ignore.contains(childFile)) {
            return true;
          }
        } else {
          if (depth > 0) {
            if (directoryContainsExtension(childFile, depth - 1, ignore, extensionWithoutDot)) {
              return true;
            }
          }
        }
      }
    } catch (NullPointerException e) {
      // NPE reported in bug manager, ignore until refactor
    }
    return false;
  }

  private static Entry<String, Integer> mostFrequent(HistoHashMap<String> map) {
    List<Entry<String, Integer>> h = map.histogram();
    return h.get(h.size() - 1);
  }

  private static String suggestPlaylistName(File[] mediaFiles) {
    HistoHashMap<String> artistNames = new HistoHashMap<>();
    HistoHashMap<String> artistsAlbums = new HistoHashMap<>();
    HistoHashMap<String> albumNames = new HistoHashMap<>();
    HistoHashMap<String> genres = new HistoHashMap<>();
    for (File mf : mediaFiles) {
      if (PlaybackUtil.isPlayableFile(mf)) {
        TagsData mt = new TagsReader(mf).parse();
        artistNames.update(mt.getArtist());
        artistsAlbums.update(mt.getArtist() + " - " + mt.getAlbum());
        albumNames.update(mt.getAlbum());
        genres.update("(" + mt.getGenre() + ")");
      }
    }
    Entry<String, Integer> topArtist = mostFrequent(artistNames);
    Entry<String, Integer> topArtistAlbumEntry = mostFrequent(artistsAlbums);
    Entry<String, Integer> topAlbum = mostFrequent(albumNames);
    Entry<String, Integer> topGenreEntry = mostFrequent(genres);
    String topArtistName = topArtist.getKey();
    int topArtistNameCount = topArtist.getValue();
    String topArtistAlbum = topArtistAlbumEntry.getKey();
    int topArtistAlbumCount = topArtistAlbumEntry.getValue();
    String topAlbumName = topAlbum.getKey();
    int topAlbumNameCount = topAlbum.getValue();
    String topGenre = topGenreEntry.getKey();
    String suggestedPlaylistName = topArtistName;
    if (topArtistAlbumCount >= topArtistNameCount) {
      suggestedPlaylistName = topArtistAlbum;
    } else if (topAlbumNameCount >= topArtistNameCount) {
      suggestedPlaylistName = topAlbumName;
      if (topArtistNameCount > 3) {
        suggestedPlaylistName = topArtistName + " - " + suggestedPlaylistName;
      }
    }
    if (!topGenre.equals("()")) {
      suggestedPlaylistName = suggestedPlaylistName + " " + topGenre;
    }
    return suggestedPlaylistName;
  }

  static boolean isRefreshKeyEvent(KeyEvent e) {
    int keyCode = e.getKeyCode();
    boolean ctrlCmdDown = e.isControlDown() || e.isAltGraphDown() || e.isMetaDown();
    return keyCode == KeyEvent.VK_F5 || (ctrlCmdDown && keyCode == KeyEvent.VK_R);
  }

  static void asyncParseLyrics(
      final TagsReader tagsReader, final OnLyricsParsedUICallback uiCallback) {
    File audioFile = tagsReader.getFile();
    if (audioFile == null || !audioFile.isFile() || !audioFile.canRead() || uiCallback == null) {
      if (uiCallback != null) {
        uiCallback.setLyrics("");
        GUIMediator.safeInvokeLater(uiCallback);
      }
      return;
    }
    executor.submit(
        () -> {
          TagsData tagsData = tagsReader.parse();
          if (tagsData != null) {
            uiCallback.setLyrics(tagsData.getLyrics()); // can't be null, only ""
            GUIMediator.safeInvokeLater(uiCallback);
          }
        });
  }

  /**
   * The callback of the lyrics lookup: its {@link #run()} is called on the EDT once the lyrics are
   * known and the lyrics are available to the subclass through the package-private accessor.
   */
  public abstract static class OnLyricsParsedUICallback implements Runnable {
    private String lyrics;

    String getLyrics() {
      return lyrics;
    }

    void setLyrics(String lyrics) {
      this.lyrics = lyrics;
    }

    /**
     * Called on the EDT when the lyrics of the file are ready; an empty string stands for no
     * lyrics.
     */
    public abstract void run();
  }
}
