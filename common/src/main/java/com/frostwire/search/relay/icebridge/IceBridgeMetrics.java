/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Lightweight in-memory counters for the IceBridge servent.
 *
 * <p>No disk I/O. Counters are exposed through the HTTP control interface and can be reset remotely
 * during development.
 */
public final class IceBridgeMetrics {

  private final AtomicLong rudpPacketsIn = new AtomicLong();
  private final AtomicLong rudpPacketsOut = new AtomicLong();
  private final AtomicLong rudpBytesIn = new AtomicLong();
  private final AtomicLong rudpBytesOut = new AtomicLong();
  private final AtomicLong controlRequests = new AtomicLong();
  private final AtomicLong controlErrors = new AtomicLong();
  private final AtomicLong helloRejectedCount = new AtomicLong();
  private final AtomicLong relayRateLimitedCount = new AtomicLong();
  private final AtomicLong searchRateLimitedCount = new AtomicLong();
  private final AtomicLong powRejectedCount = new AtomicLong();
  private final AtomicLong spamMarkedDroppedCount = new AtomicLong();
  private final AtomicLong transportPollRunsCount = new AtomicLong();
  private final AtomicLong transportPollErrorsCount = new AtomicLong();
  private final AtomicLong transportPollDrainBatchesCount = new AtomicLong();
  private final AtomicLong transportMessagesDrainedCount = new AtomicLong();
  private final AtomicLong requestWorkQueueDepthGauge = new AtomicLong();
  private final AtomicLong requestWorkRejectedCount = new AtomicLong();
  private final AtomicLong verifyFailuresCount = new AtomicLong();

  /**
   * Counts one received rUDP datagram and adds its size.
   *
   * @param bytes datagram size in bytes
   */
  public void rudpPacketIn(int bytes) {
    rudpPacketsIn.incrementAndGet();
    rudpBytesIn.addAndGet(bytes);
  }

  /**
   * Counts one sent rUDP datagram and adds its size.
   *
   * @param bytes datagram size in bytes
   */
  public void rudpPacketOut(int bytes) {
    rudpPacketsOut.incrementAndGet();
    rudpBytesOut.addAndGet(bytes);
  }

  /** Counts one request handled by the control HTTP API. */
  public void controlRequest() {
    controlRequests.incrementAndGet();
  }

  /** Counts an unexpected exception in the control API handler or its channel. */
  public void controlError() {
    controlErrors.incrementAndGet();
  }

  /**
   * Counts an rUDP handshake refused by admission control: the global or per-IP HELLO rate limit, a
   * full session table, or a peer identity below the proof-of-work difficulty.
   */
  public void helloRejected() {
    helloRejectedCount.incrementAndGet();
  }

  /**
   * Counts a relay request dropped by the per-key rate limiter. No production code increments it
   * yet; it is only reported.
   */
  public void relayRateLimited() {
    relayRateLimitedCount.incrementAndGet();
  }

  /**
   * Counts a search request dropped by the per-key rate limiter. No production code increments it
   * yet; it is only reported.
   */
  public void searchRateLimited() {
    searchRateLimitedCount.incrementAndGet();
  }

  /**
   * Counts a message rejected for an insufficient proof-of-work identity. No production code
   * increments it yet; it is only reported.
   */
  public void powRejected() {
    powRejectedCount.incrementAndGet();
  }

  /**
   * Counts a message dropped because its sender was marked as spam. No production code increments
   * it yet; it is only reported.
   */
  public void spamMarkedDropped() {
    spamMarkedDroppedCount.incrementAndGet();
  }

  /**
   * Adds poll passes made by the search transport's poller.
   *
   * @param delta number of passes to add
   */
  public void incrementTransportPollRuns(long delta) {
    transportPollRunsCount.addAndGet(delta);
  }

  /**
   * Adds poll passes that failed with an exception.
   *
   * @param delta number of failures to add
   */
  public void incrementTransportPollErrors(long delta) {
    transportPollErrorsCount.addAndGet(delta);
  }

  /**
   * Adds {@code /poll} batches drained by the search transport.
   *
   * @param delta number of batches to add
   */
  public void incrementTransportPollDrainBatches(long delta) {
    transportPollDrainBatchesCount.addAndGet(delta);
  }

  /**
   * Adds inbound messages the search transport took off the poll queue.
   *
   * @param delta number of messages to add
   */
  public void incrementTransportMessagesDrained(long delta) {
    transportMessagesDrainedCount.addAndGet(delta);
  }

  /**
   * Records how many incoming search requests are waiting for a worker thread (a gauge, not a
   * counter).
   *
   * @param value current queue length
   */
  public void setRequestWorkQueueDepthGauge(long value) {
    requestWorkQueueDepthGauge.set(value);
  }

  /**
   * Adds incoming search requests dropped because the worker queue was full.
   *
   * @param delta number of rejections to add
   */
  public void incrementRequestWorkRejected(long delta) {
    requestWorkRejectedCount.addAndGet(delta);
  }

  /**
   * Adds messages whose signature verification failed. No production code increments it yet; it is
   * only reported.
   *
   * @param delta number of failures to add
   */
  public void incrementVerifyFailures(long delta) {
    verifyFailuresCount.addAndGet(delta);
  }

  /** Returns the number of rUDP datagrams received since start or the last {@link #reset()}. */
  public long rudpPacketsIn() {
    return rudpPacketsIn.get();
  }

  /** Returns the number of rUDP datagrams sent since start or the last {@link #reset()}. */
  public long rudpPacketsOut() {
    return rudpPacketsOut.get();
  }

  /**
   * Returns the total bytes of received rUDP datagrams since start or the last {@link #reset()}.
   */
  public long rudpBytesIn() {
    return rudpBytesIn.get();
  }

  /** Returns the total bytes of sent rUDP datagrams since start or the last {@link #reset()}. */
  public long rudpBytesOut() {
    return rudpBytesOut.get();
  }

  /**
   * Returns the number of control API requests handled since start or the last {@link #reset()}.
   */
  public long controlRequests() {
    return controlRequests.get();
  }

  /**
   * Returns the number of unexpected control API failures since start or the last {@link #reset()}.
   */
  public long controlErrors() {
    return controlErrors.get();
  }

  /** Returns the number of refused rUDP handshakes, see {@link #helloRejected()}. */
  public long helloRejectedCount() {
    return helloRejectedCount.get();
  }

  /** Returns the number of rate-limited relay requests, see {@link #relayRateLimited()}. */
  public long relayRateLimitedCount() {
    return relayRateLimitedCount.get();
  }

  /** Returns the number of rate-limited search requests, see {@link #searchRateLimited()}. */
  public long searchRateLimitedCount() {
    return searchRateLimitedCount.get();
  }

  /** Returns the number of proof-of-work rejections, see {@link #powRejected()}. */
  public long powRejectedCount() {
    return powRejectedCount.get();
  }

  /** Returns the number of spam drops, see {@link #spamMarkedDropped()}. */
  public long spamMarkedDroppedCount() {
    return spamMarkedDroppedCount.get();
  }

  /**
   * Returns the number of search transport poll passes, see {@link #incrementTransportPollRuns}.
   */
  public long transportPollRunsCount() {
    return transportPollRunsCount.get();
  }

  /** Returns the number of failed poll passes, see {@link #incrementTransportPollErrors}. */
  public long transportPollErrorsCount() {
    return transportPollErrorsCount.get();
  }

  /**
   * Returns the number of drained poll batches, see {@link #incrementTransportPollDrainBatches}.
   */
  public long transportPollDrainBatchesCount() {
    return transportPollDrainBatchesCount.get();
  }

  /**
   * Returns the number of messages drained from the poll queue, see {@link
   * #incrementTransportMessagesDrained}.
   */
  public long transportMessagesDrainedCount() {
    return transportMessagesDrainedCount.get();
  }

  /** Returns the last recorded length of the incoming-request worker queue. */
  public long requestWorkQueueDepthGauge() {
    return requestWorkQueueDepthGauge.get();
  }

  /**
   * Returns the number of requests dropped on a full worker queue, see {@link
   * #incrementRequestWorkRejected}.
   */
  public long requestWorkRejectedCount() {
    return requestWorkRejectedCount.get();
  }

  /**
   * Returns the number of signature verification failures, see {@link #incrementVerifyFailures}.
   */
  public long verifyFailuresCount() {
    return verifyFailuresCount.get();
  }

  /** Sets every counter and the queue-depth gauge back to zero. */
  public void reset() {
    rudpPacketsIn.set(0);
    rudpPacketsOut.set(0);
    rudpBytesIn.set(0);
    rudpBytesOut.set(0);
    controlRequests.set(0);
    controlErrors.set(0);
    helloRejectedCount.set(0);
    relayRateLimitedCount.set(0);
    searchRateLimitedCount.set(0);
    powRejectedCount.set(0);
    spamMarkedDroppedCount.set(0);
    transportPollRunsCount.set(0);
    transportPollErrorsCount.set(0);
    transportPollDrainBatchesCount.set(0);
    transportMessagesDrainedCount.set(0);
    requestWorkQueueDepthGauge.set(0);
    requestWorkRejectedCount.set(0);
    verifyFailuresCount.set(0);
  }
}
