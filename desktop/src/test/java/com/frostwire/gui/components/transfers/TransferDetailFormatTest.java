/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.limegroup.gnutella.gui.I18n;
import org.junit.jupiter.api.Test;

/**
 * The General card showed "Share ratio NaN" for a torrent that downloaded nothing, "Download limit:
 * ? KB" with no limit set, and speeds without "/s" ("Download speed: 0.0 KB").
 */
class TransferDetailFormatTest {

  @Test
  void shareRatioWithNothingDownloadedIsNotNaN() {
    assertEquals("—", TransferDetailFormat.shareRatio(0, 0));
    assertEquals("∞", TransferDetailFormat.shareRatio(1234, 0));
    assertEquals("—", TransferDetailFormat.shareRatio(-1, -1));
  }

  @Test
  void shareRatioHasThreeDecimals() {
    String ratio = TransferDetailFormat.shareRatio(1, 3);
    assertEquals(5, ratio.length(), ratio);
    assertTrue(ratio.startsWith("0") && ratio.endsWith("333"), ratio);
    assertEquals(
        TransferDetailFormat.shareRatio(2, 1), TransferDetailFormat.shareRatio(4_000, 2_000));
    assertFalse(TransferDetailFormat.shareRatio(5, 0).contains("Infinity"));
  }

  @Test
  void noLimitReadsUnlimited() {
    assertEquals(I18n.tr("Unlimited"), TransferDetailFormat.limit(0));
    assertEquals(I18n.tr("Unlimited"), TransferDetailFormat.limit(-1));
  }

  @Test
  void aLimitIsASpeed() {
    String limit = TransferDetailFormat.limit(100 * 1024);
    assertTrue(limit.startsWith("100"), limit);
    assertTrue(limit.endsWith("/s"), limit);
    assertFalse(limit.contains("?"), limit);
  }

  @Test
  void speedsEndInPerSecond() {
    assertTrue(TransferDetailFormat.speed(0).endsWith("/s"), TransferDetailFormat.speed(0));
    String speed = TransferDetailFormat.speed(1536);
    assertTrue(speed.startsWith("1") && speed.endsWith("KB/s"), speed);
    assertTrue(TransferDetailFormat.speed(-5).startsWith("0"), TransferDetailFormat.speed(-5));
  }
}
