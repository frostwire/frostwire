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

package com.frostwire.android.core.providers;

import static android.provider.MediaStore.Audio.AudioColumns.ALBUM;
import static android.provider.MediaStore.Audio.AudioColumns.ALBUM_ID;
import static android.provider.MediaStore.Audio.AudioColumns.ARTIST;
import static android.provider.MediaStore.Audio.AudioColumns.DATA;
import static android.provider.MediaStore.Audio.AudioColumns.DATE_ADDED;
import static android.provider.MediaStore.Audio.AudioColumns.DATE_MODIFIED;
import static android.provider.MediaStore.Audio.AudioColumns.MIME_TYPE;
import static android.provider.MediaStore.Audio.AudioColumns.SIZE;
import static android.provider.MediaStore.Audio.AudioColumns.TITLE;
import static android.provider.MediaStore.Audio.AudioColumns.YEAR;
import static android.provider.MediaStore.Audio.AudioColumns._ID;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.provider.MediaStore.Files.FileColumns;
import android.provider.MediaStore.Images.ImageColumns;
import android.provider.MediaStore.Video.VideoColumns;
import androidx.annotation.RequiresApi;
import com.frostwire.android.core.Constants;
import com.frostwire.android.core.FWFileDescriptor;
import com.frostwire.android.core.MediaType;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.util.Logger;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.io.FilenameUtils;

/**
 * Help yourself with TableFetchers.
 *
 * <p>Note: if you need to fetch files by file path(s) see
 * Librarian.instance().getFiles(filepath,exactMatch)
 *
 * @author gubatron
 * @author aldenml
 */
@SuppressWarnings("deprecation")
public final class TableFetchers {

  private static final Logger LOG = Logger.getLogger(TableFetchers.class);

  private static final TableFetcher AUDIO_TABLE_FETCHER = new AudioTableFetcher();
  private static final TableFetcher PICTURES_TABLE_FETCHER = new PicturesTableFetcher();
  private static final TableFetcher VIDEOS_TABLE_FETCHER = new VideosTableFetcher();
  private static final TableFetcher DOCUMENTS_TABLE_FETCHER = new DocumentsTableFetcher();
  private static final TableFetcher RINGTONES_TABLE_FETCHER = new RingtonesTableFetcher();
  private static final TableFetcher TORRENTS_TABLE_FETCHER = new TorrentsTableFetcher();

  /**
   * Null-object fetcher returned by {@link #getFetcher(byte)} for file types without a table
   * (applications, generic files, unknown): empty projection, no URI and no rows, {@code
   * fetchFWFileDescriptor} returns null and its type is 0.
   */
  public static final TableFetcher UNKNOWN_TABLE_FETCHER = new UnknownTableFetcher();

  static void getRecursiveFiles(File parent, byte fileType, List<File> results) {
    File[] files = parent.listFiles();
    if (files == null) {
      return;
    }
    for (File f : files) {
      if (f.isFile()) {
        MediaType mediaTypeForExtension =
            MediaType.getMediaTypeForExtension(FilenameUtils.getExtension(f.getAbsolutePath()));
        if (mediaTypeForExtension == MediaType.TYPE_UNKNOWN) {
          continue;
        }
        if (mediaTypeForExtension.getId() == fileType) {
          results.add(f);
        }
      } else if (f.isDirectory()) {
        getRecursiveFiles(f, fileType, results);
      }
    }
  }

  /**
   * Base of the concrete fetchers: by default no selection ({@code where()} is null) and no
   * selection arguments.
   */
  public abstract static class AbstractTableFetcher implements TableFetcher {

    @Override
    public String where() {
      return null;
    }

    @Override
    public String[] whereArgs() {
      return new String[0];
    }
  }

  /** Default Table Fetcher for Audio Files. */
  public static class AudioTableFetcher extends AbstractTableFetcher {

    /** Cursor index of the id column, set by {@link #prepareColumnIds(Cursor)}. */
    protected int idCol;

    /** Cursor index of the file path (DATA) column. */
    protected int pathCol;

    /** Cursor index of the MIME type column. */
    protected int mimeCol;

    /** Cursor index of the artist column. */
    protected int artistCol;

    /** Cursor index of the title column. */
    protected int titleCol;

    /** Cursor index of the album column. */
    protected int albumCol;

    /** Cursor index of the year column. */
    protected int yearCol;

    /** Cursor index of the size column. */
    protected int sizeCol;

    /** Cursor index of the date-added column. */
    protected int dateAddedCol;

    /** Cursor index of the date-modified column. */
    protected int dateModifiedCol;

    /** Cursor index of the album id column. */
    protected int albumIdCol;

    /**
     * Projection: id, artist, title, album, path, year, MIME type, size, date added, date modified
     * and album id of the audio table.
     */
    public String[] getColumns() {
      return new String[] {
        _ID, ARTIST, TITLE, ALBUM, DATA, YEAR, MIME_TYPE, SIZE, DATE_ADDED, DATE_MODIFIED, ALBUM_ID
      };
    }

    /** Orders by the MediaStore date-added column, newest first. */
    public String getSortByExpression() {
      return DATE_ADDED + " DESC";
    }

    /**
     * Returns the audio table of the primary external volume on Android 10 or newer, otherwise the
     * legacy external audio URI.
     */
    public Uri getExternalContentUri() {
      if (SystemUtils.hasAndroid10OrNewer()) {
        return MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
      }
      return MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
    }

    /** Caches the cursor indexes of the columns this fetcher projects. */
    public void prepareColumnIds(Cursor cur) {
      idCol = cur.getColumnIndex(_ID);
      pathCol = cur.getColumnIndex(DATA);
      mimeCol = cur.getColumnIndex(MIME_TYPE);
      artistCol = cur.getColumnIndex(ARTIST);
      titleCol = cur.getColumnIndex(TITLE);
      albumCol = cur.getColumnIndex(ALBUM);
      yearCol = cur.getColumnIndex(YEAR);
      sizeCol = cur.getColumnIndex(SIZE);
      dateAddedCol = cur.getColumnIndex(DATE_ADDED);
      dateModifiedCol = cur.getColumnIndex(DATE_MODIFIED);
      albumIdCol = cur.getColumnIndex(ALBUM_ID);
    }

    /**
     * Builds an audio descriptor, including its album id; the descriptor is marked deletable only
     * below Android 11. Note the size is read as an int.
     */
    public FWFileDescriptor fetchFWFileDescriptor(Cursor cur) {
      int id = cur.getInt(idCol);
      String path = cur.getString(pathCol);
      String mime = cur.getString(mimeCol);
      String artist = cur.getString(artistCol);
      String title = cur.getString(titleCol);
      String album = cur.getString(albumCol);
      String year = cur.getString(yearCol);
      int size = cur.getInt(sizeCol);
      long dateAdded = cur.getLong(dateAddedCol);
      long dateModified = cur.getLong(dateModifiedCol);
      long albumId = cur.getLong(albumIdCol);

      FWFileDescriptor fd =
          new FWFileDescriptor(
              id,
              artist,
              title,
              album,
              year,
              path,
              Constants.FILE_TYPE_AUDIO,
              mime,
              size,
              dateAdded,
              dateModified,
              !SystemUtils.hasAndroid11OrNewer());
      fd.albumId = albumId;

      return fd;
    }

    /** Returns {@code Constants.FILE_TYPE_AUDIO}. */
    public byte getFileType() {
      return Constants.FILE_TYPE_AUDIO;
    }

    /** Returns {@code Constants.FILE_TYPE_AUDIO}. */
    public int getType() {
      return Constants.FILE_TYPE_AUDIO;
    }
  }

  /** Fetcher for pictures from the MediaStore images table, newest first. */
  public static class PicturesTableFetcher extends AbstractTableFetcher {

    private int idCol;
    private int titleCol;
    private int pathCol;
    private int mimeCol;
    private int sizeCol;
    private int dateAddedCol;
    private int dateModifiedCol;

    /**
     * Builds a picture descriptor (no artist, album or year); deletable only below Android 11. Note
     * the size is read as an int.
     */
    public FWFileDescriptor fetchFWFileDescriptor(Cursor cur) {
      int id = cur.getInt(idCol);
      String path = cur.getString(pathCol);
      String mime = cur.getString(mimeCol);
      String title = cur.getString(titleCol);
      int size = cur.getInt(sizeCol);
      long dateAdded = cur.getLong(dateAddedCol);
      long dateModified = cur.getLong(dateModifiedCol);

      return new FWFileDescriptor(
          id,
          null,
          title,
          null,
          null,
          path,
          Constants.FILE_TYPE_PICTURES,
          mime,
          size,
          dateAdded,
          dateModified,
          !SystemUtils.hasAndroid11OrNewer());
    }

    /**
     * Projection: id, title, path, MIME type, mini-thumb magic, size, date added and date modified
     * of the images table.
     */
    public String[] getColumns() {
      return new String[] {
        ImageColumns._ID,
        ImageColumns.TITLE,
        ImageColumns.DATA,
        ImageColumns.MIME_TYPE,
        ImageColumns.MINI_THUMB_MAGIC,
        ImageColumns.SIZE,
        ImageColumns.DATE_ADDED,
        ImageColumns.DATE_MODIFIED
      };
    }

    /**
     * Returns the images table of the primary external volume on Android 10 or newer, otherwise the
     * legacy external images URI.
     */
    public Uri getExternalContentUri() {
      if (SystemUtils.hasAndroid10OrNewer()) {
        return MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
      }
      return MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
    }

    /** Returns {@code Constants.FILE_TYPE_PICTURES}. */
    public byte getFileType() {
      return Constants.FILE_TYPE_PICTURES;
    }

    /** Orders by the MediaStore date-added column, newest first. */
    public String getSortByExpression() {
      return ImageColumns.DATE_ADDED + " DESC";
    }

    /** Caches the cursor indexes of the columns this fetcher projects. */
    public void prepareColumnIds(Cursor cur) {
      idCol = cur.getColumnIndex(ImageColumns._ID);
      titleCol = cur.getColumnIndex(ImageColumns.TITLE);
      pathCol = cur.getColumnIndex(ImageColumns.DATA);
      mimeCol = cur.getColumnIndex(ImageColumns.MIME_TYPE);
      sizeCol = cur.getColumnIndex(ImageColumns.SIZE);
      dateAddedCol = cur.getColumnIndex(ImageColumns.DATE_ADDED);
      dateModifiedCol = cur.getColumnIndex(ImageColumns.DATE_MODIFIED);
    }

    /** Returns {@code Constants.FILE_TYPE_PICTURES}. */
    public int getType() {
      return Constants.FILE_TYPE_PICTURES;
    }
  }

  /** Fetcher for videos from the MediaStore video table, newest first. */
  public static final class VideosTableFetcher extends AbstractTableFetcher {

    private int idCol;
    private int pathCol;
    private int mimeCol;
    private int artistCol;
    private int titleCol;
    private int albumCol;
    private int sizeCol;
    private int dateAddedCol;
    private int dateModifiedCol;

    /**
     * Builds a video descriptor (artist and album, no year); deletable only below Android 11. Note
     * the size is read as an int.
     */
    public FWFileDescriptor fetchFWFileDescriptor(Cursor cur) {
      int id = cur.getInt(idCol);
      String path = cur.getString(pathCol);
      String mime = cur.getString(mimeCol);
      String artist = cur.getString(artistCol);
      String title = cur.getString(titleCol);
      String album = cur.getString(albumCol);
      int size = cur.getInt(sizeCol);
      long dateAdded = cur.getLong(dateAddedCol);
      long dateModified = cur.getLong(dateModifiedCol);

      return new FWFileDescriptor(
          id,
          artist,
          title,
          album,
          null,
          path,
          Constants.FILE_TYPE_VIDEOS,
          mime,
          size,
          dateAdded,
          dateModified,
          !SystemUtils.hasAndroid11OrNewer());
    }

    /**
     * Projection: id, artist, title, album, path, MIME type, mini-thumb magic, size, date added and
     * date modified of the video table.
     */
    public String[] getColumns() {
      return new String[] {
        VideoColumns._ID,
        VideoColumns.ARTIST,
        VideoColumns.TITLE,
        VideoColumns.ALBUM,
        VideoColumns.DATA,
        VideoColumns.MIME_TYPE,
        VideoColumns.MINI_THUMB_MAGIC,
        VideoColumns.SIZE,
        VideoColumns.DATE_ADDED,
        VideoColumns.DATE_MODIFIED
      };
    }

    /**
     * Returns the video table of the primary external volume on Android 10 or newer, otherwise the
     * legacy external video URI.
     */
    public Uri getExternalContentUri() {
      if (SystemUtils.hasAndroid10OrNewer()) {
        return MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
      }
      return MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
    }

    /** Returns {@code Constants.FILE_TYPE_VIDEOS}. */
    public byte getFileType() {
      return Constants.FILE_TYPE_VIDEOS;
    }

    /** Orders by the MediaStore date-added column, newest first. */
    public String getSortByExpression() {
      return VideoColumns.DATE_ADDED + " DESC";
    }

    /** Caches the cursor indexes of the columns this fetcher projects. */
    public void prepareColumnIds(Cursor cur) {
      idCol = cur.getColumnIndex(VideoColumns._ID);
      pathCol = cur.getColumnIndex(VideoColumns.DATA);
      mimeCol = cur.getColumnIndex(VideoColumns.MIME_TYPE);
      artistCol = cur.getColumnIndex(VideoColumns.ARTIST);
      titleCol = cur.getColumnIndex(VideoColumns.TITLE);
      albumCol = cur.getColumnIndex(VideoColumns.ALBUM);
      sizeCol = cur.getColumnIndex(VideoColumns.SIZE);
      dateAddedCol = cur.getColumnIndex(VideoColumns.DATE_ADDED);
      dateModifiedCol = cur.getColumnIndex(VideoColumns.DATE_MODIFIED);
    }

    /** Returns {@code Constants.FILE_TYPE_VIDEOS}. */
    public int getType() {
      return Constants.FILE_TYPE_VIDEOS;
    }
  }

  /**
   * Base for fetchers over the generic MediaStore Files table (documents and torrents), which
   * produce descriptors of type documents; subclasses add the selection.
   */
  public abstract static class AbstractFilesTableFetcher extends AbstractTableFetcher {
    private int idCol;
    private int pathCol;
    private int mimeCol;
    private int titleCol;
    private int sizeCol;
    private int dateAddedCol;
    private int dateModifiedCol;

    /**
     * Builds a descriptor of type documents (no artist, album or year); deletable only below
     * Android 11. Note the size is read as an int.
     */
    public FWFileDescriptor fetchFWFileDescriptor(Cursor cur) {
      int id = cur.getInt(idCol);
      String path = cur.getString(pathCol);
      String mime = cur.getString(mimeCol);
      String title = cur.getString(titleCol);
      int size = cur.getInt(sizeCol);
      long dateAdded = cur.getLong(dateAddedCol);
      long dateModified = cur.getLong(dateModifiedCol);
      return new FWFileDescriptor(
          id,
          null,
          title,
          null,
          null,
          path,
          Constants.FILE_TYPE_DOCUMENTS,
          mime,
          size,
          dateAdded,
          dateModified,
          !SystemUtils.hasAndroid11OrNewer());
    }

    /**
     * Projection: id, path, size, title, MIME type, date added and date modified of the MediaStore
     * Files table.
     */
    public String[] getColumns() {
      return new String[] {
        FileColumns._ID,
        FileColumns.DATA,
        FileColumns.SIZE,
        FileColumns.TITLE,
        FileColumns.MIME_TYPE,
        FileColumns.DATE_ADDED,
        FileColumns.DATE_MODIFIED
      };
    }

    /**
     * Returns the Files table of the primary external volume on Android 10 or newer, otherwise of
     * the external volume; requires API 29 (Q).
     */
    @RequiresApi(api = Build.VERSION_CODES.Q)
    public Uri getExternalContentUri() {
      if (SystemUtils.hasAndroid10OrNewer()) {
        return MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
      }
      return MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL);
    }

    /** Returns the Files table of the internal volume; requires API 29 (Q). */
    @RequiresApi(api = Build.VERSION_CODES.Q)
    public Uri getInternalContentUri() {
      return MediaStore.Files.getContentUri(MediaStore.VOLUME_INTERNAL);
    }

    /**
     * Returns {@code Constants.FILE_TYPE_DOCUMENTS}; subclasses that read other kinds, such as
     * torrents, inherit it.
     */
    public byte getFileType() {
      return Constants.FILE_TYPE_DOCUMENTS;
    }

    /** Orders by the MediaStore date-added column, newest first. */
    public String getSortByExpression() {
      return FileColumns.DATE_ADDED + " DESC";
    }

    /** Caches the cursor indexes of the columns this fetcher projects. */
    public void prepareColumnIds(Cursor cur) {
      idCol = cur.getColumnIndex(FileColumns._ID);
      pathCol = cur.getColumnIndex(FileColumns.DATA);
      mimeCol = cur.getColumnIndex(FileColumns.MIME_TYPE);
      titleCol = cur.getColumnIndex(FileColumns.TITLE);
      sizeCol = cur.getColumnIndex(FileColumns.SIZE);
      dateAddedCol = cur.getColumnIndex(FileColumns.DATE_ADDED);
      dateModifiedCol = cur.getColumnIndex(FileColumns.DATE_MODIFIED);
    }
  }

  /**
   * Documents: Files-table rows with a known document extension, no MediaStore media type, a size
   * above 0 and different from 4096, excluding paths containing cache, hidden folders, libtorrent
   * and com.google.
   */
  public static final class DocumentsTableFetcher extends AbstractFilesTableFetcher {

    static final String extensionsWhereSubClause = getExtsWhereSubClause();

    private static String getExtsWhereSubClause() {
      final String[] exts = MediaType.getDocumentMediaType().getExtensions().toArray(new String[0]);
      StringBuilder sb = new StringBuilder();
      sb.append('(');
      int index = 0;
      while (index < exts.length) {
        sb.append(FileColumns.DATA);
        sb.append(" LIKE '%.");
        sb.append(exts[index]);
        sb.append('\'');
        if (index < exts.length - 1) {
          sb.append(" OR ");
        }
        index++;
      }
      sb.append(") AND ");
      return sb.toString();
    }

    @Override
    public String where() {
      return FileColumns.DATA
          + " NOT LIKE ? AND "
          + FileColumns.DATA
          + " NOT LIKE ? AND "
          + FileColumns.DATA
          + " NOT LIKE ? AND "
          + FileColumns.DATA
          + " NOT LIKE ? AND "
          + extensionsWhereSubClause
          + FileColumns.MEDIA_TYPE
          + " = "
          + FileColumns.MEDIA_TYPE_NONE
          + " AND "
          + FileColumns.SIZE
          + " > 0 AND "
          + FileColumns.SIZE
          + " != 4096";
    }

    @Override
    public String[] whereArgs() {
      return new String[] {"%cache%", "%/.%", "%/libtorrent/%", "%com.google.%"};
    }

    /** Returns {@code Constants.FILE_TYPE_DOCUMENTS}. */
    public int getType() {
      return Constants.FILE_TYPE_DOCUMENTS;
    }
  }

  /**
   * Torrents: Files-table rows ending in {@code .torrent} with no MediaStore media type and a size
   * above 0, excluding cache, hidden-folder and libtorrent paths.
   */
  public static final class TorrentsTableFetcher extends AbstractFilesTableFetcher {

    @Override
    public String where() {
      return FileColumns.DATA
          + " NOT LIKE ? AND "
          + FileColumns.DATA
          + " NOT LIKE ? AND "
          + FileColumns.DATA
          + " NOT LIKE ? AND "
          + FileColumns.DATA
          + " LIKE ? AND "
          + FileColumns.MEDIA_TYPE
          + " = "
          + FileColumns.MEDIA_TYPE_NONE
          + " AND "
          + FileColumns.SIZE
          + " > 0";
    }

    @Override
    public String[] whereArgs() {
      return new String[] {"%/cache/%", "%/.%", "%/libtorrent/%", "%.torrent"};
    }

    /**
     * Returns {@code Constants.FILE_TYPE_TORRENTS}, although the inherited {@link #getFileType()}
     * still reports documents.
     */
    public int getType() {
      return Constants.FILE_TYPE_TORRENTS;
    }
  }

  /** Fetcher for ringtones: audio rows of the internal volume only, newest first. */
  public static final class RingtonesTableFetcher extends AbstractTableFetcher {
    private int idCol;
    private int pathCol;
    private int mimeCol;
    private int artistCol;
    private int titleCol;
    private int albumCol;
    private int yearCol;
    private int sizeCol;
    private int dateAddedCol;
    private int dateModifiedCol;

    /**
     * Builds a ringtone descriptor with its audio tags; deletable only below Android 11. Note the
     * size is read as an int.
     */
    public FWFileDescriptor fetchFWFileDescriptor(Cursor cur) {
      int id = cur.getInt(idCol);
      String path = cur.getString(pathCol);
      String mime = cur.getString(mimeCol);
      String artist = cur.getString(artistCol);
      String title = cur.getString(titleCol);
      String album = cur.getString(albumCol);
      String year = cur.getString(yearCol);
      int size = cur.getInt(sizeCol);
      long dateAdded = cur.getLong(dateAddedCol);
      long dateModified = cur.getLong(dateModifiedCol);

      return new FWFileDescriptor(
          id,
          artist,
          title,
          album,
          year,
          path,
          Constants.FILE_TYPE_RINGTONES,
          mime,
          size,
          dateAdded,
          dateModified,
          !SystemUtils.hasAndroid11OrNewer());
    }

    /**
     * Projection: id, artist, title, album, path, year, MIME type, size, date added and date
     * modified of the audio table.
     */
    public String[] getColumns() {
      return new String[] {
        _ID, ARTIST, TITLE, ALBUM, DATA, YEAR, MIME_TYPE, SIZE, DATE_ADDED, DATE_MODIFIED
      };
    }

    /**
     * Always null: ringtones are read from the internal volume, see {@link
     * #getInternalContentUri()}.
     */
    public Uri getExternalContentUri() {
      return null;
    }

    /** Returns the legacy internal audio URI, where the system ringtones live. */
    public Uri getInternalContentUri() {
      return MediaStore.Audio.Media.INTERNAL_CONTENT_URI;
    }

    /** Returns {@code Constants.FILE_TYPE_RINGTONES}. */
    public byte getFileType() {
      return Constants.FILE_TYPE_RINGTONES;
    }

    /** Orders by the MediaStore date-added column, newest first. */
    public String getSortByExpression() {
      return DATE_ADDED + " DESC";
    }

    /** Caches the cursor indexes of the columns this fetcher projects. */
    public void prepareColumnIds(Cursor cur) {
      idCol = cur.getColumnIndex(_ID);
      pathCol = cur.getColumnIndex(DATA);
      mimeCol = cur.getColumnIndex(MIME_TYPE);
      artistCol = cur.getColumnIndex(ARTIST);
      titleCol = cur.getColumnIndex(TITLE);
      albumCol = cur.getColumnIndex(ALBUM);
      yearCol = cur.getColumnIndex(YEAR);
      sizeCol = cur.getColumnIndex(SIZE);
      dateAddedCol = cur.getColumnIndex(DATE_ADDED);
      dateModifiedCol = cur.getColumnIndex(DATE_MODIFIED);
    }

    /**
     * Always returns a new empty list; scanning an external ringtones folder is not implemented.
     */
    public List<FWFileDescriptor> externalFolderFWFileDescriptors(Context context) {
      return new ArrayList<>();
    }

    /** Returns {@code Constants.FILE_TYPE_RINGTONES}. */
    public int getType() {
      return Constants.FILE_TYPE_RINGTONES;
    }
  }

  private static class UnknownTableFetcher implements TableFetcher {
    @Override
    public String[] getColumns() {
      return new String[0];
    }

    @Override
    public String getSortByExpression() {
      return null;
    }

    @Override
    public Uri getExternalContentUri() {
      return null;
    }

    @Override
    public void prepareColumnIds(Cursor cur) {}

    @Override
    public FWFileDescriptor fetchFWFileDescriptor(Cursor cur) {
      return null;
    }

    @Override
    public byte getFileType() {
      return 0;
    }

    @Override
    public String where() {
      return null;
    }

    @Override
    public String[] whereArgs() {
      return new String[0];
    }

    @Override
    public int getType() {
      return 0;
    }
  }

  /**
   * Returns the shared fetcher for a file type: audio, pictures, videos, documents, ringtones or
   * torrents. Any other value yields {@link #UNKNOWN_TABLE_FETCHER}.
   *
   * @param fileType one of the {@code Constants.FILE_TYPE_*} values
   */
  public static TableFetcher getFetcher(byte fileType) {
    switch (fileType) {
      case Constants.FILE_TYPE_AUDIO:
        return AUDIO_TABLE_FETCHER;
      case Constants.FILE_TYPE_PICTURES:
        return PICTURES_TABLE_FETCHER;
      case Constants.FILE_TYPE_VIDEOS:
        return VIDEOS_TABLE_FETCHER;
      case Constants.FILE_TYPE_DOCUMENTS:
        return DOCUMENTS_TABLE_FETCHER;
      case Constants.FILE_TYPE_RINGTONES:
        return RINGTONES_TABLE_FETCHER;
      case Constants.FILE_TYPE_TORRENTS:
        return TORRENTS_TABLE_FETCHER;
      default:
        return UNKNOWN_TABLE_FETCHER;
    }
  }
}
