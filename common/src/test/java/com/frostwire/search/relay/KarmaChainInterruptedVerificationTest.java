/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A lookup cancelled while it verifies a remote karma chain (the lookup deadline, an eviction, a
 * shutdown: {@code FutureTask.cancel(true)}) interrupts the thread inside OkHttp, which reports an
 * {@code InterruptedIOException} and clears the flag. That used to read as "the block sources are
 * unreachable": the chain was then judged by the structural checks alone and accepted, and the
 * interrupt was lost. It is now a cancellation: the flag stays set and nothing is accepted.
 */
class KarmaChainInterruptedVerificationTest {

  @TempDir Path tempDir;

  @AfterEach
  void clearInterrupt() {
    Thread.interrupted();
  }

  private List<KarmaChainEntry> aChain() throws Exception {
    KarmaChainTable table = KarmaChainTable.open(tempDir.resolve("k.db").toFile());
    try {
      KarmaChainWriter writer =
          new KarmaChainWriter(
              IdentityKeys.generate(4),
              new BlockHeaderSource() {
                @Override
                public BitcoinBlockReference getBlock(long height) {
                  return new BitcoinBlockReference(height, new byte[32]);
                }

                @Override
                public long getChainTipHeight() {
                  return 1000;
                }
              },
              table);
      writer.commitEpochIfNeeded();
      return writer.chain().entries();
    } finally {
      table.close();
    }
  }

  private HttpBlockHeaderFetcher fetcherThrowing(java.io.IOException failure) {
    File dir = tempDir.resolve("blocks").toFile();
    return new HttpBlockHeaderFetcher(
        dir,
        url -> {
          // OkHttp clears the flag when it throws this.
          Thread.interrupted();
          throw failure;
        });
  }

  @Test
  void anInterruptedTipLookupIsNotAnOfflineSource() {
    HttpBlockHeaderFetcher fetcher = fetcherThrowing(new InterruptedIOException("interrupted"));
    Thread.currentThread().interrupt();

    assertEquals(-1, fetcher.getChainTipHeight());
    assertTrue(Thread.currentThread().isInterrupted(), "the interrupt flag must be restored");
  }

  @Test
  void anInterruptedBlockLookupRestoresTheFlag() {
    HttpBlockHeaderFetcher fetcher = fetcherThrowing(new InterruptedIOException("interrupted"));

    assertNull(fetcher.getBlock(990));
    assertTrue(Thread.currentThread().isInterrupted(), "the interrupt flag must be restored");
  }

  @Test
  void aSocketTimeoutIsAFailureNotAnInterrupt() {
    HttpBlockHeaderFetcher fetcher = fetcherThrowing(new SocketTimeoutException("timeout"));

    assertEquals(-1, fetcher.getChainTipHeight());
    assertNull(fetcher.getBlock(990));
    assertFalse(Thread.currentThread().isInterrupted());
  }

  @Test
  void verifyingAChainWhileInterruptedIsAbandonedNotAcceptedOrRefused() throws Exception {
    List<KarmaChainEntry> chain = aChain();
    HttpBlockHeaderFetcher fetcher = fetcherThrowing(new InterruptedIOException("interrupted"));

    // Offline, the chain verifies on the structural checks.
    Thread.interrupted();
    HttpBlockHeaderFetcher offline = fetcherThrowing(new java.io.IOException("offline"));
    assertTrue(KarmaChain.verify(chain, offline));

    // Interrupted while asking for the tip, it is neither accepted nor called invalid.
    assertThrows(
        CancellationException.class,
        () -> {
          Thread.currentThread().interrupt();
          KarmaChain.verify(chain, fetcher);
        });
    assertTrue(Thread.currentThread().isInterrupted(), "the interrupt flag must stay set");
  }
}
