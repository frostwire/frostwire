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

package com.frostwire.search;

import com.frostwire.regex.Pattern;

/**
 * A performer that extracts results from a page with a regular expression. {@link
 * PerformersHelper#searchPageHelper(RegexSearchPerformer, String, int)} drives the matching.
 *
 * @author gubatron
 * @author aldenml
 */
public interface RegexSearchPerformer<T extends SearchResult> extends ISearchPerformer {
  /**
   * Returns the primary pattern; each match is turned into a result by {@link
   * #fromMatcher(SearchMatcher)}.
   */
  Pattern getPattern();

  /**
   * Returns a fallback pattern used only when the primary pattern produced no results, or null if
   * there is none.
   */
  Pattern getAltPattern();

  /**
   * Builds a result from the current match.
   *
   * @param matcher the matcher positioned on a match of {@link #getPattern()}
   * @return the result, or null to skip this match
   */
  T fromMatcher(SearchMatcher matcher);
}
