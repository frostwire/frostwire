/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Every probe result has a sentence that tells the user what to do. */
class I2pRouterProbeTest {
  @Test
  void everyOutcomeHasAMessageThatSaysWhatToDo() {
    for (I2pSamProbe.Outcome o : I2pSamProbe.Outcome.values()) {
      String text = I2pRouterProbe.describe(new I2pSamProbe.Result(o, "3.3"), "h", 7656);
      assertFalse(text.isBlank(), o.name());
    }
    assertTrue(
        I2pRouterProbe.describe(
                new I2pSamProbe.Result(I2pSamProbe.Outcome.SAM_OFF_CONSOLE_UP, ""),
                "127.0.0.1",
                7656)
            .contains("SAM"));
  }
}
