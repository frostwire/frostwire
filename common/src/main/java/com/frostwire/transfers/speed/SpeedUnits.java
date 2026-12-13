/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.Locale;

/**
 * Formats byte counts and speeds for people, with 1024-based units: "512 B", "12.3 KB", "1.5 MB/s",
 * "120 GB/s". Below 100 of a unit one decimal is shown, from 100 on none; a value that would round
 * up to 1024 of a unit is shown in the next unit ("1.0 MB", never "1024 KB"). The unit names and
 * the "per second" suffix are passed in, so each app can use its translations; {@link #english()}
 * has the English ones. Instances are immutable and thread-safe.
 */
public final class SpeedUnits {
  /** Bytes in a kilobyte, as FrostWire counts them. */
  public static final long KIB = 1024;

  private static final String[] ENGLISH_UNITS = {"B", "KB", "MB", "GB", "TB"};
  private static final SpeedUnits ENGLISH = new SpeedUnits(ENGLISH_UNITS, "/s", Locale.US);

  private final String[] units;
  private final String perSecond;
  private final Locale locale;

  /**
   * Creates a formatter.
   *
   * @param units the names of B, KB, MB, GB and TB, in that order (five names)
   * @param perSecond appended to a unit name for speeds, e.g. "/s"
   * @param locale decides the decimal and grouping separators
   */
  public SpeedUnits(String[] units, String perSecond, Locale locale) {
    if (units == null || units.length != ENGLISH_UNITS.length) {
      throw new IllegalArgumentException("five unit names are needed: B, KB, MB, GB, TB");
    }
    this.units = units.clone();
    this.perSecond = perSecond == null ? "" : perSecond;
    this.locale = locale == null ? Locale.US : locale;
  }

  /**
   * The English formatter: B, KB, MB, GB, TB, "/s" and US separators.
   *
   * @return a shared instance
   */
  public static SpeedUnits english() {
    return ENGLISH;
  }

  /**
   * The largest unit not above a value: 0 for bytes up to 4 for terabytes.
   *
   * @param bytes a byte count or speed; negative and NaN count as 0
   * @return the power of 1024, 0 to 4
   */
  public static int unitPower(double bytes) {
    int power = 0;
    double v = bytes > 0 ? bytes : 0;
    while (v >= KIB && power < ENGLISH_UNITS.length - 1) {
      v /= KIB;
      power++;
    }
    return power;
  }

  /**
   * The name of a unit.
   *
   * @param power the power of 1024, 0 (bytes) to 4 (terabytes); out of range values are clamped
   * @return the unit name, e.g. "MB"
   */
  public String unit(int power) {
    return units[Math.max(0, Math.min(units.length - 1, power))];
  }

  /**
   * The name of a speed unit.
   *
   * @param power the power of 1024, 0 to 4
   * @return the unit name with the per-second suffix, e.g. "MB/s"
   */
  public String rateUnit(int power) {
    return unit(power) + perSecond;
  }

  /**
   * Formats a byte count.
   *
   * @param bytes the count; negative and NaN show as 0
   * @return e.g. "1.5 MB"
   */
  public String formatBytes(double bytes) {
    return format(bytes, false);
  }

  /**
   * Formats a speed.
   *
   * @param bytesPerSecond the speed; negative and NaN show as 0
   * @return e.g. "1.5 MB/s"
   */
  public String formatRate(double bytesPerSecond) {
    return format(bytesPerSecond, true);
  }

  /**
   * Formats a number already scaled to a unit, with up to {@code decimals} decimals and no trailing
   * zeros, for axis labels.
   *
   * @param valueInUnit the number, e.g. 1.5
   * @param decimals most decimals shown, 0 or more
   * @param power the unit, 0 to 4
   * @param rate whether to add the per-second suffix
   * @return e.g. "1.5 MB/s"
   */
  public String formatInUnit(double valueInUnit, int decimals, int power, boolean rate) {
    NumberFormat nf = NumberFormat.getNumberInstance(locale);
    nf.setGroupingUsed(true);
    nf.setMinimumFractionDigits(0);
    nf.setMaximumFractionDigits(Math.max(0, decimals));
    nf.setRoundingMode(RoundingMode.HALF_UP);
    return nf.format(valueInUnit) + " " + (rate ? rateUnit(power) : unit(power));
  }

  private String format(double value, boolean rate) {
    double v = value > 0 ? value : 0;
    int power = unitPower(v);
    double scaled = v / Math.pow(KIB, power);
    int decimals = decimalsFor(power, scaled);
    double rounded = round(scaled, decimals);
    if (rounded >= KIB && power < units.length - 1) {
      power++;
      scaled = v / Math.pow(KIB, power);
      decimals = decimalsFor(power, scaled);
    }
    NumberFormat nf = NumberFormat.getNumberInstance(locale);
    nf.setGroupingUsed(true);
    nf.setMinimumFractionDigits(decimals);
    nf.setMaximumFractionDigits(decimals);
    nf.setRoundingMode(RoundingMode.HALF_UP);
    return nf.format(scaled) + " " + (rate ? rateUnit(power) : unit(power));
  }

  private static int decimalsFor(int power, double scaled) {
    if (power == 0) {
      return 0;
    }
    return round(scaled, 1) < 100 ? 1 : 0;
  }

  private static double round(double value, int decimals) {
    double factor = Math.pow(10, decimals);
    return Math.round(value * factor) / factor;
  }
}
