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

package com.frostwire.android.core;

import android.os.Bundle;
import com.frostwire.android.gui.util.UIUtils;

/**
 * Metadata of one local media file as listed from the Android MediaStore (see {@code
 * TableFetchers}): identity, location, size, timestamps and, for audio, tag information. It carries
 * over to the music player through {@link #toBundle()}/{@link #fromBundle(Bundle)} and is
 * cloneable. Fields are public and mutable; the class itself is not synchronized.
 *
 * @author gubatron
 * @author aldenml
 */
public class FWFileDescriptor implements Cloneable {

  /** MediaStore row id of the file (0 when unset); also part of {@link #equals(Object)}. */
  public int id;

  /** One of the {@code Constants.FILE_TYPE_*} values. */
  public byte fileType;

  /**
   * Absolute path of the file on disk. Must be non-null for the constructors that normalize the
   * MIME type.
   */
  public String filePath;

  /** Size of the file in bytes. */
  public long fileSize;

  /**
   * MIME type of the file; recomputed from the path for {@code .torrent} and {@code .apk} files.
   */
  public String mime;

  /**
   * MediaStore {@code DATE_ADDED} of the file (the value the table fetchers read from the cursor).
   */
  public long dateAdded;

  /**
   * MediaStore {@code DATE_MODIFIED} of the file (the value the table fetchers read from the
   * cursor).
   */
  public long dateModified;

  /** Whether the app may delete the file itself; as of Android 11+ this cannot be assumed. */
  public boolean deletable;

  /** The title of the content. */
  public String title;

  // only if audio/video media

  /** The artist who created the media file, if any. */
  public String artist;

  /** The album the media file is from, if any. */
  public String album;

  /** The year the media file was recorded, if any */
  public String year;

  /** MediaStore id of the album of an audio file, 0 when unset. */
  public long albumId;

  /** Empty constructor. Needed for in the JSON (and Gson) serialization process. */
  public FWFileDescriptor() {}

  /**
   * Creates a descriptor from all its fields; {@code deleteable} becomes {@link #deletable}. The
   * MIME type is normalized afterwards: it is looked up from {@code path} when {@code mime} is null
   * or the file is a {@code .torrent} or {@code .apk}.
   *
   * @param fileType one of the {@code Constants.FILE_TYPE_*} values
   * @param fileSize bytes
   * @throws NullPointerException if {@code path} is null and {@code mime} is not
   */
  public FWFileDescriptor(
      int id,
      String artist,
      String title,
      String album,
      String year,
      String path,
      byte fileType,
      String mime,
      long fileSize,
      long dateAdded,
      long dateModified,
      boolean deleteable) {
    this.id = id;
    this.artist = artist;
    this.title = title;
    this.album = album;
    this.year = year;
    this.filePath = path;
    this.fileType = fileType;
    this.mime = mime;
    this.fileSize = fileSize;
    this.dateAdded = dateAdded;
    this.dateModified = dateModified;
    this.deletable = deleteable;
    ensureCorrectMimeType(this);
  }

  /**
   * Creates a descriptor from a bundle produced by {@link #toBundle()}, then normalizes the MIME
   * type like the full constructor does.
   */
  public FWFileDescriptor(Bundle bundle) {
    fromBundle(bundle);
    ensureCorrectMimeType(this);
  }

  /**
   * Returns a new bundle with every field except {@link #albumId}, under keys named like the
   * fields; the inverse of {@link #fromBundle(Bundle)}.
   */
  public Bundle toBundle() {
    Bundle bundle = new Bundle();
    bundle.putInt("id", id);
    bundle.putString("artist", artist);
    bundle.putString("title", title);
    bundle.putString("album", album);
    bundle.putString("year", year);
    bundle.putString("filePath", filePath);
    bundle.putByte("fileType", fileType);
    bundle.putString("mime", mime);
    bundle.putLong("fileSize", fileSize);
    bundle.putLong("dateAdded", dateAdded);
    bundle.putLong("dateModified", dateModified);
    bundle.putBoolean("deletable", deletable);
    return bundle;
  }

  /**
   * Overwrites this descriptor's fields from a bundle written by {@link #toBundle()}; missing
   * entries become 0, false or null. A null bundle is ignored. {@link #albumId} is not restored.
   */
  public void fromBundle(Bundle bundle) {
    if (bundle == null) {
      return;
    }
    id = bundle.getInt("id");
    artist = bundle.getString("artist");
    title = bundle.getString("title");
    album = bundle.getString("album");
    year = bundle.getString("year");
    filePath = bundle.getString("filePath");
    fileType = bundle.getByte("fileType");
    mime = bundle.getString("mime");
    fileSize = bundle.getLong("fileSize");
    dateAdded = bundle.getLong("dateAdded");
    dateModified = bundle.getLong("dateModified");
    deletable = bundle.getBoolean("deletable");
  }

  @Override
  public String toString() {
    return "FD(id:" + id + ", ft:" + fileType + ", t:" + title + ", p:" + filePath + ", d:"
        + deletable + ")";
  }

  @Override
  public boolean equals(Object o) {
    if (!(o instanceof FWFileDescriptor)) {
      return false;
    }
    FWFileDescriptor fd = (FWFileDescriptor) o;
    return (this.id == fd.id && this.fileType == fd.fileType)
        || (this.filePath != null && fd.filePath != null && this.filePath.equals(fd.filePath));
  }

  @Override
  public int hashCode() {
    return this.id * 1000 + this.fileType;
  }

  @Override
  public FWFileDescriptor clone() {
    return new FWFileDescriptor(
        id,
        artist,
        title,
        album,
        year,
        filePath,
        fileType,
        mime,
        fileSize,
        dateAdded,
        dateModified,
        deletable);
  }

  private void ensureCorrectMimeType(FWFileDescriptor fd) {
    if (fd.mime == null || fd.filePath.endsWith(".torrent") || fd.filePath.endsWith(".apk")) {
      fd.mime = UIUtils.getMimeType(fd.filePath);
    }
  }
}
