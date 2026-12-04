/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

/**
 * The libtorrent session's connection limits, transfer rate limits and DHT state, as the Options
 * window shows them. Reading each of these from the session is a synchronous call into libtorrent's
 * session thread, which can take seconds while that thread is busy, so the UI reads this copy
 * instead (frostwire/frostwire#1529).
 */
public record SessionLimits(
    int maxConnections,
    int maxPeers,
    int maxActiveDownloads,
    int maxActiveSeeds,
    int downloadRateLimit,
    int uploadRateLimit,
    boolean dhtRunning) {

  /**
   * Returns a copy of these limits with the maximum number of simultaneous connections changed.
   *
   * @param value the new maximum number of connections
   */
  public SessionLimits withMaxConnections(int value) {
    return new SessionLimits(
        value,
        maxPeers,
        maxActiveDownloads,
        maxActiveSeeds,
        downloadRateLimit,
        uploadRateLimit,
        dhtRunning);
  }

  /**
   * Returns a copy of these limits with the maximum size of the peer list changed.
   *
   * @param value the new maximum number of known peers
   */
  public SessionLimits withMaxPeers(int value) {
    return new SessionLimits(
        maxConnections,
        value,
        maxActiveDownloads,
        maxActiveSeeds,
        downloadRateLimit,
        uploadRateLimit,
        dhtRunning);
  }

  /**
   * Returns a copy of these limits with the number of torrents allowed to download at once changed.
   *
   * @param value the new maximum number of active downloads
   */
  public SessionLimits withMaxActiveDownloads(int value) {
    return new SessionLimits(
        maxConnections,
        maxPeers,
        value,
        maxActiveSeeds,
        downloadRateLimit,
        uploadRateLimit,
        dhtRunning);
  }

  /**
   * Returns a copy of these limits with the number of torrents allowed to seed at once changed.
   *
   * @param value the new maximum number of active seeds
   */
  public SessionLimits withMaxActiveSeeds(int value) {
    return new SessionLimits(
        maxConnections,
        maxPeers,
        maxActiveDownloads,
        value,
        downloadRateLimit,
        uploadRateLimit,
        dhtRunning);
  }

  /**
   * Returns a copy of these limits with the session-wide download rate limit changed.
   *
   * @param value the new limit in bytes per second
   */
  public SessionLimits withDownloadRateLimit(int value) {
    return new SessionLimits(
        maxConnections,
        maxPeers,
        maxActiveDownloads,
        maxActiveSeeds,
        value,
        uploadRateLimit,
        dhtRunning);
  }

  /**
   * Returns a copy of these limits with the session-wide upload rate limit changed.
   *
   * @param value the new limit in bytes per second
   */
  public SessionLimits withUploadRateLimit(int value) {
    return new SessionLimits(
        maxConnections,
        maxPeers,
        maxActiveDownloads,
        maxActiveSeeds,
        downloadRateLimit,
        value,
        dhtRunning);
  }

  /**
   * Returns a copy of these limits with the DHT state changed.
   *
   * @param value whether the DHT is running
   */
  public SessionLimits withDhtRunning(boolean value) {
    return new SessionLimits(
        maxConnections,
        maxPeers,
        maxActiveDownloads,
        maxActiveSeeds,
        downloadRateLimit,
        uploadRateLimit,
        value);
  }
}
