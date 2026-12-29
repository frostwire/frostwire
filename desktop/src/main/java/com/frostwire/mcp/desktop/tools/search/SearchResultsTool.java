/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.search;

import com.frostwire.mcp.MCPTool;
import com.frostwire.mcp.desktop.adapters.FoundFile;
import com.frostwire.mcp.desktop.adapters.SearchAdapter;
import com.frostwire.mcp.desktop.state.SearchSession;
import com.frostwire.mcp.desktop.state.SearchSessionManager;
import com.frostwire.search.SearchResult;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;

/**
 * MCP tool {@code frostwire_search_results}: Retrieve search results for a given search token with
 * optional filtering, sorting, and pagination. Takes the search {@code token} and optional {@code
 * offset} (default 0), {@code limit} (default 50), {@code sortBy} and {@code filter}.
 */
public class SearchResultsTool implements MCPTool {
  private static final int DEFAULT_LIMIT = 50;
  private static final int DEFAULT_OFFSET = 0;

  @Override
  public String name() {
    return "frostwire_search_results";
  }

  @Override
  public String description() {
    return "Retrieve search results for a given search token with optional filtering, sorting, and pagination.";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");

    JsonObject properties = new JsonObject();

    JsonObject tokenProp = new JsonObject();
    tokenProp.addProperty("type", "string");
    tokenProp.addProperty("description", "The search token returned by frostwire_search");
    properties.add("token", tokenProp);

    JsonObject offsetProp = new JsonObject();
    offsetProp.addProperty("type", "integer");
    offsetProp.addProperty("description", "Offset for pagination (default: 0)");
    properties.add("offset", offsetProp);

    JsonObject limitProp = new JsonObject();
    limitProp.addProperty("type", "integer");
    limitProp.addProperty("description", "Maximum number of results to return (default: 50)");
    properties.add("limit", limitProp);

    JsonObject sortByProp = new JsonObject();
    sortByProp.addProperty("type", "string");
    sortByProp.addProperty(
        "description",
        "Sort field: 'seeds', 'size', 'creationTime', or 'displayName' (default: no sorting)");
    properties.add("sortBy", sortByProp);

    JsonObject filterProp = new JsonObject();
    filterProp.addProperty("type", "object");
    filterProp.addProperty(
        "description",
        "Optional filters: minSize, maxSize (bytes), minSeeds, source, fileType ('torrent' or 'cloud')");
    properties.add("filter", filterProp);

    schema.add("properties", properties);

    JsonArray required = new JsonArray();
    required.add("token");
    schema.add("required", required);

    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    String tokenStr = arguments.get("token").getAsString();
    long token = Long.parseLong(tokenStr);

    SearchSession session = SearchSessionManager.instance().getSession(token);
    JsonObject result = new JsonObject();

    if (session == null) {
      result.addProperty("error", "No search session found for token " + tokenStr);
      return result;
    }

    int offset = arguments.has("offset") ? arguments.get("offset").getAsInt() : DEFAULT_OFFSET;
    int limit = arguments.has("limit") ? arguments.get("limit").getAsInt() : DEFAULT_LIMIT;
    String sortBy = arguments.has("sortBy") ? arguments.get("sortBy").getAsString() : null;

    List<SearchResult> allResults = new ArrayList<>(session.getResults());

    if (arguments.has("filter") && arguments.get("filter").isJsonObject()) {
      JsonObject filter = arguments.getAsJsonObject("filter");
      allResults = applyFilters(allResults, filter);
    }

    if (sortBy != null) {
      allResults = applySorting(allResults, sortBy);
    }

    int totalResults = allResults.size();
    int from = Math.min(offset, totalResults);
    int to = Math.min(offset + limit, totalResults);
    List<SearchResult> page = allResults.subList(from, to);

    JsonArray resultsArray = new JsonArray();
    for (SearchResult sr : page) {
      resultsArray.add(SearchAdapter.toMCPJson(sr));
    }

    result.add("results", resultsArray);
    result.addProperty("totalResults", totalResults);
    result.addProperty("offset", from);
    result.addProperty("limit", limit);
    result.addProperty("hasMore", to < totalResults);

    return result;
  }

  private List<SearchResult> applyFilters(List<SearchResult> results, JsonObject filter) {
    Long minSize = filter.has("minSize") ? filter.get("minSize").getAsLong() : null;
    Long maxSize = filter.has("maxSize") ? filter.get("maxSize").getAsLong() : null;
    Integer minSeeds = filter.has("minSeeds") ? filter.get("minSeeds").getAsInt() : null;
    String source = filter.has("source") ? filter.get("source").getAsString() : null;
    String fileType = filter.has("fileType") ? filter.get("fileType").getAsString() : null;

    return results.stream()
        .filter(
            sr -> {
              FoundFile file = FoundFile.of(sr);
              boolean torrent = file != null && file.torrent();
              if ("torrent".equals(fileType) && !torrent) {
                return false;
              }
              if ("cloud".equals(fileType) && (file == null || torrent)) {
                return false;
              }
              if (file != null) {
                if (minSize != null && file.size() < minSize) return false;
                if (maxSize != null && file.size() > maxSize) return false;
                if (torrent && minSeeds != null && file.seeds() < minSeeds) return false;
              }

              if (source != null && !source.equalsIgnoreCase(sr.getSource())) {
                return false;
              }

              return true;
            })
        .collect(Collectors.toList());
  }

  /** Orders by a number of the file, the largest first; a result without a file counts as 0. */
  private static Comparator<SearchResult> largestFirst(ToLongFunction<FoundFile> number) {
    return Comparator.comparingLong(
            (SearchResult sr) -> {
              FoundFile file = FoundFile.of(sr);
              return file == null ? 0 : number.applyAsLong(file);
            })
        .reversed();
  }

  private List<SearchResult> applySorting(List<SearchResult> results, String sortBy) {
    Comparator<SearchResult> comparator = null;
    switch (sortBy) {
      case "seeds":
        comparator = largestFirst(FoundFile::seeds);
        break;
      case "size":
        comparator = largestFirst(FoundFile::size);
        break;
      case "creationTime":
        comparator = (a, b) -> Long.compare(b.getCreationTime(), a.getCreationTime());
        break;
      case "displayName":
        comparator =
            Comparator.comparing(SearchResult::getDisplayName, String.CASE_INSENSITIVE_ORDER);
        break;
      default:
        break;
    }

    if (comparator != null) {
      results.sort(comparator);
    }
    return results;
  }
}
