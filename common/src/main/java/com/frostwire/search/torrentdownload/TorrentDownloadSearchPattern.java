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

package com.frostwire.search.torrentdownload;

import com.frostwire.bittorrent.DefaultTrackers;
import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.FileSearchResult;
import com.frostwire.search.SearchPattern;
import com.frostwire.search.SizeParser;
import com.frostwire.util.HtmlManipulator;
import com.frostwire.util.Logger;
import com.frostwire.util.UrlUtils;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Search of TorrentDownload, {@code https://www.torrentdownload.info}, a search engine over many
 * torrent sites, through its RSS feed {@code /feed?q=<query>}: the search page itself sits behind a
 * browser check, the feed does not. Each {@code <item>} has the torrent's name as {@code <title>},
 * its page as {@code <link>}, a {@code <pubDate>} and a {@code <description>} such as {@code Size:
 * 697.57 MB Seeds: 4341 , Peers: 2956 Hash: A1425E0D...}. The magnet link is built from the hash
 * and FrostWire's default trackers.
 */
public class TorrentDownloadSearchPattern implements SearchPattern {
  private static final Logger LOG = Logger.getLogger(TorrentDownloadSearchPattern.class);

  /** The engine's name, which results carry as their source. */
  public static final String SOURCE = "TorrentDownload";

  static final String DOMAIN = "www.torrentdownload.info";
  private static final String SITE = "https://" + DOMAIN + "/";
  private static final int MAX_NAME_LENGTH = 150;
  private static final int MAX_ITEMS = 100;

  /**
   * Titles are cut to this length before their entities are decoded: decoding takes time that grows
   * with the square of the text, and the name shown is cut to 150 characters anyway.
   */
  private static final int MAX_TITLE_LENGTH = 1024;

  // Each pattern runs on one item's description, a short text, and has no nested repetition.
  private static final Pattern SIZE =
      Pattern.compile("Size:\\s*([0-9][0-9.,]{0,15})\\s*([KMGTP]?i?B)\\b");
  private static final Pattern SEEDS = Pattern.compile("Seeds:\\s*([0-9][0-9,]{0,15})");
  private static final Pattern HASH = Pattern.compile("Hash:\\s*([0-9A-Fa-f]{40})\\b");

  /** The site can keep the seed count of its last visit for years: older ones say nothing now. */
  private static final Duration MAX_SEEDS_AGE = Duration.ofDays(90);

  private static final DateTimeFormatter PUB_DATE =
      DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss Z", Locale.ENGLISH);

  @Override
  public String getSearchUrl(String encodedKeywords) {
    return SITE + "feed?q=" + encodedKeywords;
  }

  @Override
  public List<FileSearchResult> parseResults(String responseBody) {
    List<FileSearchResult> results = new ArrayList<>();
    if (responseBody == null || responseBody.isEmpty()) {
      return results;
    }
    int from = 0;
    int items = 0;
    while (items < MAX_ITEMS) {
      int start = responseBody.indexOf("<item>", from);
      if (start < 0) {
        break;
      }
      int end = responseBody.indexOf("</item>", start);
      if (end < 0) {
        break;
      }
      items++;
      FileSearchResult result = toResult(responseBody.substring(start, end));
      if (result != null) {
        results.add(result);
      }
      from = end + 7;
    }
    LOG.debug("TorrentDownload: " + results.size() + " results out of " + items + " items");
    return results;
  }

  /** Returns the result of one item, or null when it names no torrent. */
  private static FileSearchResult toResult(String item) {
    String title = element(item, "title");
    String description = element(item, "description");
    if (title == null || description == null) {
      return null;
    }
    Matcher hash = HASH.matcher(description);
    if (!hash.find()) {
      return null;
    }
    String cut = title.length() > MAX_TITLE_LENGTH ? title.substring(0, MAX_TITLE_LENGTH) : title;
    String name = HtmlManipulator.replaceHtmlEntities(cut).trim();
    if (name.isEmpty()) {
      return null;
    }
    String displayName =
        name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    String infoHash = hash.group(1).toLowerCase(Locale.ROOT);
    String magnet = UrlUtils.buildMagnetUrl(infoHash, name, DefaultTrackers.MAGNET_URL_PARAMETERS);
    String link = element(item, "link");
    long published = pubDate(element(item, "pubDate"));
    String detailsUrl = link != null && link.trim().startsWith(SITE) ? link.trim() : SITE;

    return CompositeFileSearchResult.builder()
        .displayName(displayName)
        .filename(displayName + ".torrent")
        .size(size(description))
        .detailsUrl(detailsUrl)
        .source(SOURCE)
        .creationTime(published)
        .torrent(
            magnet, infoHash, seeds(description, published, System.currentTimeMillis()), magnet)
        .preliminary(false)
        .build();
  }

  /** The text of the first {@code <name>} element of the item, or null. */
  private static String element(String item, String name) {
    int open = item.indexOf("<" + name + ">");
    if (open < 0) {
      return null;
    }
    int start = open + name.length() + 2;
    int close = item.indexOf("</" + name + ">", start);
    return close < 0 ? null : item.substring(start, close);
  }

  private static long size(String description) {
    Matcher m = SIZE.matcher(description);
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

  /**
   * The seeds in the description, or 0 (unknown) when the torrent was published more than {@link
   * #MAX_SEEDS_AGE} before {@code now} or at an unknown time (-1). Both are milliseconds since the
   * epoch.
   */
  static int seeds(String description, long published, long now) {
    Matcher m = SEEDS.matcher(description);
    if (now - published > MAX_SEEDS_AGE.toMillis() || !m.find()) {
      return 0;
    }
    try {
      return Integer.parseInt(m.group(1).replace(",", ""));
    } catch (NumberFormatException e) {
      return Integer.MAX_VALUE;
    }
  }

  /** Milliseconds since the epoch of an RSS date like {@code 31 Mar 2011 20:51:29 +0200}, or -1. */
  static long pubDate(String text) {
    if (text == null) {
      return -1;
    }
    String trimmed = text.trim();
    // RFC 822 dates may start with the day of the week.
    int comma = trimmed.indexOf(',');
    if (comma >= 0 && comma < 5) {
      trimmed = trimmed.substring(comma + 1).trim();
    }
    try {
      return ZonedDateTime.parse(trimmed, PUB_DATE).toInstant().toEpochMilli();
    } catch (DateTimeException | ArithmeticException e) {
      // A year such as +300000000 parses, then overflows when turned into milliseconds.
      return -1;
    }
  }
}
