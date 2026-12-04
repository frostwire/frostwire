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

import java.util.List;

/**
 * Client callbacks of a {@link TellurideSearchPerformer}: the parsed metadata, the final results
 * and failures.
 */
public interface TellurideSearchPerformerListener {
  /**
   * Called when the Telluride executable is missing, not a file or not executable.
   *
   * @param e the exception describing which check failed
   */
  void onTellurideBinaryNotFound(IllegalArgumentException e);

  /**
   * Called with the yt-dlp metadata of a single video, before the results are chosen from it.
   *
   * @param token identifier of the search
   * @param result the parsed metadata
   */
  void onTellurideJSONResult(
      final long token, final TellurideSearchPerformer.TellurideJSONResult result);

  /**
   * Called when Telluride failed or found nothing to download.
   *
   * @param token identifier of the search
   * @param errorMessage description of the problem
   */
  void onError(final long token, final String errorMessage);

  /**
   * Called with the final results of a request, possibly an empty list.
   *
   * @param token identifier of the search
   * @param results the rows to show
   */
  void onSearchResults(final long token, final List<TellurideSearchResult> results);
}
