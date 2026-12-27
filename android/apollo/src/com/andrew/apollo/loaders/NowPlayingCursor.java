package com.andrew.apollo.loaders;

import android.content.Context;
import android.database.AbstractCursor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.provider.BaseColumns;
import android.provider.MediaStore;
import android.provider.MediaStore.Audio.AudioColumns;
import com.andrew.apollo.utils.MusicUtils;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * A custom {@link Cursor} used to return the queue and allow for easy dragging and dropping of the
 * items in it. It has a row for every entry of the queue: files MediaStore doesn't have, because
 * another app sent them, have the id -1, a title and nothing else.
 */
public class NowPlayingCursor extends AbstractCursor {

  private static final String[] PROJECTION =
      new String[] {
        /* 0 */
        BaseColumns._ID,
        /* 1 */
        AudioColumns.TITLE,
        /* 2 */
        AudioColumns.ARTIST,
        /* 3 */
        AudioColumns.ALBUM,
        /* 4 */
        AudioColumns.DURATION
      };

  private final Context mContext;

  private long[] mNowPlaying;

  private long[] mCursorIndexes;

  private int mSize;

  private Cursor mQueueCursor;

  /** The files MediaStore doesn't have, and the row of each by its position in the queue. */
  private MatrixCursor mFiles;

  private Map<Integer, Integer> mFileRows;

  /** The one of the two that has the current row. */
  private Cursor mRow;

  /**
   * Constructor of <code>NowPlayingCursor</code>
   *
   * @param context The {@link Context} to use
   */
  NowPlayingCursor(final Context context) {
    mContext = context;
    makeNowPlayingCursor();
  }

  /** {@inheritDoc} */
  @Override
  public int getCount() {
    return mSize;
  }

  /** {@inheritDoc} */
  @Override
  public boolean onMove(final int oldPosition, final int newPosition) {
    if (oldPosition == newPosition) {
      return true;
    }

    if (mNowPlaying == null || mCursorIndexes == null || newPosition >= mNowPlaying.length) {
      return false;
    }

    final Integer fileRow = mFileRows.get(newPosition);
    if (fileRow != null) {
      mRow = mFiles;
      mFiles.moveToPosition(fileRow);
      return true;
    }
    mRow = mQueueCursor;
    mQueueCursor.moveToPosition(Arrays.binarySearch(mCursorIndexes, mNowPlaying[newPosition]));
    return true;
  }

  /** {@inheritDoc} */
  @Override
  public String getString(final int column) {
    try {
      return mRow.getString(column);
    } catch (final Exception ignored) {
      onChange(true);
      return "";
    }
  }

  /** {@inheritDoc} */
  @Override
  public short getShort(final int column) {
    return mRow.getShort(column);
  }

  /** {@inheritDoc} */
  @Override
  public int getInt(final int column) {
    try {
      return mRow.getInt(column);
    } catch (final Exception ignored) {
      onChange(true);
      return 0;
    }
  }

  /** {@inheritDoc} */
  @Override
  public long getLong(final int column) {
    try {
      return mRow.getLong(column);
    } catch (final Exception ignored) {
      onChange(true);
      return 0;
    }
  }

  /** {@inheritDoc} */
  @Override
  public float getFloat(final int column) {
    return mRow.getFloat(column);
  }

  /** {@inheritDoc} */
  @Override
  public double getDouble(final int column) {
    return mRow.getDouble(column);
  }

  /** {@inheritDoc} */
  @Override
  public int getType(final int column) {
    return mRow.getType(column);
  }

  /** {@inheritDoc} */
  @Override
  public boolean isNull(final int column) {
    return mRow.isNull(column);
  }

  /** {@inheritDoc} */
  @Override
  public String[] getColumnNames() {
    return PROJECTION;
  }

  /** {@inheritDoc} */
  @SuppressWarnings("deprecation")
  @Override
  public void deactivate() {
    if (mQueueCursor != null) {
      mQueueCursor.deactivate();
    }
  }

  /** {@inheritDoc} */
  @Override
  public boolean requery() {
    makeNowPlayingCursor();
    return true;
  }

  /** {@inheritDoc} */
  @Override
  public void close() {
    try {
      if (mQueueCursor != null) {
        mQueueCursor.close();
        mQueueCursor = null;
      }
      mRow = null;
    } catch (Throwable ignored) {
    }
    super.close();
  }

  /** Actually makes the queue */
  private void makeNowPlayingCursor() {
    mQueueCursor = null;
    mRow = null;
    mFiles = new MatrixCursor(PROJECTION);
    mFileRows = new HashMap<>();
    mNowPlaying = MusicUtils.getQueue();
    mSize = mNowPlaying.length;
    if (mSize == 0) {
      return;
    }

    final String songs =
        Arrays.stream(mNowPlaying)
            .filter(id -> id >= 0)
            .mapToObj(Long::toString)
            .collect(Collectors.joining(","));
    try {
      mQueueCursor =
          songs.isEmpty()
              ? new MatrixCursor(PROJECTION)
              : mContext
                  .getContentResolver()
                  .query(
                      MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                      PROJECTION,
                      MediaStore.Audio.Media._ID + " IN (" + songs + ")",
                      null,
                      MediaStore.Audio.Media._ID);
    } catch (Throwable e) {
      // possible android.database.sqlite.SQLiteDiskIOException (Runtime Exception)
      mQueueCursor = null;
    }

    if (mQueueCursor == null) {
      mSize = 0;
      return;
    }

    final int playlistSize = mQueueCursor.getCount();
    mCursorIndexes = new long[playlistSize];
    mQueueCursor.moveToFirst();
    final int columnIndex = mQueueCursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
    for (int i = 0; i < playlistSize; i++) {
      mCursorIndexes[i] = mQueueCursor.getLong(columnIndex);
      mQueueCursor.moveToNext();
    }
    mQueueCursor.moveToFirst();

    // Songs MediaStore no longer has leave the queue together, so playback never opens one of
    // them on the way past another. Files it never had (-1) stay.
    final long[] missing =
        Arrays.stream(mNowPlaying)
            .filter(id -> id >= 0 && Arrays.binarySearch(mCursorIndexes, id) < 0)
            .toArray();
    if (missing.length > 0 && MusicUtils.removeTracks(missing) > 0) {
      mNowPlaying = MusicUtils.getQueue();
      mSize = mNowPlaying.length;
      if (mSize == 0) {
        mCursorIndexes = null;
      }
    }
    addFiles();
  }

  /** The rows of the files MediaStore doesn't have. */
  private void addFiles() {
    if (Arrays.stream(mNowPlaying).noneMatch(id -> id < 0)) {
      return;
    }
    // If the queue changes meanwhile, a title is missing until the screen hears of that change.
    final Map<Integer, String> titles = MusicUtils.getQueueFileTitles();
    for (int i = 0; i < mNowPlaying.length; i++) {
      if (mNowPlaying[i] < 0) {
        final String title = titles.get(i);
        mFileRows.put(i, mFiles.getCount());
        mFiles.addRow(new Object[] {-1L, title != null ? title : "", null, null, 0L});
      }
    }
  }
}
