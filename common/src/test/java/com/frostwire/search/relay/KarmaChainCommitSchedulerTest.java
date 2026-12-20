/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import static org.junit.jupiter.api.Assertions.*;

import com.frostwire.jlibtorrent.Entry;
import com.frostwire.jlibtorrent.SessionManager;
import java.io.File;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KarmaChainCommitSchedulerTest {

  @TempDir Path tempDir;

  private File dbFile;
  private KarmaChainTable table;
  private IdentityKeys identity;
  private FakeBlockSource blockSource;
  private KarmaChainWriter writer;
  private KarmaChainPublisher publisher;
  private KarmaChainCommitScheduler scheduler;

  @BeforeEach
  void setUp() throws Exception {
    dbFile = tempDir.resolve("karma-scheduler-test.db").toFile();
    table = KarmaChainTable.open(dbFile);
    identity = IdentityKeys.generate(4);
    blockSource = new FakeBlockSource();
    writer = new KarmaChainWriter(identity, blockSource, table);
    publisher = new KarmaChainPublisher(writer, identity);
  }

  @AfterEach
  void tearDown() throws InterruptedException {
    if (scheduler != null) {
      scheduler.stop();
      assertTrue(scheduler.awaitStopped(3, TimeUnit.SECONDS));
    }
    if (table != null) {
      table.close();
    }
  }

  @Test
  void constructorRejectsNullsAndBadInterval() {
    assertThrows(
        IllegalArgumentException.class, () -> new KarmaChainCommitScheduler(null, publisher, 60));
    assertThrows(
        IllegalArgumentException.class, () -> new KarmaChainCommitScheduler(writer, null, 60));
    assertThrows(
        IllegalArgumentException.class, () -> new KarmaChainCommitScheduler(writer, publisher, 0));
    assertThrows(
        IllegalArgumentException.class, () -> new KarmaChainCommitScheduler(writer, publisher, -1));
  }

  @Test
  void isRunningFalseBeforeStart() {
    scheduler = new KarmaChainCommitScheduler(writer, publisher, 60);
    assertFalse(scheduler.isRunning());
  }

  @Test
  void startAndStopTransitionIsRunning() {
    scheduler = new KarmaChainCommitScheduler(writer, publisher, 60);
    scheduler.start();
    assertTrue(scheduler.isRunning());
    scheduler.stop();
    assertFalse(scheduler.isRunning());
  }

  @Test
  void doubleStartIsNoOp() {
    scheduler = new KarmaChainCommitScheduler(writer, publisher, 60);
    scheduler.start();
    scheduler.start();
    assertTrue(scheduler.isRunning());
  }

  @Test
  void doubleStopIsNoOp() {
    scheduler = new KarmaChainCommitScheduler(writer, publisher, 60);
    scheduler.start();
    scheduler.stop();
    scheduler.stop();
    assertFalse(scheduler.isRunning());
  }

  @Test
  void stopBeforeStartPermanentlyRevokes() throws Exception {
    scheduler = new KarmaChainCommitScheduler(writer, publisher, 60);
    scheduler.stop();
    scheduler.start();
    assertFalse(scheduler.isRunning());
    assertTrue(scheduler.awaitStopped(0, TimeUnit.NANOSECONDS));
  }

  @Test
  void aTickReadsTheBitcoinEpochButCommitsNothing() throws Exception {
    blockSource.withAnchor(144L).withBlock(144L, hashForHeight(144L));
    scheduler = new KarmaChainCommitScheduler(writer, publisher, 1);
    scheduler.start();

    long deadline = System.currentTimeMillis() + 4_000;
    while (System.currentTimeMillis() < deadline && writer.currentEpoch() < 0) {
      Thread.sleep(50);
    }

    assertEquals(1L, writer.currentEpoch(), "the tick should have read epoch 1 within 4s");
    assertTrue(
        writer.chain().entries().isEmpty(),
        "an idle epoch gets no commitment: they pushed endorsements off the published pages");
  }

  @Test
  void stopDuringTipReadPreventsBlockReadCommitAndPublish() throws Exception {
    CountDownLatch entered = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    AtomicInteger blockReads = new AtomicInteger();
    AtomicInteger sessionReads = new AtomicInteger();
    BlockHeaderSource source =
        new BlockHeaderSource() {
          @Override
          public long getChainTipHeight() {
            entered.countDown();
            awaitBarrier(release);
            return 144 + KarmaConstants.ANCHOR_DEPTH_BLOCKS;
          }

          @Override
          public BitcoinBlockReference getBlock(long height) {
            blockReads.incrementAndGet();
            return new BitcoinBlockReference(height, hashForHeight(height));
          }
        };
    writer = new KarmaChainWriter(identity, source, table);
    scheduler =
        new KarmaChainCommitScheduler(
            writer,
            new KarmaChainPublisher(writer, identity),
            1,
            () -> {
              sessionReads.incrementAndGet();
              return null;
            },
            () -> true);
    try {
      scheduler.start();
      assertTrue(entered.await(3, TimeUnit.SECONDS));
      assertTimeoutPreemptively(java.time.Duration.ofSeconds(1), scheduler::stop);
      assertFalse(scheduler.awaitStopped(20, TimeUnit.MILLISECONDS));
      scheduler.start();
      assertFalse(scheduler.isRunning());
      release.countDown();
      assertTrue(scheduler.awaitStopped(3, TimeUnit.SECONDS));
      assertEquals(0, blockReads.get());
      assertEquals(0, sessionReads.get());
      assertTrue(writer.chain().entries().isEmpty());
    } finally {
      release.countDown();
    }
  }

  @Test
  void identityReplacementDuringSessionReadPreventsPublication() throws Exception {
    blockSource.withAnchor(144L).withBlock(144L, hashForHeight(144L));
    byte[] peer = new byte[32];
    peer[0] = 9;
    assertTrue(writer.endorseSourcePeer(peer, new byte[20]), "something to publish");
    CountDownLatch entered = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    AtomicBoolean permitted = new AtomicBoolean(true);
    AtomicInteger puts = new AtomicInteger();
    com.frostwire.jlibtorrent.SessionManager session =
        new com.frostwire.jlibtorrent.SessionManager() {
          @Override
          public void dhtPutItem(
              byte[] pub, byte[] key, com.frostwire.jlibtorrent.Entry entry, byte[] salt) {
            puts.incrementAndGet();
          }
        };
    scheduler =
        new KarmaChainCommitScheduler(
            writer,
            publisher,
            1,
            () -> {
              entered.countDown();
              awaitBarrier(release);
              return session;
            },
            permitted::get);
    try {
      scheduler.start();
      assertTrue(entered.await(3, TimeUnit.SECONDS));
      permitted.set(false);
      release.countDown();
      assertTrue(scheduler.awaitStopped(3, TimeUnit.SECONDS));
      permitted.set(true);
      scheduler.start();
      assertFalse(scheduler.isRunning());
      assertEquals(2, writer.chain().entries().size(), "the endorsement and its commitment");
      assertEquals(0, puts.get());
    } finally {
      release.countDown();
    }
  }

  @Test
  void anEndorsementIsPublishedAtOnceNotOnTheNextInterval() throws Exception {
    blockSource.withAnchor(144L).withBlock(144L, hashForHeight(144L));
    List<Entry> heads = new CopyOnWriteArrayList<>();
    SessionManager session =
        new SessionManager() {
          @Override
          public void dhtPutItem(byte[] pub, byte[] key, Entry entry, byte[] salt) {
            if (salt.length == KarmaConstants.BEP46_SALT_KARMA.length()) {
              heads.add(entry);
            }
          }
        };
    scheduler = new KarmaChainCommitScheduler(writer, publisher, 3600, () -> session, () -> true);
    scheduler.start();
    long deadline = System.currentTimeMillis() + 3_000;
    while (System.currentTimeMillis() < deadline && writer.currentEpoch() < 0) {
      Thread.sleep(20);
    }
    assertTrue(heads.isEmpty(), "an idle chain has nothing to publish");

    byte[] peer = new byte[32];
    peer[0] = 9;
    assertTrue(writer.endorseSourcePeer(peer, new byte[20]));

    awaitHeadOfLength(heads, 2);
  }

  private static void awaitHeadOfLength(List<Entry> heads, long length) throws Exception {
    long deadline = System.currentTimeMillis() + 3_000;
    while (System.currentTimeMillis() < deadline) {
      for (Entry head : heads) {
        if (head.dictionary().get("len").integer() == length) {
          return;
        }
      }
      Thread.sleep(20);
    }
    fail("no head of length " + length + " was published within 3s");
  }

  private static void awaitBarrier(CountDownLatch latch) {
    try {
      assertTrue(latch.await(5, TimeUnit.SECONDS), "barrier timed out");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AssertionError(e);
    }
  }

  // --- helpers ---

  private static byte[] hashForHeight(long height) {
    byte[] hash = new byte[32];
    for (int i = 0; i < 8; i++) {
      hash[i] = (byte) (height >>> (8 * (7 - i)));
    }
    return hash;
  }

  private static final class FakeBlockSource implements BlockHeaderSource {
    private final AtomicLong tip = new AtomicLong(-1);
    private final Map<Long, byte[]> blocks = new HashMap<>();

    /** Puts the tip {@link KarmaConstants#ANCHOR_DEPTH_BLOCKS} above the block the writer uses. */
    FakeBlockSource withAnchor(long height) {
      tip.set(height + KarmaConstants.ANCHOR_DEPTH_BLOCKS);
      return this;
    }

    FakeBlockSource withBlock(long height, byte[] hash) {
      blocks.put(height, hash);
      return this;
    }

    @Override
    public BitcoinBlockReference getBlock(long height) {
      byte[] hash = blocks.get(height);
      if (hash == null) {
        return null;
      }
      return new BitcoinBlockReference(height, hash);
    }

    @Override
    public long getChainTipHeight() {
      return tip.get();
    }
  }
}
