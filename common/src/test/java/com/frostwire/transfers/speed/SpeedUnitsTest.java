/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Locale;
import org.junit.jupiter.api.Test;

class SpeedUnitsTest {
  private final SpeedUnits en = SpeedUnits.english();

  @Test
  void bytesBelowOneKilobyteAreWhole() {
    assertEquals("0 B/s", en.formatRate(0));
    assertEquals("1 B/s", en.formatRate(1));
    assertEquals("512 B/s", en.formatRate(512));
    assertEquals("1,023 B/s", en.formatRate(1023));
  }

  @Test
  void largerUnitsShowOneDecimalBelowAHundred() {
    assertEquals("1.0 KB/s", en.formatRate(1024));
    assertEquals("1.5 KB/s", en.formatRate(1536));
    assertEquals("12.3 MB/s", en.formatRate(12.3 * 1024 * 1024));
    assertEquals("99.9 KB/s", en.formatRate(99.9 * 1024));
    assertEquals("100 KB/s", en.formatRate(99.97 * 1024));
    assertEquals("512 MB/s", en.formatRate(512.0 * 1024 * 1024));
    assertEquals("2.0 GB/s", en.formatRate(2.0 * 1024 * 1024 * 1024));
    assertEquals("3.0 TB", en.formatBytes(3.0 * 1024 * 1024 * 1024 * 1024));
  }

  @Test
  void roundingUpToAThousandTwentyFourMovesToTheNextUnit() {
    assertEquals("1.0 KB/s", en.formatRate(1023.6));
    assertEquals("1.0 MB/s", en.formatRate(1023.7 * 1024));
    assertEquals("1.0 GB", en.formatBytes(1024.0 * 1024 * 1024 - 1));
  }

  @Test
  void terabytesAreTheLargestUnit() {
    double huge = 5000.0 * 1024 * 1024 * 1024 * 1024;
    assertEquals("5,000 TB/s", en.formatRate(huge));
    assertEquals(4, SpeedUnits.unitPower(huge));
  }

  @Test
  void negativeAndNaNShowAsZero() {
    assertEquals("0 B/s", en.formatRate(-1));
    assertEquals("0 B", en.formatBytes(Double.NaN));
    assertEquals(0, SpeedUnits.unitPower(-5));
  }

  @Test
  void unitNamesAndSeparatorsComeFromTheCaller() {
    SpeedUnits fr = new SpeedUnits(new String[] {"o", "Ko", "Mo", "Go", "To"}, "/s", Locale.FRANCE);
    assertEquals("1,5 Ko/s", fr.formatRate(1536));
    assertEquals("Mo/s", fr.rateUnit(2));
    assertEquals("To", fr.unit(9));
    assertEquals("o", fr.unit(-1));
  }

  @Test
  void formatInUnitDropsTrailingZeros() {
    assertEquals("1.5 MB/s", en.formatInUnit(1.5, 1, 2, true));
    assertEquals("2 MB/s", en.formatInUnit(2.0, 1, 2, true));
    assertEquals("200 KB", en.formatInUnit(200, 0, 1, false));
  }

  @Test
  void needsFiveUnitNames() {
    assertThrows(
        IllegalArgumentException.class, () -> new SpeedUnits(new String[] {"B"}, "/s", Locale.US));
    assertThrows(IllegalArgumentException.class, () -> new SpeedUnits(null, "/s", Locale.US));
    assertEquals(
        "1 B",
        new SpeedUnits(new String[] {"B", "KB", "MB", "GB", "TB"}, null, null).formatRate(1));
  }
}
