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

/**
 * The notices of the third-party software shipped in the app (I2P, libtorrent, jlibtorrent and the
 * libraries), bundled as the asset {@value #ASSET}: the list with each component's license, then
 * the full license texts, in English.
 */
public final class OpenSourceNotices {

  /** Path of the notices file in the app's assets. */
  public static final String ASSET = "licenses/NOTICES.txt";

  private OpenSourceNotices() {}

  /**
   * Reads the notices file. Blocking disk read: call it off the main thread.
   *
   * @param assets the app's asset manager
   * @return the whole file as text
   * @throws IOException if the asset is missing or unreadable
   */
  public static String load(AssetManager assets) throws IOException {
    try (InputStream in = assets.open(ASSET)) {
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
