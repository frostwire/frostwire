/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.search.relay;

import com.frostwire.search.relay.icebridge.IceBridgeMetrics;

/**
 * Holds the relay-stack wiring dependencies (localIndex, karmaCache, peerDirectory, identity,
 * searchTransport) needed by the LOCAL and DISTRIBUTED search engines.
 *
 * <p>Composed into only those two engines — the 14 web-scraping engines carry zero overhead. All
 * fields are volatile for cross-thread visibility (wired on a background thread, read on the search
 * thread).
 */
public final class RelaySearchWiring {

  private volatile LocalIndex localIndex;
  private volatile PeerKarmaCache karmaCache;
  private volatile PeerDirectory peerDirectory;
  private volatile IdentityKeys identity;
  private volatile DistributedSearchTransport searchTransport;
  private volatile KarmaChainWriter karmaChainWriter;
  private volatile ShareVisibilityPolicy visibility;
  private volatile IceBridgeMetrics transportMetrics;

  /** Returns the local shared-torrent index, or null while the relay stack is not wired. */
  public LocalIndex localIndex() {
    return localIndex;
  }

  /**
   * Sets the local shared-torrent index.
   *
   * @return this wiring, for chaining
   */
  public RelaySearchWiring localIndex(LocalIndex localIndex) {
    this.localIndex = localIndex;
    return this;
  }

  /** Returns the cache of remote peers' karma, or null while the relay stack is not wired. */
  public PeerKarmaCache karmaCache() {
    return karmaCache;
  }

  /**
   * Sets the cache of remote peers' karma.
   *
   * @return this wiring, for chaining
   */
  public RelaySearchWiring karmaCache(PeerKarmaCache karmaCache) {
    this.karmaCache = karmaCache;
    return this;
  }

  /** Returns the directory of known peers, or null while the relay stack is not wired. */
  public PeerDirectory peerDirectory() {
    return peerDirectory;
  }

  /**
   * Sets the directory of known peers.
   *
   * @return this wiring, for chaining
   */
  public RelaySearchWiring peerDirectory(PeerDirectory peerDirectory) {
    this.peerDirectory = peerDirectory;
    return this;
  }

  /** Returns the local node identity, or null while the relay stack is not wired. */
  public IdentityKeys identity() {
    return identity;
  }

  /**
   * Sets the local node identity.
   *
   * @return this wiring, for chaining
   */
  public RelaySearchWiring identity(IdentityKeys identity) {
    this.identity = identity;
    return this;
  }

  /**
   * The karma of the local identity ({@code ownPub}, its Ed25519 public key) as every karma
   * indicator shows a peer: {@link PeerDirectory#displayKarma}. Null while the relay stack is not
   * running. Walks the trust graph: call it off the main thread.
   */
  public DisplayKarma localKarma(byte[] ownPub) {
    return DisplayKarma.forPeer(peerDirectory, ownPub);
  }

  /**
   * The local identity's participation: the endorsements its karma chain has given, shown apart
   * from its karma (frostwire/frostwire#1416). Null while the relay stack is not running. Reads the
   * in-memory chain: call it off the main thread.
   */
  public Long localParticipation() {
    KarmaChainWriter writer = karmaChainWriter;
    return writer == null ? null : PeerKarmaCache.endorsementsGiven(writer.chain().entries());
  }

  /**
   * Returns the mesh transport used by distributed search, or null while the relay stack is not
   * running.
   */
  public DistributedSearchTransport searchTransport() {
    return searchTransport;
  }

  /**
   * Sets the mesh transport used by distributed search.
   *
   * @return this wiring, for chaining
   */
  public RelaySearchWiring searchTransport(DistributedSearchTransport searchTransport) {
    this.searchTransport = searchTransport;
    return this;
  }

  /** Returns the writer of the local karma chain, or null while the relay stack is not running. */
  public KarmaChainWriter karmaChainWriter() {
    return karmaChainWriter;
  }

  /**
   * Sets the writer of the local karma chain.
   *
   * @return this wiring, for chaining
   */
  public RelaySearchWiring karmaChainWriter(KarmaChainWriter writer) {
    this.karmaChainWriter = writer;
    return this;
  }

  /** Which shared transfers a local search may return; null returns every shared transfer. */
  public ShareVisibilityPolicy visibility() {
    return visibility;
  }

  /**
   * Sets the policy that decides which shared transfers a local search may return; null returns
   * every shared transfer.
   *
   * @return this wiring, for chaining
   */
  public RelaySearchWiring visibility(ShareVisibilityPolicy visibility) {
    this.visibility = visibility;
    return this;
  }

  /** The IceBridge transport's metrics, for the relay status tools; null while not running. */
  public IceBridgeMetrics transportMetrics() {
    return transportMetrics;
  }

  /**
   * Sets the IceBridge transport metrics.
   *
   * @return this wiring, for chaining
   */
  public RelaySearchWiring transportMetrics(IceBridgeMetrics metrics) {
    this.transportMetrics = metrics;
    return this;
  }
}
