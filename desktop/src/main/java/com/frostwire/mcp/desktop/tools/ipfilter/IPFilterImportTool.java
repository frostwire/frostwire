/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.ipfilter;

import com.frostwire.mcp.MCPTool;
import com.frostwire.mcp.desktop.adapters.LibraryAdapter;
import com.frostwire.regex.Matcher;
import com.frostwire.regex.Pattern;
import com.frostwire.util.Logger;
import com.frostwire.util.http.JdkHttpClient;
import com.google.gson.JsonObject;
import com.limegroup.gnutella.gui.options.panes.IPFilterTableMediator;
import com.limegroup.gnutella.gui.options.panes.ipfilter.BlockListFile;
import com.limegroup.gnutella.gui.options.panes.ipfilter.IPFilterRangeValidator;
import com.limegroup.gnutella.gui.options.panes.ipfilter.IPRange;
import com.limegroup.gnutella.gui.options.panes.ipfilter.SavedIPFilter;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.limewire.util.CommonUtils;

/**
 * MCP tool {@code frostwire_ipfilter_import}: Import IP filter ranges from a URL or local file path
 * (P2P/PeerGuardian format supported). Takes either a {@code url} to download a blocklist from or a
 * local {@code path}.
 */
public class IPFilterImportTool implements MCPTool {

  private static final Logger LOG = Logger.getLogger(IPFilterImportTool.class);
  private static final Pattern P2P_LINE_PATTERN =
      Pattern.compile("(.*)\\:(.*)\\-(.*)$", java.util.regex.Pattern.COMMENTS);

  @Override
  public String name() {
    return "frostwire_ipfilter_import";
  }

  @Override
  public String description() {
    return "Import IP filter ranges from a URL or local file path (P2P/PeerGuardian format supported).";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");

    JsonObject properties = new JsonObject();

    JsonObject urlProp = new JsonObject();
    urlProp.addProperty("type", "string");
    urlProp.addProperty("description", "URL to download the IP filter blocklist from");
    properties.add("url", urlProp);

    JsonObject pathProp = new JsonObject();
    pathProp.addProperty("type", "string");
    pathProp.addProperty("description", "Local file path of the IP filter blocklist");
    properties.add("path", pathProp);

    schema.add("properties", properties);
    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    JsonObject result = new JsonObject();

    String url = null;
    String path = null;
    if (arguments.has("url") && arguments.get("url").isJsonPrimitive()) {
      url = arguments.get("url").getAsString();
    }
    if (arguments.has("path") && arguments.get("path").isJsonPrimitive()) {
      path = arguments.get("path").getAsString();
    }

    if (url == null && path == null) {
      result.addProperty("error", "Either 'url' or 'path' must be provided");
      result.addProperty("imported", 0);
      return result;
    }

    File sourceFile;
    boolean shouldCleanup = false;

    if (url != null) {
      try {
        sourceFile = downloadBlocklist(url);
        shouldCleanup = true;
      } catch (Exception e) {
        LOG.error("IPFilterImportTool: Failed to download blocklist: " + e.getMessage(), e);
        result.addProperty("error", "Failed to download blocklist: " + e.getMessage());
        result.addProperty("imported", 0);
        return result;
      }
    } else {
      sourceFile = new File(path);
      if (LibraryAdapter.isForeignNetworkPath(path)
          || !sourceFile.exists()
          || !sourceFile.canRead()) {
        result.addProperty("error", "File not found or not readable: " + path);
        result.addProperty("imported", 0);
        return result;
      }
    }

    try {
      File plain =
          BlockListFile.decompress(sourceFile, CommonUtils.getUserSettingsDir(), percentage -> {});
      List<IPRange> ranges;
      try {
        ranges = readP2PFile(plain);
      } finally {
        if (plain != sourceFile) {
          plain.delete();
        }
      }
      int added = ranges.isEmpty() ? 0 : SavedIPFilter.add(ranges).size();
      IPFilterTableMediator.showSavedRanges();
      result.addProperty("imported", added);
      result.addProperty("alreadySaved", ranges.size() - added);
    } catch (Exception e) {
      LOG.error("IPFilterImportTool: Import failed: " + e.getMessage(), e);
      result.addProperty("error", "Import failed: " + e.getMessage());
      result.addProperty("imported", 0);
    } finally {
      if (shouldCleanup) {
        sourceFile.delete();
      }
    }

    return result;
  }

  private File downloadBlocklist(String url) throws IOException {
    File tempFile = new File(CommonUtils.getUserSettingsDir(), "mcp_blocklist_download.temp");
    JdkHttpClient http = new JdkHttpClient();
    try {
      http.save(url, tempFile, false, 60000, null, null);
    } catch (IOException | RuntimeException e) {
      tempFile.delete();
      throw e;
    }
    return tempFile;
  }

  static List<IPRange> validRanges(List<String> lines) {
    List<IPRange> ranges = new ArrayList<>();
    if (lines == null) {
      return ranges;
    }
    for (String raw : lines) {
      IPRange range = parseLine(raw);
      if (range == null) {
        continue;
      }
      try {
        IPFilterRangeValidator.parse(range);
        ranges.add(range);
      } catch (IllegalArgumentException e) {
        LOG.warn("IPFilterImportTool: Skipping invalid range: " + raw);
      }
    }
    return ranges;
  }

  static IPRange parseLine(String raw) {
    if (raw == null) {
      return null;
    }
    String line = raw.trim();
    if (line.isEmpty() || line.startsWith("#")) {
      return null;
    }
    Matcher matcher = P2P_LINE_PATTERN.matcher(line);
    if (!matcher.find()) {
      return null;
    }
    try {
      return new IPRange(matcher.group(1).trim(), matcher.group(2).trim(), matcher.group(3).trim());
    } catch (IllegalArgumentException e) {
      LOG.warn("IPFilterImportTool: Skipping invalid range: " + raw);
      return null;
    }
  }

  private static List<IPRange> readP2PFile(File file) throws IOException {
    List<String> lines = new ArrayList<>();
    try (BufferedReader reader =
        new BufferedReader(
            new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        lines.add(line);
      }
    }
    return validRanges(lines);
  }
}
