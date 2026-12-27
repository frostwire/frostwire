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

  /**
   * The songs MediaStore has, by id, then those it doesn't have, one for each place in the queue.
   */
  private MatrixCursor mRows;

  /** The row in {@link #mRows} of each position in the queue. */
  private int[] mRowOf;

  /** How many of {@link #mRows} MediaStore has. */
  private int mFound;

  /** {@link #mRows} on the current row; null before the first one, and once closed. */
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
    return mRowOf != null ? mRowOf.length : 0;
  }

  /** {@inheritDoc} */
  @Override
  public boolean onMove(final int oldPosition, final int newPosition) {
    if (oldPosition == newPosition) {
      return true;
    }

    if (newPosition >= getCount()) {
      return false;
    }
    mRow = mRows;
    return mRows.moveToPosition(mRowOf[newPosition]);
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
  @Override
  public boolean requery() {
    mQueue = MusicUtils.getQueueSnapshot();
    makeNowPlayingCursor();
    return true;
  }

  /** {@inheritDoc} */
  @Override
  public void close() {
    mRow = null;
    super.close();
  }

  /**
   * Actually makes the queue. MediaStore's answer is read once from start to end, not in the order
   * of the queue: it gives a part of a long answer at a time, and a jump out of that part runs the
   * query again. With 20,000 songs that took more than a minute (GitHub #1754).
   */
  private void makeNowPlayingCursor() {
    mRow = null;
    mRowOf = null;
    mFound = 0;
    mNowPlaying = mQueue.ids();
    if (mNowPlaying.length == 0) {
      return;
    }
    mRows = new MatrixCursor(PROJECTION, mNowPlaying.length);
    final Map<Long, Integer> rowOfSong = new HashMap<>();
    if (!readSongs(rowOfSong)) {
      return;
    }
    mFound = mRows.getCount();
    final int[] rowOf = new int[mNowPlaying.length];
    for (int position = 0; position < rowOf.length; position++) {
      final Integer row = rowOfSong.get(mNowPlaying[position]);
      rowOf[position] = row != null ? row : mRows.getCount();
      if (row == null) {
        addMissing(position);
      }
    }
    mRowOf = rowOf;
  }

  /** Adds the songs MediaStore has to {@link #mRows}; false when it doesn't answer. */
  private boolean readSongs(Map<Long, Integer> rowOfSong) {
    final String songs =
        Arrays.stream(mNowPlaying)
            .filter(id -> id >= 0)
            .mapToObj(Long::toString)
            .collect(Collectors.joining(","));
    if (songs.isEmpty()) {
      return true;
    }
    try (Cursor cursor =
        mContext
            .getContentResolver()
            .query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                PROJECTION,
                MediaStore.Audio.Media._ID + " IN (" + songs + ")",
                null,
                MediaStore.Audio.Media._ID)) {
      while (cursor != null && cursor.moveToNext()) {
        rowOfSong.put(cursor.getLong(0), mRows.getCount());
        mRows.addRow(
            new Object[] {
              cursor.getLong(0),
              cursor.getString(1),
              cursor.getString(2),
              cursor.getString(3),
              cursor.getLong(4)
            });
      }
      return cursor != null;
    } catch (Throwable e) {
      // possible android.database.sqlite.SQLiteDiskIOException (Runtime Exception)
      return false;
    }
  }

  /** Whether MediaStore has the song of the current row. */
  boolean isInMediaStore() {
    return isFound(getPosition());
  }

  private boolean isFound(int position) {
    return mRowOf[position] < mFound;
  }

  /**
   * The queue without the songs MediaStore doesn't have, which a playlist can't have either. Null
   * when MediaStore didn't answer, so nobody knows which those are.
   */
  public long[] idsInMediaStore() {
    if (mNowPlaying.length == 0) {
      return new long[0];
    }
    if (mRowOf == null) {
      return null;
    }
    return IntStream.range(0, mNowPlaying.length)
        .filter(this::isFound)
        .mapToLong(position -> mNowPlaying[position])
        .toArray();
  }

  /**
   * Adds the row of a song MediaStore doesn't have. It stays in the queue: MediaStore never had
   * other apps' files, and it leaves out songs on a storage card that is not there for the moment.
   * Playback skips those it can't open.
   */
  private void addMissing(int position) {
    final MediaItem item = mQueue.itemAt(position);
    final CharSequence artist = item != null ? item.mediaMetadata.artist : null;
    mRows.addRow(new Object[] {mNowPlaying[position], titleOf(item), artist, null, 0L});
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
