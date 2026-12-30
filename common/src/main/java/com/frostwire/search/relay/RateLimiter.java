/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Per-peer token-bucket rate limiter. Each peer has its own independent bucket; the global cost is
 * O(1) memory per peer plus a periodic sweep to remove idle buckets.
 *
 * <p>Algorithm: each bucket holds at most {@code capacity} tokens. Tokens refill at {@code
 * refillPerSec} per second. Each {@link #tryAcquire(byte[])} consumes 1 token. If the bucket is
 * empty, the call returns false.
 *
 * <p>The bucket "last seen" timestamp is updated on every successful or failed acquisition. A
 * periodic sweep (call {@link #evictIdle(long)}) removes buckets that haven't been touched in
 * {@code idleMs} milliseconds. Admission also expires idle keys and rejects new keys at the hard
 * cardinality limit, without evicting quotas.
 *
 * <p>Thread-safe: admission and eviction share a short, I/O-free lock.
 */
public final class RateLimiter {

  /**
   * Default cap on the number of distinct keys tracked at once; new keys are rejected beyond it.
   */
  public static final int DEFAULT_MAX_BUCKETS = 4096;

  private static final long DEFAULT_IDLE_MS = 10 * 60_000L;

  private final double capacity;
  private final double refillPerSec;
  private final Map<String, Bucket> buckets = new HashMap<>();
  private final int maxBuckets;
  private final long idleMs;
  private final LongSupplier nanoClock;
  private long nextCleanupMs;
  private final AtomicLong totalAllowed = new AtomicLong();
  private final AtomicLong totalRejected = new AtomicLong();

  /**
   * Creates a limiter with the default bucket cap and a 10 minute idle expiry.
   *
   * @param capacity tokens a bucket holds when full, which is also the largest burst; must be
   *     positive
   * @param refillPerSec tokens added to each bucket per second; must be positive
   * @throws IllegalArgumentException if a value is not positive
   */
  public RateLimiter(double capacity, double refillPerSec) {
    this(capacity, refillPerSec, DEFAULT_MAX_BUCKETS, DEFAULT_IDLE_MS);
  }

  /**
   * Creates a limiter with an explicit bucket cap and idle expiry.
   *
   * @param capacity tokens a bucket holds when full, which is also the largest burst; must be
   *     positive
   * @param refillPerSec tokens added to each bucket per second; must be positive
   * @param maxBuckets maximum number of distinct keys tracked; must be positive
   * @param idleMs milliseconds without activity after which a key's bucket is dropped; must be
   *     positive
   * @throws IllegalArgumentException if a value is not positive
   */
  public RateLimiter(double capacity, double refillPerSec, int maxBuckets, long idleMs) {
    this(capacity, refillPerSec, maxBuckets, idleMs, System::nanoTime);
  }

  /** With a nanosecond clock, so tests and fuzz harnesses can move time (#1397). */
  public RateLimiter(
      double capacity, double refillPerSec, int maxBuckets, long idleMs, LongSupplier nanoClock) {
    if (!Double.isFinite(capacity) || capacity <= 0) {
      throw new IllegalArgumentException("capacity must be > 0");
    }
    if (!Double.isFinite(refillPerSec) || refillPerSec <= 0) {
      throw new IllegalArgumentException("refillPerSec must be > 0");
    }
    this.capacity = capacity;
    this.refillPerSec = refillPerSec;
    if (maxBuckets <= 0 || idleMs <= 0) {
      throw new IllegalArgumentException("maxBuckets and idleMs must be > 0");
    }
    this.maxBuckets = maxBuckets;
    this.idleMs = idleMs;
    this.nanoClock = nanoClock;
    this.nextCleanupMs = nowMs();
  }

  private long nowMs() {
    return nanoClock.getAsLong() / 1_000_000L;
  }

  /** Try to consume 1 token for {@code peerPub}. Returns true if allowed, false if rate-limited. */
  public boolean tryAcquire(byte[] peerPub) {
    if (peerPub == null || peerPub.length != 32) {
      return false;
    }
    return tryAcquire(com.frostwire.util.Hex.encode(peerPub));
  }

  /**
   * Try to consume 1 token for an already-string key (e.g. a sender IP literal). Buckets are keyed
   * by String internally, so this avoids the byte[]-encode round trip. Invalid keys and exhausted
   * cardinality fail closed.
   */
  public boolean tryAcquire(String key) {
    return tryAcquire(key, 1);
  }

  /** Atomically consume a positive token cost, for example an encoded byte budget. */
  public synchronized boolean tryAcquire(String key, int tokens) {
    if (key == null || key.isEmpty() || key.length() > 256 || tokens <= 0 || tokens > capacity) {
      return false;
    }
    long now = nowMs();
    if (now - nextCleanupMs >= 0) {
      evictIdle(idleMs);
      nextCleanupMs = now + Math.min(idleMs, 60_000L);
    }
    Bucket bucket = buckets.get(key);
    if (bucket == null) {
      if (buckets.size() >= maxBuckets) {
        totalRejected.incrementAndGet();
        return false;
      }
      bucket = new Bucket(capacity, now);
      buckets.put(key, bucket);
    }
    boolean allowed = bucket.tryConsume(now, capacity, refillPerSec, tokens);
    if (allowed) {
      totalAllowed.incrementAndGet();
    } else {
      totalRejected.incrementAndGet();
    }
    return allowed;
  }

  /**
   * Whether {@code key} has no token left right now. Takes nothing and creates no bucket, so a
   * caller can refuse a source that is over its own quota before charging a shared one. A key that
   * is not tracked is not exhausted.
   */
  public boolean isExhausted(String key) {
    return available(key) < 1;
  }

  /**
   * How many tokens {@code key} has left right now. Takes nothing and creates no bucket; a key that
   * is not tracked has all of them.
   */
  public synchronized double available(String key) {
    Bucket bucket = buckets.get(key);
    return bucket == null ? capacity : bucket.available(nowMs(), capacity, refillPerSec);
  }

  /**
   * Remove buckets that haven't been touched in {@code idleMs} milliseconds. Returns the number of
   * buckets removed.
   */
  public synchronized int evictIdle(long idleMs) {
    if (idleMs < 0) {
      throw new IllegalArgumentException("idleMs must be >= 0");
    }
    long now = nowMs();
    int removed = 0;
    java.util.Iterator<Bucket> iterator = buckets.values().iterator();
    while (iterator.hasNext()) {
      Bucket b = iterator.next();
      if (now - b.lastSeenMs() > idleMs) {
        iterator.remove();
        removed++;
      }
    }
    return removed;
  }

  /** Returns the number of keys currently tracked. */
  public synchronized int bucketCount() {
    return buckets.size();
  }

  /** Returns how many acquisitions have been granted since creation. */
  public long totalAllowed() {
    return totalAllowed.get();
  }

  /**
   * Returns how many acquisitions have been refused since creation, for any reason including a full
   * bucket table.
   */
  public long totalRejected() {
    return totalRejected.get();
  }

  /** Internal bucket state. */
  private static final class Bucket {
    private double tokens;
    private volatile long lastSeenMs;

    Bucket(double initial, long now) {
      this.tokens = initial;
      this.lastSeenMs = now;
    }

    double available(long now, double capacity, double refillPerSec) {
      double elapsedSec = Math.max(0, (now - lastSeenMs)) / 1000.0;
      return Math.min(capacity, tokens + elapsedSec * refillPerSec);
    }

    boolean tryConsume(long now, double capacity, double refillPerSec, int cost) {
      // Refill based on elapsed time
      this.tokens = available(now, capacity, refillPerSec);
      lastSeenMs = now;
      if (this.tokens >= cost) {
        this.tokens -= cost;
        return true;
      }
      return false;
    }

    long lastSeenMs() {
      return lastSeenMs;
    }
  }
}
