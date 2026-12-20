/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.util.Logger;
import java.security.PrivateKey;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

/**
 * Bridges the in-memory {@link KarmaChain} to download-completion events and Bitcoin-anchored
 * persistence.
 *
 * <p>On each {@link KarmaEndorsementSink#onDownloadCompletedFromPeer}, the writer:
 *
 * <ol>
 *   <li>Resolves the Bitcoin block {@link KarmaConstants#ANCHOR_DEPTH_BLOCKS} below the tip via the
 *       injected {@link BlockHeaderSource}, so a reorganization can't orphan the anchor.
 *   <li>Lazily commits an {@code EPOCH_COMMITMENT} entry if the chain has not yet committed for
 *       this epoch.
 *   <li>Appends an {@code ENDORSEMENT} entry and persists both new entries to the {@link
 *       KarmaChainStore}.
 * </ol>
 *
 * <p>Thread-safety: chain/store mutations are serialized through a {@link ReentrantLock}; provider
 * reads run outside that lock. The in-memory {@link KarmaChain} already synchronizes internally;
 * the additional lock prevents a download completion and a periodic epoch commit from racing.
 *
 * <p>Fail-closed: any error resolving a Bitcoin block, signing, or persisting is logged and
 * swallowed. The download itself is never affected by karma bookkeeping failures.
 *
 * <p>The chain is restored through {@link KarmaChainStore#loadChain} on construction. Construct and
 * invoke on workers; the store and block source are borrowed.
 */
public final class KarmaChainWriter implements KarmaEndorsementSink, AutoCloseable {

  private static final Logger LOG = Logger.getLogger(KarmaChainWriter.class);

  private final byte[] ownerPub;
  private final PrivateKey signingKey;
  private final BlockHeaderSource blockSource;
  private final KarmaChainStore table;
  private final KarmaChain chain;

  /**
   * False when the store couldn't hand over the persisted chain: appending to a chain that wasn't
   * loaded would overwrite it, so nothing is written until the next start loads it.
   */
  private final boolean storeLoaded;

  private final ReentrantLock writeLock = new ReentrantLock();
  private final DhtAdvertiser.Lifecycle lifecycle;
  private final List<Runnable> endorsementListeners = new CopyOnWriteArrayList<>();

  /** The newest Bitcoin epoch this writer has anchored in or observed, or -1. */
  private final java.util.concurrent.atomic.AtomicLong observedEpoch =
      new java.util.concurrent.atomic.AtomicLong(-1);

  /**
   * Creates a writer that is never revoked. The persisted chain is loaded from the store; if that
   * fails the writer stays inert until the next start.
   *
   * @param identity identity whose key owns and signs the chain; must not be null
   * @param blockSource source of Bitcoin block hashes for anchoring; must not be null
   * @param table store the entries are persisted to; must not be null
   * @throws IllegalArgumentException if an argument is null
   */
  public KarmaChainWriter(
      IdentityKeys identity, BlockHeaderSource blockSource, KarmaChainStore table) {
    this(identity, blockSource, table, () -> true);
  }

  /** The nonblocking predicate permanently revokes this writer when its identity is replaced. */
  public KarmaChainWriter(
      IdentityKeys identity,
      BlockHeaderSource blockSource,
      KarmaChainStore table,
      BooleanSupplier permitted) {
    if (identity == null) {
      throw new IllegalArgumentException("identity is null");
    }
    if (blockSource == null) {
      throw new IllegalArgumentException("blockSource is null");
    }
    if (table == null) {
      throw new IllegalArgumentException("table is null");
    }
    this.ownerPub = identity.ed25519PubRaw();
    this.signingKey = identity.ed25519().getPrivate();
    this.blockSource = blockSource;
    this.table = table;
    this.lifecycle = new DhtAdvertiser.Lifecycle(permitted);
    KarmaChain loaded;
    boolean storeLoaded = true;
    try {
      loaded = table.loadChainForWriting(ownerPub);
    } catch (IllegalStateException e) {
      // This runs during relay start-up, which must go on without karma.
      LOG.warn("Could not load the karma chain; not writing to it until the next start", e);
      loaded = new KarmaChain(ownerPub);
      storeLoaded = false;
    }
    this.chain = loaded;
    this.storeLoaded = storeLoaded;
  }

  /**
   * Read-only view of the in-memory chain. Used by tests and any periodic publisher task that needs
   * the current head.
   */
  public KarmaChain chain() {
    return chain;
  }

  /**
   * The current epoch: the newest Bitcoin epoch this writer observed ({@link #observeEpoch}) or
   * anchored in, else its chain's last commitment's. The chain commits only in epochs it endorses
   * in, so its own epoch can be weeks old. Never waits.
   *
   * @return the current epoch, or -1 when neither is known
   */
  public long currentEpoch() {
    return Math.max(observedEpoch.get(), chain.currentEpoch());
  }

  /**
   * Reads the Bitcoin tip and remembers its anchor epoch for {@link #currentEpoch()}, without
   * committing: a chain commits only in epochs it endorses in, so endorsements aren't pushed off
   * its published pages by commitments of idle epochs. May wait on the network.
   *
   * @param permitted whether this writer's generation may still act
   */
  void observeEpoch(BooleanSupplier permitted) {
    if (!lifecycle.enter()) {
      return;
    }
    try {
      if (!isPermitted(permitted)) {
        return;
      }
      long height = blockSource.getChainTipHeight() - KarmaConstants.ANCHOR_DEPTH_BLOCKS;
      if (height >= 0 && isPermitted(permitted)) {
        observe(KarmaConstants.epochForHeight(height));
      }
    } catch (Throwable t) {
      LOG.warn("KarmaChainWriter.observeEpoch failed", t);
    } finally {
      lifecycle.leave();
    }
  }

  private void observe(long epoch) {
    observedEpoch.accumulateAndGet(epoch, Math::max);
  }

  /**
   * Lazily commit an epoch if the chain has not yet committed for the current Bitcoin epoch. No-op
   * if already up to date or if the block source cannot resolve a tip. Endorsing commits its own
   * epoch first, so nothing schedules this: a chain of daily commitments would push its
   * endorsements off the published pages.
   */
  public void commitEpochIfNeeded() {
    commitEpochIfNeeded(() -> true);
  }

  void commitEpochIfNeeded(BooleanSupplier permitted) {
    if (!lifecycle.enter()) {
      return;
    }
    try {
      if (!isPermitted(permitted)) {
        return;
      }
      BitcoinBlockReference block = anchorBlock(permitted);
      if (block == null || !isPermitted(permitted)) {
        return;
      }
      writeLock.lock();
      try {
        if (isPermitted(permitted) && block.epoch() > chain.currentEpoch()) {
          appendCommitment(block);
        }
      } finally {
        writeLock.unlock();
      }
    } catch (Throwable t) {
      LOG.warn("KarmaChainWriter.commitEpochIfNeeded failed", t);
    } finally {
      lifecycle.leave();
    }
  }

  @Override
  public void onDownloadCompletedFromPeer(byte[] peerEd25519Pub, byte[] infoHash) {
    endorseSourcePeer(peerEd25519Pub, infoHash, () -> true);
  }

  /** As {@link #endorseSourcePeer}, under the caller's lifecycle; true if it was appended. */
  boolean onDownloadCompletedFromPeer(
      byte[] peerEd25519Pub, byte[] infoHash, BooleanSupplier permitted) {
    return endorseSourcePeer(peerEd25519Pub, infoHash, permitted);
  }

  /**
   * Whether a source endorsement can currently be written. The UI separately checks that the
   * transfer is seeding; this validates the source/hash, self-endorsement, dedup and energy gate.
   */
  public boolean canEndorseSourcePeer(byte[] peerEd25519Pub, byte[] infoHash) {
    return peerEd25519Pub != null
        && peerEd25519Pub.length == 32
        && infoHash != null
        && infoHash.length == 20
        && !java.util.Arrays.equals(peerEd25519Pub, ownerPub)
        && storeLoaded
        && lifecycle.getAsBoolean()
        && chain.availableEnergyAt(currentEpoch()) > 0
        && !chain.hasEndorsement(peerEd25519Pub, infoHash);
  }

  /** Explicitly endorse a distributed source after the user confirms a completed seed. */
  public boolean endorseSourcePeer(byte[] peerEd25519Pub, byte[] infoHash) {
    return endorseSourcePeer(peerEd25519Pub, infoHash, () -> true);
  }

  private boolean endorseSourcePeer(
      byte[] peerEd25519Pub, byte[] infoHash, BooleanSupplier permitted) {
    if (peerEd25519Pub == null
        || peerEd25519Pub.length != 32
        || infoHash == null
        || infoHash.length != 20
        || java.util.Arrays.equals(peerEd25519Pub, ownerPub)
        || chain.hasEndorsement(peerEd25519Pub, infoHash)
        || permitted == null) {
      return false;
    }
    if (!lifecycle.enter()) {
      return false;
    }
    boolean appended = false;
    try {
      peerEd25519Pub = peerEd25519Pub.clone();
      infoHash = infoHash.clone();
      if (!isPermitted(permitted)) {
        return false;
      }
      BitcoinBlockReference block = anchorBlock(permitted);
      if (block == null || !isPermitted(permitted)) {
        LOG.debug("Skipping endorsement: no confirmed Bitcoin block available");
        return false;
      }
      writeLock.lock();
      try {
        if (!isPermitted(permitted)) {
          return false;
        }
        if (block.epoch() > chain.currentEpoch()) {
          appendCommitment(block);
        }
        if (!isPermitted(permitted) || !canEndorseSourcePeer(peerEd25519Pub, infoHash)) {
          return false;
        }
        KarmaChainEntry endorsement;
        try {
          endorsement = chain.prepareEndorsement(peerEd25519Pub, infoHash, block, signingKey);
        } catch (IllegalStateException e) {
          LOG.debug("Endorsement rejected by chain: " + e.getMessage());
          return false;
        }
        appendPersistedFirst(endorsement);
        appended = true;
      } finally {
        writeLock.unlock();
      }
    } catch (Throwable t) {
      LOG.warn("KarmaChainWriter.onDownloadCompletedFromPeer failed", t);
    } finally {
      lifecycle.leave();
    }
    if (appended) {
      for (Runnable listener : endorsementListeners) {
        try {
          listener.run();
        } catch (RuntimeException e) {
          LOG.warn("Karma endorsement listener failed", e);
        }
      }
    }
    return appended;
  }

  /**
   * Runs {@code listener} on the endorsing thread after each endorsement this writer appends,
   * outside its lock. Listeners must not block; {@link KarmaChainCommitScheduler} queues a
   * publication.
   */
  public void addEndorsementListener(Runnable listener) {
    if (listener != null) {
      endorsementListeners.add(listener);
    }
  }

  /**
   * Unregisters a listener added with {@link #addEndorsementListener}; unknown listeners are
   * ignored.
   */
  public void removeEndorsementListener(Runnable listener) {
    endorsementListeners.remove(listener);
  }

  /**
   * The block to anchor a new entry to: {@link KarmaConstants#ANCHOR_DEPTH_BLOCKS} below the
   * Bitcoin tip, never the tip itself, which a reorganization can replace (IceBridge white paper
   * §11.3). Null when the tip or that block is unknown, or the writer was revoked while the tip was
   * read; the caller then writes nothing this time.
   */
  private BitcoinBlockReference anchorBlock(BooleanSupplier permitted) {
    long tip = blockSource.getChainTipHeight();
    long height = tip - KarmaConstants.ANCHOR_DEPTH_BLOCKS;
    if (tip < 0 || height < 0 || !isPermitted(permitted)) {
      return null;
    }
    BitcoinBlockReference block = blockSource.getBlock(height);
    if (block != null) {
      observe(block.epoch());
    }
    return block;
  }

  private boolean isPermitted(BooleanSupplier permitted) {
    return storeLoaded
        && lifecycle.getAsBoolean()
        && permitted.getAsBoolean()
        && !lifecycle.isClosed();
  }

  /** Non-waiting permanent revocation; does not close borrowed resources or interrupt providers. */
  @Override
  public void close() {
    lifecycle.close();
  }

  /** Worker-only bounded drain after close, including calls waiting to mutate the chain. */
  public boolean awaitStopped(long timeout, TimeUnit unit) throws InterruptedException {
    return lifecycle.awaitStopped(timeout, unit);
  }

  private void appendCommitment(BitcoinBlockReference block) {
    appendPersistedFirst(chain.prepareEpochCommitment(block, signingKey));
  }

  /**
   * Stores the entry, then adds it to the in-memory chain, so a failed write (which throws) leaves
   * memory and the store holding the same entries, and the next attempt re-signs from the stored
   * head. Callers hold {@link #writeLock}, so the chain can't move between the two steps.
   */
  private void appendPersistedFirst(KarmaChainEntry entry) {
    table.append(entry);
    chain.accept(entry);
  }
}
