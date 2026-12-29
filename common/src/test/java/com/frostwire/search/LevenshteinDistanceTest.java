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

package com.frostwire.search;

import static com.frostwire.search.PerformersHelper.levenshteinDistance;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class LevenshteinDistanceTest {
  @Test
  void countsInsertionsDeletionsAndSubstitutions() {
    assertEquals(0, levenshteinDistance("", ""));
    assertEquals(0, levenshteinDistance("hello", "hello"));
    assertEquals(5, levenshteinDistance("hello", ""));
    assertEquals(5, levenshteinDistance("", "world"));
    assertEquals(3, levenshteinDistance("abcdef", "abc"));
    assertEquals(3, levenshteinDistance("abc", "xyz"));
    assertEquals(3, levenshteinDistance("kitten", "sitting"));
    assertEquals(3, levenshteinDistance("saturday", "sunday"));
    assertEquals(
        5,
        levenshteinDistance(
            "the quick brown fox jumps over the lazy dog",
            "the quick brown fox jumped over the lazy cat"));
  }

  @Test
  void distinguishesCaseAndAccents() {
    assertEquals(1, levenshteinDistance("Hello", "hello"));
    assertEquals(1, levenshteinDistance("café", "cafe"));
  }
}
