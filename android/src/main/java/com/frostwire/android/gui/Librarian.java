/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa)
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

package com.frostwire.android.gui;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.BaseColumns;
import android.provider.MediaStore;
import android.provider.MediaStore.MediaColumns;
import android.system.Os;
import android.webkit.MimeTypeMap;
import androidx.annotation.RequiresApi;
import com.frostwire.android.AndroidPaths;
import com.frostwire.android.core.Constants;
import com.frostwire.android.core.FWFileDescriptor;
import com.frostwire.android.core.player.EphemeralPlaylist;
import com.frostwire.android.core.player.PlaylistItem;
import com.frostwire.android.core.providers.TableFetcher;
import com.frostwire.android.core.providers.TableFetchers;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.platform.Platforms;
import com.frostwire.util.Logger;
import com.frostwire.util.MimeDetector;
import com.frostwire.util.StringUtils;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;

/**
 * The Librarian is in charge of: -> Keeping track of what files we're sharing or not. -> Indexing
 * the files we're sharing. -> Searching for files we're sharing.
 *
 * @author gubatron
 * @author aldenml
 */
public final class Librarian {
  private static final Logger LOG = Logger.getLogger(Librarian.class);
  private static final Object instanceCreationLock = new Object();
  private static Librarian instance;
  private Handler handler;

  /**
   * Returns the singleton, created on first use with double-checked locking. Creating it starts the
   * background {@code Librarian::handler} thread.
   */
  public static Librarian instance() {
    if (instance != null) { // quick check to avoid lock
      return instance;
    }

    synchronized (instanceCreationLock) {
      if (instance == null) {
        instance = new Librarian();
      }
      return instance;
    }
  }

  private Librarian() {
    initHandler();
  }

  /**
   * Drops every callback and message still queued on the Librarian handler thread. The thread
   * itself keeps running.
   */
  public void shutdownHandler() {
    if (handler != null) {
      handler.removeCallbacksAndMessages(null);
    }
  }

  /**
   * Queries the MediaStore table of {@code fileType} with a custom selection and no paging, so
   * every match is returned. Blocks on a ContentResolver query; call from a background thread.
   *
   * @param fileType one of the {@code Constants.FILE_TYPE_*} values
   * @param where SQL selection, or null to use the fetcher's default selection
   * @param whereArgs values for the {@code ?} placeholders of {@code where}
   * @return the matching descriptors, empty when the type is unknown or the query fails
   */
  public List<FWFileDescriptor> getFilesInAndroidMediaStore(
      final Context context, byte fileType, String where, String[] whereArgs) {
    return getFilesInAndroidMediaStore(
        context, 0, Integer.MAX_VALUE, TableFetchers.getFetcher(fileType), where, whereArgs);
  }

  /**
   * Counts the files the MediaStore holds for a file type, using the type's default selection.
   * Blocks on a ContentResolver query; call from a background thread.
   *
   * @param fileType one of the {@code Constants.FILE_TYPE_*} values
   * @return the number of rows, 0 for an unknown type or when the query fails
   */
  public int getNumFiles(Context context, byte fileType) {
    TableFetcher fetcher = TableFetchers.getFetcher(fileType);
    if (fetcher == TableFetchers.UNKNOWN_TABLE_FETCHER) {
      return 0;
    }

    Cursor c = null;

    int numFiles = 0;

    try {
      ContentResolver cr = context.getContentResolver();
      Uri externalContentUri = fetcher.getExternalContentUri();
      List<Uri> contentUris = new ArrayList<>();
      if (externalContentUri != null) {
        contentUris.add(externalContentUri);
      }
      for (Uri contentUri : contentUris) {
        c =
            cr.query(
                contentUri,
                new String[] {"count(" + BaseColumns._ID + ")"},
                fetcher.where(),
                fetcher.whereArgs(),
                null);
        numFiles += c != null && c.moveToFirst() ? c.getInt(0) : 0;
      }
    } catch (Throwable e) {
      LOG.error("Failed to get num of files", e);
    } finally {
      if (c != null) {
        c.close();
      }
    }
    return numFiles;
  }

  /**
   * Fetches a single file descriptor by its MediaStore {@code _ID}. Blocks on a ContentResolver
   * query; call from a background thread.
   *
   * @param fileType the file type, which selects the MediaStore table
   * @param fileId the MediaStore row id
   * @return the descriptor, or null when no such row exists
   */
  public FWFileDescriptor getFileDescriptor(final Context context, byte fileType, int fileId) {
    List<FWFileDescriptor> fds =
        getFilesInAndroidMediaStore(
            context,
            0,
            1,
            TableFetchers.getFetcher(fileType),
            BaseColumns._ID + "=?",
            new String[] {String.valueOf(fileId)});
    if (fds.size() > 0) {
      return fds.get(0);
    } else {
      return null;
    }
  }

  /**
   * Renames a media file on disk and updates its MediaStore row (data path, display name and
   * title). The extension of the old file is kept and appended to {@code newFileName}. When called
   * on the UI thread it re-posts itself to the MISC handler thread and returns null immediately.
   *
   * @param fd the file to rename
   * @param newFileName the new name without extension
   * @return the new absolute path, or null if the rename was deferred to a background thread or
   *     failed
   */
  public String renameFile(final Context context, FWFileDescriptor fd, String newFileName) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC, () -> renameFile(context, fd, newFileName));
      return null;
    }
    try {
      String filePath = fd.filePath;
      File oldFile = new File(filePath);
      String ext = FilenameUtils.getExtension(filePath);
      File newFile = new File(oldFile.getParentFile(), newFileName + '.' + ext);
      ContentResolver cr = context.getContentResolver();
      ContentValues values = new ContentValues();
      values.put(MediaColumns.DATA, newFile.getAbsolutePath());
      values.put(MediaColumns.DISPLAY_NAME, FilenameUtils.getBaseName(newFileName));
      values.put(MediaColumns.TITLE, FilenameUtils.getBaseName(newFileName));
      TableFetcher fetcher = TableFetchers.getFetcher(fd.fileType);

      if (fetcher != TableFetchers.UNKNOWN_TABLE_FETCHER
          && fetcher.getExternalContentUri() != null) {
        try {
          cr.update(
              fetcher.getExternalContentUri(),
              values,
              BaseColumns._ID + "=?",
              new String[] {String.valueOf(fd.id)});
        } catch (Throwable t) {
          LOG.error(t.getMessage(), t);
        }
      }

      //noinspection ResultOfMethodCallIgnored
      oldFile.renameTo(newFile);
      return newFile.getAbsolutePath();
    } catch (Throwable e) {
      LOG.error("Failed to rename file: " + fd, e);
    }
    return null;
  }

  /**
   * Builds a playlist to play {@code fd}. For a non-deletable file (a file in a shared folder) the
   * playlist holds all audio files in the same folder and starts at {@code fd}; otherwise it holds
   * only {@code fd}. Blocks on a MediaStore query; call from a background thread.
   *
   * @param fd the file the playlist starts at
   * @return a playlist whose next item is {@code fd}
   */
  public EphemeralPlaylist createEphemeralPlaylist(final Context context, FWFileDescriptor fd) {
    if (!fd.deletable) {
      List<FWFileDescriptor> fds =
          getFilesInAndroidMediaStore(
              context, Constants.FILE_TYPE_AUDIO, FilenameUtils.getPath(fd.filePath), false);

      if (fds.size() == 0) { // just in case
        LOG.error("Logic error creating ephemeral playlist");
        fds.add(fd);
      }

      EphemeralPlaylist playlist = new EphemeralPlaylist(fds);
      playlist.setNextItem(new PlaylistItem(fd));

      return playlist;
    } else {
      List<FWFileDescriptor> fsListOfOne = new ArrayList<>();
      fsListOfOne.add(fd);
      EphemeralPlaylist playlist = new EphemeralPlaylist(fsListOfOne);
      playlist.setNextItem(new PlaylistItem(fd));

      return playlist;
    }
  }

  private List<FWFileDescriptor> getFilesInAndroidMediaStore(
      final Context context, int offset, int pageSize, TableFetcher fetcher) {
    return getFilesInAndroidMediaStore(context, offset, pageSize, fetcher, null, null);
  }

  /**
   * Returns one page of files from the MediaStore table described by {@code fetcher}. Blocks on a
   * ContentResolver query; call from a background thread. Failures are logged and an empty or
   * partial list is returned.
   *
   * @param offset index of the first row to return, 0-based
   * @param pageSize maximum number of rows to return
   * @param fetcher the table to query; null or the unknown fetcher gives an empty list
   * @param where SQL selection, or null to use the fetcher's default selection and arguments
   * @param whereArgs values for the {@code ?} placeholders of {@code where}
   * @return the descriptors in the fetcher's sort order
   */
  public List<FWFileDescriptor> getFilesInAndroidMediaStore(
      final Context context,
      final int offset,
      final int pageSize,
      final TableFetcher fetcher,
      String where,
      String[] whereArgs) {
    final List<FWFileDescriptor> result = new ArrayList<>(0);

    if (context == null || fetcher == null || fetcher == TableFetchers.UNKNOWN_TABLE_FETCHER) {
      return result;
    }

    try {
      ContentResolver cr = context.getContentResolver();
      String[] columns = fetcher.getColumns();
      String sort = fetcher.getSortByExpression();

      if (where == null) {
        where = fetcher.where();
        whereArgs = fetcher.whereArgs();
      }

      try {
        getFilesInVolume(
            cr,
            fetcher.getExternalContentUri(),
            offset,
            pageSize,
            columns,
            sort,
            where,
            whereArgs,
            fetcher,
            result);
      } catch (Throwable t) {
        LOG.error(
            "getFiles::getFilesInVolume failed with fetcher.getExternalContentUri() = "
                + fetcher.getExternalContentUri(),
            t);
      }
    } catch (Throwable e) {
      LOG.error("General failure getting files", e);
    }
    return result;
  }

  /**
   * Runs the query against one MediaStore volume URI and appends the rows from {@code offset} on,
   * at most {@code pageSize} of them, to {@code result}. Errors are logged, not thrown.
   *
   * @param volumeUri the content URI to query; null returns without doing anything
   * @param offset cursor position of the first row to read, 0-based
   * @param pageSize maximum number of rows to append
   * @param result list that receives the descriptors built by {@code fetcher}
   */
  public void getFilesInVolume(
      final ContentResolver cr,
      final Uri volumeUri,
      final int offset,
      final int pageSize,
      final String[] columns,
      final String sort,
      final String where,
      final String[] whereArgs,
      final TableFetcher fetcher,
      final List<FWFileDescriptor> result) {
    if (volumeUri == null) {
      return;
    }
    try {
      Cursor c = cr.query(volumeUri, columns, where, whereArgs, sort);
      if (c == null || !c.moveToPosition(offset)) {
        return;
      }
      fetcher.prepareColumnIds(c);
      int count = 1;
      do {
        FWFileDescriptor fd = fetcher.fetchFWFileDescriptor(c);
        result.add(fd);
      } while (c.moveToNext() && count++ < pageSize);
      IOUtils.closeQuietly(c);
    } catch (Throwable e) {
      LOG.error(e.getMessage() + " volumeUri=" + volumeUri, e);
    }
  }

  /**
   * Returns the MediaStore files whose path matches {@code filepath}; the file type is derived from
   * the path's extension. Blocks on a ContentResolver query; call from a background thread.
   *
   * @param filepath full path, or a path prefix when {@code exactPathMatch} is false
   * @param exactPathMatch true to match the path exactly, false to match it as a substring
   */
  public List<FWFileDescriptor> getFilesInAndroidMediaStore(
      final Context context, String filepath, boolean exactPathMatch) {
    return getFilesInAndroidMediaStore(
        context, AndroidPaths.getFileType(filepath, true), filepath, exactPathMatch);
  }

  /**
   * Returns the MediaStore files of {@code fileType} whose {@code _data} column matches {@code
   * filepath} with a SQL {@code LIKE}. The app data directory prefix is stripped from the path
   * first. Blocks on a ContentResolver query; call from a background thread.
   *
   * @param exactPathMatch set it to false and pass an incomplete filepath prefix to get files in a
   *     folder for example
   */
  public List<FWFileDescriptor> getFilesInAndroidMediaStore(
      final Context context, byte fileType, String filepath, boolean exactPathMatch) {
    String where = MediaColumns.DATA + " LIKE ?";
    filepath = filepath.replace(Platforms.get().systemPaths().data().getAbsolutePath(), "");
    String[] whereArgs = new String[] {(exactPathMatch) ? filepath : "%" + filepath + "%"};
    return getFilesInAndroidMediaStore(context, fileType, where, whereArgs);
  }

  /** Returns the background thread that runs the Librarian handler. */
  public Thread getHandlerThread() {
    return handler.getLooper().getThread();
  }

  /**
   * Creates a symbolic link with {@code Os.symlink}.
   *
   * @param originalFilePath the link target
   * @param symLinkFilePath where the link is created
   * @return true if the link was created, false if the call threw
   */
  public static boolean createSymLink(String originalFilePath, String symLinkFilePath) {
    try {
      Os.symlink(originalFilePath, symLinkFilePath);
      return true;
    } catch (Exception e) {
      e.printStackTrace();
    }
    return false;
  }

  /**
   * This method assumes you did the logic to determine the target location in Downloads. Meaning,
   * "destInDownloads" doesn't exist yet, but this is where you'd like it to be saved at.
   *
   * @param src The actual file wherever else it exists, usually in an internal/external app folder
   * @param destInDownloads The final desired location of the file in the public Downloads folder
   * @return
   */
  @RequiresApi(api = Build.VERSION_CODES.Q)
  public static boolean mediaStoreSaveToDownloads(
      File src, File destInDownloads, boolean copyBytesToMediaStore) {
    return mediaStoreSaveToDownloads(src, destInDownloads, copyBytesToMediaStore, null);
  }

  /**
   * Inserts a MediaStore row for {@code src} in the public Downloads collection and, optionally,
   * copies the bytes into it. Requires Android 10 (Q). Fails, filling {@code error}, when no
   * application context is available, when the destination already exists in the MediaStore, or
   * when the insert or the copy fails. Blocks on disk and ContentResolver I/O; call from a
   * background thread.
   *
   * @param src the file to publish
   * @param destInDownloads the desired final location, used to derive the relative folder and name
   * @param copyBytesToMediaStore true to mark the row pending, stream the bytes into it and then
   *     clear the pending flag; false to only register the row
   * @param error if not null, receives the cause of a failure
   * @return true on success
   */
  @RequiresApi(api = Build.VERSION_CODES.Q)
  public static boolean mediaStoreSaveToDownloads(
      File src,
      File destInDownloads,
      boolean copyBytesToMediaStore,
      AtomicReference<Throwable> error) {
    LOG.info(
        "Librarian::mediaStoreSaveToDownloads trying to save "
            + src.getAbsolutePath()
            + " into "
            + destInDownloads.getAbsolutePath());

    Context context = SystemUtils.getApplicationContext();
    if (context == null) {
      LOG.info(
          "Librarian::mediaStoreSaveToDownloads aborting. ApplicationContext reference is null, not ready yet.");
      setCopyError(error, new IOException("Application context is unavailable"));
      return false;
    }

    String relativePath = AndroidPaths.getRelativeFolderPathFromFileInDownloads(destInDownloads);

    if (Librarian.mediaStoreFileExists(destInDownloads)) {
      LOG.info(
          "Librarian::mediaStoreSaveToDownloads aborting. "
              + relativePath
              + "/"
              + destInDownloads.getName()
              + " already exists on the media store db");
      setCopyError(
          error, new IOException("MediaStore destination already exists: " + destInDownloads));
      return false;
    }

    return mediaStoreInsert(context, src, relativePath, copyBytesToMediaStore, error);
  }

  private static void setCopyError(AtomicReference<Throwable> error, Throwable value) {
    if (error != null) {
      error.set(value);
    }
  }

  /**
   * Tells whether the MediaStore Downloads collection already has a row with the display name of
   * {@code destInDownloads} under its relative folder. Requires Android 10 (Q) and an application
   * context; blocks on a ContentResolver query.
   *
   * @return true if at least one row matches
   */
  @RequiresApi(api = Build.VERSION_CODES.Q)
  public static boolean mediaStoreFileExists(File destInDownloads) {
    String relativePath = AndroidPaths.getRelativeFolderPathFromFileInDownloads(destInDownloads);
    String displayName = destInDownloads.getName();
    Uri downloadsExternalUri = MediaStore.Downloads.getContentUri("external");
    ContentResolver contentResolver = SystemUtils.getApplicationContext().getContentResolver();
    String selection =
        MediaColumns.DISPLAY_NAME + " = ? AND " + MediaColumns.RELATIVE_PATH + " LIKE ?";
    String[] selectionArgs = new String[] {displayName, '%' + relativePath + '%'};
    Cursor query =
        contentResolver.query(downloadsExternalUri, null, selection, selectionArgs, null);
    if (query == null) {
      LOG.info("Librarian::mediaStoreFileExists -> null query for " + displayName);
      return false;
    }
    boolean fileFound = query.getCount() > 0;
    query.close();
    LOG.info("Librarian::mediaStoreFileExists() -> " + fileFound);
    return fileFound;
  }

  /**
   * The type that the system itself gives to an extension. Android 10 adds another extension to the
   * name of a file whose type is not that one, so book.m4b could end up as book.m4b.m4a.
   */
  private static String systemMimeType(String extension) {
    String type =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.toLowerCase(Locale.ROOT));
    return type == null ? MimeDetector.UNKNOWN : type;
  }

  @RequiresApi(api = Build.VERSION_CODES.Q)
  private static boolean mediaStoreInsert(
      Context context,
      File srcFile,
      String relativeFolderPath,
      boolean copyBytesToMediaStore,
      AtomicReference<Throwable> error) {
    if (srcFile.isDirectory()) {
      setCopyError(error, new IOException("MediaStore source is a directory: " + srcFile));
      return false;
    }
    // Add to MediaStore
    ContentResolver resolver = context.getContentResolver();
    ContentValues values = new ContentValues();
    values.put(MediaColumns.IS_PENDING, copyBytesToMediaStore ? 1 : 0);

    if (!StringUtils.isNullOrEmpty(relativeFolderPath)) {
      LOG.info("Librarian::mediaStoreInsert using relative path " + relativeFolderPath);
      values.put(MediaColumns.RELATIVE_PATH, relativeFolderPath);
    } else {
      LOG.info("WARNING, relative relativeFolderPath is null for " + srcFile.getAbsolutePath());
    }

    values.put(MediaColumns.DISPLAY_NAME, srcFile.getName());
    values.put(
        MediaColumns.MIME_TYPE, systemMimeType(FilenameUtils.getExtension(srcFile.getName())));
    values.put(MediaColumns.DATE_ADDED, System.currentTimeMillis() / 1000);
    values.put(MediaColumns.DATE_MODIFIED, System.currentTimeMillis() / 1000);
    values.put(MediaColumns.SIZE, srcFile.length());

    byte fileType = AndroidPaths.getFileType(srcFile.getAbsolutePath(), true);
    if (fileType == Constants.FILE_TYPE_AUDIO || fileType == Constants.FILE_TYPE_VIDEOS) {
      MediaMetadataRetriever mmr = new MediaMetadataRetriever();
      boolean illegalArgumentCaught = false;
      try {
        mmr.setDataSource(srcFile.getAbsolutePath());
      } catch (Throwable ignored) {
        // at first we tried catching illegal argument exception
        // then we started seeing Runtime Exception errors being thrown here.
        illegalArgumentCaught = true;
      }
      String title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
      String artistName = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
      String albumArtistName = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST);
      String albumName = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
      String durationString = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
      if (title != null) {
        LOG.info("mediaStoreInsert title (MediaDataRetriever): " + title);
        values.put(MediaColumns.TITLE, title);
        values.put(MediaColumns.DISPLAY_NAME, srcFile.getName());

        if (SystemUtils.hasAndroid11OrNewer() && fileType == Constants.FILE_TYPE_AUDIO) {
          values.put(MediaColumns.ARTIST, artistName);
          values.put(MediaColumns.ALBUM_ARTIST, albumArtistName);
          values.put(MediaColumns.ALBUM, albumName);
          if (!StringUtils.isNullOrEmpty(durationString)) {
            values.put(MediaColumns.DURATION, Long.parseLong(durationString));
          }
        }
      } else if (illegalArgumentCaught && title == null) {
        // Something went wrong with mmr.setDataSource()
        // Happens in Android 10
        values.put(MediaColumns.TITLE, FilenameUtils.getBaseName(srcFile.getName()));
      }
    } else {
      values.put(MediaColumns.TITLE, srcFile.getName());
    }
    Uri downloadsExternalUri = MediaStore.Downloads.getContentUri("external");
    try {
      Uri insertedUri = resolver.insert(downloadsExternalUri, values);
      if (insertedUri == null) {
        LOG.error("mediaStoreInsert -> could not perform media store insertion");
        setCopyError(error, new IOException("MediaStore insertion returned null"));
        return false;
      }
      LOG.info("mediaStoreInsert -> insertedUri = " + insertedUri);
      if (copyBytesToMediaStore) {
        return copyFileBytesToMediaStore(resolver, srcFile, values, insertedUri, error);
      }
    } catch (Throwable t) {
      setCopyError(error, t);
      return false;
    }
    return true;
  }

  @RequiresApi(api = Build.VERSION_CODES.Q)
  private static boolean copyFileBytesToMediaStore(
      ContentResolver contentResolver,
      File srcFile,
      ContentValues values,
      Uri insertedUri,
      AtomicReference<Throwable> error) {
    try {
      try (OutputStream output = contentResolver.openOutputStream(insertedUri)) {
        if (output == null) {
          throw new IOException("MediaStore returned no output stream for " + insertedUri);
        }
        Files.copy(srcFile.toPath(), output);
      }
      values.clear();
      values.put(MediaColumns.IS_PENDING, 0);
      if (contentResolver.update(insertedUri, values, null, null) != 1) {
        throw new IOException("Could not publish MediaStore entry " + insertedUri);
      }
      return true;
    } catch (Throwable failure) {
      setCopyError(error, failure);
      try {
        contentResolver.delete(insertedUri, null, null);
      } catch (Throwable cleanupFailure) {
        LOG.error("Could not remove incomplete MediaStore entry " + insertedUri, cleanupFailure);
      }
      LOG.error("Could not copy file to " + insertedUri, failure);
      return false;
    }
  }

  /**
   * Deletes the MediaStore Downloads row that corresponds to an internal transfer file, found by
   * its display name and the relative folder of its Android 10 destination. Logs and does nothing
   * when no row matches. Blocks on a ContentResolver query; call from a background thread.
   *
   * @param fileBittorrentTransferItem the transfer's internal file, not the public Downloads copy
   */
  @androidx.annotation.RequiresApi(api = Build.VERSION_CODES.Q)
  public static void mediaStoreDeleteFromDownloads(File fileBittorrentTransferItem) {
    File destinationFileInDownloads =
        AndroidPaths.getDestinationFileFromInternalFileInAndroid10(fileBittorrentTransferItem);
    String relativeFolderPath =
        AndroidPaths.getRelativeFolderPathFromFileInDownloads(destinationFileInDownloads);
    String displayName = fileBittorrentTransferItem.getName();
    ContentResolver contentResolver = SystemUtils.getApplicationContext().getContentResolver();
    Uri externalUri = MediaStore.Downloads.getContentUri("external");
    String[] projection = {MediaStore.Downloads._ID};
    String selection =
        MediaStore.Downloads.DISPLAY_NAME
            + " = ? and "
            + MediaStore.Downloads.RELATIVE_PATH
            + " LIKE ?";
    String[] selectionArgs = {displayName, "%" + relativeFolderPath + "%"};
    // first we need to get the file URL in the media store, we'll do so with the relative path and
    // display name
    Cursor query = contentResolver.query(externalUri, projection, selection, selectionArgs, null);
    if (query != null && query.getCount() > 0) {
      query.moveToFirst();
      int columnIndex = query.getColumnIndex(projection[0]);
      long fileId = query.getLong(columnIndex);
      query.close();

      Uri fileUri = Uri.parse(externalUri.toString() + "/" + fileId);

      int deleted = contentResolver.delete(fileUri, selection, selectionArgs);
      LOG.info(
          "Librarian::mediaStoreDeleteFromDownloads deleted "
              + deleted
              + " files -> "
              + fileUri
              + " : "
              + displayName);
    } else {
      LOG.info("Librarian::mediaStoreDeleteFromDownloads could not delete " + displayName);
    }
  }

  private void initHandler() {
    final HandlerThread handlerThread =
        new HandlerThread("Librarian::handler", android.os.Process.THREAD_PRIORITY_BACKGROUND);
    handlerThread.start();
    handler = new Handler(handlerThread.getLooper());
  }

  /**
   * Returns the {@code Librarian::handler} handler, bound to a background-priority looper thread,
   * for posting asynchronous library work.
   */
  public Handler getHandler() {
    return handler;
  }
}
