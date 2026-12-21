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

package com.frostwire.search.yts;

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
 * Search of YTS, a site of movies, through its JSON API {@code
 * https://movies-api.accel.li/api/v2/list_movies.json?query_term=<query>}, the API base YTS itself
 * points clients to. The answer is {@code {"status":"ok","data":{"movies":[..]}}}; a movie has
 * {@code title_long} ("Title (Year)"), {@code url} (its page), {@code medium_cover_image} and
 * {@code torrents}, one per copy, each with {@code hash}, {@code quality} ("1080p"), {@code type}
 * ("bluray", "web"), {@code video_codec}, {@code seeds}, {@code size_bytes} and {@code
 * date_uploaded_unix}. Every torrent is a result; its magnet link is built from the hash and
 * FrostWire's default trackers, since the site's own addresses change.
 */
public class YtsSearchPattern implements SearchPattern {
  private static final Logger LOG = Logger.getLogger(YtsSearchPattern.class);

  /** The engine's name, which results carry as their source. */
  public static final String SOURCE = "YTS";

  static final String API_DOMAIN = "movies-api.accel.li";
  private static final int MAX_NAME_LENGTH = 150;
  private static final int MAX_DETAIL_LENGTH = 20;
  private static final int INFO_HASH_LENGTH = 40;

  @Override
  public String getSearchUrl(String encodedKeywords) {
    return "https://"
        + API_DOMAIN
        + "/api/v2/list_movies.json?limit=50&query_term="
        + encodedKeywords;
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
      LOG.warn("YTS: response is not JSON: " + e.getMessage());
      return results;
    }
    JsonArray movies = array(object(object(root), "data"), "movies");
    if (movies == null) {
      return results; // a search without matches has no "movies"
    }
    for (JsonElement movie : movies) {
      JsonObject m = object(movie);
      JsonArray torrents = array(m, "torrents");
      String title = string(m, "title_long");
      if (torrents == null || title == null || title.isBlank()) {
        continue;
      }
      for (JsonElement torrent : torrents) {
        FileSearchResult result = toResult(m, title.trim(), object(torrent));
        if (result != null) {
          results.add(result);
        }
      }
    }
    LOG.debug("YTS: " + results.size() + " results");
    return results;
  }

  /** Returns the result of one torrent of a movie, or null when it has no valid info hash. */
  private static FileSearchResult toResult(JsonObject movie, String title, JsonObject torrent) {
    String infoHash = string(torrent, "hash");
    if (!isInfoHash(infoHash)) {
      return null;
    }
    infoHash = infoHash.toLowerCase(Locale.ROOT);
    StringBuilder name = new StringBuilder(title);
    for (String field : new String[] {"quality", "type", "video_codec"}) {
      String value = string(torrent, field);
      if (value != null && !value.isBlank() && value.length() <= MAX_DETAIL_LENGTH) {
        name.append(' ').append(value.trim());
      }
    }
    String fullName = name.toString();
    String displayName =
        fullName.length() > MAX_NAME_LENGTH ? fullName.substring(0, MAX_NAME_LENGTH) : fullName;
    String magnet =
        UrlUtils.buildMagnetUrl(infoHash, fullName, DefaultTrackers.MAGNET_URL_PARAMETERS);
    long uploaded = number(torrent, "date_uploaded_unix");

    CompositeFileSearchResult.Builder builder =
        CompositeFileSearchResult.builder()
            .displayName(displayName)
            .filename(displayName + ".torrent")
            .size(number(torrent, "size_bytes"))
            .detailsUrl(https(string(movie, "url"), "https://" + API_DOMAIN + "/"))
            .source(SOURCE)
            .creationTime(uploaded > 0 && uploaded < Long.MAX_VALUE / 1000 ? uploaded * 1000 : -1)
            .torrent(
                magnet,
                infoHash,
                (int) Math.min(Integer.MAX_VALUE, number(torrent, "seeds")),
                magnet)
            .preliminary(false);
    String cover = https(string(movie, "medium_cover_image"), null);
    if (cover != null) {
      builder.thumbnailUrl(cover);
    }
    return builder.build();
  }

  /** The address when it is an https URL, else the fallback. */
  private static String https(String url, String fallback) {
    return url != null && url.startsWith("https://") && url.length() < 2048 ? url : fallback;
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

  private static JsonObject object(JsonElement e) {
    return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
  }

  private static JsonObject object(JsonObject parent, String field) {
    return parent == null ? null : object(parent.get(field));
  }

  private static JsonArray array(JsonObject parent, String field) {
    JsonElement e = parent == null ? null : parent.get(field);
    return e != null && e.isJsonArray() ? e.getAsJsonArray() : null;
  }

  /** Returns the field as text when it is a JSON string or number, else null. */
  private static String string(JsonObject row, String field) {
    JsonElement e = row == null ? null : row.get(field);
    return e == null || !e.isJsonPrimitive() ? null : e.getAsString();
  }

  /** Returns the field as a non-negative whole number, or 0 when it is absent or not one. */
  private static long number(JsonObject row, String field) {
    JsonElement e = row == null ? null : row.get(field);
    if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
      return 0;
    }
    try {
      return Math.max(0, e.getAsJsonPrimitive().getAsBigDecimal().longValueExact());
    } catch (ArithmeticException | NumberFormatException ex) {
      return 0;
    }
  }
}
