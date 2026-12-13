/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class SpeedHistoryRegistryTest {

  @Test
  void observeCreatesOneHistoryPerKey() {
    SpeedHistoryRegistry<String> r = new SpeedHistoryRegistry<>();
    TransferSpeedHistory a = r.observe("a", 1_000, 0, 0, -1, -1, null);
    assertSame(a, r.observe("a", 2_000, 10, 0, -1, -1, null));
    assertNotNull(r.observe("b", 1_000, 0, 0, -1, -1, null));
    assertEquals(2, r.size());
    assertSame(a, r.get("a"));
    assertNull(r.get(null));
    assertNull(r.get("zzz"));
  }

  @Test
  void removedTransfersAreForgotten() {
    SpeedHistoryRegistry<String> r = new SpeedHistoryRegistry<>(10, 2);
    r.observe("a", 1, 0, 0, -1, -1, null);
    r.observe("b", 1, 0, 0, -1, -1, null);
    r.observe("c", 1, 0, 0, -1, -1, null);
    assertNotNull(r.remove("a"));
    assertNull(r.remove("a"));
    assertNull(r.remove(null));
    assertEquals(1, r.retainAll(Arrays.asList("c", "x")));
    assertEquals(1, r.size());
    assertNotNull(r.get("c"));
    r.clear();
    assertEquals(0, r.size());
  }

  @Test
  void sizesMustBePositive() {
    assertThrows(IllegalArgumentException.class, () -> new SpeedHistoryRegistry<String>(0, 1));
    assertThrows(IllegalArgumentException.class, () -> new SpeedHistoryRegistry<String>(1, 0));
  }
}
