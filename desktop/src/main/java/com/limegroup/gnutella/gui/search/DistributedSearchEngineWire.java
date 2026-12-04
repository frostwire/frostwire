/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.search;

import com.frostwire.search.relay.DistributedSearchTransport;
import com.frostwire.search.relay.IdentityKeys;
import com.frostwire.search.relay.KarmaDisplayCache;
import com.frostwire.search.relay.LocalIndex;
import com.frostwire.search.relay.PeerDirectory;
import com.frostwire.search.relay.RelaySearchWiring;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import javax.swing.SwingUtilities;

/**
 * Tiny installer that wires the user-facing DISTRIBUTED search engine.
 *
 * <p>All four dependencies must be installed before the engine reports itself as ready: a {@link
 * LocalIndex} for the local half of the search, a {@link PeerDirectory} for authenticated peers,
 * the node's {@link IdentityKeys} for signing requests, and a {@link DistributedSearchTransport}
 * for sending and receiving payloads over IceBridge.
 */
public final class DistributedSearchEngineWire {
  private static volatile PeerDirectory peerDirectoryRef;

  /**
   * Karma of the peers behind distributed results, for the search table: loaded on {@link
   * DesktopParallelExecutor}, listeners on the EDT.
   */
  private static final KarmaDisplayCache KARMA_DISPLAY =
      new KarmaDisplayCache(
          DistributedSearchEngineWire::getPeerDirectory,
          DesktopParallelExecutor::execute,
          SwingUtilities::invokeLater);

  private DistributedSearchEngineWire() {}

  /**
   * Installs the four dependencies on the Distributed engine's wiring and clears the cached karma
   * values of the previous stack. Called when the relay stack starts; replaces any earlier wiring.
   *
   * @param localIndex the local half of the search
   * @param peerDirectory the directory of authenticated peers, also returned by {@link
   *     #getPeerDirectory()}
   * @param identity the node's signing keys for search requests
   * @param transport the IceBridge transport that sends and receives search payloads
   * @throws IllegalArgumentException if any argument is {@code null}
   */
  public static synchronized void wire(
      LocalIndex localIndex,
      PeerDirectory peerDirectory,
      IdentityKeys identity,
      DistributedSearchTransport transport) {
    if (localIndex == null) {
      throw new IllegalArgumentException("localIndex is null");
    }
    if (peerDirectory == null) {
      throw new IllegalArgumentException("peerDirectory is null");
    }
    if (identity == null) {
      throw new IllegalArgumentException("identity is null");
    }
    if (transport == null) {
      throw new IllegalArgumentException("transport is null");
    }
    DesktopSearchEngines.distributed()
        .localIndex(localIndex)
        .peerDirectory(peerDirectory)
        .identity(identity)
        .searchTransport(transport);
    peerDirectoryRef = peerDirectory;
    KARMA_DISPLAY.clear();
  }

  /** Clear only the wiring owned by the stopping stack, never a replacement's transport. */
  public static synchronized void unwire(DistributedSearchTransport transport) {
    RelaySearchWiring distributed = DesktopSearchEngines.distributed();
    if (transport != null && distributed.searchTransport() == transport) {
      distributed.searchTransport(null).identity(null).peerDirectory(null).localIndex(null);
      peerDirectoryRef = null;
      KARMA_DISPLAY.clear();
    }
  }

  /**
   * Returns the peer directory installed by {@link #wire}, or {@code null} while no relay stack is
   * wired.
   */
  public static PeerDirectory getPeerDirectory() {
    return peerDirectoryRef;
  }

  /** The karma shown on distributed search results; {@code get} never blocks the EDT. */
  public static KarmaDisplayCache karmaDisplay() {
    return KARMA_DISPLAY;
  }
}
