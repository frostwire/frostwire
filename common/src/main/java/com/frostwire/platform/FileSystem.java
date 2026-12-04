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

package com.frostwire.platform;

import java.io.File;

/**
 * File operations that shared code needs, behind an interface because Android can only reach some
 * folders through the Storage Access Framework or MediaStore while the desktop uses plain {@code
 * java.io.File}. Obtain the current one with {@link Platforms#fileSystem()}.
 *
 * @author gubatron
 * @author aldenml
 */
public interface FileSystem {
  /**
   * Tells whether the path is a directory.
   *
   * @param file the path to test
   * @return true if it exists and is a directory
   */
  boolean isDirectory(File file);

  /**
   * Tells whether the path is a regular file.
   *
   * @param file the path to test
   * @return true if it exists and is a file
   */
  boolean isFile(File file);

  /**
   * Tells whether the file can be read.
   *
   * @param file the file or directory
   * @return true if it exists and can be read
   */
  boolean canRead(File file);

  /**
   * Tells whether the file can be written.
   *
   * @param file the file or directory
   * @return true if it can be written
   */
  boolean canWrite(File file);

  /**
   * Returns the size of the file.
   *
   * @param file the file
   * @return the length in bytes, or 0 if it does not exist
   */
  long length(File file);

  /**
   * Returns the last modification time of the file.
   *
   * @param file the file or directory
   * @return milliseconds since the Unix epoch, or 0 if it cannot be read
   */
  long lastModified(File file);

  /**
   * Tells whether the file or directory exists.
   *
   * @param file the path to test
   * @return true if it exists
   */
  boolean exists(File file);

  /**
   * Creates a directory and any missing parents.
   *
   * @param file the directory to create
   * @return true if the directory was created, false if it already existed or could not be created
   */
  boolean mkdirs(File file);

  /**
   * Deletes a file or an empty directory.
   *
   * @param file what to delete
   * @return true if it was deleted, false otherwise (for example when it does not exist)
   */
  boolean delete(File file);

  /**
   * Lists the entries of a directory that the filter accepts.
   *
   * @param file the directory
   * @param filter selects the entries
   * @return the accepted entries, or null if {@code file} is not a directory or cannot be read
   */
  File[] listFiles(File file, FileFilter filter);

  /**
   * Copies a file, replacing the destination. On failure the cause is available from {@link
   * #lastCopyError()} on the same thread.
   *
   * @param src the file to copy
   * @param dest the destination file
   * @return true if the copy succeeded
   */
  boolean copy(File src, File dest);

  /**
   * Returns the exception that made the last {@link #copy(File, File)} on the calling thread fail,
   * so callers can tell, for example, a full disk from other failures; null when the last copy
   * succeeded or the implementation does not record it (the default).
   */
  default Throwable lastCopyError() {
    return null;
  }

  /**
   * Writes bytes to a file, creating it and its parent directories, replacing any previous content.
   *
   * @param file the file to write
   * @param data the content
   * @return true on success, false if writing failed
   */
  boolean write(File file, byte[] data);

  /**
   * Visits a directory tree, calling {@link FileFilter#file(File)} for each entry the filter
   * accepts; see {@link DefaultFileSystem#walkFiles(FileSystem, File, FileFilter)}.
   *
   * @param file the root directory
   * @param filter selects the entries and receives the visited ones
   */
  void walk(File file, FileFilter filter);
}
