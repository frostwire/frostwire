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

package com.frostwire.search.telluride;

import com.frostwire.regex.Matcher;
import com.frostwire.regex.Pattern;
import com.frostwire.util.Logger;

/**
 * Interprets the output lines of a Telluride process and dispatches them to a {@link
 * TellurideListener}. In download mode it recognizes the destination lines and the progress line;
 * in metadata-only mode it collects every line and hands the JSON object to the listener when
 * {@link #done()} is called.
 */
public final class TellurideParser {
  static final Logger LOG = Logger.getLogger(TellurideParser.class);
  static final String DECIMAL_GROUP_FORMAT = "(?<%s>\\d{1,3}\\.\\d{1,3})";
  // sizes and rates have no upper bound on their integer part (1234.56MiB, 1234.50KiB/s)
  static final String UNBOUNDED_DECIMAL_GROUP_FORMAT = "(?<%s>\\d+\\.\\d{1,3})";
  static final String ETA_GROUP = "(?<eta>\\d{1,3}\\:\\d{1,3})";
  // [download]  30.5% of 277.93MiB at 507.50KiB/s ETA 06:29
  static final String REGEX_PROGRESS =
      "(?is)"
          + String.format(DECIMAL_GROUP_FORMAT, "percentage")
          + "\\% of .*?"
          + String.format(UNBOUNDED_DECIMAL_GROUP_FORMAT, "size")
          + "(?<unitSize>[KMGTP]iB) at.*?"
          + String.format(UNBOUNDED_DECIMAL_GROUP_FORMAT, "rate")
          + "(?<unitRate>[KMGTP]iB/s) ETA "
          + ETA_GROUP;
  static final Pattern downloadPattern = Pattern.compile(REGEX_PROGRESS);

  private static final String DOWNLOAD_PREFIX = "[download] ";
  private static final String ALREADY_DOWNLOADED_SUFFIX = " has already been downloaded";

  final TellurideListener processListener;
  final boolean metaOnly;
  final StringBuilder sb;

  TellurideParser(TellurideListener listener, boolean pMetaOnly) {
    processListener = listener;
    metaOnly = pMetaOnly;
    sb = new StringBuilder();
  }

  /**
   * Handles one line of process output. A line containing {@code ERROR:} goes to {@code onError}.
   * In metadata-only mode every other line is accumulated; otherwise destination and progress lines
   * are reported and anything else is ignored.
   *
   * @param line one line of output, without the line terminator
   */
  public void parse(String line) {
    if (line.contains("ERROR:")) {
      processListener.onError(line);
      return;
    }
    if (metaOnly) {
      sb.append(line);
    } else if (!line.isEmpty()) {
      // reports on the file name we're about to download - onDestination
      if (line.startsWith("[download] Destination: ")) {
        processListener.onDestination(line.substring("[download] Destination: ".length()));
        return;
      }
      // the file is there from an earlier download: it is this one's file, no progress follows
      if (line.startsWith(DOWNLOAD_PREFIX)
          && line.endsWith(ALREADY_DOWNLOADED_SUFFIX)
          && line.length() > DOWNLOAD_PREFIX.length() + ALREADY_DOWNLOADED_SUFFIX.length()) {
        processListener.onDestination(
            line.substring(
                DOWNLOAD_PREFIX.length(), line.length() - ALREADY_DOWNLOADED_SUFFIX.length()));
        return;
      }
      // with --audio-only the audio file (as it is, any format) is the final file
      if (line.startsWith("[ExtractAudio] Destination: ")) {
        processListener.onDestination(line.substring("[ExtractAudio] Destination: ".length()));
        return;
      }

      // a video+audio download is merged into the final name and both halves are deleted: the
      // final name is the file the download ends at
      if (line.startsWith("[Merger] Merging formats into ")) {
        String name = line.substring("[Merger] Merging formats into ".length()).trim();
        if (name.length() >= 2 && name.startsWith("\"") && name.endsWith("\"")) {
          name = name.substring(1, name.length() - 1);
        }
        processListener.onDestination(name);
        return;
      }

      // reports on progress
      Matcher progressMatcher = downloadPattern.matcher(line);
      if (progressMatcher.find()) {
        String percentage = progressMatcher.group("percentage");
        String size = progressMatcher.group("size");
        String unitSize = progressMatcher.group("unitSize");
        String rate = progressMatcher.group("rate");
        String unitRate = progressMatcher.group("unitRate");
        String eta = progressMatcher.group("eta");

        processListener.onProgress(
            Float.parseFloat(percentage),
            Float.parseFloat(size),
            unitSize,
            Float.parseFloat(rate),
            // hardcoded for now, we should parse this, we'll see how it integrates with
            // SearchResults
            unitRate,
            eta);
        return;
      }

      // reports on errors
    }
  }

  /**
   * Signals that the process output has ended. In metadata-only mode the collected text from its
   * first opening brace on is delivered with {@code onMeta}; when there is no JSON, or the listener
   * throws, {@code onError} is called with a "could not find downloadable media" message. Does
   * nothing in download mode.
   */
  public void done() {
    if (metaOnly) {
      String JSON = sb.toString();
      if (JSON != null && JSON.length() > 0) {
        int jsonStart = JSON.indexOf("{");
        if (jsonStart == -1) {
          LOG.error("TellurideParser.done() no JSON object found in telluride output");
          processListener.onError("Could not find downloadable media at the given URL");
          return;
        }
        try {
          processListener.onMeta(JSON.substring(jsonStart));
        } catch (Throwable t) {
          LOG.error("TellurideParser.done() error parsing JSON", t);
          processListener.onError("Could not find downloadable media at the given URL");
        }
      } else {
        processListener.onError("Could not find downloadable media at the given URL");
      }
    }
  }
}
