/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge;

import java.io.File;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable configuration for an IceBridge servent.
 *
 * <p>IceBridge can run as a local daemon controlled by FrostWire, as a cloud forwarder that helps
 * NAT-restricted peers, or as a development embedded instance. All network ports, role flags, and
 * resource limits are captured here.
 */
public final class IceBridgeConfig {

  /** Roles a servent can advertise. */
  public enum Role {
    /** Can receive incoming rUDP associations and forward traffic. */
    FORWARDER,
    /** Only initiates outgoing associations; routes through forwarders. */
    CLIENT,
    /** Both roles. */
    BOTH
  }

  private final String host;
  private final int rudpPort;
  private final int relayPort;
  private final int controlHttpPort;
  private final Role role;
  private final File identityFile;
  private final int maxPeers;
  private final int maxSessions;
  private final long peerTtlSec;
  private final double maxQpsPerKey;
  private final boolean bootstrap;
  private final boolean dhtEnabled;
  private final File authTokensFile;

  /** Default cap on concurrent rUDP sessions per node (cheap UDP state). */
  public static final int DEFAULT_MAX_SESSIONS = 1024;

  /** Conservative startup cap; larger deployments require measured resource budgets. */
  public static final int CLOUD_MAX_SESSIONS = DEFAULT_MAX_SESSIONS;

  /**
   * Creates a config with the standalone-forwarder marker relay port ({@code RELAY_LISTEN_PORT}),
   * {@link #DEFAULT_MAX_SESSIONS}, no embedded DHT and the default token file.
   *
   * @param host bind address; null means {@code 0.0.0.0}
   * @param rudpPort UDP mesh port; 0 lets the OS pick one
   * @param controlHttpPort control API TCP port; 0 binds a free one
   * @param role advertised role; null means {@link Role#CLIENT}
   * @param identityFile Ed25519 identity file, may be null for the server's default
   * @param maxPeers cap on tracked peers, must be positive
   * @param peerTtlSec seconds a peer may stay silent before the janitor evicts it, must be positive
   * @param maxQpsPerKey per public key request rate limit, must be finite and positive
   * @param bootstrap whether to also announce on the bootstrap DHT topic
   * @throws IllegalArgumentException if a port is negative or above 65535 or a limit is not
   *     positive
   */
  public IceBridgeConfig(
      String host,
      int rudpPort,
      int controlHttpPort,
      Role role,
      File identityFile,
      int maxPeers,
      long peerTtlSec,
      double maxQpsPerKey,
      boolean bootstrap) {
    this(
        host,
        rudpPort,
        com.frostwire.search.relay.RelayConstants.RELAY_LISTEN_PORT,
        controlHttpPort,
        role,
        identityFile,
        maxPeers,
        DEFAULT_MAX_SESSIONS,
        peerTtlSec,
        maxQpsPerKey,
        bootstrap,
        false,
        null);
  }

  /**
   * Creates a config with an explicit relay port and token file, {@link #DEFAULT_MAX_SESSIONS} and
   * no embedded DHT. Parameters are as in the full constructor.
   *
   * @param relayPort legacy TCP search port; only whether it is above 0 matters, see {@link
   *     #relayPort()}
   * @param authTokensFile bearer token file, null means {@code icebridge-tokens.txt}
   * @throws IllegalArgumentException if a port is negative or above 65535 or a limit is not
   *     positive
   */
  public IceBridgeConfig(
      String host,
      int rudpPort,
      int relayPort,
      int controlHttpPort,
      Role role,
      File identityFile,
      int maxPeers,
      long peerTtlSec,
      double maxQpsPerKey,
      boolean bootstrap,
      File authTokensFile) {
    this(
        host,
        rudpPort,
        relayPort,
        controlHttpPort,
        role,
        identityFile,
        maxPeers,
        DEFAULT_MAX_SESSIONS,
        peerTtlSec,
        maxQpsPerKey,
        bootstrap,
        false,
        authTokensFile);
  }

  /**
   * Creates a fully specified config, validating every number.
   *
   * @param host bind address; null means {@code 0.0.0.0}
   * @param rudpPort UDP mesh port, 0 lets the OS pick one
   * @param relayPort legacy TCP search port, 0 marks embedder mode, see {@link #relayPort()}
   * @param controlHttpPort control API TCP port, 0 binds a free one
   * @param role advertised role; null means {@link Role#CLIENT}
   * @param identityFile Ed25519 identity file, may be null for the server's default
   * @param maxPeers cap on tracked peers, must be positive
   * @param maxSessions cap on concurrent rUDP sessions, must be positive
   * @param peerTtlSec seconds a peer may stay silent before eviction, positive and small enough to
   *     convert to milliseconds
   * @param maxQpsPerKey per public key request rate limit, must be finite and positive
   * @param bootstrap whether to also announce on the bootstrap DHT topic
   * @param dhtEnabled whether the standalone server embeds a DHT session and announces
   * @param authTokensFile bearer token file, null means {@code icebridge-tokens.txt}
   * @throws IllegalArgumentException if a port is outside 0..65535 or a limit is not positive
   */
  public IceBridgeConfig(
      String host,
      int rudpPort,
      int relayPort,
      int controlHttpPort,
      Role role,
      File identityFile,
      int maxPeers,
      int maxSessions,
      long peerTtlSec,
      double maxQpsPerKey,
      boolean bootstrap,
      boolean dhtEnabled,
      File authTokensFile) {
    this.host = Objects.requireNonNullElse(host, "0.0.0.0");
    this.rudpPort = requirePositiveOrZero(rudpPort, "rudpPort");
    this.relayPort = requirePositiveOrZero(relayPort, "relayPort");
    this.controlHttpPort = requirePositiveOrZero(controlHttpPort, "controlHttpPort");
    if (rudpPort > 65535 || relayPort > 65535 || controlHttpPort > 65535) {
      throw new IllegalArgumentException("ports must be <= 65535");
    }
    this.role = Objects.requireNonNullElse(role, Role.CLIENT);
    this.identityFile = identityFile;
    this.maxPeers = requirePositive(maxPeers, "maxPeers");
    this.maxSessions = requirePositive(maxSessions, "maxSessions");
    this.peerTtlSec = requirePositive(peerTtlSec, "peerTtlSec");
    if (peerTtlSec > Long.MAX_VALUE / 1000) {
      throw new IllegalArgumentException("peerTtlSec exceeds millisecond range");
    }
    this.maxQpsPerKey = requirePositive(maxQpsPerKey, "maxQpsPerKey");
    this.bootstrap = bootstrap;
    this.dhtEnabled = dhtEnabled;
    this.authTokensFile =
        authTokensFile != null ? authTokensFile : new File("icebridge-tokens.txt");
  }

  /** Returns the address the rUDP and control sockets bind to, never null. */
  public String host() {
    return host;
  }

  /** Returns the configured UDP mesh port; 0 means the OS picks one when the server starts. */
  public int rudpPort() {
    return rudpPort;
  }

  /**
   * Returns the legacy TCP relay port. The TCP identity/search port no longer exists; the server
   * only tests whether it is above 0, which marks a standalone forwarder (it then runs the search
   * relay app) as opposed to embedder mode (0, the parent process owns the search protocol).
   */
  public int relayPort() {
    return relayPort;
  }

  /**
   * The configured control API port; 0 binds a free one, read with {@link
   * IceBridgeServer#controlPort()} after start.
   */
  public int controlHttpPort() {
    return controlHttpPort;
  }

  /** Returns the advertised role, never null. */
  public Role role() {
    return role;
  }

  /** Returns the Ed25519 identity file, or null when the server should use its default. */
  public File identityFile() {
    return identityFile;
  }

  /** Returns the maximum number of peers the registry tracks, always positive. */
  public int maxPeers() {
    return maxPeers;
  }

  /** Returns the cap on concurrent rUDP sessions, always positive. */
  public int maxSessions() {
    return maxSessions;
  }

  /**
   * Returns how many seconds a peer may stay silent before the janitor evicts it, always positive.
   */
  public long peerTtlSec() {
    return peerTtlSec;
  }

  /**
   * Returns the per-public-key request rate (requests per second) enforced by the peer registry's
   * rate limiter, always positive.
   */
  public double maxQpsPerKey() {
    return maxQpsPerKey;
  }

  /**
   * Returns whether the DHT advertiser also announces on the bootstrap topic, used only when {@link
   * #dhtEnabled()} is true.
   */
  public boolean bootstrap() {
    return bootstrap;
  }

  /**
   * When true, standalone IceBridge starts an embedded DHT session and announces under
   * relay/bootstrap topics. Default false for in-process / test builders (desktop/Android already
   * advertise via BTEngine). Standalone {@link #fromEnv()} defaults this on for FORWARDER/BOTH.
   */
  public boolean dhtEnabled() {
    return dhtEnabled;
  }

  /**
   * Returns the file holding the control API bearer tokens, one per line; never null (defaults to
   * {@code icebridge-tokens.txt}).
   */
  public File authTokensFile() {
    return authTokensFile;
  }

  /**
   * Returns whether this role accepts incoming associations: true for {@link Role#FORWARDER} and
   * {@link Role#BOTH}, false for {@link Role#CLIENT}.
   */
  public boolean canAcceptIncoming() {
    return role == Role.FORWARDER || role == Role.BOTH;
  }

  /** Default config for a local daemon controlled by FrostWire (binds publicly by default). */
  public static IceBridgeConfig localDefaults() {
    return newBuilder()
        .host("0.0.0.0")
        .rudpPort(0)
        .controlHttpPort(8797)
        .role(Role.BOTH)
        .maxPeers(1000)
        .peerTtlSec(120)
        .maxQpsPerKey(5.0)
        .build();
  }

  /** Default config for a headless cloud forwarder. */
  public static IceBridgeConfig cloudDefaults() {
    return newBuilder()
        .rudpPort(6889)
        .controlHttpPort(8081)
        .role(Role.FORWARDER)
        .maxPeers(10000)
        .peerTtlSec(120)
        .maxQpsPerKey(10.0)
        .bootstrap(true)
        .dhtEnabled(true)
        .build();
  }

  /** Returns a new builder holding the client defaults (see {@link Builder}). */
  public static Builder newBuilder() {
    return new Builder();
  }

  /**
   * Mutable builder for {@link IceBridgeConfig}; defaults are role {@code CLIENT}, 1000 peers, a
   * 120 second peer TTL, 5 queries per second per key and no DHT. Not thread-safe.
   */
  public static final class Builder {
    private String host = "0.0.0.0";
    private int rudpPort;
    private int relayPort = com.frostwire.search.relay.RelayConstants.RELAY_LISTEN_PORT;
    private int controlHttpPort;
    private Role role = Role.CLIENT;
    private File identityFile;
    private int maxPeers = 1000;
    private int maxSessions = DEFAULT_MAX_SESSIONS;
    private long peerTtlSec = 120;
    private double maxQpsPerKey = 5.0;
    private boolean bootstrap;
    private boolean dhtEnabled;
    private File authTokensFile;

    private Builder() {}

    /** Sets the bind address; null is replaced by {@code 0.0.0.0} at build time. */
    public Builder host(String host) {
      this.host = host;
      return this;
    }

    /** Sets the UDP mesh port; 0 lets the OS pick one. */
    public Builder rudpPort(int rudpPort) {
      this.rudpPort = rudpPort;
      return this;
    }

    /**
     * Sets the legacy TCP relay port; 0 selects embedder mode, see {@link
     * IceBridgeConfig#relayPort()}.
     */
    public Builder relayPort(int relayPort) {
      this.relayPort = relayPort;
      return this;
    }

    /**
     * The control API port. 0 binds a free port when the server starts, which {@link
     * IceBridgeServer#controlPort()} then reports: picking a free port first and binding it later
     * races any other process for it (GitHub #1424).
     */
    public Builder controlHttpPort(int controlHttpPort) {
      this.controlHttpPort = controlHttpPort;
      return this;
    }

    /** Sets the advertised role; null is replaced by {@link Role#CLIENT} at build time. */
    public Builder role(Role role) {
      this.role = role;
      return this;
    }

    /** Sets the Ed25519 identity file; null lets the server choose its default. */
    public Builder identityFile(File identityFile) {
      this.identityFile = identityFile;
      return this;
    }

    /** Sets the cap on tracked peers; must be positive when built. */
    public Builder maxPeers(int maxPeers) {
      this.maxPeers = maxPeers;
      return this;
    }

    /** Sets the cap on concurrent rUDP sessions; must be positive when built. */
    public Builder maxSessions(int maxSessions) {
      this.maxSessions = maxSessions;
      return this;
    }

    /** Sets the silent-peer eviction TTL in seconds; must be positive when built. */
    public Builder peerTtlSec(long peerTtlSec) {
      this.peerTtlSec = peerTtlSec;
      return this;
    }

    /** Sets the per-key request rate limit in queries per second; must be finite and positive. */
    public Builder maxQpsPerKey(double maxQpsPerKey) {
      this.maxQpsPerKey = maxQpsPerKey;
      return this;
    }

    /** Sets whether the DHT advertiser also announces on the bootstrap topic. */
    public Builder bootstrap(boolean bootstrap) {
      this.bootstrap = bootstrap;
      return this;
    }

    /** Sets whether a standalone server embeds a DHT session and announces on it. */
    public Builder dhtEnabled(boolean dhtEnabled) {
      this.dhtEnabled = dhtEnabled;
      return this;
    }

    /** Sets the bearer token file; null means {@code icebridge-tokens.txt}. */
    public Builder authTokensFile(File authTokensFile) {
      this.authTokensFile = authTokensFile;
      return this;
    }

    /**
     * Validates the settings and builds the immutable config.
     *
     * @throws IllegalArgumentException if a port is outside 0..65535 or a limit is not positive
     */
    public IceBridgeConfig build() {
      return new IceBridgeConfig(
          host,
          rudpPort,
          relayPort,
          controlHttpPort,
          role,
          identityFile,
          maxPeers,
          maxSessions,
          peerTtlSec,
          maxQpsPerKey,
          bootstrap,
          dhtEnabled,
          authTokensFile);
    }
  }

  private static int requirePositive(int value, String name) {
    if (value <= 0) {
      throw new IllegalArgumentException(name + " must be > 0");
    }
    return value;
  }

  private static int requirePositiveOrZero(int value, String name) {
    if (value < 0) {
      throw new IllegalArgumentException(name + " must be >= 0");
    }
    return value;
  }

  private static long requirePositive(long value, String name) {
    if (value <= 0) {
      throw new IllegalArgumentException(name + " must be > 0");
    }
    return value;
  }

  private static double requirePositive(double value, String name) {
    if (!Double.isFinite(value) || value <= 0) {
      throw new IllegalArgumentException(name + " must be > 0");
    }
    return value;
  }

  /**
   * Build a config from environment variables prefixed with {@code ICEBRIDGE_}.
   *
   * <p>Supported variables:
   *
   * <ul>
   *   <li>{@code ICEBRIDGE_HOST} — bind address (default: 0.0.0.0)
   *   <li>{@code ICEBRIDGE_RUDP_PORT} — rUDP listen port (default: 6889)
   *   <li>{@code ICEBRIDGE_CONTROL_HTTP_PORT} — HTTP control port, loopback only (default: 8081)
   *   <li>{@code ICEBRIDGE_ROLE} — FORWARDER, CLIENT, or BOTH (default: FORWARDER)
   *   <li>{@code ICEBRIDGE_IDENTITY_FILE} — path to identity.dat (default: ./identity.dat)
   *   <li>{@code ICEBRIDGE_MAX_PEERS} — max tracked peers (default: 10000)
   *   <li>{@code ICEBRIDGE_PEER_TTL_SEC} — peer eviction TTL (default: 300)
   *   <li>{@code ICEBRIDGE_MAX_QPS_PER_KEY} — rate limit per pub key (default: 30.0)
   *   <li>{@code ICEBRIDGE_BOOTSTRAP} — announce on bootstrap DHT topic (default: true)
   *   <li>{@code ICEBRIDGE_DHT} — embed DHT SessionManager and announce (default: true for
   *       FORWARDER/BOTH, false for CLIENT)
   *   <li>{@code ICEBRIDGE_AUTH_TOKENS_FILE} — path to file with bearer tokens, one per line
   *       (default: icebridge-tokens.txt)
   *   <li>{@code ICEBRIDGE_MESH_FANOUT} — N: mesh RELAY flood (ultrapeer 32, leaf 6)
   *   <li>{@code ICEBRIDGE_SEARCH_PEER_FANOUT} — M: search hop (ultrapeer 32, leaf 6)
   *   <li>{@code ICEBRIDGE_MESH_HOP_TTL} — mesh RELAY hop TTL (default: 3; not the search horizon)
   *   <li>{@code ICEBRIDGE_SEARCH_TTL} — search hop TTL (default: 7, classic Gnutella)
   *   <li>{@code ICEBRIDGE_SOFT_MAX} — hops+remaining_ttl clamp (default: 7)
   *   <li>{@code ICEBRIDGE_LEAF_UP_CONNECTIONS} — leaf attachments to powerful nodes (default: 6,
   *       min 3)
   * </ul>
   *
   * <p>Topology limits are applied via {@link IceBridgeTopology} (process-wide, remote-config
   * ready).
   *
   * @return config built from env vars, with cloud defaults for unset vars
   */
  public static IceBridgeConfig fromEnv() {
    return fromEnv(Collections.emptyMap());
  }

  /** CLI overrides > exported environment > system properties/.env > role defaults. */
  static IceBridgeConfig fromEnv(Map<String, String> overrides) {
    Builder b = newBuilder();
    String host = env(overrides, "ICEBRIDGE_HOST", "0.0.0.0");
    b.host(host);
    b.rudpPort(envInt(overrides, "ICEBRIDGE_RUDP_PORT", 6889));
    b.relayPort(
        envInt(
            overrides,
            "ICEBRIDGE_RELAY_PORT",
            com.frostwire.search.relay.RelayConstants.RELAY_LISTEN_PORT));
    b.controlHttpPort(envInt(overrides, "ICEBRIDGE_CONTROL_HTTP_PORT", 8081));
    String roleStr = env(overrides, "ICEBRIDGE_ROLE", "FORWARDER");
    Role role = Role.valueOf(roleStr.toUpperCase(Locale.ROOT));
    b.role(role);
    String identityPath = env(overrides, "ICEBRIDGE_IDENTITY_FILE", "identity.dat");
    b.identityFile(new File(identityPath));
    b.maxPeers(envInt(overrides, "ICEBRIDGE_MAX_PEERS", 10000));
    b.maxSessions(
        envInt(
            overrides,
            "ICEBRIDGE_MAX_SESSIONS",
            role == Role.FORWARDER ? CLOUD_MAX_SESSIONS : DEFAULT_MAX_SESSIONS));
    b.peerTtlSec(Long.parseLong(env(overrides, "ICEBRIDGE_PEER_TTL_SEC", "300")));
    b.maxQpsPerKey(Double.parseDouble(env(overrides, "ICEBRIDGE_MAX_QPS_PER_KEY", "30.0")));
    b.bootstrap(envBool(overrides, "ICEBRIDGE_BOOTSTRAP", true));
    boolean dhtDefault = role == Role.FORWARDER || role == Role.BOTH;
    b.dhtEnabled(envBool(overrides, "ICEBRIDGE_DHT", dhtDefault));
    String tokensFile = env(overrides, "ICEBRIDGE_AUTH_TOKENS_FILE", "icebridge-tokens.txt");
    b.authTokensFile(new File(tokensFile));
    IceBridgeConfig config = b.build();
    // Topology is process-wide. BOTH and FORWARDER take the ultrapeer
    // profile (fanout 32, search TTL 7); CLIENT keeps a leaf uplink cap.
    // Explicit env always wins on every role.
    // BOTH and FORWARDER are ultrapeers (inbound-capable). CLIENT leaves
    // address at most LEAF_MAX_UPLINKS hubs. Search horizon is Gnutella's
    // 7; mesh flood TTL stays short. Explicit env still wins (0 = unchanged).
    IceBridgeTopology.get().applyForRole(role);
    IceBridgeTopology.get()
        .applyRemote(
            envOverride(overrides, "ICEBRIDGE_MESH_FANOUT"),
            envOverride(overrides, "ICEBRIDGE_SEARCH_PEER_FANOUT"),
            envOverride(overrides, "ICEBRIDGE_MESH_HOP_TTL"),
            envOverride(overrides, "ICEBRIDGE_SEARCH_TTL"),
            envOverride(overrides, "ICEBRIDGE_SOFT_MAX"),
            envOverride(overrides, "ICEBRIDGE_LEAF_UP_CONNECTIONS"));
    return config;
  }

  private static String env(Map<String, String> overrides, String key, String def) {
    if (overrides.containsKey(key)) {
      return overrides.get(key);
    }
    String v = System.getenv(key);
    if (v == null || v.isEmpty()) {
      v = System.getProperty(key);
    }
    return v != null && !v.isEmpty() ? v : def;
  }

  private static int envInt(Map<String, String> overrides, String key, int def) {
    return Integer.parseInt(env(overrides, key, Integer.toString(def)));
  }

  /** Explicit override, or {@code 0} so {@link IceBridgeTopology#applyRemote} leaves the field. */
  private static int envOverride(Map<String, String> overrides, String key) {
    if (!overrides.containsKey(key)) {
      String v = System.getenv(key);
      if (v == null || v.isEmpty()) {
        v = System.getProperty(key);
      }
      if (v == null || v.isEmpty()) {
        return 0;
      }
    }
    return Integer.parseInt(env(overrides, key, "0"));
  }

  private static boolean envBool(Map<String, String> overrides, String key, boolean def) {
    String v = env(overrides, key, Boolean.toString(def));
    if ("true".equalsIgnoreCase(v) || "1".equals(v) || "yes".equalsIgnoreCase(v)) return true;
    if ("false".equalsIgnoreCase(v) || "0".equals(v) || "no".equalsIgnoreCase(v)) return false;
    throw new IllegalArgumentException(key + " must be true or false");
  }
}
