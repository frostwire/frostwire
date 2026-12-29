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

package com.frostwire.gui.library.tags;

import com.frostwire.util.Logger;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.function.Function;

/**
 * Reads the tags and the embedded cover of one audio or video file, picking the parser from the
 * file's extension (MP3, M4A and MP4 family, Ogg, FLAC, WMA and WAV). Parsing reads the file, so
 * call it off the EDT.
 *
 * @author aldenml
 * @author gubatron
 */
public class TagsReader {
  private static final Logger LOG = Logger.getLogger(TagsReader.class);
  private final File file;
  private final TagsParser parser;

  /**
   * Creates the reader and picks the parser for the file's extension.
   *
   * @param file the media file; with an unsupported extension the reader has no parser and its
   *     results are null
   */
  public TagsReader(File file) {
    this.file = file;
    parser = new TagsParserFactory().getInstance(file);
  }

  /**
   * Reads the file's tags.
   *
   * @return the cleaned tags, or null when the extension is not supported or the file cannot be
   *     parsed
   */
  public TagsData parse() {
    return read(TagsParser::parse);
  }

  /**
   * Reads the cover image embedded in the file.
   *
   * @return the image, or null when the file has none, can't be decoded or has no parser
   */
  public BufferedImage getArtwork() {
    return read(TagsParser::getArtwork);
  }

  /**
   * The parsers reserve as much memory, and follow as many boxes inside boxes, as a damaged file
   * claims to have. Running out of either means that this file can't be read, nothing more.
   */
  private <T> T read(Function<TagsParser, T> what) {
    if (parser == null) {
      LOG.warn("Unable to create tags parser for file: " + file);
      return null;
    }
    try {
      return what.apply(parser);
    } catch (OutOfMemoryError | StackOverflowError e) {
      LOG.warn("Damaged file: " + file + ", " + e);
      return null;
    }
  }

  @SuppressWarnings("unused")
  private boolean isEmpty(TagsData data) {
    return false; // default behavior for now
  }

  /** Returns the file this reader was created for. */
  public File getFile() {
    return file;
  }
}
