package com.andrew.apollo.loaders;

import android.content.Context;
import android.database.AbstractCursor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.BaseColumns;
import android.provider.MediaStore;
import android.provider.MediaStore.Audio.AudioColumns;
import android.text.TextUtils;
import androidx.media3.common.MediaItem;
import com.andrew.apollo.PlaybackQueue;
import com.andrew.apollo.utils.MusicUtils;
import com.frostwire.android.R;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * A custom {@link Cursor} used to return the queue and allow for easy dragging and dropping of the
 * items in it. It has a row for every entry of the queue: one MediaStore doesn't have (another
 * app's file, a deleted song) has what its app says of it, or its file name.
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

  /** The queue the rows are of: ids and titles come from the same moment (GitHub #1753). */
  private PlaybackQueue.Snapshot mQueue;

  private long[] mNowPlaying;

  private long[] mCursorIndexes;

  private int mSize;

  private Cursor mQueueCursor;

  /** The songs MediaStore doesn't have, and the row of each by its position in the queue. */
  private MatrixCursor mMissing;

  private Map<Integer, Integer> mMissingRows;

  /** The one of the two that has the current row. */
  private Cursor mRow;

  /**
   * Constructor of <code>NowPlayingCursor</code>
   *
   * @param context The {@link Context} to use
   * @param queue The queue to list
   */
  NowPlayingCursor(final Context context, final PlaybackQueue.Snapshot queue) {
    mContext = context;
    mQueue = queue;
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

    final Integer missingRow = mMissingRows.get(newPosition);
    if (missingRow != null) {
      mRow = mMissing;
      mMissing.moveToPosition(missingRow);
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
    mQueue = MusicUtils.getQueueSnapshot();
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
    mCursorIndexes = null;
    mRow = null;
    mMissing = new MatrixCursor(PROJECTION);
    mMissingRows = new HashMap<>();
    mNowPlaying = mQueue.ids();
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

    addMissing();
  }

  /** Whether MediaStore has the song of the current row. */
  boolean isInMediaStore() {
    return !mMissingRows.containsKey(getPosition());
  }

  /**
   * The queue without the songs MediaStore doesn't have, which a playlist can't have either. Null
   * when MediaStore didn't answer, so nobody knows which those are.
   */
  public long[] idsInMediaStore() {
    if (mNowPlaying.length == 0) {
      return new long[0];
    }
    if (mCursorIndexes == null) {
      return null;
    }
    return Arrays.stream(mNowPlaying).filter(this::isFound).toArray();
  }

  private boolean isFound(long id) {
    return Arrays.binarySearch(mCursorIndexes, id) >= 0;
  }

  /**
   * The rows of the songs MediaStore doesn't have. They stay in the queue: it never had other apps'
   * files, and it leaves out songs on a storage card that is not there for the moment. Playback
   * skips those it can't open.
   */
  private void addMissing() {
    final int[] missing =
        IntStream.range(0, mNowPlaying.length).filter(i -> !isFound(mNowPlaying[i])).toArray();
    if (missing.length == 0) {
      return;
    }
    for (int position : missing) {
      final MediaItem item = mQueue.itemAt(position);
      final CharSequence artist = item != null ? item.mediaMetadata.artist : null;
      mMissingRows.put(position, mMissing.getCount());
      mMissing.addRow(new Object[] {mNowPlaying[position], titleOf(item), artist, null, 0L});
    }
  }

  private String titleOf(MediaItem item) {
    if (item != null && !TextUtils.isEmpty(item.mediaMetadata.title)) {
      return item.mediaMetadata.title.toString();
    }
    final Uri uri =
        item != null && item.localConfiguration != null ? item.localConfiguration.uri : null;
    // MediaStore's URIs end in the song's id
    final String name =
        uri != null && !MediaStore.AUTHORITY.equals(uri.getAuthority())
            ? uri.getLastPathSegment()
            : null;
    return !TextUtils.isEmpty(name) ? name : mContext.getString(R.string.unknown);
  }
}
