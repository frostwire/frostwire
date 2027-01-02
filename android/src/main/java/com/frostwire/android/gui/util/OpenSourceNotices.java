/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.util;

import android.content.res.AssetManager;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** The bundled component notices followed by the generated Rust licenses. */
public final class OpenSourceNotices {
  /** Path of the component notices in the app's assets. */
  public static final String ASSET = "licenses/NOTICES.txt";

  private OpenSourceNotices() {}

  /**
   * Reads both notices files. Blocking disk read: call it off the main thread.
   *
   * @param assets the app's asset manager
   * @return the combined notices
   * @throws IOException if either asset is missing or unreadable
   */
  public static String load(AssetManager assets) throws IOException {
    return read(assets, ASSET) + "\n" + read(assets, "licenses/RUST.txt");
  }

  private static String read(AssetManager assets, String name) throws IOException {
    try (InputStream in = assets.open(name)) {
      ByteArrayOutputStream out = new ByteArrayOutputStream(128 * 1024);
      byte[] buffer = new byte[8192];
      int n;
      while ((n = in.read(buffer)) != -1) {
        out.write(buffer, 0, n);
      }
      return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
  }
}
