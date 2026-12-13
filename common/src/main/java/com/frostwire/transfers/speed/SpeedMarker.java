/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

/** One {@link SpeedEvent} of a transfer and when it happened. Immutable. */
public final class SpeedMarker {
  private final long timeMillis;
  private final SpeedEvent event;

  /**
   * Creates a marker.
   *
   * @param timeMillis when the event happened, in milliseconds since the epoch
   * @param event what happened, not null
   */
  public SpeedMarker(long timeMillis, SpeedEvent event) {
    if (event == null) {
      throw new IllegalArgumentException("event must not be null");
    }
    this.timeMillis = timeMillis;
    this.event = event;
  }

  /**
   * When the event happened.
   *
   * @return milliseconds since the epoch
   */
  public long timeMillis() {
    return timeMillis;
  }

  /**
   * What happened.
   *
   * @return the event, never null
   */
  public SpeedEvent event() {
    return event;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (!(o instanceof SpeedMarker)) {
      return false;
    }
    SpeedMarker other = (SpeedMarker) o;
    return timeMillis == other.timeMillis && event == other.event;
  }

  @Override
  public int hashCode() {
    return 31 * Long.hashCode(timeMillis) + event.hashCode();
  }

  @Override
  public String toString() {
    return event + "@" + timeMillis;
  }
}
