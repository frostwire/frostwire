/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.commons.io;

import java.io.*;
import java.nio.channels.FileChannel;

/** What FrostWire uses of the FileUtils of Apache Commons IO 2.4: whole files and folders. */
public class FileUtils {
  /** The number of bytes in a kilobyte. */
  public static final long ONE_KB = 1024;

  /** The number of bytes in a megabyte. */
  public static final long ONE_MB = ONE_KB * ONE_KB;

  /** The file copy buffer size (30 MB) */
  private static final long FILE_COPY_BUFFER_SIZE = ONE_MB * 30;

  /** Instances should NOT be constructed in standard programming. */
  public FileUtils() {
    super();
  }

  // -----------------------------------------------------------------------

  /**
   * Opens a {@link FileInputStream} for the specified file, providing better error messages than
   * simply calling <code>new FileInputStream(file)</code>.
   *
   * <p>At the end of the method either the stream will be successfully opened, or an exception will
   * have been thrown.
   *
   * <p>An exception is thrown if the file does not exist. An exception is thrown if the file object
   * exists but is a directory. An exception is thrown if the file exists but cannot be read.
   *
   * @param file the file to open for input, must not be {@code null}
   * @return a new {@link FileInputStream} for the specified file
   * @throws FileNotFoundException if the file does not exist
   * @throws IOException if the file object is a directory
   * @throws IOException if the file cannot be read
   * @since 1.3
   */
  public static FileInputStream openInputStream(File file) throws IOException {
    if (file.exists()) {
      if (file.isDirectory()) {
        throw new IOException("File '" + file + "' exists but is a directory");
      }
      if (!file.canRead()) {
        throw new IOException("File '" + file + "' cannot be read");
      }
    } else {
      throw new FileNotFoundException("File '" + file + "' does not exist");
    }
    return new FileInputStream(file);
  }

  /**
   * Opens a {@link FileOutputStream} for the specified file, checking and creating the parent
   * directory if it does not exist.
   *
   * <p>At the end of the method either the stream will be successfully opened, or an exception will
   * have been thrown.
   *
   * <p>The parent directory will be created if it does not exist. The file will be created if it
   * does not exist. An exception is thrown if the file object exists but is a directory. An
   * exception is thrown if the file exists but cannot be written to. An exception is thrown if the
   * parent directory cannot be created.
   *
   * @param file the file to open for output, must not be {@code null}
   * @param append if {@code true}, then bytes will be added to the end of the file rather than
   *     overwriting
   * @return a new {@link FileOutputStream} for the specified file
   * @throws IOException if the file object is a directory
   * @throws IOException if the file cannot be written to
   * @throws IOException if a parent directory needs creating but that fails
   * @since 2.1
   */
  public static FileOutputStream openOutputStream(File file, boolean append) throws IOException {
    if (file.exists()) {
      if (file.isDirectory()) {
        throw new IOException("File '" + file + "' exists but is a directory");
      }
      if (!file.canWrite()) {
        throw new IOException("File '" + file + "' cannot be written to");
      }
    } else {
      File parent = file.getParentFile();
      if (parent != null) {
        if (!parent.mkdirs() && !parent.isDirectory()) {
          throw new IOException("Directory '" + parent + "' could not be created");
        }
      }
    }
    return new FileOutputStream(file, append);
  }

  /**
   * Copies a file to a new location preserving the file date.
   *
   * <p>This method copies the contents of the specified source file to the specified destination
   * file. The directory holding the destination file is created if it does not exist. If the
   * destination file exists, then this method will overwrite it.
   *
   * <p><strong>Note:</strong> This method tries to preserve the file's last modified date/times
   * using {@link File#setLastModified(long)}, however it is not guaranteed that the operation will
   * succeed. If the modification operation fails, no indication is provided.
   *
   * @param srcFile an existing file to copy, must not be {@code null}
   * @param destFile the new file, must not be {@code null}
   * @throws NullPointerException if source or destination is {@code null}
   * @throws IOException if source or destination is invalid
   * @throws IOException if an IO error occurs during copying
   */
  public static void copyFile(File srcFile, File destFile) throws IOException {
    copyFile(srcFile, destFile, true);
  }

  /**
   * Copies a file to a new location.
   *
   * <p>This method copies the contents of the specified source file to the specified destination
   * file. The directory holding the destination file is created if it does not exist. If the
   * destination file exists, then this method will overwrite it.
   *
   * <p><strong>Note:</strong> Setting <code>preserveFileDate</code> to {@code true} tries to
   * preserve the file's last modified date/times using {@link File#setLastModified(long)}, however
   * it is not guaranteed that the operation will succeed. If the modification operation fails, no
   * indication is provided.
   *
   * @param srcFile an existing file to copy, must not be {@code null}
   * @param destFile the new file, must not be {@code null}
   * @param preserveFileDate true if the file date of the copy should be the same as the original
   * @throws NullPointerException if source or destination is {@code null}
   * @throws IOException if source or destination is invalid
   * @throws IOException if an IO error occurs during copying
   */
  public static void copyFile(File srcFile, File destFile, boolean preserveFileDate)
      throws IOException {
    if (srcFile == null) {
      throw new NullPointerException("Source must not be null");
    }
    if (destFile == null) {
      throw new NullPointerException("Destination must not be null");
    }
    if (!srcFile.exists()) {
      throw new FileNotFoundException("Source '" + srcFile + "' does not exist");
    }
    if (srcFile.isDirectory()) {
      throw new IOException("Source '" + srcFile + "' exists but is a directory");
    }
    if (srcFile.getCanonicalPath().equals(destFile.getCanonicalPath())) {
      throw new IOException(
          "Source '" + srcFile + "' and destination '" + destFile + "' are the same");
    }
    File parentFile = destFile.getParentFile();
    if (parentFile != null) {
      if (!parentFile.mkdirs() && !parentFile.isDirectory()) {
        throw new IOException("Destination '" + parentFile + "' directory cannot be created");
      }
    }
    if (destFile.exists() && !destFile.canWrite()) {
      throw new IOException("Destination '" + destFile + "' exists but is read-only");
    }
    doCopyFile(srcFile, destFile, preserveFileDate);
  }

  /**
   * Internal copy file method.
   *
   * @param srcFile the validated source file, must not be {@code null}
   * @param destFile the validated destination file, must not be {@code null}
   * @param preserveFileDate whether to preserve the file date
   * @throws IOException if an error occurs
   */
  private static void doCopyFile(File srcFile, File destFile, boolean preserveFileDate)
      throws IOException {
    if (destFile.exists() && destFile.isDirectory()) {
      throw new IOException("Destination '" + destFile + "' exists but is a directory");
    }
    FileInputStream fis = null;
    FileOutputStream fos = null;
    FileChannel input = null;
    FileChannel output = null;
    try {
      fis = new FileInputStream(srcFile);
      fos = new FileOutputStream(destFile);
      input = fis.getChannel();
      output = fos.getChannel();
      transfer(input, output, input.size());
    } finally {
      IOUtils.closeQuietly(output);
      IOUtils.closeQuietly(fos);
      IOUtils.closeQuietly(input);
      IOUtils.closeQuietly(fis);
    }
    if (srcFile.length() != destFile.length()) {
      throw new IOException(
          "Failed to copy full contents from '" + srcFile + "' to '" + destFile + "'");
    }
    if (preserveFileDate) {
      destFile.setLastModified(srcFile.lastModified());
    }
  }

  /** Copies {@code size} bytes, or fails if the input has fewer. */
  static void transfer(FileChannel input, FileChannel output, long size) throws IOException {
    long pos = 0;
    while (pos < size) {
      long count = output.transferFrom(input, pos, Math.min(size - pos, FILE_COPY_BUFFER_SIZE));
      if (count == 0) {
        throw new IOException("The file got shorter while it was copied: " + pos + " of " + size);
      }
      pos += count;
    }
  }

  // -----------------------------------------------------------------------

  /**
   * Deletes a directory recursively.
   *
   * @param directory directory to delete
   * @throws IOException in case deletion is unsuccessful
   */
  public static void deleteDirectory(File directory) throws IOException {
    if (!directory.exists()) {
      return;
    }
    if (!isSymlink(directory)) {
      cleanDirectory(directory);
    }
    if (!directory.delete()) {
      String message = "Unable to delete directory " + directory + ".";
      throw new IOException(message);
    }
  }

  /**
   * Cleans a directory without deleting it.
   *
   * @param directory directory to clean
   * @throws IOException in case cleaning is unsuccessful
   */
  public static void cleanDirectory(File directory) throws IOException {
    if (!directory.exists()) {
      String message = directory + " does not exist";
      throw new IllegalArgumentException(message);
    }
    if (!directory.isDirectory()) {
      String message = directory + " is not a directory";
      throw new IllegalArgumentException(message);
    }
    File[] files = directory.listFiles();
    if (files == null) { // null if security restricted
      throw new IOException("Failed to list contents of " + directory);
    }
    IOException exception = null;
    for (File file : files) {
      try {
        forceDelete(file);
      } catch (IOException ioe) {
        exception = ioe;
      }
    }
    if (null != exception) {
      throw exception;
    }
  }

  /**
   * Reads the contents of a file into a byte array. The file is always closed.
   *
   * @param file the file to read, must not be {@code null}
   * @return the file contents, never {@code null}
   * @throws IOException in case of an I/O error
   * @since 1.1
   */
  public static byte[] readFileToByteArray(File file) throws IOException {
    InputStream in = null;
    try {
      in = openInputStream(file);
      return IOUtils.toByteArray(in, file.length());
    } finally {
      IOUtils.closeQuietly(in);
    }
  }

  /**
   * Writes a byte array to a file creating the file if it does not exist.
   *
   * <p>NOTE: As from v1.3, the parent directories of the file will be created if they do not exist.
   *
   * @param file the file to write to
   * @param data the content to write to the file
   * @throws IOException in case of an I/O error
   * @since 1.1
   */
  public static void writeByteArrayToFile(File file, byte[] data) throws IOException {
    writeByteArrayToFile(file, data, false);
  }

  /**
   * Writes a byte array to a file creating the file if it does not exist.
   *
   * @param file the file to write to
   * @param data the content to write to the file
   * @param append if {@code true}, then bytes will be added to the end of the file rather than
   *     overwriting
   * @throws IOException in case of an I/O error
   * @since IO 2.1
   */
  public static void writeByteArrayToFile(File file, byte[] data, boolean append)
      throws IOException {
    OutputStream out = null;
    try {
      out = openOutputStream(file, append);
      out.write(data);
      out.close(); // don't swallow close Exception if copy completes normally
    } finally {
      IOUtils.closeQuietly(out);
    }
  }

  // -----------------------------------------------------------------------

  /**
   * Deletes a file. If file is a directory, delete it and all sub-directories.
   *
   * <p>The difference between File.delete() and this method are:
   *
   * <ul>
   *   <li>A directory to be deleted does not have to be empty.
   *   <li>You get exceptions when a file or directory cannot be deleted. (java.io.File methods
   *       returns a boolean)
   * </ul>
   *
   * @param file file or directory to delete, must not be {@code null}
   * @throws NullPointerException if the directory is {@code null}
   * @throws FileNotFoundException if the file was not found
   * @throws IOException in case deletion is unsuccessful
   */
  public static void forceDelete(File file) throws IOException {
    if (file.isDirectory()) {
      deleteDirectory(file);
    } else {
      boolean filePresent = file.exists();
      if (!file.delete()) {
        if (!filePresent) {
          throw new FileNotFoundException("File does not exist: " + file);
        }
        String message = "Unable to delete file: " + file;
        throw new IOException(message);
      }
    }
  }

  /**
   * Determines whether the specified file is a Symbolic Link rather than an actual file.
   *
   * <p>Will not return true if there is a Symbolic Link anywhere in the path, only if the specific
   * file is.
   *
   * <p><b>Note:</b> the current implementation always returns {@code false} if the system is
   * detected as Windows using {@link FilenameUtils#isSystemWindows()}
   *
   * @param file the file to check
   * @return true if the file is a Symbolic Link
   * @throws IOException if an IO error occurs while checking the file
   * @since 2.0
   */
  public static boolean isSymlink(File file) throws IOException {
    if (file == null) {
      throw new NullPointerException("File must not be null");
    }
    if (FilenameUtils.isSystemWindows()) {
      return false;
    }
    File fileInCanonicalDir = null;
    if (file.getParent() == null) {
      fileInCanonicalDir = file;
    } else {
      File canonicalDir = file.getParentFile().getCanonicalFile();
      fileInCanonicalDir = new File(canonicalDir, file.getName());
    }
    return !fileInCanonicalDir.getCanonicalFile().equals(fileInCanonicalDir.getAbsoluteFile());
  }
}
