/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.telluride;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TellurideBuildTest {

  @Test
  void parseBannerReadsBuildNumber() {
    assertEquals(47, TellurideBuild.parseBanner("Telluride Cloud Video Downloader. Build 47"));
    assertNull(TellurideBuild.parseBanner(null));
    assertNull(TellurideBuild.parseBanner("no build here"));
  }

  @Test
  void parsePythonSourceReadsBuildAssignment() {
    assertEquals(47, TellurideBuild.parsePythonSource("BUILD = 47\n"));
    assertEquals(
        47,
        TellurideBuild.parsePythonSource(
            "from yt_dlp.utils import YoutubeDLError\n\nBUILD = 47\n"));
    assertNull(TellurideBuild.parsePythonSource("BUILD_NUMBER = 47\n"));
  }

  @Test
  void bannerOfTheExecutableWinsOverAStalePythonSource(@TempDir File tmp) throws IOException {
    Assumptions.assumeFalse(System.getProperty("os.name").startsWith("Windows"));
    File exe = new File(tmp, "telluride_test");
    Files.write(
        exe.toPath(),
        "#!/bin/sh\necho 'Telluride Cloud Video Downloader. Build 49'\n"
            .getBytes(StandardCharsets.UTF_8));
    assertTrue(exe.setExecutable(true));
    Files.write(
        new File(tmp, "telluride.py").toPath(), "BUILD = 48\n".getBytes(StandardCharsets.UTF_8));
    assertEquals(49, TellurideBuild.detectUncached(exe));
  }

  @Test
  void pythonSourceIsTheFallbackWhenTheExecutableCannotRun(@TempDir File tmp) throws IOException {
    File exe = new File(tmp, "telluride_missing");
    Files.write(
        new File(tmp, "telluride.py").toPath(), "BUILD = 48\n".getBytes(StandardCharsets.UTF_8));
    assertEquals(48, TellurideBuild.detectUncached(exe));
  }
}
