/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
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

package com.frostwire.android.gui.transfers;

import android.content.Context;
import android.media.MediaScannerConnection;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.services.Engine;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.android.util.TorrentUtils;
import com.frostwire.frostclick.Slide;
import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.HttpSearchResult;
import com.frostwire.search.telluride.DashSound;
import com.frostwire.search.telluride.TellurideSearchResult;
import com.frostwire.transfers.HttpDownload;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.Logger;
import com.frostwire.util.MimeDetector;
import java.io.File;
import java.nio.file.Files;
import java.util.Map;
import org.apache.commons.io.FilenameUtils;

/**
 * HTTP download wired to the Android UI. A video whose sound is a file of its own gets it before
 * the download is complete. When it completes it increments the downloads-to-review counter,
 * notifies the user, seeds the file if seeding is enabled, and asks the media scanner to index the
 * final file on Android 11 and newer. Removing it also removes it from the {@code TransferManager}.
 * The thumbnail of the result, if it has one, is saved next to the file as a hidden {@code .art}
 * sidecar.
 *
 * @author aldenml
 * @author gubatron
 */
public class UIHttpDownload extends HttpDownload {

  private static final int THUMBNAIL_TIMEOUT_MILLIS = 10000;

  private final TransferManager manager;
  private final Logger LOG = Logger.getLogger(UIHttpDownload.class);

  /** What a video of a Telluride result lacks; null for everything else. */
  private final DashSound sound;

  /**
   * Creates a download for an HTTP search result. If the result is a Telluride result that needs
   * its audio muxed in, the audio URL, extension and headers are remembered for completion.
   *
   * @param manager the transfer manager that owns this download
   * @param sr the result to download; its download URL, filename, display name, size, headers and
   *     thumbnail are used
   */
  public UIHttpDownload(TransferManager manager, HttpSearchResult sr) {
    super(convert(sr));
    this.manager = manager;
    this.sound =
        sr instanceof TellurideSearchResult ? DashSound.of((TellurideSearchResult) sr) : null;
  }

  /**
   * Creates a download for a composite search result using its HTTP download URL (the URL is null
   * if the result has none).
   *
   * @param manager the transfer manager that owns this download
   * @param sr the result to download
   */
  public UIHttpDownload(TransferManager manager, CompositeFileSearchResult sr) {
    super(convert(sr));
    this.manager = manager;
    this.sound = null;
  }

  /**
   * Creates a download for a promotion slide, using its HTTP download URL, or its torrent URL when
   * it has no HTTP one.
   *
   * @param manager the transfer manager that owns this download
   * @param slide the promotion slide to download
   */
  public UIHttpDownload(TransferManager manager, Slide slide) {
    super(convert(slide));
    this.manager = manager;
    this.sound = null;
  }

  @Override
  public void remove(boolean deleteData) {
    super.remove(deleteData);

    manager.remove(this);
  }

  @Override
  protected void onFinishing() {
    // Before it counts as complete: clearing the finished downloads must not cost it the sound.
    if (sound != null) {
      sound.addTo(tempPath, this::isComplete); // which is also true once it is removed
    }
    super.onFinishing();
  }

  @Override
  protected void onComplete() {
    manager.incrementDownloadsToReview();
    Engine.instance().notifyDownloadFinished(getDisplayName(), savePath);

    // Seed the finished HTTP download if seeding is enabled
    TorrentUtils.seedFinishedHttpDownloadIfEnabled(
        savePath, getDisplayName(), Constants.FILE_TYPE_DOCUMENTS, manager, this);
  }

  private static void deleteQuietly(File f) {
    try {
      if (f != null && f.exists() && !f.delete()) {
        f.deleteOnExit();
      }
    } catch (Throwable ignored) {
    }
  }

  @Override
  protected void moveAndComplete(File src, File dst) {
    super.moveAndComplete(src, dst);
    if (SystemUtils.hasAndroid11OrNewer()) {
      Context context = SystemUtils.getApplicationContext();
      if (context == null) {
        return;
      }
      MediaScannerConnection.scanFile(
          context,
          new String[] {dst.getAbsolutePath()},
          new String[] {MimeDetector.getMimeType(FilenameUtils.getExtension(dst.getName()))},
          (path, uri) ->
              LOG.info("UIHttpDownload::moveAndComplete() -> mediaScan complete on " + dst));
    }
    downloadThumbnailSidecar(dst);
  }

  /**
   * Saves the picture of the result next to the finished file, for players that find no cover
   * inside it. Runs on this download's own thread, after the download was announced: a slow server
   * keeps that thread, not a queue shared with the rest of the app.
   */
  private void downloadThumbnailSidecar(File audioFile) {
    if (getState() != TransferState.COMPLETE) {
      return;
    }
    File artFile = new File(audioFile.getParent(), "." + audioFile.getName() + ".art");
    // The name was free, so this is the picture of a deleted file that had it before.
    deleteQuietly(artFile);
    String thumbUrl = info.thumbnailUrl();
    if (thumbUrl == null || thumbUrl.isEmpty()) {
      return;
    }
    try {
      // All of it or nothing, up to a size limit.
      byte[] art =
          HttpClientFactory.getInstance(HttpClientFactory.HttpContext.MISC)
              .getBytes(thumbUrl, THUMBNAIL_TIMEOUT_MILLIS);
      if (art != null && art.length > 0) {
        Files.write(artFile.toPath(), art);
        LOG.info("downloadThumbnailSidecar: saved " + artFile.getAbsolutePath());
      }
    } catch (Throwable t) {
      deleteQuietly(artFile);
      LOG.warn(
          "downloadThumbnailSidecar failed for " + audioFile.getName() + ": " + t.getMessage());
    }
  }

  private static Info convert(HttpSearchResult sr) {
    Map<String, String> headers =
        (sr instanceof TellurideSearchResult)
            ? ((TellurideSearchResult) sr).getHttpHeaders()
            : null;
    String thumbnailUrl = sr.getThumbnailUrl();
    return new Info(
        sr.getDownloadUrl(),
        sr.getFilename(),
        sr.getDisplayName(),
        sr.getSize(),
        headers,
        thumbnailUrl);
  }

  private static Info convert(CompositeFileSearchResult sr) {
    String downloadUrl = sr.getHttpDownloadUrl().orElse(null);
    return new Info(
        downloadUrl,
        sr.getFilename(),
        sr.getDisplayName(),
        sr.getSize(),
        null,
        sr.getThumbnailUrl());
  }

  private static Info convert(Slide slide) {
    return new Info(
        slide.httpDownloadURL == null ? slide.torrent : slide.httpDownloadURL,
        FilenameUtils.getName(
            slide.httpDownloadURL == null ? slide.torrent : slide.httpDownloadURL),
        slide.title,
        slide.size);
  }
}
