/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.adapters;

import com.frostwire.bittorrent.BTDownload;
import com.frostwire.bittorrent.TransferItemState;
import com.frostwire.gui.bittorrent.BTDownloadMediator;
import com.frostwire.gui.bittorrent.BittorrentDownload;
import com.frostwire.transfers.TransferItem;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;

/**
 * Converts transfers and their files to the JSON of the MCP transfer tools and resources, and finds
 * transfers by id. A transfer's id is its info hash.
 */
public final class TransferAdapter {

  /** Error returned when VPN-Drop protection blocks BitTorrent. */
  public static final String VPN_REFUSED = "VPN-Drop protection is on and no VPN is active";

  /** Describes the refusal in tools that start BitTorrent activity. */
  public static final String VPN_NOTICE = " Refused while " + VPN_REFUSED + ".";

  private TransferAdapter() {}

  /**
   * Returns the summary of a transfer: id (info hash), names, state, progress (0 to 100), size and
   * transferred bytes, speeds (bytes per second), ETA (seconds), seed and peer counts, save path,
   * magnet URI and whether it downloads sequentially.
   *
   * @param dl the transfer to describe
   */
  public static JsonObject toSummaryJson(BTDownload dl) {
    JsonObject json = new JsonObject();
    json.addProperty("id", dl.getInfoHash());
    json.addProperty("name", dl.getName());
    json.addProperty("displayName", dl.getDisplayName());
    json.addProperty("state", dl.getState().name());
    json.addProperty("progress", dl.getProgress());
    json.addProperty("size", dl.getSize());
    json.addProperty("downloaded", dl.getBytesReceived());
    json.addProperty("uploaded", dl.getBytesSent());
    json.addProperty("downloadSpeed", dl.getDownloadSpeed());
    json.addProperty("uploadSpeed", dl.getUploadSpeed());
    json.addProperty("eta", dl.getETA());

    JsonObject seeds = new JsonObject();
    seeds.addProperty("connected", dl.getConnectedSeeds());
    seeds.addProperty("total", dl.getTotalSeeds());
    json.add("seeds", seeds);

    JsonObject peers = new JsonObject();
    peers.addProperty("connected", dl.getConnectedPeers());
    peers.addProperty("total", dl.getTotalPeers());
    json.add("peers", peers);

    json.addProperty("infoHash", dl.getInfoHash());
    json.addProperty(
        "savePath", dl.getSavePath() != null ? dl.getSavePath().getAbsolutePath() : "");
    json.addProperty("magnetUri", dl.magnetUri() != null ? dl.magnetUri() : "");
    json.addProperty("sequential", dl.isSequentialDownload());

    return json;
  }

  /**
   * Returns a file of a transfer: name, size and downloaded bytes, progress, whether it is complete
   * or skipped, and its absolute path (empty when unknown).
   *
   * @param item the file to describe
   */
  public static JsonObject toItemJson(TransferItem item) {
    JsonObject json = new JsonObject();
    json.addProperty("name", item.getName());
    json.addProperty("size", item.getSize());
    json.addProperty("downloaded", item.getDownloaded());
    json.addProperty("progress", item.getProgress());
    json.addProperty("complete", item.isComplete());
    json.addProperty("skipped", item.isSkipped());
    json.addProperty("path", item.getFile() != null ? item.getFile().getAbsolutePath() : "");
    return json;
  }

  /**
   * Most file rows the {@code frostwire://transfers/files} resource lists across all transfers
   * (200).
   */
  public static final int MAX_TRANSFER_FILE_ROWS = 200;

  /**
   * Converts all {@code items}; a null list gives an empty array.
   *
   * @param items the files of a transfer, may be null
   */
  public static JsonArray toItemsJson(List<TransferItem> items) {
    return toItemsJson(items, items == null ? 0 : items.size());
  }

  /**
   * Converts at most {@code limit} items, from the start of the list.
   *
   * @param items the files of a transfer, may be null
   * @param limit maximum number of entries; zero or less gives an empty array
   */
  public static JsonArray toItemsJson(List<TransferItem> items, int limit) {
    JsonArray arr = new JsonArray();
    if (items == null || limit <= 0) {
      return arr;
    }
    int end = Math.min(items.size(), limit);
    for (TransferItem item : TransferItemState.of(items.subList(0, end))) {
      arr.add(toItemJson(item));
    }
    return arr;
  }

  /**
   * Builds the file listing of one transfer: its id, name, total file count, a {@code truncated}
   * flag and up to {@code remaining} files.
   *
   * @param downloadId id of the transfer
   * @param name display name of the transfer
   * @param items its files, may be null
   * @param remaining how many rows may still be listed; zero or less lists none
   */
  public static JsonObject transferFilesEntry(
      String downloadId, String name, List<TransferItem> items, int remaining) {
    int total = items == null ? 0 : items.size();
    int take = remaining > 0 && total > 0 ? Math.min(total, remaining) : 0;
    JsonObject entry = new JsonObject();
    entry.addProperty("downloadId", downloadId);
    entry.addProperty("name", name);
    entry.addProperty("fileCount", total);
    entry.addProperty("truncated", take < total);
    entry.add("files", toItemsJson(items, take));
    return entry;
  }

  /**
   * Builds the listing for a transfer whose files were left out because the row budget ran out: id,
   * name, {@code truncated} true and no files.
   *
   * @param downloadId id of the transfer
   * @param name display name of the transfer
   */
  public static JsonObject omittedTransferFilesEntry(String downloadId, String name) {
    JsonObject entry = new JsonObject();
    entry.addProperty("downloadId", downloadId);
    entry.addProperty("name", name);
    entry.addProperty("truncated", true);
    entry.add("files", new JsonArray());
    return entry;
  }

  /**
   * Builds the file listings of {@code count} transfers while keeping the total number of listed
   * files within {@code maxRows}; transfers after the budget is spent are listed without files (see
   * {@link #omittedTransferFilesEntry}).
   *
   * @param count number of transfers
   * @param maxRows total file rows allowed across all transfers
   * @param names supplies the id and name of transfer {@code i}
   * @param items supplies the files of transfer {@code i}, called only while rows remain
   */
  public static JsonArray boundTransferFiles(
      int count,
      int maxRows,
      java.util.function.IntFunction<NamedTransfer> names,
      java.util.function.IntFunction<List<TransferItem>> items) {
    JsonArray allFiles = new JsonArray();
    int remaining = maxRows;
    for (int i = 0; i < count; i++) {
      NamedTransfer named = names.apply(i);
      if (remaining <= 0) {
        allFiles.add(omittedTransferFilesEntry(named.id(), named.name()));
        continue;
      }
      List<TransferItem> files = items.apply(i);
      JsonObject entry = transferFilesEntry(named.id(), named.name(), files, remaining);
      allFiles.add(entry);
      remaining -= entry.getAsJsonArray("files").size();
    }
    return allFiles;
  }

  /** The id (info hash) and display name of a transfer. */
  public record NamedTransfer(String id, String name) {}

  /**
   * Looks a transfer up by info hash, case-insensitively, matching either its info hash or its v1
   * info hash.
   *
   * @param downloadId the info hash, may be null or empty
   * @return the transfer, or null when none matches
   */
  public static BTDownload findDownload(String downloadId) {
    if (downloadId == null || downloadId.isEmpty()) {
      return null;
    }
    return findDownload(getAllDownloads(), downloadId);
  }

  static BTDownload findDownload(Iterable<BTDownload> downloads, String downloadId) {
    if (downloadId == null || downloadId.isEmpty()) {
      return null;
    }
    for (BTDownload dl : downloads) {
      if (downloadId.equalsIgnoreCase(dl.getInfoHash())
          || downloadId.equalsIgnoreCase(dl.getV1InfoHash())) {
        return dl;
      }
    }
    return null;
  }

  /**
   * Where {@link #getAllDownloads()} reads the transfers from: the Swing transfer table. Tests swap
   * it with {@link #setDownloadsSource}, since that table can't be built without a display.
   */
  private static volatile Supplier<List<BTDownload>> downloadsSource =
      TransferAdapter::downloadsInTransferTable;

  /**
   * Returns the torrent transfers currently in the transfers table. When not called on the EDT it
   * asks the EDT for a snapshot and waits up to 2 seconds, so it blocks the calling thread.
   *
   * @throws IllegalStateException if the snapshot is interrupted, fails or times out
   */
  public static List<BTDownload> getAllDownloads() {
    return downloadsSource.get();
  }

  /** Test seam: reads the transfers from {@code source}, or from the transfer table if null. */
  static void setDownloadsSource(Supplier<List<BTDownload>> source) {
    downloadsSource = source != null ? source : TransferAdapter::downloadsInTransferTable;
  }

  private static List<BTDownload> downloadsInTransferTable() {
    List<com.frostwire.gui.bittorrent.BTDownload> guiDownloads = snapshotGuiDownloads();
    List<BTDownload> result = new ArrayList<>(guiDownloads.size());
    for (com.frostwire.gui.bittorrent.BTDownload btDownload : guiDownloads) {
      if (btDownload instanceof BittorrentDownload) {
        BTDownload dl = ((BittorrentDownload) btDownload).getDl();
        if (dl != null) {
          result.add(dl);
        }
      }
    }
    return result;
  }

  private static List<com.frostwire.gui.bittorrent.BTDownload> snapshotGuiDownloads() {
    return onEdt(() -> BTDownloadMediator.instance().getDataModel().snapshotAllDownloads());
  }

  /** Check the table's existing hash set without taking another snapshot. */
  public static boolean isRegistered(BTDownload download) {
    String hash = download.getInfoHash();
    return onEdt(() -> BTDownloadMediator.instance().isDownloading(hash));
  }

  private static <T> T onEdt(Supplier<T> read) {
    if (SwingUtilities.isEventDispatchThread()) return read.get();
    FutureTask<T> snapshot = new FutureTask<>(read::get);
    SwingUtilities.invokeLater(snapshot);
    try {
      return snapshot.get(2, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      snapshot.cancel(false);
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while reading transfers", e);
    } catch (ExecutionException | TimeoutException e) {
      snapshot.cancel(false);
      throw new IllegalStateException("Could not snapshot transfers from the UI", e);
    }
  }

  /**
   * Returns an object with a single {@code error} member, the way MCP tools report a failure.
   *
   * @param message the error text
   */
  public static JsonObject errorJson(String message) {
    JsonObject json = new JsonObject();
    json.addProperty("error", message);
    return json;
  }
}
