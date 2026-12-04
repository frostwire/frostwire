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

package com.frostwire.gui.filters;

import com.limegroup.gnutella.settings.FilterSettings;
import java.util.Vector;

/**
 * Default {@link SearchFilterFactory}: builds a {@link KeywordFilter} from the banned words and the
 * adult-content switch in {@code FilterSettings}.
 *
 * @author gubatron
 * @author aldenml
 */
public class SearchFilterFactoryImpl implements SearchFilterFactory {
  /** Creates the factory; it holds no state. */
  public SearchFilterFactoryImpl() {}

  /**
   * Returns a composite filter of the given filters.
   *
   * @param filters a Vector of SpamFilter.
   */
  private static SearchFilter compose(Vector<? extends SearchFilter> filters) {
    // As a minor optimization, we avoid a few method calls in
    // special cases.
    if (filters.size() == 0) {
      return new AllowFilter();
    } else if (filters.size() == 1) {
      return filters.get(0);
    } else {
      SearchFilter[] delegates = new SearchFilter[filters.size()];
      filters.copyInto(delegates);
      return new CompositeFilter(delegates);
    }
  }

  /**
   * Returns a {@link KeywordFilter} loaded with {@code FilterSettings.BANNED_WORDS} (plus the
   * built-in adult list when {@code FILTER_ADULT} is on), or an {@link AllowFilter} when neither is
   * set.
   *
   * @return the filter for the current settings
   */
  public SearchFilter createFilter() {
    Vector<SearchFilter> buf = new Vector<>();
    String[] badWords = FilterSettings.BANNED_WORDS.getValue();
    boolean filterAdult = FilterSettings.FILTER_ADULT.getValue();
    if (badWords.length != 0 || filterAdult) {
      KeywordFilter kf = new KeywordFilter();
      for (String badWord : badWords) kf.disallow(badWord);
      if (filterAdult) kf.disallowAdult();
      buf.add(kf);
    }
    return compose(buf);
  }
}
