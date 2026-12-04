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

package com.frostwire.android.util;

import com.frostwire.util.Logger;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import okhttp3.internal.cache.DiskLruCache;
import okhttp3.internal.cache.DiskLruCache.Editor;
import okhttp3.internal.cache.DiskLruCache.Snapshot;
import okhttp3.internal.concurrent.TaskRunner;
import okio.BufferedSink;
import okio.ByteString;
import okio.FileSystem;
import okio.Okio;
import okio.Path;
import okio.Source;

/**
 * Size-bounded least-recently-used cache of byte blobs stored as files in a directory, a thin
 * wrapper over okhttp's {@code DiskLruCache} with one value per entry. Keys are arbitrary strings,
 * stored under the MD5 hex of their UTF-8 bytes. I/O errors are logged and swallowed, never thrown
 * to the caller (except by {@link #delete()}).
 *
 * @author gubatron
 * @author aldenml
 */
public final class DiskCache {

  private static final Logger LOG = Logger.getLogger(DiskCache.class);

  private static final int APP_VERSION = 1;

  /**
   * One value per entry, the only one we write. okhttp3.Cache uses 2 (headers and body); opening
   * with 2 here made DiskLruCache's commit fail with IllegalStateException for the missing second
   * value, so nothing was ever stored.
   */
  private static final int VALUE_COUNT_PER_CACHE_ENTRY = 1;

  private final DiskLruCache cache;

  /**
   * Creates a cache in the given directory.
   *
   * @param directory the folder holding the cache files
   * @param size the maximum total size in bytes; older entries are evicted beyond it
   */
  public DiskCache(File directory, long size) {
    okio.Path path = Path.get(directory);
    this.cache =
        new DiskLruCache(
            FileSystem.SYSTEM,
            path,
            APP_VERSION,
            VALUE_COUNT_PER_CACHE_ENTRY,
            size,
            TaskRunner.INSTANCE);
  }

  /**
   * Returns whether a value is stored for the key.
   *
   * @param key the cache key
   * @return true if an entry exists, false if absent or if reading the cache failed
   */
  public boolean containsKey(String key) {
    try {
      return cache.get(encodeKey(key)) != null;
    } catch (IOException e) {
      LOG.warn("Error testing if the cache contains a key", e);
    }

    return false;
  }

  /**
   * Looks up the value stored for the key.
   *
   * @param key the cache key
   * @return a snapshot of the entry that the caller must close, or null if absent or on an I/O
   *     error
   */
  public Entry get(String key) {
    Entry entry = null;
    Snapshot snapshot;
    try {
      snapshot = cache.get(encodeKey(key));

      if (snapshot != null) {
        entry = new Entry(snapshot);
      }

    } catch (IOException e) {
      LOG.warn("Error getting value from internal DiskLruCache", e);
    }

    return entry;
  }

  /**
   * Stores a value, replacing any existing one. Does nothing if the entry is being edited
   * elsewhere; a failed write is logged and aborted.
   *
   * @param key the cache key
   * @param data the bytes to store
   */
  public void put(String key, byte[] data) {
    Editor editor = null;

    try {
      editor = cache.edit(encodeKey(key));

      if (editor != null) {
        writeTo(editor, data);
        editor.commit();
      }

    } catch (IOException e) {
      LOG.warn("Error writing value to internal DiskLruCache", e);
      try {
        if (editor != null) {
          editor.abort();
        }
      } catch (IOException ignored) {
      }
    }
  }

  /**
   * Stores a value read from a stream, replacing any existing one. The stream is read to its end
   * but is not closed by this method. A failed write is logged and aborted.
   *
   * @param key the cache key
   * @param in the source of the bytes
   */
  public void put(String key, InputStream in) {
    Editor editor = null;

    try {
      editor = cache.edit(encodeKey(key));

      if (editor != null) {
        writeTo(editor, in);
        editor.commit();
      }

    } catch (IOException e) {
      LOG.warn("Error writing value to internal DiskLruCache", e);
      try {
        if (editor != null) {
          editor.abort();
        }
      } catch (IOException ignored) {
      }
    }
  }

  /**
   * Deletes the entry for the key, if any.
   *
   * @param key the cache key
   */
  public void remove(String key) {
    try {
      cache.remove(encodeKey(key));
    } catch (IOException e) {
      LOG.warn("Error deleting value from internal DiskLruCache: ", e);
    }
  }

  /**
   * Returns the number of bytes currently stored.
   *
   * @return the current size in bytes, 0 if it could not be read
   */
  public long size() {
    try {
      return cache.size();
    } catch (IOException e) {
      LOG.warn("Error getting disk cache size", e);
    }

    return 0;
  }

  /**
   * Returns the number of entries; not supported by the underlying cache.
   *
   * @return always -1
   */
  public long numEntries() {
    return -1; // don't have access to cache.lruEntries.size();
  }

  /**
   * Returns the maximum size this cache was configured with.
   *
   * @return the limit in bytes
   */
  public long maxSize() {
    return cache.getMaxSize();
  }

  /**
   * Closes the cache and deletes all its files.
   *
   * @throws IOException if the files could not be deleted
   */
  public void delete() throws IOException {
    cache.delete();
  }

  private void writeTo(Editor editor, byte[] data) throws IOException {
    try (BufferedSink out = Okio.buffer(editor.newSink(0))) {
      out.write(data);
    }
  }

  private void writeTo(Editor editor, InputStream in) throws IOException {
    try (BufferedSink out = Okio.buffer(editor.newSink(0))) {
      Source source = Okio.source(in);
      out.writeAll(source);
    }
  }

  private String encodeKey(String key) {
    return ByteString.encodeUtf8(key).md5().hex();
  }

  /** Read-only snapshot of a cached value. Must be closed to release the underlying files. */
  public static final class Entry implements Closeable {

    private final Snapshot snapshot;

    /**
     * Wraps a snapshot of the cache.
     *
     * @param snapshot the snapshot, closed when this entry is closed
     */
    public Entry(Snapshot snapshot) {
      this.snapshot = snapshot;
    }

    /**
     * Opens a new buffered stream over the cached bytes. The caller closes the stream; the entry
     * itself still needs to be closed.
     *
     * @return a stream positioned at the start of the value
     */
    public InputStream getInputStream() {
      final Source source = snapshot.getSource(0);
      return Okio.buffer(source).inputStream();
    }

    @Override
    public void close() {
      snapshot.close();
    }
  }
}
