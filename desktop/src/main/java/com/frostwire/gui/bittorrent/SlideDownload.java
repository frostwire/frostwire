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

package com.frostwire.gui.bittorrent;

import com.frostwire.gui.components.slides.Slide;
import com.frostwire.transfers.ReservedFile;
import com.frostwire.util.Logger;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.IntFunction;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The download of a promo slide's payload. When the downloaded file is a {@code .zip} it is
 * unzipped into the folder that contains it and the archive is then deleted; entries that would
 * escape that folder are rejected. A file that is there already is never replaced: the new one gets
 * a number, unless both are the same.
 */
public class SlideDownload extends HttpDownload {
  private static final Logger LOG = Logger.getLogger(SlideDownload.class);

  /**
   * Starts downloading the file a slide points to, resuming a partial download when possible.
   *
   * @param slide the slide whose download URL, title, target file name, size and MD5 are used
   */
  public SlideDownload(Slide slide) {
    super(slide.httpDownloadURL, slide.title, slide.saveFileAs, slide.size, slide.md5, true, true);
  }

  @Override
  protected void onComplete() {
    File file = getSaveLocation();
    if (file == null || !file.getName().toLowerCase().endsWith(".zip")) {
      return;
    }
    File destDir = file.getParentFile();
    try {
      unzip(file, destDir);
      // A zip that was there before this download is not ours to delete.
      if (madeCompleteFile() && !file.delete()) {
        file.deleteOnExit();
      }
    } catch (IOException | IllegalArgumentException e) { // the latter for a name it can't use
      LOG.error("Error unzipping slide download: " + file.getAbsolutePath(), e);
    }
  }

  private static void unzipEntry(ZipInputStream zis, File outFile) throws IOException {
    IntFunction<File> names =
        n ->
            n == 0
                ? outFile
                : ReservedFile.numbered(
                    outFile.getParentFile(), outFile.getName(), Integer.MAX_VALUE, n);
    ReservedFile reserved = ReservedFile.reserve(names, File::exists);
    Path unpacked = reserved.file().toPath();
    try {
      try {
        Files.copy(zis, unpacked);
      } catch (FileAlreadyExistsException e) {
        throw e; // somebody else's
      } catch (IOException e) {
        Files.deleteIfExists(unpacked); // half a file
        throw e;
      }
      for (int n = 0; !names.apply(n).equals(reserved.file()); n++) {
        File existing = names.apply(n);
        if (existing.isFile() && Files.mismatch(existing.toPath(), unpacked) == -1) {
          Files.delete(unpacked); // the same slide was unpacked before
          return;
        }
      }
    } finally {
      reserved.release();
    }
  }

  private static void unzip(File zipFile, File destDir) throws IOException {
    if (!destDir.exists() && !destDir.mkdirs()) {
      throw new IOException("Could not create directory: " + destDir.getAbsolutePath());
    }
    try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
      ZipEntry entry;
      while ((entry = zis.getNextEntry()) != null) {
        File outFile = new File(destDir, entry.getName());
        String destDirPath = destDir.getCanonicalPath();
        String outFilePath = outFile.getCanonicalPath();
        if (!outFilePath.startsWith(destDirPath + File.separator)) {
          throw new IOException("Zip entry outside target dir: " + entry.getName());
        }
        if (entry.isDirectory()) {
          if (!outFile.exists() && !outFile.mkdirs()) {
            throw new IOException("Could not create directory: " + outFile.getAbsolutePath());
          }
        } else {
          File parent = outFile.getParentFile();
          if (!parent.exists() && !parent.mkdirs()) {
            throw new IOException("Could not create directory: " + parent.getAbsolutePath());
          }
          unzipEntry(zis, outFile);
        }
        zis.closeEntry();
      }
    }
  }
}
