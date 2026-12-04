/*
 *     Created by Angel Leon (@gubatron)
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

package com.frostwire.android;

import android.app.Application;
import android.os.Build;
import androidx.annotation.RequiresApi;
import com.frostwire.android.gui.Librarian;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.platform.DefaultFileSystem;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * File system used on Android 10 (API 29) only, where scoped storage forbids plain File access to
 * the public Downloads folder. Behaves like {@link DefaultFileSystem} except that {@link
 * #copy(File, File)} publishes the copy through the MediaStore.
 */
public class Android10QFileSystem extends DefaultFileSystem {
  private final Application app;

  /**
   * Creates the file system for the given application.
   *
   * @param app the application, kept for the lifetime of this object
   */
  public Android10QFileSystem(Application app) {
    this.app = app;
  }

  /**
   * Copies {@code src} into the public Downloads collection through {@code
   * Librarian.mediaStoreSaveToDownloads}, since direct File writes there are not allowed on Android
   * 10. On failure the cause is stored in the thread-local {@link #lastCopyError()} (a new {@link
   * IOException} when MediaStore reported none) and the method returns false instead of throwing.
   *
   * @param src the file to copy, must be readable
   * @param dest the destination, its path relative to the Downloads folder decides where the
   *     MediaStore entry goes
   * @return true if the file was saved, false on any failure
   */
  @RequiresApi(api = Build.VERSION_CODES.Q)
  public boolean copy(File src, File dest) {
    lastCopyError.remove();
    AtomicReference<Throwable> copyError = new AtomicReference<>();
    try {
      boolean saved =
          Librarian.mediaStoreSaveToDownloads(src, dest, SystemUtils.hasAndroid10(), copyError);
      if (!saved) {
        Throwable error = copyError.get();
        lastCopyError.set(
            error != null ? error : new IOException("MediaStore save failed for " + dest));
      }
      return saved;
    } catch (Throwable e) {
      lastCopyError.set(e);
      return false;
    }
  }
}
