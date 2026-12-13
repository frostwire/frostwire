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

import com.frostwire.transfers.TransferState;
import org.junit.jupiter.api.Test;

class TransferStatusCategoryTest {

  @Test
  void everyStateHasACategory() {
    for (TransferState s : TransferState.values()) {
      assertNotNull(TransferStatusCategory.of(s), s.name());
    }
    assertEquals(TransferStatusCategory.PENDING, TransferStatusCategory.of(null));
  }

  @Test
  void statesMapToTheirBadgeColorGroup() {
    assertEquals(TransferStatusCategory.SEEDING, TransferStatusCategory.of(TransferState.SEEDING));
    assertEquals(TransferStatusCategory.SEEDING, TransferStatusCategory.of(TransferState.FINISHED));
    assertEquals(TransferStatusCategory.SEEDING, TransferStatusCategory.of(TransferState.COMPLETE));
    assertEquals(
        TransferStatusCategory.DOWNLOADING, TransferStatusCategory.of(TransferState.DOWNLOADING));
    assertEquals(
        TransferStatusCategory.DOWNLOADING,
        TransferStatusCategory.of(TransferState.DOWNLOADING_METADATA));
    assertEquals(TransferStatusCategory.PAUSED, TransferStatusCategory.of(TransferState.PAUSED));
    assertEquals(TransferStatusCategory.PAUSED, TransferStatusCategory.of(TransferState.STOPPED));
    assertEquals(TransferStatusCategory.PENDING, TransferStatusCategory.of(TransferState.CHECKING));
    assertEquals(TransferStatusCategory.PENDING, TransferStatusCategory.of(TransferState.WAITING));
    assertEquals(
        TransferStatusCategory.WAITING_FOR_I2P,
        TransferStatusCategory.of(TransferState.WAITING_FOR_I2P));
  }

  @Test
  void everyErrorStateIsAnError() {
    for (TransferState s : TransferState.values()) {
      boolean errored = TransferState.isErrored(s);
      boolean category = TransferStatusCategory.of(s) == TransferStatusCategory.ERROR;
      assertEquals(errored, category, s.name());
    }
  }

  @Test
  void eventsComeFromCategoryChangesOnly() {
    assertNull(SpeedEvent.between(null, TransferState.PAUSED));
    assertNull(SpeedEvent.between(TransferState.PAUSED, null));
    assertNull(SpeedEvent.between(TransferState.DOWNLOADING, TransferState.FINISHING));
    assertNull(SpeedEvent.between(TransferState.CHECKING, TransferState.SEEDING));
    assertNull(SpeedEvent.between(TransferState.DOWNLOADING, TransferState.CHECKING));
    assertEquals(
        SpeedEvent.PAUSED, SpeedEvent.between(TransferState.SEEDING, TransferState.PAUSED));
    assertEquals(
        SpeedEvent.RESUMED, SpeedEvent.between(TransferState.PAUSED, TransferState.CHECKING));
    assertEquals(
        SpeedEvent.RESUMED, SpeedEvent.between(TransferState.ERROR, TransferState.DOWNLOADING));
    assertEquals(
        SpeedEvent.RESUMED, SpeedEvent.between(TransferState.PAUSED, TransferState.SEEDING));
    assertEquals(
        SpeedEvent.FINISHED, SpeedEvent.between(TransferState.DOWNLOADING, TransferState.SEEDING));
    assertEquals(
        SpeedEvent.WAITING_FOR_I2P,
        SpeedEvent.between(TransferState.SEEDING, TransferState.WAITING_FOR_I2P));
    assertEquals(
        SpeedEvent.ERROR,
        SpeedEvent.between(TransferState.DOWNLOADING, TransferState.ERROR_SAVE_DIR));
  }
}
