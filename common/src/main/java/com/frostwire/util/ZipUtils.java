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

package com.frostwire.util;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import org.apache.commons.io.FileUtils;

/**
 * Unzips archives to a folder, refusing entries that would be written outside the destination
 * (zip-slip).
 *
 * @author gubatron
 * @author aldenml
 */
public final class ZipUtils {
  private static final Logger LOG = Logger.getLogger(ZipUtils.class);

  /**
   * Unzips an archive into a folder, first deleting the folder if it exists.
   *
   * @param zipFile the archive to read
   * @param outputDir the destination folder, which is replaced
   * @return {@code true} on success, {@code false} if the archive could not be read or written, or
   *     an entry points outside {@code outputDir}
   */
  public static boolean unzip(File zipFile, File outputDir) {
    return unzip(zipFile, outputDir, null);
  }

  /**
   * Unzips an archive into a folder, first deleting the folder if it exists, and reports progress.
   * Runs on the calling thread and blocks until done.
   *
   * @param zipFile the archive to read
   * @param outputDir the destination folder, which is replaced
   * @param listener receives progress and may cancel, or {@code null}
   * @return {@code true} on success, {@code false} if it failed, was canceled or an entry points
   *     outside {@code outputDir}
   */
  public static boolean unzip(File zipFile, File outputDir, ZipListener listener) {
    boolean result = false;
    try {
      FileUtils.deleteDirectory(outputDir);
      try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
        unzipEntries(outputDir, zis, getItemCount(zipFile), System.currentTimeMillis(), listener);
      }
      result = true;
    } catch (IOException e) {
      LOG.error("Unable to uncompress " + zipFile + " to " + outputDir, e);
      result = false;
    }
    return result;
  }

  private static void unzipEntries(
      File folder, ZipInputStream zis, int itemCount, long time, ZipListener listener)
      throws IOException {
    ZipEntry ze = null;
    int item = 0;
    byte[] buffer = new byte[32768]; // 32 KiB buffer shared across all entries
    while ((ze = zis.getNextEntry()) != null) {
      item++;
      String fileName = ze.getName();
      File newFile = new File(folder, fileName);
      // zip-slip: an entry such as "../x" must not be written outside the output directory.
      String folderPath = folder.getCanonicalPath();
      String newFilePath = newFile.getCanonicalPath();
      if (!newFilePath.equals(folderPath) && !newFilePath.startsWith(folderPath + File.separator)) {
        throw new IOException("Zip entry outside the output directory: " + fileName);
      }
      File canonicalFile = new File(newFilePath);
      LOG.debug("unzip: " + newFile.getAbsoluteFile());
      if (ze.isDirectory()) {
        if (!canonicalFile.isDirectory() && !canonicalFile.mkdirs()) {
          break;
        }
        continue;
      }
      // zips are not required to carry directory entries for the folders of their files.
      File parent = canonicalFile.getParentFile();
      if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
        throw new IOException("Could not create directory: " + parent);
      }
      if (listener != null) {
        int progress =
            (item == itemCount) ? 100 : (int) (((double) (item * 100)) / (double) (itemCount));
        listener.onUnzipping(fileName, progress);
      }
      try (FileOutputStream fos = new FileOutputStream(canonicalFile);
          BufferedOutputStream bos = new BufferedOutputStream(fos, 32768)) { // 32 KiB buffer
        int n;
        while ((n = zis.read(buffer)) > 0) {
          bos.write(buffer, 0, n);
          if (listener != null && listener.isCanceled()) { // not the best way
            throw new IOException("Uncompress operation cancelled");
          }
        }
      } finally {
        zis.closeEntry();
      }
      canonicalFile.setLastModified(time);
    }
  }

  private static int getItemCount(File file) throws IOException {
    ZipFile zip = null;
    int count = 0;
    try {
      zip = new ZipFile(file);
      count = zip.size();
    } finally {
      try {
        zip.close();
      } catch (Throwable e) {
        // ignore
      }
    }
    return count;
  }

  /** Receives progress of {@link ZipUtils#unzip(File, File, ZipListener)} and can cancel it. */
  public interface ZipListener {
    /**
     * Called before each file entry is extracted.
     *
     * @param fileName the entry's path inside the archive
     * @param progress percentage of entries reached so far, 0 to 100
     */
    void onUnzipping(String fileName, int progress);

    /**
     * Polled while data is written; returning {@code true} aborts the unzip, which then reports
     * failure.
     */
    boolean isCanceled();
  }
}
