/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.limegroup.gnutella.settings.ApplicationSettings;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The start-up clean-up knows where the desktop app kept its search cache. */
class InitializerOldCrawlCacheTest {
  @Test
  void theOldSearchDatabasesGoAndTheOthersStay(@TempDir Path settings) throws Exception {
    File before = ApplicationSettings.APP_DATABASES_PATH.getValue();
    Path databases = settings.resolve("dbs");
    ApplicationSettings.APP_DATABASES_PATH.setValue(databases.toFile());
    try {
      Path first = database(databases.resolve("crawldb.1"));
      Path second = database(databases.resolve("crawldb.2"));
      Path oldest = database(settings.resolve("crawldb"));
      Path other = database(databases.resolve("library.2"));

      Initializer.deleteOldCrawlCache(settings.toFile());

      assertFalse(Files.exists(first));
      assertFalse(Files.exists(second));
      assertFalse(Files.exists(oldest));
      assertEquals("data", Files.readString(other.resolve("db")));
    } finally {
      ApplicationSettings.APP_DATABASES_PATH.setValue(before);
    }
  }

  /** Every start runs it, also for someone who never searches, and off the EDT. */
  @Test
  void theStartRunsTheCleanUpInTheBackground() throws Exception {
    String source =
        Files.readString(Path.of("src/main/java/com/limegroup/gnutella/gui/Initializer.java"))
            .replaceAll("\\s+", "");
    int tasks = source.indexOf("privatevoidloadLateTasksForUI(){");
    int call =
        source.indexOf(
            "DesktopParallelExecutor.execute(()->deleteOldCrawlCache(CommonUtils.getUserSettingsDir()));");
    assertTrue(tasks >= 0 && call > tasks && call < source.indexOf("privatevoidstartCore("));
  }

  private static Path database(Path folder) throws Exception {
    Files.createDirectories(folder);
    Files.writeString(folder.resolve("db"), "data");
    return folder;
  }
}
