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

package com.frostwire.gui.library;

import com.frostwire.mp4.Mp4Demuxer;
import com.frostwire.mp4.Mp4Info;
import com.frostwire.transfers.ReservedFile;
import com.frostwire.util.Logger;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import org.apache.commons.io.FilenameUtils;

/** Extracts audio for the Library and Transfers tables. */
public final class AudioExtractor {
  private static final Logger LOG = Logger.getLogger(AudioExtractor.class);

  private AudioExtractor() {}

  /** Writes a new M4A beside the video, returning its file or null on failure. Call off the EDT. */
  public static File extract(File video) {
    File mp4 = video.getAbsoluteFile();
    String name = FilenameUtils.getBaseName(mp4.getName()) + ".m4a";
    while (true) {
      ReservedFile reserved =
          ReservedFile.reserve(
              n -> ReservedFile.numbered(mp4.getParentFile(), name, Integer.MAX_VALUE, n),
              file -> Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS));
      try {
        Mp4Demuxer.audio(mp4, reserved.file(), Mp4Info.audio(null, null, null, null), null, true);
        return reserved.file();
      } catch (FileAlreadyExistsException collision) {
        // Another process claimed the name during indexing. Try the next available number.
      } catch (IOException e) {
        LOG.error("Could not extract audio from " + mp4, e);
        return null;
      } finally {
        reserved.release();
      }
    }
  }
}
