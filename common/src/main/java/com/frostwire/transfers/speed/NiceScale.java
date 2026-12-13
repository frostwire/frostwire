/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

/**
 * The vertical scale of a speed graph: from 0 to a round top with evenly spaced ticks whose step is
 * 1, 2 or 5 times a power of ten <em>of a human unit</em>, e.g. 0, 0.5, 1, 1.5 MB/s or 0, 200, 400
 * KB/s. The unit is picked from the largest value shown, so all labels of one scale share it.
 * Immutable.
 */
public final class NiceScale {
  /** The top used when there is nothing to show: 1 KB/s. */
  public static final double EMPTY_MAX = SpeedUnits.KIB;

  private final int unitPower;
  private final double unitBytes;
  private final double stepInUnits;
  private final int intervals;
  private final int decimals;

  private NiceScale(int unitPower, double stepInUnits, int intervals, int decimals) {
    this.unitPower = unitPower;
    this.unitBytes = Math.pow(SpeedUnits.KIB, unitPower);
    this.stepInUnits = stepInUnits;
    this.intervals = intervals;
    this.decimals = decimals;
  }

  /**
   * The smallest number of the form 1, 2 or 5 times a power of ten that is not below a value.
   *
   * @param value a positive number
   * @return e.g. 0.5 for 0.3, 2 for 1.1, 10 for 6; 1 for zero, negative or NaN values
   */
  public static double niceCeil(double value) {
    if (!(value > 0) || Double.isInfinite(value)) {
      return 1;
    }
    int exponent = (int) Math.floor(Math.log10(value));
    double magnitude = Math.pow(10, exponent);
    double fraction = value / magnitude;
    double eps = 1e-9;
    double nice;
    if (fraction <= 1 + eps) {
      nice = 1;
    } else if (fraction <= 2 + eps) {
      nice = 2;
    } else if (fraction <= 5 + eps) {
      nice = 5;
    } else {
      nice = 10;
    }
    return nice * magnitude;
  }

  /**
   * Builds the scale for a largest value.
   *
   * @param maxBytesPerSecond the largest value the graph shows; 0, negative or NaN gives a 0 to 1
   *     KB/s scale
   * @param maxIntervals most tick intervals wanted (gaps between labels), at least 1
   * @return the scale
   */
  public static NiceScale of(double maxBytesPerSecond, int maxIntervals) {
    int wanted = Math.max(1, maxIntervals);
    double max = maxBytesPerSecond > 0 ? maxBytesPerSecond : EMPTY_MAX;
    if (Double.isInfinite(max)) {
      max = Double.MAX_VALUE / 2;
    }
    int power = Math.max(1, SpeedUnits.unitPower(max));
    double scaled = max / Math.pow(SpeedUnits.KIB, power);
    double step = niceCeil(scaled / wanted);
    int intervals = (int) Math.ceil(scaled / step - 1e-9);
    if (intervals < 1) {
      intervals = 1;
    }
    int exponent = (int) Math.floor(Math.log10(step) + 1e-9);
    int decimals = Math.max(0, -exponent);
    return new NiceScale(power, step, intervals, decimals);
  }

  /**
   * The unit of the labels, as a power of 1024 (1 for KB/s; never bytes, so small speeds read as
   * "0.5 KB/s").
   *
   * @return 1 to 4
   */
  public int unitPower() {
    return unitPower;
  }

  /**
   * Number of intervals between 0 and the top; there is one tick more than this.
   *
   * @return 1 or more
   */
  public int intervals() {
    return intervals;
  }

  /**
   * Distance between ticks.
   *
   * @return bytes per second
   */
  public double step() {
    return stepInUnits * unitBytes;
  }

  /**
   * Distance between ticks in the label unit.
   *
   * @return e.g. 0.5 for a 0.5 MB/s step
   */
  public double stepInUnits() {
    return stepInUnits;
  }

  /**
   * The top of the scale, at or above the largest value it was built for.
   *
   * @return bytes per second
   */
  public double max() {
    return intervals * step();
  }

  /**
   * The value of a tick.
   *
   * @param i tick index, 0 (the bottom, 0) to {@link #intervals()} (the top)
   * @return bytes per second
   */
  public double tick(int i) {
    return i * step();
  }

  /**
   * Decimals the labels need for this step.
   *
   * @return 0 for a whole step, 1 for 0.5 or 0.2, and so on
   */
  public int decimals() {
    return decimals;
  }

  /**
   * The label of a tick.
   *
   * @param i tick index, 0 to {@link #intervals()}
   * @param units the unit names to use
   * @return e.g. "1.5 MB/s"
   */
  public String label(int i, SpeedUnits units) {
    return units.formatInUnit(i * stepInUnits, decimals, unitPower, true);
  }
}
