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

package com.frostwire.transfers;

import com.frostwire.platform.FileSystem;
import com.frostwire.platform.Platforms;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.Logger;
import com.frostwire.util.ThreadPool;
import com.frostwire.util.UrlUtils;
import com.frostwire.util.http.HttpClient;
import java.io.File;
import java.io.IOException;
import java.net.*;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import javax.net.ssl.SSLException;

/**
 * Base class of the plain HTTP downloads. It downloads a URL to a temporary file on a worker thread
 * of a shared pool (at most 20 concurrent downloads), tracks speed and progress, retries connection
 * resets, and on success moves the file to the data directory under a unique, sanitized name.
 * Subclasses decide what to do while finishing ({@link #onFinishing()}) and after completing
 * ({@link #onComplete()}). State changes are reported to the registered {@link
 * TransferStateListener}s.
 *
 * @author gubatron
 * @author aldenml
 */
public abstract class BaseHttpDownload implements Transfer {
  private static final Logger LOG = Logger.getLogger(BaseHttpDownload.class);
  // is 20 concurrent downloads enough?
  private static final ExecutorService THREAD_POOL =
      ThreadPool.newThreadPool("HttpDownload", 20, true);

  /** The description of the download, fixed at construction. */
  protected final Info info;

  /**
   * Final location of the file, in the data directory; chosen at construction so that it is not the
   * name of an existing file or of another unfinished download (a number in parentheses is
   * appended). See {@link #freeSavePath()}.
   */
  protected volatile File savePath;

  /** Temporary file written while downloading, in the temp directory. */
  protected final File tempPath;

  private ReservedFile heldSavePath;
  private ReservedFile heldTempPath;

  private final Object workLock = new Object();
  private int workers; // tasks queued or running that can still use the files
  private volatile boolean removed;
  private volatile boolean deleteDataOnRemove;

  /** True from when this download starts to write the file at {@link #savePath}. */
  private volatile boolean savePathIsOurs;

  /** Moment the transfer object was created. */
  protected final Date created;

  /**
   * Current state; not volatile or synchronized, it is written by the download threads and read by
   * the UI.
   */
  protected TransferState state;

  /** Counts the bytes received and the average speed. */
  protected SpeedStat stat;

  /** True once the transfer reached a terminal state (done, canceled or failed). */
  protected boolean complete;

  private volatile HttpClient httpClient;

  /** The registered listeners; a copy-on-write list, safe to modify while it is being iterated. */
  protected final List<TransferStateListener> listeners =
      new java.util.concurrent.CopyOnWriteArrayList<>();

  /**
   * Prepares the download without starting it: creates the data and temporary directories if
   * missing, derives the final and temporary file paths from the sanitized file name and puts the
   * transfer in {@link TransferState#WAITING}. If a directory cannot be created the transfer
   * completes at once with {@link TransferState#ERROR_SAVE_DIR} or {@link
   * TransferState#ERROR_TEMP_DIR}.
   *
   * @param info the description of what to download; its file name must not be null
   */
  protected BaseHttpDownload(Info info) {
    this.info = info;
    File saveDir = Platforms.data();
    File tempDir = Platforms.temp();
    FileSystem fs = Platforms.fileSystem();
    if (!fs.isDirectory(saveDir) && !fs.mkdirs(saveDir)) {
      complete(TransferState.ERROR_SAVE_DIR);
    }
    if (!fs.isDirectory(tempDir) && !fs.mkdirs(tempDir)) {
      complete(TransferState.ERROR_TEMP_DIR);
    }
    String filename = cleanupFilename(info.filename());
    this.heldSavePath = holdName(saveDir, filename);
    this.savePath = heldSavePath.file();
    this.heldTempPath = holdName(tempDir, filename);
    this.tempPath = heldTempPath.file();
    this.created = new Date();
    this.stat = new SpeedStat();
    this.state = TransferState.WAITING;
    this.complete = false;
  }

  /** Holds a free name in the folder; checks the disk. */
  private static ReservedFile holdName(File folder, String name) {
    FileSystem fs = Platforms.fileSystem();
    // the goal is 255, but unsafe after 127 in some systems
    return ReservedFile.reserve(n -> ReservedFile.numbered(folder, name, 127, n), fs::exists);
  }

  /**
   * Returns the final path, free at this moment: if a file took its name while this download was
   * running, {@link #savePath} changes to the next free name. Call it right before moving the
   * finished file there.
   */
  protected final File freeSavePath() {
    if (Platforms.fileSystem().exists(savePath)) {
      ReservedFile taken = heldSavePath;
      heldSavePath = holdName(savePath.getParentFile(), cleanupFilename(info.filename()));
      savePath = heldSavePath.file();
      taken.release();
    }
    return savePath;
  }

  private void beginWork() {
    synchronized (workLock) {
      workers++;
    }
  }

  private void endWork() {
    synchronized (workLock) {
      workers--;
    }
    releaseNamesIfDone();
  }

  /**
   * Lets other downloads use the names once this one has ended and no task of it is left. A removed
   * download can still be adding the cover to its file; if its names were free by then, it would do
   * that to the file of the next download.
   */
  private void releaseNamesIfDone() {
    synchronized (workLock) {
      // null when the constructor could not make the folders
      if (!complete || workers > 0 || heldSavePath == null || !heldSavePath.isHeld()) {
        return;
      }
      if (removed) {
        deleteFiles(); // again: the last task may have written them after remove()
      }
      heldSavePath.release();
      heldTempPath.release();
    }
  }

  private void deleteFiles() {
    FileSystem fs = Platforms.fileSystem();
    if (fs.exists(tempPath) && !fs.delete(tempPath)) {
      LOG.warn("Error deleting temporary file: " + tempPath);
    }
    // a file at savePath that this download did not write is somebody else's
    if (deleteDataOnRemove && savePathIsOurs && fs.exists(savePath) && !fs.delete(savePath)) {
      LOG.warn("Error deleting download data file: " + savePath);
    }
  }

  static String cleanupFilename(String filename) {
    filename = filename.replaceAll("[\\\\/:*?\"<>|\\[\\]]+", "_");
    // put here more replaces if necessary
    return filename;
  }

  @Override
  public String getName() {
    return info.url();
  }

  @Override
  public String getDisplayName() {
    return info.displayName();
  }

  @Override
  public File getSavePath() {
    return savePath;
  }

  @Override
  public File previewFile() {
    return isComplete() ? savePath : null;
  }

  @Override
  public long getSize() {
    return info.size();
  }

  @Override
  public Date getCreated() {
    return created;
  }

  @Override
  public TransferState getState() {
    return state;
  }

  @Override
  public long getBytesReceived() {
    return stat.totalBytes();
  }

  @Override
  public long getBytesSent() {
    return 0;
  }

  @Override
  public long getDownloadSpeed() {
    return complete ? 0 : stat.averageSpeed();
  }

  @Override
  public long getUploadSpeed() {
    return 0;
  }

  @Override
  public boolean isDownloading() {
    return state == TransferState.DOWNLOADING;
  }

  @Override
  public long getETA() {
    return !complete ? stat.eta(info.size()) : 0;
  }

  @Override
  public int getProgress() {
    return !complete ? stat.progress(info.size()) : 100;
  }

  @Override
  public boolean isComplete() {
    return complete;
  }

  @Override
  public List<TransferItem> getItems() {
    return Collections.emptyList();
  }

  @Override
  public void remove(boolean deleteData) {
    if (complete) {
      return;
    }
    HttpClient client = httpClient;
    if (client != null) {
      client.cancel();
    }
    deleteDataOnRemove = deleteData;
    removed = true;
    complete(state = TransferState.CANCELED);
    synchronized (workLock) {
      if (heldSavePath.isHeld()) { // else the last task has ended and deleted them already
        deleteFiles();
      }
    }
  }

  private static final int MAX_RETRIES_ON_CONNECTION_RESET = 3;

  /**
   * Starts the download without extra request headers; see {@link #start(String, File, boolean,
   * Map)}.
   *
   * @param url the URL to download
   * @param temp the temporary file to write
   * @param resume whether to continue a partial download in {@code temp}
   */
  protected void start(final String url, final File temp, final boolean resume) {
    start(url, temp, resume, null);
  }

  /**
   * Starts the download asynchronously on the shared download pool and returns at once. The state
   * becomes {@code DOWNLOADING}. When the connection is reset the download is retried up to 3 times
   * with growing delays (2, 4 and 8 seconds), resuming from the partial file; any other failure
   * ends the transfer through {@link #error(Throwable)}. Does nothing if the transfer is already
   * complete.
   *
   * @param url the URL to download
   * @param temp the temporary file to write
   * @param resume whether to continue a partial download in {@code temp}
   * @param httpHeaders extra request headers, may be null
   */
  protected void start(
      final String url,
      final File temp,
      final boolean resume,
      final Map<String, String> httpHeaders) {
    if (complete) {
      return;
    }
    beginWork();
    THREAD_POOL.execute(
        new Thread(getDisplayName()) {
          public void run() {
            try {
              download();
            } finally {
              endWork();
            }
          }

          private void download() {
            int attempt = 0;
            boolean resumeAttempt = resume;
            HttpClient client =
                HttpClientFactory.newInstance(HttpClientFactory.HttpContext.DOWNLOAD);
            httpClient = client;
            client.setListener(new DownloadListener());
            while (attempt <= MAX_RETRIES_ON_CONNECTION_RESET) {
              try {
                if (complete || client.isCanceled()) {
                  return;
                }
                TransferState oldState = state;
                state = TransferState.DOWNLOADING;
                notifyStateChanged(oldState, TransferState.DOWNLOADING);
                save(client, url, temp, resumeAttempt, httpHeaders);
                return; // success
              } catch (SocketException e) {
                if (complete || client.isCanceled()) {
                  return;
                }
                boolean isConnectionReset =
                    e.getMessage() != null && e.getMessage().contains("Connection reset");
                if (isConnectionReset && attempt < MAX_RETRIES_ON_CONNECTION_RESET) {
                  attempt++;
                  long delayMs = (1L << attempt) * 1000; // 2s, 4s, 8s
                  LOG.warn(
                      "Connection reset on download attempt "
                          + attempt
                          + "/"
                          + MAX_RETRIES_ON_CONNECTION_RESET
                          + ", resuming in "
                          + (delayMs / 1000)
                          + "s — "
                          + UrlUtils.logAddress(url));
                  try {
                    Thread.sleep(delayMs);
                  } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    error(e);
                    return;
                  }
                  resumeAttempt =
                      temp.exists() && temp.length() > 0; // resume from partial data if available
                } else {
                  error(e);
                  return;
                }
              } catch (Throwable e) {
                error(e);
                return;
              }
            }
          }
        });
  }

  /** Performs the download on the worker, preserving the client's transfer listener. */
  protected void save(
      HttpClient client, String url, File temp, boolean resume, Map<String, String> httpHeaders)
      throws IOException {
    client.save(url, temp, resume, httpHeaders);
  }

  /**
   * Ends the transfer in the given state. Only the first call marks the transfer complete and
   * notifies the listeners; later calls just overwrite {@link #state}. When the state is {@link
   * TransferState#COMPLETE} it also runs {@link #onComplete()}, and if that throws the transfer is
   * switched to an error state.
   *
   * @param newState the terminal state, for example {@code COMPLETE}, {@code CANCELED} or an error
   *     state
   */
  protected final void complete(TransferState newState) {
    TransferState oldState = this.state;
    this.state = newState;
    if (!complete) {
      complete = true;
      LOG.info("BaseHttpDownload.complete(): state=" + newState + " for " + getDisplayName());
      notifyStateChanged(oldState, newState);
      if (newState == TransferState.COMPLETE) {
        try {
          onComplete();
        } catch (Throwable e) {
          LOG.error("BaseHttpDownload.onComplete() threw for " + getDisplayName(), e);
          error(e);
        }
      }
      releaseNamesIfDone();
    }
  }

  /**
   * Moves the transfer to {@link TransferState#FINISHING} and runs {@link #onFinishing()} on a pool
   * thread. Does nothing when the transfer is already complete; an exception thrown by {@code
   * onFinishing()} ends the transfer through {@link #error(Throwable)}.
   */
  protected final void finish() {
    if (complete) {
      return;
    }
    TransferState oldState = state;
    state = TransferState.FINISHING;
    notifyStateChanged(oldState, TransferState.FINISHING);
    beginWork();
    THREAD_POOL.execute(
        () -> {
          try {
            if (complete) {
              return;
            }
            onFinishing();
          } catch (Throwable e) {
            error(e);
          } finally {
            endWork();
          }
        });
  }

  /**
   * Ends the transfer with the error state that matches the cause (see {@code downloadErrorState}):
   * disk full, connection timed out, no internet, or the generic error. Does nothing when the
   * transfer was canceled.
   *
   * @param e the failure that stopped the download
   */
  protected final void error(Throwable e) {
    if (state != TransferState.CANCELED) {
      LOG.error("General error in download " + info, e);
      complete(downloadErrorState(e));
    }
  }

  static boolean isNoSpaceLeft(Throwable e) {
    while (e != null) {
      String msg = e.getMessage();
      if (msg != null && msg.contains("No space left on device")) {
        return true;
      }
      e = e.getCause();
    }
    return false;
  }

  static TransferState downloadErrorState(Throwable e) {
    if (isNoSpaceLeft(e)) {
      return TransferState.ERROR_DISK_FULL;
    }
    if (e instanceof SSLException || e instanceof SocketTimeoutException) {
      return TransferState.ERROR_CONNECTION_TIMED_OUT;
    }
    if (e instanceof UnknownHostException) {
      return TransferState.ERROR_NO_INTERNET;
    }
    return TransferState.ERROR;
  }

  /**
   * Copies the downloaded temporary file to its final location, deletes the source, and completes
   * the transfer with {@link TransferState#COMPLETE} (briefly passing through {@link
   * TransferState#SCANNING}). If the copy fails the transfer completes with {@link
   * TransferState#ERROR_DISK_FULL} when the cause was a full disk, otherwise with {@link
   * TransferState#ERROR_MOVING_INCOMPLETE}.
   *
   * @param src the finished temporary file
   * @param dst the final file
   */
  protected void moveAndComplete(File src, File dst) {
    boolean srcExists = src.exists();
    long srcSize = src.length();
    LOG.info(
        "BaseHttpDownload::moveAndComplete src="
            + src.getAbsolutePath()
            + " exists="
            + srcExists
            + " size="
            + srcSize
            + " -> dst="
            + dst.getAbsolutePath());
    if (srcExists && srcSize == 0) {
      LOG.warn(
          "BaseHttpDownload::moveAndComplete SUSPECT: source temp file is 0 bytes — HTTP download"
              + " likely returned empty response");
    }
    FileSystem fs = Platforms.fileSystem();
    savePathIsOurs |= dst.equals(savePath);
    boolean copied = fs.copy(src, dst);
    LOG.info(
        "BaseHttpDownload::moveAndComplete fs.copy result="
            + copied
            + " fileSystem="
            + fs.getClass().getSimpleName()
            + " dstSize="
            + dst.length());
    if (copied) {
      if (!fs.delete(src)) {
        LOG.warn("Error deleting source file while moving: " + src);
      }
      state = TransferState.SCANNING;
      complete(TransferState.COMPLETE);
    } else {
      complete(failedMoveState(fs.lastCopyError()));
    }
  }

  static TransferState failedMoveState(Throwable copyError) {
    if (isNoSpaceLeft(copyError)) {
      return TransferState.ERROR_DISK_FULL;
    }
    return TransferState.ERROR_MOVING_INCOMPLETE;
  }

  /**
   * Called by the HTTP client when the response body was fully saved to the temporary file. The
   * default starts the finishing phase with {@link #finish()}.
   */
  protected void onHttpComplete() {
    finish();
  }

  /**
   * Hook called on a pool thread after all the data was downloaded (state {@code FINISHING});
   * subclasses post-process the file here and normally call {@link #moveAndComplete(File, File)}.
   * The default does nothing.
   */
  protected void onFinishing() {}

  /**
   * Hook called once after the transfer completed successfully, from {@link
   * #complete(TransferState)}. The default does nothing.
   */
  protected void onComplete() {}

  /**
   * Registers a listener for state and progress changes. A null or already registered listener is
   * ignored.
   *
   * @param listener the listener to notify; it is called on whichever thread changes the state
   */
  public void addListener(TransferStateListener listener) {
    if (listener != null && !listeners.contains(listener)) {
      listeners.add(listener);
    }
  }

  /**
   * Unregisters a listener; unknown listeners are ignored.
   *
   * @param listener the listener to remove
   */
  public void removeListener(TransferStateListener listener) {
    listeners.remove(listener);
  }

  /**
   * Tells every listener that the state changed. Nothing is sent when both states are equal; a
   * listener that throws is logged and does not stop the others.
   *
   * @param oldState the previous state
   * @param newState the new state
   */
  protected void notifyStateChanged(TransferState oldState, TransferState newState) {
    if (oldState == newState) {
      return;
    }
    for (TransferStateListener listener : listeners) {
      try {
        listener.onTransferStateChanged(this, oldState, newState);
      } catch (Throwable e) {
        LOG.error("Error notifying TransferStateListener", e);
      }
    }
  }

  /**
   * Tells every listener that the progress changed; a listener that throws is logged and does not
   * stop the others.
   *
   * @param progress the new progress, 0 to 100
   */
  protected void notifyProgressChanged(int progress) {
    for (TransferStateListener listener : listeners) {
      try {
        listener.onTransferProgressChanged(this, progress);
      } catch (Throwable e) {
        LOG.error("Error notifying TransferStateListener", e);
      }
    }
  }

  /**
   * Immutable description of an HTTP download: where to get it, how to name it and what to show.
   */
  public static final class Info {
    private final String url;
    private final String filename;
    private final String displayName;
    private final long size;
    private final Map<String, String> httpHeaders;
    private final String thumbnailUrl;

    /**
     * Describes a download with no extra headers and no thumbnail.
     *
     * @param url the URL to download
     * @param filename the file name to save as (made safe for the file system)
     * @param displayName the name shown to the user
     * @param size the expected size in bytes, 0 or negative if unknown
     */
    public Info(String url, String filename, String displayName, long size) {
      this(url, filename, displayName, size, null, null);
    }

    /**
     * Describes a download with extra headers and no thumbnail.
     *
     * @param url the URL to download
     * @param filename the file name to save as (made safe for the file system)
     * @param displayName the name shown to the user
     * @param size the expected size in bytes, 0 or negative if unknown
     * @param httpHeaders extra request headers, may be null
     */
    public Info(
        String url,
        String filename,
        String displayName,
        long size,
        Map<String, String> httpHeaders) {
      this(url, filename, displayName, size, httpHeaders, null);
    }

    /**
     * Describes a download with extra headers and a thumbnail.
     *
     * @param url the URL to download
     * @param filename the file name to save as (made safe for the file system)
     * @param displayName the name shown to the user
     * @param size the expected size in bytes, 0 or negative if unknown
     * @param httpHeaders extra request headers, may be null
     * @param thumbnailUrl URL of a preview image, may be null
     */
    public Info(
        String url,
        String filename,
        String displayName,
        long size,
        Map<String, String> httpHeaders,
        String thumbnailUrl) {
      this.url = url;
      this.filename = filename;
      this.displayName = displayName;
      this.size = size;
      this.httpHeaders = httpHeaders;
      this.thumbnailUrl = thumbnailUrl;
    }

    /** Returns the URL to download. */
    public String url() {
      return url;
    }

    /** Returns the file name to save as, before it is sanitized. */
    public String filename() {
      return filename;
    }

    /** Returns the name shown to the user. */
    public String displayName() {
      return displayName;
    }

    /**
     * Returns the expected size in bytes, used for progress and ETA; 0 or negative when unknown.
     */
    public long size() {
      return size;
    }

    /** Returns the extra request headers, or null when there are none. */
    public Map<String, String> httpHeaders() {
      return httpHeaders;
    }

    /** Returns the URL of a preview image, or null. */
    public String thumbnailUrl() {
      return thumbnailUrl;
    }

    @Override
    public String toString() {
      return "{BaseHttpDownload.Info@"
          + hashCode()
          + " url="
          + UrlUtils.logAddress(url)
          + " filename="
          + filename
          + " displayname="
          + displayName
          + " size="
          + size
          + "}";
    }
  }

  private final class DownloadListener extends HttpClient.HttpClientListenerAdapter {
    @Override
    public void onHeaders(HttpClient httpClient, Map<String, List<String>> headerFields) {}

    @Override
    public void onError(HttpClient client, Throwable e) {
      error(e);
    }

    @Override
    public void onData(HttpClient client, byte[] buffer, int offset, int length) {
      stat.update(length);
      if (complete) {
        // ok, this is not the most elegant solution but it effectively breaks the
        // download logic flow.
        throw new RuntimeException("Invalid status, transfer cancelled");
      }
    }

    @Override
    public void onComplete(HttpClient client) {
      try {
        onHttpComplete();
      } catch (Throwable e) {
        error(e);
      }
    }
  }
}
