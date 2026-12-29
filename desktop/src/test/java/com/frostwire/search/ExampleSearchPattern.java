/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search;

import com.frostwire.util.HtmlManipulator;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The example of the search README: SearchGuideTest keeps the two the same. */
public class ExampleSearchPattern implements SearchPattern {
  private static final String SITE = "https://example.com";
  private static final int MAX_RESULTS = 100;

  // The page is untrusted: every repetition has a limit, and none is inside another.
  private static final Pattern ROW =
      Pattern.compile(
          "<a href=\"(/files/[0-9]{1,18})\">([^<]{1,300})</a>\\s{0,20}"
              + "<span>([0-9.]{1,10}) ([KMGT]?B)</span>");

  @Override
  public String getSearchUrl(String encodedKeywords) {
    return SITE + "/search?q=" + encodedKeywords;
  }

  @Override
  public List<FileSearchResult> parseResults(String responseBody) {
    List<FileSearchResult> results = new ArrayList<>();
    if (responseBody == null) {
      return results;
    }
    Matcher row = ROW.matcher(responseBody);
    while (results.size() < MAX_RESULTS && row.find()) {
      String name = HtmlManipulator.replaceHtmlEntities(row.group(2)).trim();
      String page = SITE + row.group(1);
      results.add(
          CompositeFileSearchResult.builder()
              .displayName(name)
              .filename(name)
              .size(SizeParser.parseSize(row.group(3) + " " + row.group(4)))
              .detailsUrl(page)
              .source("Example")
              .download(page + "/download")
              .build());
    }
    return results;
  }
}
