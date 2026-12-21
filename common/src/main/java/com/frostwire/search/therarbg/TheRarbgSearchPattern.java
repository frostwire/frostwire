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

package com.frostwire.search.therarbg;

import com.frostwire.bittorrent.DefaultTrackers;
import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.FileSearchResult;
import com.frostwire.search.SearchPattern;
import com.frostwire.util.Logger;
import com.frostwire.util.UrlUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Search of TheRARBG, {@code https://therarbg.to}, through the JSON form of its search page: {@code
 * /get-posts/order:-se:keywords:<query>:paginate_by:50:format:json/} lists up to 50 results, most
 * seeded first, as {@code {"count":..,"results":[..]}}. Each result has {@code pk} (its id), {@code
 * n} (name), {@code a} (added, seconds since the epoch), {@code c} (category), {@code s} (size in
 * bytes), {@code se} and {@code le} (seeds and leechers) and {@code h} (the info hash, 40 hex
 * digits). The site answers without a browser check, so no page has to be crawled: the magnet link
 * is built from the info hash and FrostWire's default trackers.
 */
public class TheRarbgSearchPattern implements SearchPattern {
  private static final Logger LOG = Logger.getLogger(TheRarbgSearchPattern.class);

  /** The engine's name, which results carry as their source. */
  public static final String SOURCE = "TheRARBG";

  static final String DOMAIN = "therarbg.to";
  private static final int MAX_NAME_LENGTH = 150;
  private static final int INFO_HASH_LENGTH = 40;

  @Override
  public String getSearchUrl(String encodedKeywords) {
    // The query is a path segment whose options the site splits on ':' after decoding it, so an
    // encoded ':' would end the keywords (and could add options): search it as a space. A '/'
    // would end the segment, a '+' would be a literal plus.
    String keywords =
        encodedKeywords
            .replace("+", "%20")
            .replace("/", "%2F")
            .replace(":", "%20")
            .replace("%3A", "%20")
            .replace("%3a", "%20");
    return "https://"
        + DOMAIN
        + "/get-posts/order:-se:keywords:"
        + keywords
        + ":paginate_by:50:format:json/";
  }

  @Override
  public List<FileSearchResult> parseResults(String responseBody) {
    List<FileSearchResult> results = new ArrayList<>();
    if (responseBody == null || responseBody.isBlank()) {
      return results;
    }
    JsonElement root;
    try {
      root = JsonParser.parseString(responseBody.trim());
    } catch (JsonParseException e) {
      LOG.warn("TheRARBG: response is not JSON: " + e.getMessage());
      return results;
    }
    if (!root.isJsonObject() || !root.getAsJsonObject().has("results")) {
      LOG.warn("TheRARBG: expected an object with a results array");
      return results;
    }
    JsonElement rows = root.getAsJsonObject().get("results");
    if (!rows.isJsonArray()) {
      return results;
    }
    JsonArray array = rows.getAsJsonArray();
    for (JsonElement row : array) {
      FileSearchResult result = row.isJsonObject() ? toResult(row.getAsJsonObject()) : null;
      if (result != null) {
        results.add(result);
      }
    }
    LOG.debug("TheRARBG: " + results.size() + " results out of " + array.size() + " rows");
    return results;
  }

  /** Returns the result of one row, or null when the row holds no usable torrent. */
  private static FileSearchResult toResult(JsonObject row) {
    String name = string(row, "n");
    String infoHash = string(row, "h");
    if (name == null || name.isBlank() || !isInfoHash(infoHash)) {
      return null;
    }
    name = name.trim();
    String displayName =
        name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    infoHash = infoHash.toLowerCase(Locale.ROOT);
    String magnet = UrlUtils.buildMagnetUrl(infoHash, name, DefaultTrackers.MAGNET_URL_PARAMETERS);
    long added = number(row, "a");
    String id = string(row, "pk");
    String detailsUrl =
        id == null || id.isBlank()
            ? "https://" + DOMAIN + "/"
            : "https://" + DOMAIN + "/post-detail/" + UrlUtils.encode(id) + "/" + slug(name) + "/";

    return CompositeFileSearchResult.builder()
        .displayName(displayName)
        .filename(displayName + ".torrent")
        .size(number(row, "s"))
        .detailsUrl(detailsUrl)
        .source(SOURCE)
        .creationTime(added > 0 && added < Long.MAX_VALUE / 1000 ? added * 1000 : -1)
        .torrent(magnet, infoHash, (int) Math.min(Integer.MAX_VALUE, number(row, "se")), magnet)
        .preliminary(false)
        .build();
  }

  /** The site's page name for a result: its name in lower case, spaces as dashes, URL-encoded. */
  static String slug(String name) {
    return UrlUtils.encode(name.toLowerCase(Locale.ROOT).replace(' ', '-'));
  }

  private static boolean isInfoHash(String s) {
    if (s == null || s.length() != INFO_HASH_LENGTH) {
      return false;
    }
    for (int i = 0; i < s.length(); i++) {
      if (Character.digit(s.charAt(i), 16) < 0) {
        return false;
      }
    }
    return true;
  }

  /** Returns the field as text when it is a JSON string or number, else null. */
  private static String string(JsonObject row, String field) {
    JsonElement e = row.get(field);
    return e == null || !e.isJsonPrimitive() ? null : e.getAsString();
  }

  /** Returns the field as a non-negative whole number, or 0 when it is absent or not one. */
  private static long number(JsonObject row, String field) {
    JsonElement e = row.get(field);
    if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
      return 0;
    }
    try {
      long value = e.getAsJsonPrimitive().getAsBigDecimal().longValueExact();
      return Math.max(0, value);
    } catch (ArithmeticException | NumberFormatException ex) {
      return 0;
    }
  }
}
