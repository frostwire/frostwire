/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.library;

import com.frostwire.mcp.MCPTool;
import com.frostwire.mcp.desktop.adapters.LibraryAdapter;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.awt.Desktop;
import java.io.File;
import java.nio.file.Path;
import org.apache.commons.io.FilenameUtils;

/**
 * MCP tool {@code frostwire_library_open}: Open a library file with the system's default
 * application. Takes the absolute {@code path} of the file. Only audio, video, images, documents
 * and torrents inside the library are opened, never programs.
 */
public final class LibraryOpenTool implements MCPTool {

  @Override
  public String name() {
    return "frostwire_library_open";
  }

  @Override
  public String description() {
    return "Open a file of the library with the system's default application. Only audio, video,"
        + " images except SVG, documents and torrents are opened, never programs.";
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");
    JsonObject props = new JsonObject();
    JsonObject pathProp = new JsonObject();
    pathProp.addProperty("type", "string");
    pathProp.addProperty("description", "Absolute path to the file to open");
    props.add("path", pathProp);
    schema.add("properties", props);
    JsonArray required = new JsonArray();
    required.add("path");
    schema.add("required", required);
    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    if (arguments == null || !arguments.has("path")) {
      return errorResult("Missing required parameter: path");
    }
    String path = arguments.get("path").getAsString();
    if (path == null || path.isEmpty()) {
      return errorResult("path parameter must not be empty");
    }
    File file = LibraryAdapter.findInLibrary(path);
    if (file == null) {
      return errorResult("Not in the library: " + path);
    }
    if (!file.exists()) {
      return errorResult("File does not exist: " + path);
    }
    try {
      // The real file, so a link can't lead out or hide a program behind another extension.
      Path real = file.toPath().toRealPath();
      if (!LibraryAdapter.isRealPathInLibrary(real)) {
        return errorResult("Not in the library: " + path);
      }
      file = real.toFile();
      String extension = FilenameUtils.getExtension(file.getName());
      // An SVG picture can run scripts in the browser that opens it.
      if (!file.isFile()
          || "svg".equalsIgnoreCase(extension)
          || "other".equals(LibraryAdapter.getMediaType(extension))) {
        return errorResult(
            "Only audio, video, images, documents and torrents can be opened: " + path);
      }
      Desktop.getDesktop().open(file);
      JsonObject result = new JsonObject();
      result.addProperty("opened", true);
      result.addProperty("path", file.getAbsolutePath());
      return result;
    } catch (Exception e) {
      return errorResult("Failed to open file: " + e.getMessage());
    }
  }

  private JsonObject errorResult(String message) {
    JsonObject result = new JsonObject();
    result.addProperty("error", message);
    return result;
  }
}
