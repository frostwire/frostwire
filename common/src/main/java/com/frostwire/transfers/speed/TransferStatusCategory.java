/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import com.frostwire.transfers.TransferState;

/**
 * The few groups the transfer states fall into for a status badge: each group has its own color in
 * the apps (green seeding, blue downloading, gray paused, amber pending, purple waiting for I2P,
 * red error). Plain logic with no UI colors, so desktop and Android share the mapping.
 */
public enum TransferStatusCategory {
  /** Complete and uploading, or complete and done: seeding, uploading, finished, complete. */
  SEEDING,
  /** Data is coming in or being post-processed: downloading, metadata, demuxing and the like. */
  DOWNLOADING,
  /** Not moving because someone stopped it: paused, pausing, stopped, canceling, canceled. */
  PAUSED,
  /** Waiting for its turn or being verified: checking, waiting (queued), unknown. */
  PENDING,
  /** An I2P only torrent on hold until the I2P router is usable again. */
  WAITING_FOR_I2P,
  /** Any failure state ({@link TransferState#isErrored(TransferState)}). */
  ERROR;

  /**
   * Gives the group of a transfer state. Every {@link TransferState} has one.
   *
   * @param state the state; null gives {@link #PENDING}
   * @return the state's group, never null
   */
  public static TransferStatusCategory of(TransferState state) {
    if (state == null) {
      return PENDING;
    }
    switch (state) {
      case SEEDING:
      case UPLOADING:
      case FINISHED:
      case COMPLETE:
        return SEEDING;
      case DOWNLOADING:
      case DOWNLOADING_METADATA:
      case DOWNLOADING_TORRENT:
      case FINISHING:
      case UNCOMPRESSING:
      case DEMUXING:
      case STREAMING:
      case REDIRECTING:
      case SCANNING:
        return DOWNLOADING;
      case PAUSED:
      case PAUSING:
      case STOPPED:
      case CANCELING:
      case CANCELED:
        return PAUSED;
      case WAITING_FOR_I2P:
        return WAITING_FOR_I2P;
      case ERROR:
      case ERROR_MOVING_INCOMPLETE:
      case ERROR_HASH_MD5:
      case ERROR_SIGNATURE:
      case ERROR_NOT_ENOUGH_PEERS:
      case ERROR_NO_INTERNET:
      case ERROR_SAVE_DIR:
      case ERROR_TEMP_DIR:
      case ERROR_DISK_FULL:
      case ERROR_CONNECTION_TIMED_OUT:
        return ERROR;
      case CHECKING:
      case WAITING:
      case UNKNOWN:
      default:
        return PENDING;
    }
  }
}
