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

package com.frostwire.search.linuxtracker;

import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.FileSearchResult;
import com.frostwire.search.SearchPattern;
import com.frostwire.search.SizeParser;
import com.frostwire.util.HtmlManipulator;
import com.frostwire.util.Logger;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Search of LinuxTracker, {@code https://linuxtracker.org}, a tracker of Linux distributions and
 * other free software, through its search page {@code /torrents/?q=<query>}. Each result is a table
 * row whose name links to {@code /torrents/<info hash>/}, followed by cells for the category, the
 * date added ("Oct 25, 2026"), the size ("6.1 GB") and the seeds. A result downloads the site's
 * {@code .torrent} ({@code /torrents/<info hash>/download/}), which names LinuxTracker's own
 * tracker, where many of these torrents are seeded.
 */
public class LinuxTrackerSearchPattern implements SearchPattern {
  private static final Logger LOG = Logger.getLogger(LinuxTrackerSearchPattern.class);

  /** The engine's name, which results carry as their source. */
  public static final String SOURCE = "LinuxTracker";

  static final String DOMAIN = "linuxtracker.org";
  private static final String SITE = "https://" + DOMAIN;
  private static final int MAX_NAME_LENGTH = 150;
  private static final int MAX_ROWS = 100;

  // Each pattern runs on one table row, and none has nested repetition.
  private static final Pattern NAME =
      Pattern.compile("href=\"/torrents/([0-9a-fA-F]{40})/\"[^>]{0,200}>([^<]{1,500})</a>");
  private static final Pattern DATE =
      Pattern.compile("<td class=\"muted-cell\">\\s*([A-Z][a-z]{2} [0-9]{1,2}, [0-9]{4})\\s*</td>");
  private static final Pattern SIZE =
      Pattern.compile(
          "<td class=\"numeric muted-cell\">\\s*([0-9][0-9.,]{0,15})\\s*([KMGTP]?i?B)\\s*</td>");
  private static final Pattern SEEDS =
      Pattern.compile("class=\"numeric seeds[^\"]{0,40}\">\\s*<strong>([0-9]{1,18})</strong>");
  private static final DateTimeFormatter ADDED =
      DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);

  @Override
  public String getSearchUrl(String encodedKeywords) {
    return SITE + "/torrents/?q=" + encodedKeywords;
  }

  @Override
  public List<FileSearchResult> parseResults(String responseBody) {
    List<FileSearchResult> results = new ArrayList<>();
    if (responseBody == null || responseBody.isEmpty()) {
      return results;
    }
    int tbody = responseBody.indexOf("<tbody>");
    int from = tbody < 0 ? 0 : tbody;
    int rows = 0;
    while (rows < MAX_ROWS) {
      int start = responseBody.indexOf("<tr", from);
      if (start < 0) {
        break;
      }
      int end = responseBody.indexOf("</tr>", start);
      if (end < 0) {
        break;
      }
      rows++;
      FileSearchResult result = toResult(responseBody.substring(start, end));
      if (result != null) {
        results.add(result);
      }
      from = end + 5;
    }
    LOG.debug("LinuxTracker: " + results.size() + " results out of " + rows + " rows");
    return results;
  }

  /** Returns the result of one table row, or null when the row names no torrent. */
  private static FileSearchResult toResult(String row) {
    Matcher name = NAME.matcher(row);
    if (!name.find()) {
      return null;
    }
    String text = HtmlManipulator.replaceHtmlEntities(name.group(2)).trim();
    if (text.isEmpty()) {
      return null;
    }
    String displayName =
        text.length() > MAX_NAME_LENGTH ? text.substring(0, MAX_NAME_LENGTH) : text;
    String infoHash = name.group(1).toLowerCase(Locale.ROOT);
    String detailsUrl = SITE + "/torrents/" + infoHash + "/";

    return CompositeFileSearchResult.builder()
        .displayName(displayName)
        .filename(displayName + ".torrent")
        .size(size(row))
        .detailsUrl(detailsUrl)
        .source(SOURCE)
        .creationTime(added(row))
        .torrent(detailsUrl + "download/", infoHash, seeds(row), detailsUrl)
        .preliminary(false)
        .build();
  }

  private static long size(String row) {
    Matcher m = SIZE.matcher(row);
    if (!m.find()) {
      return -1;
    }
    try {
      return SizeParser.convertToBytes(
          Double.parseDouble(m.group(1).replace(",", "")), m.group(2).toUpperCase(Locale.ROOT));
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  private static int seeds(String row) {
    Matcher m = SEEDS.matcher(row);
    if (!m.find()) {
      return 0;
    }
    long seeds = Long.parseLong(m.group(1));
    return (int) Math.min(Integer.MAX_VALUE, seeds);
  }

  /** Milliseconds since the epoch of the day the torrent was added (UTC midnight), or -1. */
  private static long added(String row) {
    Matcher m = DATE.matcher(row);
    if (!m.find()) {
      return -1;
    }
    try {
      return LocalDate.parse(m.group(1), ADDED)
          .atStartOfDay(ZoneOffset.UTC)
          .toInstant()
          .toEpochMilli();
    } catch (DateTimeParseException e) {
      return -1;
    }
  }
}
