/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

/**
 * The visible time range of a speed graph and how zooming and panning move it. A viewport is either
 * <em>live</em>, its right edge following the current time, or parked at a fixed end time after the
 * user dragged into the past. Zooming changes the span between {@link #MIN_SPAN_MILLIS} and {@link
 * #MAX_SPAN_MILLIS}; panning back to the present makes it live again.
 *
 * <p>Plain logic with no UI, so desktop (mouse wheel and drag) and Android (pinch and swipe) share
 * it. Not thread-safe: use it from the UI thread.
 */
public final class SpeedViewport {
  /** Narrowest span: 5 minutes (ten samples). */
  public static final long MIN_SPAN_MILLIS = 5 * 60_000L;

  /** Widest span: the whole history, 7 days. */
  public static final long MAX_SPAN_MILLIS =
      TransferSpeedHistory.CAPACITY * TransferSpeedHistory.SAMPLE_MILLIS;

  /** The span a new viewport starts with: 1 hour. */
  public static final long DEFAULT_SPAN_MILLIS = 60 * 60_000L;

  private long spanMillis;
  private long endMillis;
  private boolean live = true;

  /** Creates a live viewport showing the last hour. */
  public SpeedViewport() {
    this(DEFAULT_SPAN_MILLIS);
  }

  /**
   * Creates a live viewport.
   *
   * @param spanMillis the visible span, clamped to the allowed range
   */
  public SpeedViewport(long spanMillis) {
    this.spanMillis = clampSpan(spanMillis);
  }

  /**
   * Limits a span to the allowed range.
   *
   * @param spanMillis any span
   * @return the span between {@link #MIN_SPAN_MILLIS} and {@link #MAX_SPAN_MILLIS}
   */
  public static long clampSpan(long spanMillis) {
    return Math.max(MIN_SPAN_MILLIS, Math.min(MAX_SPAN_MILLIS, spanMillis));
  }

  /**
   * The visible span.
   *
   * @return milliseconds
   */
  public long spanMillis() {
    return spanMillis;
  }

  /**
   * Whether the right edge follows the current time.
   *
   * @return true when live
   */
  public boolean isLive() {
    return live;
  }

  /**
   * The right edge.
   *
   * @param nowMillis the current time
   * @return {@code nowMillis} when live, else the parked end time
   */
  public long endMillis(long nowMillis) {
    return live ? nowMillis : endMillis;
  }

  /**
   * The left edge.
   *
   * @param nowMillis the current time
   * @return the right edge minus the span
   */
  public long startMillis(long nowMillis) {
    return endMillis(nowMillis) - spanMillis;
  }

  /** Makes the viewport live again ("Now"). */
  public void goLive() {
    live = true;
  }

  /**
   * Sets the span (a preset like 1h or 7d), keeping the right edge where it is.
   *
   * @param spanMillis the new span, clamped to the allowed range
   * @param nowMillis the current time
   * @param oldestMillis start of the oldest data, or -1 when there is none
   */
  public void setSpan(long spanMillis, long nowMillis, long oldestMillis) {
    this.spanMillis = clampSpan(spanMillis);
    if (!live) {
      park(endMillis, nowMillis, oldestMillis);
    }
  }

  /**
   * Zooms around a point of the view. A live viewport stays live and zooms around its right edge; a
   * parked one keeps the time under {@code anchorFraction} where it is.
   *
   * @param factor the span is multiplied by this: below 1 zooms in, above 1 zooms out
   * @param anchorFraction where the fixed point is, 0 (left edge) to 1 (right edge)
   * @param nowMillis the current time
   * @param oldestMillis start of the oldest data, or -1 when there is none
   */
  public void zoom(double factor, double anchorFraction, long nowMillis, long oldestMillis) {
    if (!(factor > 0)) {
      return;
    }
    long newSpan = clampSpan(Math.round(spanMillis * factor));
    if (live) {
      spanMillis = newSpan;
      return;
    }
    double fraction = Math.max(0, Math.min(1, anchorFraction));
    long anchor = startMillis(nowMillis) + Math.round(fraction * spanMillis);
    long newEnd = anchor + Math.round((1 - fraction) * newSpan);
    spanMillis = newSpan;
    park(newEnd, nowMillis, oldestMillis);
  }

  /**
   * Moves the view in time, as a drag does. Moving into the past parks the viewport; moving up to
   * the present makes it live again. The view is not moved further back than the oldest data.
   *
   * @param deltaMillis how far to move: negative goes back in time
   * @param nowMillis the current time
   * @param oldestMillis start of the oldest data, or -1 when there is none
   */
  public void pan(long deltaMillis, long nowMillis, long oldestMillis) {
    park(endMillis(nowMillis) + deltaMillis, nowMillis, oldestMillis);
  }

  /** Parks the right edge at {@code end}, within the data, or goes live at the present. */
  private void park(long end, long nowMillis, long oldestMillis) {
    long earliestEnd =
        oldestMillis >= 0 ? Math.min(nowMillis, oldestMillis + spanMillis) : nowMillis;
    if (end >= nowMillis) {
      live = true;
      return;
    }
    live = false;
    endMillis = Math.max(end, earliestEnd);
    if (endMillis >= nowMillis) {
      live = true;
    }
  }

  /**
   * Converts a horizontal drag in pixels to a time shift.
   *
   * @param dxPixels how far the pointer moved: positive to the right (which shows the past)
   * @param widthPixels the plot width
   * @return the shift to pass to {@link #pan}: negative for a drag to the right
   */
  public long dragToMillis(int dxPixels, int widthPixels) {
    if (widthPixels <= 0) {
      return 0;
    }
    return -Math.round(dxPixels * (spanMillis / (double) widthPixels));
  }
}
