/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.frostwire.jlibtorrent.swig.address;
import com.frostwire.jlibtorrent.swig.error_code;
import com.limegroup.gnutella.gui.options.panes.ipfilter.IPRange;
import com.limegroup.gnutella.gui.options.panes.ipfilter.SavedIPFilter;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.limewire.util.CommonUtils;

/** After a crash, the saved ranges were not blocked until the IP Filter page was opened. */
@Timeout(120)
class SavedIPFilterEngineTest {
  private static final IPRange SAVED = new IPRange("saved", "10.0.0.1", "10.0.0.9");

  @TempDir Path home;
  private String originalHome;
  private File file;
  private LocalEngine local;

  @BeforeEach
  void useATemporarySettingsFolder() throws Exception {
    originalHome = System.getProperty("user.home");
    System.setProperty("user.home", home.toString());
    File settings = CommonUtils.getUserSettingsDir();
    assumeTrue(settings.toPath().startsWith(home), "the settings folder is fixed: " + settings);
    Files.createDirectories(settings.toPath());
    file = new File(settings, "ip_filter.db");
    local = LocalEngine.create(home.resolve("engine"));
  }

  @AfterEach
  void restoreTheHomeFolder() {
    if (local != null) {
      local.close();
    }
    System.setProperty("user.home", originalHome);
  }

  @Test
  void savedRangesAreBlockedAsSoonAsTheEngineStarts() throws Exception {
    SavedIPFilter.add(List.of(SAVED));

    SavedIPFilter.startEngine(local.engine);

    assertTrue(blocks(local.engine, "10.0.0.5"));
    assertFalse(blocks(local.engine, "10.0.0.10"));
  }

  /** What the Options page changes is the filter of the application's engine. */
  @Test
  void aChangeReachesTheEngineOnlyWhenItIsSaved() throws Exception {
    BTEngine engine = BTEngine.getInstance();
    SavedIPFilter.startEngine(engine);
    try {
      SavedIPFilter.add(List.of(SAVED));
      assertTrue(blocks(engine, "10.0.0.5"));

      SavedIPFilter.remove(SAVED);
      assertFalse(blocks(engine, "10.0.0.5"));

      Files.delete(file.toPath());
      Files.createDirectories(file.toPath().resolve("not a file"));
      assertThrows(IOException.class, () -> SavedIPFilter.add(List.of(SAVED)));
      assertFalse(blocks(engine, "10.0.0.5"));
    } finally {
      engine.stop();
    }
  }

  @Test
  void theEngineStartsWhenTheRangesCanNotBeRead() throws Exception {
    Files.createDirectories(file.toPath().resolve("not a file"));

    SavedIPFilter.startEngine(local.engine);

    assertTrue(local.engine.isRunning());
  }

  private static boolean blocks(BTEngine engine, String ip) {
    var filter = engine.swig().get_ip_filter();
    return filter.access(address.from_string(ip, new error_code())) != 0;
  }
}
