/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import com.frostwire.transfers.TransferState;

/**
 * Something that happened to a transfer that a speed graph marks on its timeline, because it
 * explains a change in speed: a pause, a resume, the download finishing, an I2P hold or an error.
 */
public enum SpeedEvent {
  /** The transfer was paused or stopped. */
  PAUSED,
  /** A paused, held or failed transfer started moving again. */
  RESUMED,
  /** The download completed and the transfer went on to seed. */
  FINISHED,
  /** An I2P only torrent was put on hold because the I2P router is not usable. */
  WAITING_FOR_I2P,
  /** The transfer entered a failure state. */
  ERROR;

  /**
   * Tells which event, if any, a change of state is. Only a change of {@link
   * TransferStatusCategory} counts, so going from downloading to downloading metadata is no event.
   *
   * @param previous the state seen before; null (first sighting) gives no event
   * @param current the state seen now; null gives no event
   * @return the event, or null when the change is not one worth marking
   */
  public static SpeedEvent between(TransferState previous, TransferState current) {
    if (previous == null || current == null) {
      return null;
    }
    TransferStatusCategory from = TransferStatusCategory.of(previous);
    TransferStatusCategory to = TransferStatusCategory.of(current);
    if (from == to) {
      return null;
    }
    switch (to) {
      case ERROR:
        return ERROR;
      case WAITING_FOR_I2P:
        return WAITING_FOR_I2P;
      case PAUSED:
        return PAUSED;
      case SEEDING:
        if (from == TransferStatusCategory.DOWNLOADING) {
          return FINISHED;
        }
        return wasHalted(from) ? RESUMED : null;
      case DOWNLOADING:
      case PENDING:
      default:
        return wasHalted(from) ? RESUMED : null;
    }
  }

  private static boolean wasHalted(TransferStatusCategory category) {
    return category == TransferStatusCategory.PAUSED
        || category == TransferStatusCategory.WAITING_FOR_I2P
        || category == TransferStatusCategory.ERROR;
  }
}
