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

package com.frostwire.gui.bittorrent;

import com.frostwire.gui.DigestUtils;
import com.frostwire.gui.DigestUtils.DigestProgressListener;
import com.frostwire.search.telluride.DashSound;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.Logger;
import com.frostwire.util.ThreadPool;
import com.frostwire.util.http.HttpClient;
import com.frostwire.util.http.HttpClient.ConnectionLostException;
import com.frostwire.util.http.HttpClient.HttpClientListener;
import com.frostwire.util.http.PersistentSave;
import com.limegroup.gnutella.settings.SharingSettings;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

/**
 * A plain HTTP(S) download in the Transfers table. It downloads on a small shared daemon thread
 * pool into an incomplete file next to the final one, can resume with HTTP range requests when the
 * server supports them, goes on when the connection is lost, optionally checks an MD5 digest, and
 * starts seeding the result when it completes. Subclasses can post-process the finished file in
 * {@code onComplete()}.
 *
 * @author gubatron
 * @author aldenml
 */
public class HttpDownload extends HttpBTDownload {
  // IMPORTANT: Regardless of the Pools defined in HttpClientFactory, If you make this corePoolSize
  // to one, you'll be able to do only 1 HTTP download at the time
  private static final Executor HTTP_THREAD_POOL =
      new ThreadPool(
          "HttpDownloaders",
          4,
          6,
          60,
          new LinkedBlockingQueue<>(),
          true); // daemon=true, doesn't hold VM from shutting down.
  private static final Logger LOG = Logger.getLogger(HttpDownload.class);
  private final String url;
  private final String title;
  private final String saveAs;
  private final String md5; // optional
  private final Executor executor;
  private final Consumer<HttpDownload> seedTransfer;
  private boolean completionStarted;

  /** If false it should delete any temporary data and start from the beginning. */
  private final boolean deleteDataWhenCancelled;

  private final Map<String, String> httpHeaders;
  private volatile File saveFile;
  private int md5CheckingProgress;
  private boolean isResumable;

  HttpDownload(
      String theURL,
      String theTitle,
      String saveFileAs,
      long fileSize,
      String md5hash,
      boolean shouldResume,
      boolean deleteFileWhenTransferCancelled) {
    this(
        theURL,
        theTitle,
        saveFileAs,
        fileSize,
        md5hash,
        shouldResume,
        deleteFileWhenTransferCancelled,
        null);
  }

  HttpDownload(
      String theURL,
      String theTitle,
      String saveFileAs,
      long fileSize,
      String md5hash,
      boolean shouldResume,
      boolean deleteFileWhenTransferCancelled,
      Map<String, String> httpHeaders) {
    this(
        theURL,
        theTitle,
        saveFileAs,
        fileSize,
        md5hash,
        shouldResume,
        deleteFileWhenTransferCancelled,
        httpHeaders,
        HTTP_THREAD_POOL,
        dl -> BittorrentDownload.RendererHelper.onSeedTransfer(dl, false));
  }

  // Scheduling and seeding seams keep completion regressions independent of Swing/native code.
  HttpDownload(
      String theURL,
      String theTitle,
      String saveFileAs,
      long fileSize,
      String md5hash,
      boolean shouldResume,
      boolean deleteFileWhenTransferCancelled,
      Map<String, String> httpHeaders,
      Executor executor,
      Consumer<HttpDownload> seedTransfer) {
    super(saveFileAs, fileSize, ".incomplete");
    this.executor = executor;
    this.seedTransfer = seedTransfer;
    url = theURL;
    title = theTitle;
    saveAs = saveFileAs;
    md5 = md5hash;
    deleteDataWhenCancelled = deleteFileWhenTransferCancelled;
    this.httpHeaders = httpHeaders == null ? null : new HashMap<>(httpHeaders);
    isResumable = shouldResume;
    saveFile = completeFile;
    start(shouldResume);
  }

  /** Downloads a video whose sound is a file of its own, and puts the sound into it at the end. */
  static HttpDownload withSound(
      String url,
      String title,
      String saveFileAs,
      long size,
      Map<String, String> headers,
      DashSound sound) {
    // No class with a field for the sound: the constructor starts the download before it is set.
    return new HttpDownload(url, title, saveFileAs, size, null, false, true, headers) {
      @Override
      void onComplete() {
        sound.addTo(getSaveLocation(), httpClient::isCanceled);
      }
    };
  }

  @Override
  HttpClientListener createHttpClientListener() {
    return new HttpDownloadListenerImpl();
  }

  @Override
  public String getName() {
    return saveFile.getName();
  }

  @Override
  public String getDisplayName() {
    return title;
  }

  @Override
  public boolean isResumable() {
    return state == TransferState.PAUSED ? isResumable && size > 0 : keptAfterError();
  }

  /** Whether the connection was lost for good, and the partial file is kept for Resume. */
  private boolean keptAfterError() {
    return state == TransferState.ERROR && incompleteIsHeld();
  }

  @Override
  public boolean isPausable() {
    return isResumable && state == TransferState.DOWNLOADING && size > 0;
  }

  @Override
  public void pause() {
    synchronized (completionLock) {
      // One that can start again has no task left that would end the pause.
      if (state != TransferState.FINISHED && !canStartAgain()) {
        if (isPausable()) {
          state = TransferState.PAUSING;
        } else {
          state = TransferState.CANCELING;
        }
        httpClient.cancel();
      }
    }
  }

  @Override
  public void remove() {
    synchronized (completionLock) {
      TransferState before = state;
      boolean waitsForResume = before == TransferState.PAUSED || keptAfterError();
      super.remove();
      // No task is running that would do this.
      if (waitsForResume) {
        httpClient.getListener().onCancel(httpClient);
      } else if (before == TransferState.ERROR_MOVING_INCOMPLETE) {
        releaseFiles();
      }
    }
  }

  @Override
  public File getSaveLocation() {
    return saveFile;
  }

  @Override
  public void resume() {
    if (!canStartAgain()) {
      return;
    }
    httpClient.resetCancellation();
    if (state == TransferState.ERROR_MOVING_INCOMPLETE && incompleteIsHeld()) {
      moveAgain();
    } else {
      start(true);
    }
  }

  /**
   * Finishes a download that has all its bytes but could not be moved. Asking the server for the
   * rest of a complete file is an error, and that deleted it.
   */
  private void moveAgain() {
    synchronized (completionLock) {
      completionStarted = false;
      state = TransferState.WAITING;
    }
    executor.execute(
        () -> {
          if (incompleteFile.isFile()) {
            httpClient.getListener().onComplete(httpClient);
          } else {
            start(true); // it is gone: download it again
          }
        });
  }

  @Override
  public int getProgress() {
    if (state == TransferState.CHECKING) {
      return md5CheckingProgress;
    }
    if (size <= 0) {
      return -1;
    }
    int progress = (int) ((bytesReceived * 100) / size);
    return Math.min(100, progress);
  }

  @Override
  public String getHash() {
    return md5;
  }

  private void start(final boolean resume) {
    synchronized (completionLock) {
      completionStarted = false;
      state = TransferState.WAITING;
    }
    executor.execute(
        () -> {
          try {
            holdFiles();
            saveFile = completeFile;
            File expectedFile =
                org.apache.commons.io.FileUtils.validFilepathLengthFile(
                    new File(SharingSettings.TORRENT_DATA_DIR_SETTING.getValue(), saveAs));
            if (md5 != null && expectedFile.length() == size && checkMD5(expectedFile)) {
              saveFile = expectedFile;
              bytesReceived = expectedFile.length();
              if (beginCompletion()) {
                // Preserve the cached-file path's existing no-auto-seed behavior.
                completeDownload(false);
              }
              return;
            }
            PersistentSave.run(
                httpClient,
                incompleteFile,
                resume,
                firstWait(),
                goOn -> {
                  startFrom(goOn ? incompleteFile.length() : 0);
                  httpClient.save(url, incompleteFile, goOn, httpHeaders);
                });
          } catch (IOException | StackOverflowError e) {
            LOG.error(url, e);
            onDownloadError(e);
          }
        });
  }

  private boolean checkMD5(File file) {
    state = TransferState.CHECKING;
    md5CheckingProgress = 0;
    return file.exists()
        && DigestUtils.checkMD5(
            file,
            md5,
            new DigestProgressListener() {
              @Override
              public void onProgress(int progressPercentage) {
                md5CheckingProgress = progressPercentage;
              }

              @Override
              public boolean stopDigesting() {
                return httpClient.isCanceled();
              }
            });
  }

  /**
   * Synchronous postprocessing hook. The downloaded file is at getSaveLocation(), but the transfer
   * is not completed or eligible for seeding until this returns. Handled failures may leave the
   * original file in place (for example, a failed DASH mux).
   */
  void onComplete() {}

  private boolean beginCompletion() {
    synchronized (completionLock) {
      if (completionStarted) {
        return false;
      }
      if (httpClient.isCanceled()) {
        httpClient.getListener().onCancel(httpClient);
        return false;
      }
      completionStarted = true;
      return true;
    }
  }

  private void completeDownload(boolean autoSeed) {
    synchronized (completionLock) {
      if (httpClient.isCanceled()) {
        httpClient.getListener().onCancel(httpClient);
        return;
      }
      state = TransferState.CHECKING;
    }
    // Do not hold the lock across audio fetch/mux; cancellation must remain responsive.
    onComplete();
    synchronized (completionLock) {
      if (httpClient.isCanceled()) {
        httpClient.getListener().onCancel(httpClient);
        return;
      }
      if (saveFile.isFile()) {
        size = saveFile.length();
        bytesReceived = size;
      }
      state = TransferState.FINISHED;
      releaseFiles();
      // SlideDownload can consume/delete its zip in the hook; there is then nothing to seed.
      if (autoSeed && saveFile.isFile() && SharingSettings.SEED_FINISHED_TORRENTS.getValue()) {
        seedTransfer.accept(this);
      }
    }
  }

  @Override
  public boolean canPreview() {
    return false;
  }

  @Override
  public File getPreviewFile() {
    return null;
  }

  private final class HttpDownloadListenerImpl implements HttpClientListener {
    @Override
    public void onError(HttpClient client, Throwable e) {
      synchronized (completionLock) {
        if (httpClient.isCanceled()) { // removed or paused just before it failed
          onCancel(client);
          return;
        }
        if (!(e instanceof ConnectionLostException) || incompleteFile.length() == 0) {
          cleanup();
          releaseFiles();
        }
        state = TransferState.ERROR; // last: from here on Resume can start
      }
    }

    @Override
    public void onData(HttpClient client, byte[] buffer, int offset, int length) {
      countReceived(length);
    }

    @Override
    public void onComplete(HttpClient client) {
      if (!beginCompletion()) {
        return;
      }
      if (md5 != null && !checkMD5(incompleteFile)) {
        if (httpClient.isCanceled()) {
          onCancel(client);
          return;
        }
        cleanup();
        releaseFiles();
        state = TransferState.ERROR_HASH_MD5;
        return;
      }
      synchronized (completionLock) {
        if (httpClient.isCanceled()) {
          onCancel(client);
          return;
        }
        state = TransferState.CHECKING; // from here on it can be canceled, but not paused
      }
      // Without the lock: pause() waits for it on the EDT, and moving to another disk is slow.
      if (!moveIntoPlace(incompleteFile)) {
        synchronized (completionLock) {
          if (httpClient.isCanceled()) {
            onCancel(client);
          } else {
            state = TransferState.ERROR_MOVING_INCOMPLETE;
          }
        }
        return;
      }
      saveFile = completeFile;
      completeDownload(true);
    }

    @Override
    public void onCancel(HttpClient client) {
      synchronized (completionLock) {
        if (state.equals(TransferState.CANCELING)) {
          if (deleteDataWhenCancelled) {
            cleanup();
          }
          state = TransferState.CANCELED;
        } else if (state.equals(TransferState.PAUSING)) {
          state = TransferState.PAUSED;
          isResumable = true;
          return; // it goes on with the same files
        } else {
          state = TransferState.CANCELED;
        }
        releaseFiles();
      }
    }

    @Override
    public void onHeaders(HttpClient httpClient, Map<String, List<String>> headerFields) {
      if (headerFields == null) {
        isResumable = false;
        size = -1;
        return;
      }
      if (headerFields.containsKey("Accept-Ranges")) {
        isResumable = headerFields.get("Accept-Ranges").contains("bytes");
      } else {
        isResumable = headerFields.containsKey("Content-Range");
      }
      readSize(headerFields);
    }
  }
}
