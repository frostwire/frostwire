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

/**
 * Receives what a running Telluride process reports while it extracts metadata or downloads:
 * progress, the destination file name, errors, the exit code and the JSON metadata. {@link
 * TellurideAbstractListener} is an empty implementation to subclass.
 */
public interface TellurideListener {
  /**
   * Called for each progress line of the download, such as {@code [download] 30.5% of 277.93MiB at
   * 507.50KiB/s ETA 06:29}.
   *
   * @param completionPercentage percent done, more than 100 when the size was estimated too low, or
   *     negative when the total size is unknown
   * @param fileSize total size, or what has arrived so far when {@code completionPercentage} is
   *     negative, in {@code fileSizeUnits}
   * @param fileSizeUnits unit of the size: B, KiB, MiB, GiB, TiB or PiB
   * @param downloadSpeed current speed, in {@code downloadSpeedUnits}; 0 when it is unknown
   * @param downloadSpeedUnits unit of the speed, for example {@code MiB/s}
   * @param ETA estimated time left as printed by the process: {@code mm:ss} or {@code hh:mm:ss},
   *     another text such as {@code Unknown} without an estimate, or null when the line has none
   */
  void onProgress(
      float completionPercentage,
      float fileSize,
      String fileSizeUnits,
      float downloadSpeed,
      String downloadSpeedUnits,
      String ETA);

  /**
   * Called when the process prints an error line, or when no media could be found.
   *
   * @param errorMessage the offending output line, or a description of the problem
   */
  void onError(String errorMessage);

  /**
   * Called when the process ends.
   *
   * @param exitCode the exit status of the process
   */
  void onFinished(int exitCode);

  /**
   * Called when the process names the file it is writing, from the {@code [download] Destination:},
   * {@code [ExtractAudio] Destination:} and {@code [Merger]} lines, or the finished file it found
   * from an earlier download ({@code has already been downloaded}).
   *
   * @param outputFilename the path as printed by the process
   */
  void onDestination(String outputFilename);

  /** Call this to kill telluride process */
  boolean aborted();

  /** Called by the output parser when the process ends and it has JSON for us */
  void onMeta(String json);
}
