/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.transfer;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.mcp.MCPTool;
import com.frostwire.mcp.desktop.adapters.LibraryAdapter;
import com.frostwire.mcp.desktop.adapters.TransferAdapter;
import com.frostwire.search.LibTorrentMagnetDownloader;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.Logger;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.limegroup.gnutella.gui.VPNDropGuard;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;

/**
 * MCP tool {@code frostwire_download_torrent}: Start a torrent download from a magnet link, URL, or
 * local .torrent file. Takes {@code source} ({@code magnet}, {@code url} or {@code file}), the
 * matching {@code value} (magnet URI, torrent URL or local path) and an optional {@code saveDir}.
 */
public class DownloadTorrentTool implements MCPTool {

  private static final Logger LOG = Logger.getLogger(DownloadTorrentTool.class);

  @Override
  public String name() {
    return "frostwire_download_torrent";
  }

  @Override
  public String description() {
    return "Start a torrent download from a magnet link, URL, or local .torrent file."
        + TransferAdapter.VPN_NOTICE;
  }

  @Override
  public JsonObject inputSchema() {
    JsonObject schema = new JsonObject();
    schema.addProperty("type", "object");
    JsonObject properties = new JsonObject();
    JsonObject source = new JsonObject();
    source.addProperty("type", "string");
    source.addProperty("description", "Source type: magnet, url, or file");
    properties.add("source", source);
    JsonObject value = new JsonObject();
    value.addProperty("type", "string");
    value.addProperty("description", "Magnet URI, torrent URL, or local file path");
    properties.add("value", value);
    JsonObject saveDir = new JsonObject();
    saveDir.addProperty("type", "string");
    saveDir.addProperty(
        "description", "Optional save directory: a library folder or one inside it");
    properties.add("saveDir", saveDir);
    schema.add("properties", properties);
    JsonArray required = new JsonArray();
    required.add("source");
    required.add("value");
    schema.add("required", required);
    return schema;
  }

  @Override
  public JsonObject execute(JsonObject arguments) {
    return execute(arguments, VPNDropGuard::isBitTorrentAllowed);
  }

  JsonObject execute(JsonObject arguments, BooleanSupplier allowed) {
    String source = arguments.has("source") ? arguments.get("source").getAsString() : "";
    String value = arguments.has("value") ? arguments.get("value").getAsString() : "";

    if (source.isEmpty() || value.isEmpty()) {
      return TransferAdapter.errorJson("source and value are required");
    }
    BiFunction<String, File, JsonObject> download;
    switch (source.toLowerCase(Locale.ROOT)) {
      case "magnet" -> download = this::downloadMagnet;
      case "url" -> download = this::downloadUrl;
      case "file" -> download = this::downloadFile;
      default -> {
        return TransferAdapter.errorJson(
            "Invalid source type: " + source + ". Use magnet, url, or file.");
      }
    }

    try {
      return CompletableFuture.supplyAsync(
              () -> {
                if (!allowed.getAsBoolean()) {
                  return TransferAdapter.errorJson(TransferAdapter.VPN_REFUSED);
                }
                File saveDir = LibraryAdapter.saveFolder(arguments);
                if (saveDir == null) {
                  return TransferAdapter.errorJson(LibraryAdapter.SAVE_FOLDER_REFUSED);
                }
                return download.apply(value, saveDir);
              })
          .join();
    } catch (Exception e) {
      LOG.error("Error in download torrent tool", e);
      return TransferAdapter.errorJson("Download failed: " + e.getMessage());
    }
  }

  private JsonObject downloadMagnet(String magnetUri, File saveDir) {
    try {
      LibTorrentMagnetDownloader magnetDownloader = new LibTorrentMagnetDownloader();
      byte[] data = magnetDownloader.download(magnetUri, 90);
      if (data == null) {
        return TransferAdapter.errorJson("Failed to fetch torrent metadata from magnet URI");
      }
      TorrentInfo ti = TorrentInfo.bdecode(data);
      if (!LibraryAdapter.isTorrentInLibrary(saveDir, ti)) {
        return TransferAdapter.errorJson(LibraryAdapter.TORRENT_REFUSED);
      }
      BTEngine.getInstance()
          .download(ti, saveDir, null, LibTorrentMagnetDownloader.parsePeers(magnetUri), true);
      String infoHash =
          ti.infoHashV1() != null
              ? ti.infoHashV1().toString().toLowerCase()
              : ti.infoHashV2().toString().toLowerCase();
      JsonObject result = new JsonObject();
      result.addProperty("downloadId", infoHash);
      result.addProperty("state", "downloading");
      result.addProperty("name", ti.name());
      return result;
    } catch (Exception e) {
      LOG.error("Error downloading magnet", e);
      return TransferAdapter.errorJson("Magnet download failed: " + e.getMessage());
    }
  }

  private JsonObject downloadUrl(String url, File saveDir) {
    try {
      byte[] data =
          HttpClientFactory.getInstance(HttpClientFactory.HttpContext.DOWNLOAD)
              .getBytes(url, 30000);
      if (data == null) {
        return TransferAdapter.errorJson("Failed to download .torrent file from URL");
      }
      File tempFile = File.createTempFile("fwmcp_", ".torrent");
      tempFile.deleteOnExit();
      Files.copy(
          new java.io.ByteArrayInputStream(data),
          tempFile.toPath(),
          StandardCopyOption.REPLACE_EXISTING);
      TorrentInfo ti = new TorrentInfo(tempFile);
      if (!LibraryAdapter.isTorrentInLibrary(saveDir, ti)) {
        return TransferAdapter.errorJson(LibraryAdapter.TORRENT_REFUSED);
      }
      BTEngine.getInstance().download(tempFile, saveDir, null);
      String infoHash =
          ti.infoHashV1() != null
              ? ti.infoHashV1().toString().toLowerCase()
              : ti.infoHashV2().toString().toLowerCase();
      JsonObject result = new JsonObject();
      result.addProperty("downloadId", infoHash);
      result.addProperty("state", "downloading");
      result.addProperty("name", ti.name());
      return result;
    } catch (Exception e) {
      LOG.error("Error downloading torrent from URL", e);
      return TransferAdapter.errorJson("URL download failed: " + e.getMessage());
    }
  }

  private JsonObject downloadFile(String filePath, File saveDir) {
    try {
      File torrentFile = new File(filePath);
      if (LibraryAdapter.isForeignNetworkPath(filePath)
          || !torrentFile.exists()
          || !torrentFile.canRead()) {
        return TransferAdapter.errorJson("Torrent file not found or not readable: " + filePath);
      }
      TorrentInfo ti = new TorrentInfo(torrentFile);
      if (!LibraryAdapter.isTorrentInLibrary(saveDir, ti)) {
        return TransferAdapter.errorJson(LibraryAdapter.TORRENT_REFUSED);
      }
      BTEngine.getInstance().download(torrentFile, saveDir, null);
      String infoHash =
          ti.infoHashV1() != null
              ? ti.infoHashV1().toString().toLowerCase()
              : ti.infoHashV2().toString().toLowerCase();
      JsonObject result = new JsonObject();
      result.addProperty("downloadId", infoHash);
      result.addProperty("state", "downloading");
      result.addProperty("name", ti.name());
      return result;
    } catch (Exception e) {
      LOG.error("Error downloading torrent from file", e);
      return TransferAdapter.errorJson("File download failed: " + e.getMessage());
    }
  }
}
