/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.adapters;

import com.frostwire.search.SearchResult;
import com.google.gson.JsonObject;

/** Converts search results to the JSON the MCP search tools return. */
public class SearchAdapter {
  private SearchAdapter() {}

  /**
   * Returns the common fields of a result (display name, source, creation time, details and
   * thumbnail URLs, license name) plus the ones of its kind: {@code seeds}, {@code hash} and {@code
   * torrentUrl} with {@code fileType} "torrent" for torrent results, or {@code downloadUrl} with
   * {@code fileType} "cloud" for HTTP results. Missing URLs and hashes become empty strings.
   *
   * @param result the result to convert
   */
  public static JsonObject toMCPJson(SearchResult result) {
    JsonObject json = new JsonObject();
    json.addProperty("displayName", result.getDisplayName());
    json.addProperty("source", result.getSource());
    json.addProperty("creationTime", result.getCreationTime());
    json.addProperty("detailsUrl", result.getDetailsUrl() != null ? result.getDetailsUrl() : "");
    json.addProperty(
        "thumbnailUrl", result.getThumbnailUrl() != null ? result.getThumbnailUrl() : "");
    json.addProperty("license", result.getLicense() != null ? result.getLicense().getName() : "");

    FoundFile file = FoundFile.of(result);
    if (file != null) {
      json.addProperty("filename", file.filename());
      json.addProperty("size", file.size());
      String address = file.url().get();
      String url = address != null ? address : "";
      if (file.torrent()) {
        json.addProperty("seeds", file.seeds());
        json.addProperty("hash", file.hash() != null ? file.hash() : "");
        json.addProperty("torrentUrl", url);
        json.addProperty("fileType", "torrent");
      } else {
        json.addProperty("downloadUrl", url);
        json.addProperty("fileType", "cloud");
      }
    }

    return json;
  }
}
