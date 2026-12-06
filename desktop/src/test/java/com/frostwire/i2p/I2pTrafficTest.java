/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.frostwire.jlibtorrent.SettingsPack;
import java.io.File;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class I2pTrafficTest {
  @Test
  void theBuiltInRouterHandsOverItsSourcesCountersAndNothingWhileItIsNotRunning() {
    long[][] counters = {null};
    BuiltinI2pRouter router =
        new BuiltinI2pRouter(
            new I2pRouterLifecycle.Runner() {
              @Override
              public void start() {}

              @Override
              public void stop() {}
            },
            fill -> fill.accept(new SettingsPack()),
            () -> 17656,
            () -> counters[0]);
    assertNull(router.trafficBytes());
    counters[0] = new long[] {10, 20};
    assertArrayEquals(new long[] {10, 20}, router.trafficBytes());
  }

  @Test
  void anEmbeddedRouterThatWasNeverStartedHasNoCounters(@TempDir File dir) {
    assertNull(new EmbeddedI2pRunner(dir, 0, 0).trafficBytes());
  }
}
