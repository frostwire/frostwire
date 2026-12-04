/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge;

import com.frostwire.util.Logger;

/**
 * Configurable fan-out and hop limits for IceBridge mesh and distributed search.
 *
 * <p><b>Production shape:</b> hybrid network of <em>high-speed EC2 IceBridge hubs</em> we operate
 * (fat backbone) plus FrostWire clients as leaves. Unlike residential LimeWire ultrapeers, EC2 hubs
 * are not uplink-starved, so N can stay high for mesh coverage while auto-research tunes M/TTLs for
 * hit-rate vs last-hop cost.
 *
 * <p>Compiled defaults start from the LimeWire ultrapeer baseline (NUM_CONNECTIONS=32,
 * MAX_LEAVES=30, SOFT_MAX=3) and can be replaced by {@link #applyHybridEc2Profile()} after
 * benchmark research, or by remote config via {@link #applyRemote}.
 *
 * <p>Env: {@code ICEBRIDGE_MESH_FANOUT}, {@code ICEBRIDGE_SEARCH_PEER_FANOUT}, {@code
 * ICEBRIDGE_MESH_HOP_TTL}, {@code ICEBRIDGE_SEARCH_TTL}, {@code ICEBRIDGE_SOFT_MAX}, {@code
 * ICEBRIDGE_LEAF_UP_CONNECTIONS}.
 */
public final class IceBridgeTopology {

  private static final Logger LOG = Logger.getLogger(IceBridgeTopology.class);

  /**
   * N — max IceBridge peers for mesh RELAY broadcast. Hybrid EC2 research default (small fat hub
   * fleet; full coverage with N≪32). Winner of the budget scan near the Pareto front with common
   * random numbers (N=6 M=8 meshTTL=3 searchTTL=2 softMax=3 leafUPs=3; 258 mesh + 72 search
   * worst-case). LimeWire ultrapeer baseline was 32 ({@link #LIMEWIRE_MESH_FANOUT}).
   */
  public static final int DEFAULT_MESH_BROADCAST_FANOUT = 6;

  /**
   * M — max FrostWire peers queried / forwarded per search hop. Budget scan keeps M=8 near the
   * Pareto front (72 search requests worst-case at TTL=2 vs ~32k at M=30 TTL=3).
   */
  public static final int DEFAULT_SEARCH_PEER_FANOUT = 8;

  /** Intermediate IceBridge hops for mesh RELAY (SOFT_MAX horizon). */
  public static final int DEFAULT_MESH_HOP_TTL = 3;

  /** Dual-envelope search hop TTL (app layer). */
  public static final int DEFAULT_SEARCH_TTL = 2;

  /** How many IceBridge hubs a FrostWire client multi-homes to. */
  public static final int DEFAULT_LEAF_ULTRAPEER_CONNECTIONS = 3;

  /** Soft-max: if hops + remaining_ttl &gt; softMax, clamp remaining. */
  public static final int DEFAULT_SOFT_MAX = 3;

  /** LimeWire ConnectionSettings.NUM_CONNECTIONS. */
  public static final int LIMEWIRE_MESH_FANOUT = 32;

  /** LimeWire UltrapeerSettings.MAX_LEAVES. */
  public static final int LIMEWIRE_SEARCH_PEER_FANOUT = 30;

  /** LimeWire-baseline mesh RELAY hop TTL (3). */
  public static final int LIMEWIRE_MESH_HOP_TTL = 3;

  /** LimeWire-baseline search hop TTL (3). */
  public static final int LIMEWIRE_SEARCH_TTL = 3;

  /** LimeWire-baseline soft-max horizon (3). */
  public static final int LIMEWIRE_SOFT_MAX = 3;

  /** LimeWire-baseline number of hubs a leaf attaches to (3). */
  public static final int LIMEWIRE_LEAF_UP_CONNECTIONS = 3;

  /** LimeWire remote ceilings (NUM_CONNECTIONS / MAX_LEAVES max 96). */
  public static final int MAX_MESH_BROADCAST_FANOUT = 96;

  /**
   * Upper clamp for M, the peers queried per search hop (96, as {@link
   * #MAX_MESH_BROADCAST_FANOUT}).
   */
  public static final int MAX_SEARCH_PEER_FANOUT = 96;

  /**
   * Classic Gnutella query TTL. The wire path budget is 8 ({@code
   * RemoteSearchRequest.MAX_PATH_LENGTH}), so 7 is the deepest hop count a request can actually
   * travel. Mesh RELAY flood stays on the shorter {@link #DEFAULT_MESH_HOP_TTL}: that path has no
   * per-query dedup and must not inherit this horizon.
   */
  public static final int GNUTELLA_SEARCH_TTL = 7;

  /**
   * Ultrapeer degree (Gnutella {@code NUM_CONNECTIONS}). BOTH and FORWARDER nodes — the ones that
   * can accept inbound sessions — forward a search to at most this many other powerful peers per
   * hop.
   */
  public static final int ULTRAPEER_FANOUT = LIMEWIRE_MESH_FANOUT;

  /** A leaf tries to keep at least this many sessions to powerful nodes. */
  public static final int LEAF_MIN_UPLINKS = 3;

  /** A leaf never opens more than this many sessions to powerful nodes. */
  public static final int LEAF_MAX_UPLINKS = 6;

  /** LimeWire dynamic query max TTL was 6; classic Gnutella used 7. */
  public static final int MAX_MESH_HOP_TTL = 6;

  /** Upper clamp for the search hop TTL: {@link #GNUTELLA_SEARCH_TTL}. */
  public static final int MAX_SEARCH_TTL = GNUTELLA_SEARCH_TTL;

  /** Upper clamp for the soft-max horizon: {@link #GNUTELLA_SEARCH_TTL}. */
  public static final int MAX_SOFT_MAX = GNUTELLA_SEARCH_TTL;

  private static final IceBridgeTopology INSTANCE = new IceBridgeTopology();

  private volatile int meshBroadcastFanout = DEFAULT_MESH_BROADCAST_FANOUT;
  private volatile int searchPeerFanout = DEFAULT_SEARCH_PEER_FANOUT;
  private volatile int meshHopTtl = DEFAULT_MESH_HOP_TTL;
  private volatile int searchTtl = DEFAULT_SEARCH_TTL;
  private volatile int softMax = DEFAULT_SOFT_MAX;
  private volatile int leafUltrapeerConnections = DEFAULT_LEAF_ULTRAPEER_CONNECTIONS;

  /** Set by {@link #applyForRole}; false until a process declares its role. */
  private volatile boolean roleApplied;

  private volatile boolean ultrapeer;

  private IceBridgeTopology() {
    meshBroadcastFanout =
        clamp(
            envInt("ICEBRIDGE_MESH_FANOUT", DEFAULT_MESH_BROADCAST_FANOUT),
            1,
            MAX_MESH_BROADCAST_FANOUT);
    searchPeerFanout =
        clamp(
            envInt("ICEBRIDGE_SEARCH_PEER_FANOUT", DEFAULT_SEARCH_PEER_FANOUT),
            1,
            MAX_SEARCH_PEER_FANOUT);
    meshHopTtl = clamp(envInt("ICEBRIDGE_MESH_HOP_TTL", DEFAULT_MESH_HOP_TTL), 1, MAX_MESH_HOP_TTL);
    searchTtl = clamp(envInt("ICEBRIDGE_SEARCH_TTL", DEFAULT_SEARCH_TTL), 1, MAX_SEARCH_TTL);
    softMax = clamp(envInt("ICEBRIDGE_SOFT_MAX", DEFAULT_SOFT_MAX), 1, MAX_SOFT_MAX);
    leafUltrapeerConnections =
        clamp(envInt("ICEBRIDGE_LEAF_UP_CONNECTIONS", DEFAULT_LEAF_ULTRAPEER_CONNECTIONS), 1, 16);
  }

  /** Returns the process-wide topology instance whose limits all IceBridge components read. */
  public static IceBridgeTopology get() {
    return INSTANCE;
  }

  /** Max other IceBridge peers for mesh RELAY flood (N). */
  public int meshBroadcastFanout() {
    return meshBroadcastFanout;
  }

  /** Max FrostWire peers per search query / hop (M). */
  public int searchPeerFanout() {
    return searchPeerFanout;
  }

  /** Default hop TTL for mesh RELAY frames. */
  public int meshHopTtl() {
    return meshHopTtl;
  }

  /** Default dual-envelope search TTL. */
  public int searchTtl() {
    return searchTtl;
  }

  /** Soft max horizon (LimeWire {@code SOFT_MAX}): hops + remaining_ttl should not exceed this. */
  public int softMax() {
    return softMax;
  }

  /**
   * Leaf attachments to ultrapeer-class IceBridges (the max, never below {@link #LEAF_MIN_UPLINKS}
   * once a role is applied).
   */
  public int leafUltrapeerConnections() {
    return leafUltrapeerConnections;
  }

  /** Minimum powerful-node sessions a leaf should hold when that many exist. */
  public int leafMinUplinks() {
    return LEAF_MIN_UPLINKS;
  }

  /**
   * True after {@link #applyForRole} for a CLIENT. Originators then address their few ultrapeer
   * uplinks instead of a wide peer sample.
   */
  public boolean leafUplinkMode() {
    return roleApplied && !ultrapeer;
  }

  /** BOTH and FORWARDER accept inbound sessions and forward like ultrapeers. */
  public static boolean isUltrapeer(IceBridgeConfig.Role role) {
    return role == IceBridgeConfig.Role.BOTH || role == IceBridgeConfig.Role.FORWARDER;
  }

  /**
   * Sessions to keep warm: 32 for an ultrapeer mesh, {@link #LEAF_MAX_UPLINKS} for a leaf. A leaf
   * with fewer than {@link #LEAF_MIN_UPLINKS} known hubs warms every hub it has.
   */
  public static int uplinkDegree(IceBridgeConfig.Role role) {
    return isUltrapeer(role) ? ULTRAPEER_FANOUT : LEAF_MAX_UPLINKS;
  }

  /**
   * Role profile. Ultrapeers (BOTH, FORWARDER) forward to {@link #ULTRAPEER_FANOUT} peers with a
   * Gnutella search horizon of {@link #GNUTELLA_SEARCH_TTL}. Leaves keep a small mesh flood and
   * address at most {@link #LEAF_MAX_UPLINKS} powerful nodes. Mesh flood TTL is left unchanged:
   * unknown-target RELAY floods are not search queries.
   *
   * <p>An explicit {@code ICEBRIDGE_*} env/property already applied by the constructor is preserved
   * ({@code applyRemote} treats {@code <= 0} as "leave unchanged").
   */
  public void applyForRole(IceBridgeConfig.Role role) {
    boolean ultra = isUltrapeer(role);
    applyRemote(
        envPresent("ICEBRIDGE_MESH_FANOUT")
            ? 0
            : (ultra ? ULTRAPEER_FANOUT : DEFAULT_MESH_BROADCAST_FANOUT),
        envPresent("ICEBRIDGE_SEARCH_PEER_FANOUT")
            ? 0
            : (ultra ? ULTRAPEER_FANOUT : LEAF_MAX_UPLINKS),
        0,
        envPresent("ICEBRIDGE_SEARCH_TTL") ? 0 : GNUTELLA_SEARCH_TTL,
        envPresent("ICEBRIDGE_SOFT_MAX") ? 0 : GNUTELLA_SEARCH_TTL,
        envPresent("ICEBRIDGE_LEAF_UP_CONNECTIONS") ? 0 : LEAF_MAX_UPLINKS);
    this.ultrapeer = ultra;
    this.roleApplied = true;
  }

  /**
   * LimeWire soft-max clamp: given hops already consumed and a requested remaining TTL, return the
   * allowed remaining TTL.
   */
  public int clampRemainingTtl(int hopsSoFar, int requestedRemainingTtl) {
    if (requestedRemainingTtl <= 0) {
      return 0;
    }
    int hops = Math.max(0, hopsSoFar);
    int req = requestedRemainingTtl;
    int sm = softMax;
    if (hops + req > sm) {
      return Math.max(0, sm - hops);
    }
    return req;
  }

  /**
   * Apply live limits (e.g. from remote config / SIMPP analog). Pass {@code <= 0} to leave a field
   * unchanged.
   */
  public void applyRemote(int meshFanout, int searchPeerFanout, int meshHopTtl, int searchTtl) {
    applyRemote(meshFanout, searchPeerFanout, meshHopTtl, searchTtl, 0, 0);
  }

  /**
   * Applies live limits, each clamped to its {@code MAX_*} ceiling, and logs the result. Fields
   * passed as 0 or less are left unchanged.
   *
   * @param meshFanout N, peers for a mesh RELAY flood
   * @param searchPeerFanout M, peers per search hop
   * @param meshHopTtl hop TTL of mesh RELAY frames
   * @param searchTtl search hop TTL
   * @param softMax hops plus remaining TTL clamp
   * @param leafUpConnections hubs a leaf attaches to, at most 16
   */
  public void applyRemote(
      int meshFanout,
      int searchPeerFanout,
      int meshHopTtl,
      int searchTtl,
      int softMax,
      int leafUpConnections) {
    if (meshFanout > 0) {
      this.meshBroadcastFanout = clamp(meshFanout, 1, MAX_MESH_BROADCAST_FANOUT);
    }
    if (searchPeerFanout > 0) {
      this.searchPeerFanout = clamp(searchPeerFanout, 1, MAX_SEARCH_PEER_FANOUT);
    }
    if (meshHopTtl > 0) {
      this.meshHopTtl = clamp(meshHopTtl, 1, MAX_MESH_HOP_TTL);
    }
    if (searchTtl > 0) {
      this.searchTtl = clamp(searchTtl, 1, MAX_SEARCH_TTL);
    }
    if (softMax > 0) {
      this.softMax = clamp(softMax, 1, MAX_SOFT_MAX);
    }
    if (leafUpConnections > 0) {
      this.leafUltrapeerConnections = clamp(leafUpConnections, 1, 16);
    }
    LOG.info(
        "IceBridgeTopology applied: N(mesh)="
            + this.meshBroadcastFanout
            + " M(searchPeers)="
            + this.searchPeerFanout
            + " meshHopTtl="
            + this.meshHopTtl
            + " searchTtl="
            + this.searchTtl
            + " softMax="
            + this.softMax
            + " leafUPs="
            + this.leafUltrapeerConnections);
  }

  /** Force LimeWire ultrapeer profile (residential-supernode baseline). */
  public void applyLimeWireUltrapeerProfile() {
    applyRemote(
        LIMEWIRE_MESH_FANOUT,
        LIMEWIRE_SEARCH_PEER_FANOUT,
        LIMEWIRE_MESH_HOP_TTL,
        LIMEWIRE_SEARCH_TTL,
        LIMEWIRE_SOFT_MAX,
        LIMEWIRE_LEAF_UP_CONNECTIONS);
  }

  /**
   * Hybrid EC2 hub profile: the always-on, well-provisioned forwarders we operate (standalone cloud
   * nodes) run full ultrapeer fanout, while leaves use the lean {@code DEFAULT_*} budget profile
   * above. Standalone FORWARDER processes apply this automatically for topology keys not set in the
   * environment (see {@code IceBridgeConfig.fromEnv}).
   *
   * <p>N={@value #HYBRID_EC2_MESH_FANOUT}, M={@value #HYBRID_EC2_SEARCH_PEER_FANOUT}.
   */
  public static final int HYBRID_EC2_MESH_FANOUT = LIMEWIRE_MESH_FANOUT;

  /** Search peer fanout M of the hybrid EC2 hub profile, the LimeWire value 30. */
  public static final int HYBRID_EC2_SEARCH_PEER_FANOUT = LIMEWIRE_SEARCH_PEER_FANOUT;

  /** Mesh RELAY hop TTL of the hybrid EC2 hub profile, the LimeWire value 3. */
  public static final int HYBRID_EC2_MESH_HOP_TTL = LIMEWIRE_MESH_HOP_TTL;

  /** Search hop TTL of the hybrid EC2 hub profile, the LimeWire value 3. */
  public static final int HYBRID_EC2_SEARCH_TTL = LIMEWIRE_SEARCH_TTL;

  /** Soft-max horizon of the hybrid EC2 hub profile, the LimeWire value 3. */
  public static final int HYBRID_EC2_SOFT_MAX = LIMEWIRE_SOFT_MAX;

  /** Leaf hub attachments of the hybrid EC2 hub profile, the LimeWire value 3. */
  public static final int HYBRID_EC2_LEAF_UP_CONNECTIONS = LIMEWIRE_LEAF_UP_CONNECTIONS;

  /**
   * Applies the {@code HYBRID_EC2_*} limits (full ultrapeer fanout) in one step, as {@link
   * #applyRemote(int, int, int, int, int, int)} does.
   */
  public void applyHybridEc2Profile() {
    applyRemote(
        HYBRID_EC2_MESH_FANOUT,
        HYBRID_EC2_SEARCH_PEER_FANOUT,
        HYBRID_EC2_MESH_HOP_TTL,
        HYBRID_EC2_SEARCH_TTL,
        HYBRID_EC2_SOFT_MAX,
        HYBRID_EC2_LEAF_UP_CONNECTIONS);
  }

  /**
   * Worst-case mesh RELAY packet upper bound for one unknown-target flood on an infinite tree (no
   * overlap). Real meshes are much smaller.
   */
  public static long worstCaseMeshPackets(int n, int hopTtl) {
    if (n <= 0 || hopTtl <= 0) {
      return 0;
    }
    long total = 0;
    long layer = 1;
    for (int d = 0; d < hopTtl; d++) {
      if (layer > Long.MAX_VALUE / Math.max(1, n)) {
        return Long.MAX_VALUE;
      }
      layer = d == 0 ? n : layer * n;
      if (total > Long.MAX_VALUE - layer) {
        return Long.MAX_VALUE;
      }
      total += layer;
    }
    return total;
  }

  /** Worst-case FrostWire peers that receive a search (path-pruned tree). */
  public static long worstCaseSearchPeers(int m, int searchTtl) {
    if (m <= 0 || searchTtl <= 0) {
      return 0;
    }
    long total = m;
    long layer = m;
    for (int d = 1; d < searchTtl; d++) {
      long branching = Math.max(1, m - 1);
      if (layer > Long.MAX_VALUE / branching) {
        return Long.MAX_VALUE;
      }
      layer = layer * branching;
      if (total > Long.MAX_VALUE - layer) {
        return Long.MAX_VALUE;
      }
      total += layer;
    }
    return total;
  }

  /** Reset to compiled hybrid-EC2 research defaults (tests). */
  public void resetToDefaults() {
    meshBroadcastFanout = DEFAULT_MESH_BROADCAST_FANOUT;
    searchPeerFanout = DEFAULT_SEARCH_PEER_FANOUT;
    meshHopTtl = DEFAULT_MESH_HOP_TTL;
    searchTtl = DEFAULT_SEARCH_TTL;
    softMax = DEFAULT_SOFT_MAX;
    leafUltrapeerConnections = DEFAULT_LEAF_ULTRAPEER_CONNECTIONS;
    roleApplied = false;
    ultrapeer = false;
  }

  private static int clamp(int v, int lo, int hi) {
    return Math.max(lo, Math.min(hi, v));
  }

  private static boolean envPresent(String key) {
    String v = System.getenv(key);
    if (v == null || v.isEmpty()) {
      v = System.getProperty(key);
    }
    return v != null && !v.isEmpty();
  }

  private static int envInt(String key, int def) {
    String v = System.getenv(key);
    if (v == null || v.isEmpty()) {
      v = System.getProperty(key);
    }
    if (v == null || v.isEmpty()) {
      return def;
    }
    try {
      return Integer.parseInt(v.trim());
    } catch (NumberFormatException e) {
      return def;
    }
  }
}
