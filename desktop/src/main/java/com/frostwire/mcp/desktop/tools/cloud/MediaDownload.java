/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.cloud;

import com.frostwire.mcp.desktop.adapters.LibraryAdapter;
import com.frostwire.mcp.desktop.adapters.TransferAdapter;
import com.frostwire.search.telluride.TellurideAbstractListener;
import com.google.gson.JsonObject;
import java.io.File;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** The download through Telluride that both web download tools start. */
final class MediaDownload extends TellurideAbstractListener {

  private static final long TIMEOUT_SECONDS = 300;

  private final CountDownLatch ended = new CountDownLatch(1);
  private volatile String fileName;
  private volatile String error;
  private volatile int exitCode;

  private MediaDownload() {}

  @Override
  public void onDestination(String outputFilename) {
    fileName = outputFilename;
  }

  @Override
  public void onError(String errorMessage) {
    error = errorMessage;
  }

  /** Always comes, also after an error. */
  @Override
  public void onFinished(int exitCode) {
    this.exitCode = exitCode;
    ended.countDown();
  }

  /**
   * Downloads {@code url} into {@code saveDir}, null when that folder was refused, and waits for
   * the end, up to 5 minutes. The {@code state} of the answer is {@code completed}, with the {@code
   * destination} when Telluride named the file, {@code failed}, with the {@code error} or the
   * {@code exitCode}, or {@code in_progress}.
   */
  static JsonObject run(TellurideRunner telluride, String url, File saveDir, boolean audioOnly) {
    if (saveDir == null) {
      return TransferAdapter.errorJson(LibraryAdapter.SAVE_FOLDER_REFUSED);
    }
    File executable = telluride.executable();
    if (executable == null || !executable.exists()) {
      return TransferAdapter.errorJson("Telluride executable not found");
    }
    if (!LibraryAdapter.isReadyForFiles(saveDir)) {
      return TransferAdapter.errorJson("Can't save files in " + saveDir);
    }
    MediaDownload download = new MediaDownload();
    try {
      telluride.launch(executable, url, saveDir, audioOnly, false, download);
    } catch (RuntimeException e) {
      return TransferAdapter.errorJson("Could not start the download: " + e.getMessage());
    }
    JsonObject result = new JsonObject();
    result.addProperty("downloadId", UUID.randomUUID().toString());
    try {
      if (download.ended.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
        download.describeEnd(result, saveDir);
      } else {
        result.addProperty("state", "in_progress");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      result.addProperty("state", "interrupted");
    }
    return result;
  }

  private void describeEnd(JsonObject result, File saveDir) {
    result.addProperty("state", exitCode == 0 ? "completed" : "failed");
    if (exitCode != 0) {
      if (error != null) {
        result.addProperty("error", error);
      } else {
        result.addProperty("exitCode", exitCode);
      }
    } else if (fileName != null) {
      // Telluride runs in saveDir and names the file relative to it.
      File file = new File(fileName);
      result.addProperty(
          "destination", (file.isAbsolute() ? file : new File(saveDir, fileName)).getPath());
    }
  }
}
