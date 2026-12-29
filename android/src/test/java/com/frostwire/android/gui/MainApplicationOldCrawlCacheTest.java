/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import androidx.test.core.app.ApplicationProvider;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The start-up clean-up deletes the old search cache, and not the pictures beside it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class MainApplicationOldCrawlCacheTest {
  private final Context context = ApplicationProvider.getApplicationContext();

  @Test
  public void theOldSearchCacheGoesAndTheImagesStay() throws Exception {
    File cache = new File(context.getExternalFilesDir(null), "cache");
    File search = new File(cache, "search");
    File images = new File(cache, "image-cache");
    assertTrue(search.mkdirs());
    assertTrue(images.mkdirs());
    Files.write(new File(search, "journal").toPath(), new byte[] {1});
    File image = new File(images, "journal");
    Files.write(image.toPath(), new byte[] {1});

    MainApplication.deleteOldCrawlCache(context);

    assertFalse(search.exists());
    assertTrue(image.exists());
    MainApplication.deleteOldCrawlCache(context); // nothing left to do
  }

  /** On the background thread of its own, not on the main thread. */
  @Test
  public void theStartRunsTheCleanUpInTheBackground() throws Exception {
    String source =
        new String(
                Files.readAllBytes(
                    Paths.get("src/main/java/com/frostwire/android/gui/MainApplication.java")),
                StandardCharsets.UTF_8)
            .replaceAll("\\s+", "");
    assertTrue(
        source.contains(
            "postToHandler(SystemUtils.HandlerThreadName.SEARCH_PERFORMER,()->deleteOldCrawlCache(this));"));
  }

  @Test
  public void aPhoneWithoutItsStorageStartsAnyway() {
    MainApplication.deleteOldCrawlCache(
        new ContextWrapper(context) {
          @Override
          public File getExternalFilesDir(String type) {
            return null;
          }
        });
  }
}
