/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge;

import com.frostwire.search.relay.PeerProber;
import com.frostwire.search.relay.ProbedPeer;
import com.frostwire.util.Logger;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Simple persistent cache of known IceBridge relay hosts (for bootstrapping and for display in
 * settings).
 *
 * <p>Format (text, one entry per line):
 *
 * <pre>
 * # icebridge host cache
 * host:port,ROLE,lastSuccessfulPingMs,consecutiveFailures
 * 1.2.3.4:6888,BOTH,1712345678900,0
 * relay.example.com:6888,FORWARDER,1712345678900,2
 * </pre>
 *
 * <p>The port of an entry is its <b>rUDP</b> port: servers are verified with the rUDP
 * identity-discovery handshake, never with a TCP connection.
 *
 * <p>Only entries that have successfully pinged (via identity handshake) are considered "live" for
 * display. Entries that fail {@link #MAX_CONSECUTIVE_FAILURES} consecutive pings are evicted so
 * dead hosts (and our own un-hairpinnable external IP) stop being retried every discovery tick. Any
 * success resets the streak.
 *
 * <p>Entries live in memory; the file is rewritten at most once per {@link #SAVE_INTERVAL_MS}
 * (discovery and registry sync update dozens of hosts per round, each of which used to rewrite the
 * whole file). The first change after a quiet interval is written immediately, the rest are written
 * by a later change, {@link #flush()}, or the JVM shutdown hook registered by {@link
 * #getInstance()}. Losing the last few minutes of ping timestamps on a crash is harmless.
 */
public final class IceBridgeHostCache {

  private static final Logger LOG = Logger.getLogger(IceBridgeHostCache.class);

  private static final String DEFAULT_FILE_NAME = "icebridge_host_cache.txt";

  /**
   * Consecutive ping failures after which a dead entry is evicted. Success resets the streak, so a
   * brief outage (reboot, redeploy) never evicts a live host: at most ~1 strike accrues per
   * discovery tick.
   */
  public static final int MAX_CONSECUTIVE_FAILURES = 5;

  /** Minimum time between two writes of the cache file caused by entry changes. */
  static final long SAVE_INTERVAL_MS = TimeUnit.MINUTES.toMillis(5);

  private final File cacheFile;
  private final List<Entry> entries = new CopyOnWriteArrayList<>();

  /** Monotonic milliseconds, injectable for tests. */
  private final LongSupplier clock;

  /** True when entries changed since the last successful write; guarded by this. */
  private boolean dirty;

  /**
   * Whether this instance attempted a write, and when (clock time). Failed writes count too, so a
   * read-only or full disk is retried once per interval instead of on every change. Guarded by
   * this.
   */
  private boolean saveAttempted;

  private long lastSaveAttemptMs;

  /**
   * How Settings "Refresh / Ping" authenticates a cached server: the rUDP identity-discovery
   * handshake. Without a prober (stack not running) there is nothing to ping with.
   */
  private volatile PeerProber pingProber;

  private static volatile IceBridgeHostCache INSTANCE;

  /** Optional platform path (Android: libtorrent home). Set before {@link #getInstance()}. */
  private static volatile File configuredCacheFile;

  /** Guarded by the class lock. */
  private static boolean shutdownFlushRegistered;

  /**
   * Point the singleton at a specific cache file (e.g. Android app-private {@code
   * files/libtorrent/icebridge_host_cache.txt}). Reloads if the path changes. Call early during
   * relay-stack startup.
   */
  public static void configure(File cacheFile) {
    if (cacheFile == null) {
      throw new IllegalArgumentException("cacheFile is null");
    }
    synchronized (IceBridgeHostCache.class) {
      configuredCacheFile = cacheFile;
      if (INSTANCE != null
          && !INSTANCE.cacheFile.getAbsolutePath().equals(cacheFile.getAbsolutePath())) {
        INSTANCE.flush();
        INSTANCE = new IceBridgeHostCache(cacheFile);
      }
    }
  }

  /**
   * Returns the process-wide cache, creating it on first use from the file given to {@link
   * #configure(File)} or else {@code ~/.frostwire/icebridge_host_cache.txt}. The first call also
   * registers a shutdown hook that flushes pending changes. Thread-safe (double-checked locking).
   */
  public static IceBridgeHostCache getInstance() {
    if (INSTANCE == null) {
      synchronized (IceBridgeHostCache.class) {
        if (INSTANCE == null) {
          INSTANCE = new IceBridgeHostCache();
          registerShutdownFlush();
        }
      }
    }
    return INSTANCE;
  }

  /** Creates a cache backed by the default cache file and loads it. */
  public IceBridgeHostCache() {
    this(defaultCacheFile());
  }

  /**
   * Creates a cache backed by the given file and loads it; a missing file gives an empty cache.
   *
   * @param cacheFile the text file to read and rewrite, must not be null
   * @throws IllegalArgumentException if cacheFile is null
   */
  public IceBridgeHostCache(File cacheFile) {
    this(cacheFile, () -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime()));
  }

  IceBridgeHostCache(File cacheFile, LongSupplier clock) {
    if (cacheFile == null) {
      throw new IllegalArgumentException("cacheFile is null");
    }
    this.cacheFile = cacheFile;
    this.clock = clock;
    load();
  }

  /**
   * Writes pending changes of whichever instance is current when the JVM exits. Class lock held.
   */
  private static void registerShutdownFlush() {
    if (shutdownFlushRegistered) {
      return;
    }
    shutdownFlushRegistered = true;
    Runtime.getRuntime()
        .addShutdownHook(
            new Thread(
                () -> {
                  IceBridgeHostCache cache = INSTANCE;
                  if (cache != null) {
                    cache.flush();
                  }
                },
                "IceBridgeHostCache-flush"));
  }

  /** Absolute path of the cache file (for settings UI). */
  public File cacheFile() {
    return cacheFile;
  }

  private static File defaultCacheFile() {
    File configured = configuredCacheFile;
    if (configured != null) {
      return configured;
    }
    File dir = new File(System.getProperty("user.home"), ".frostwire");
    if (!dir.exists()) {
      // best effort
      dir.mkdirs();
    }
    return new File(dir, DEFAULT_FILE_NAME);
  }

  /**
   * Discards the in-memory entries and re-reads them from the cache file, skipping blank lines,
   * {@code #} comments and unparsable lines. A read failure is logged and leaves the cache empty or
   * partial.
   */
  public synchronized void load() {
    entries.clear();
    if (!cacheFile.exists()) {
      return;
    }
    try (BufferedReader r =
        new BufferedReader(
            new InputStreamReader(new FileInputStream(cacheFile), StandardCharsets.UTF_8))) {
      String line;
      while ((line = r.readLine()) != null) {
        line = line.trim();
        if (line.isEmpty() || line.startsWith("#")) continue;
        Entry e = parseLine(line);
        if (e != null) {
          entries.add(e);
        }
      }
    } catch (Exception e) {
      LOG.warn("Failed to load IceBridge host cache: " + cacheFile, e);
    }
  }

  private static Entry parseLine(String line) {
    try {
      // host:port,ROLE, timestamp
      String[] parts = line.split(",", -1);
      if (parts.length < 2) return null;
      String hp = parts[0].trim();
      int colon = hp.lastIndexOf(':');
      if (colon <= 0) return null;
      String host = hp.substring(0, colon).trim();
      int port = Integer.parseInt(hp.substring(colon + 1).trim());
      String role = (parts.length > 1 && !parts[1].trim().isEmpty()) ? parts[1].trim() : null;
      long lastSuccess = 0;
      if (parts.length > 2) {
        try {
          lastSuccess = Long.parseLong(parts[2].trim());
        } catch (NumberFormatException ignored) {
        }
      }
      int failures = 0;
      if (parts.length > 3) {
        try {
          failures = Integer.parseInt(parts[3].trim());
        } catch (NumberFormatException ignored) {
        }
        if (failures < 0) failures = 0;
      }
      return new Entry(host, port, role, lastSuccess, failures);
    } catch (Exception ignored) {
      return null;
    }
  }

  /** Writes the cache now if it changed since the last successful write. */
  public synchronized void flush() {
    if (dirty) {
      save();
    }
  }

  /**
   * Writes every entry to a temporary file and renames it over the cache file, so a crash or a full
   * disk mid-write never leaves a truncated cache behind.
   */
  public synchronized void save() {
    saveAttempted = true;
    lastSaveAttemptMs = clock.getAsLong();
    File tmp = new File(cacheFile.getPath() + ".tmp");
    try {
      File parent = cacheFile.getParentFile();
      if (parent != null && !parent.exists()) {
        parent.mkdirs();
      }
      try (BufferedWriter w =
          new BufferedWriter(
              new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8))) {
        w.write(
            "# IceBridge host cache - host:port,ROLE,lastSuccessfulPingMs,consecutiveFailures\n");
        for (Entry e : entries) {
          String role = (e.role != null) ? e.role : "";
          w.write(
              e.host
                  + ":"
                  + e.port
                  + ","
                  + role
                  + ","
                  + e.lastSuccessfulPingMs
                  + ","
                  + e.consecutiveFailures
                  + "\n");
        }
      }
      if (!replace(tmp, cacheFile)) {
        throw new IOException("could not rename " + tmp + " to " + cacheFile);
      }
      dirty = false;
    } catch (Exception e) {
      tmp.delete();
      LOG.warn("Failed to save IceBridge host cache: " + cacheFile, e);
    }
  }

  /**
   * Atomic on POSIX; Windows cannot rename over an existing file, so it deletes the target first.
   */
  private static boolean replace(File source, File target) {
    return source.renameTo(target) || (target.delete() && source.renameTo(target));
  }

  /**
   * Records that the entries changed; writes them only if nothing was written during the last
   * {@link #SAVE_INTERVAL_MS}. Callers hold this object's lock.
   */
  private void changed() {
    dirty = true;
    if (!saveAttempted || clock.getAsLong() - lastSaveAttemptMs >= SAVE_INTERVAL_MS) {
      save();
    }
  }

  /**
   * Add or update a known relay host. If it was previously known we keep the most recent success
   * timestamp and failure streak (unless a newer success is provided via {@link #markSuccess}).
   */
  public synchronized void addOrUpdate(String host, int port, String role) {
    if (host == null || host.isEmpty() || port <= 0) return;
    for (int i = 0; i < entries.size(); i++) {
      Entry e = entries.get(i);
      if (e.host.equals(host) && e.port == port) {
        String newRole = (role != null && !role.isEmpty()) ? role : e.role;
        long ts = e.lastSuccessfulPingMs; // keep existing success time
        entries.set(i, new Entry(host, port, newRole, ts, e.consecutiveFailures));
        changed();
        return;
      }
    }
    entries.add(new Entry(host, port, role, 0, 0));
    changed();
  }

  /** Mark a successful ping for the given host (updates timestamp and role, resets failures). */
  public synchronized void markSuccess(String host, int port, String role) {
    if (host == null || host.isEmpty() || port <= 0) return;
    long now = System.currentTimeMillis();
    for (int i = 0; i < entries.size(); i++) {
      Entry e = entries.get(i);
      if (e.host.equals(host) && e.port == port) {
        String newRole = (role != null && !role.isEmpty()) ? role : e.role;
        entries.set(i, new Entry(host, port, newRole, now, 0));
        changed();
        return;
      }
    }
    entries.add(new Entry(host, port, role, now, 0));
    changed();
  }

  /** Refresh a cached host after a successful handshake; unknown hosts are never added. */
  public synchronized void markSuccessIfKnown(String host, int port) {
    if (host == null || host.isEmpty() || port <= 0) return;
    for (int i = 0; i < entries.size(); i++) {
      Entry e = entries.get(i);
      if (e.host.equals(host) && e.port == port) {
        entries.set(i, new Entry(host, port, e.role, System.currentTimeMillis(), 0));
        changed();
        return;
      }
    }
  }

  /**
   * Record one failed ping for a known host. Unknown hosts are ignored (never cache pure failures).
   * At {@link #MAX_CONSECUTIVE_FAILURES} the entry is evicted so discovery stops retrying corpses.
   *
   * @return true when this failure evicted the entry
   */
  public synchronized boolean markFailure(String host, int port) {
    if (host == null || host.isEmpty() || port <= 0) return false;
    for (int i = 0; i < entries.size(); i++) {
      Entry e = entries.get(i);
      if (e.host.equals(host) && e.port == port) {
        int failures = e.consecutiveFailures + 1;
        if (failures >= MAX_CONSECUTIVE_FAILURES) {
          entries.remove(i);
          LOG.info(
              "IceBridge host cache: evicting "
                  + host
                  + ":"
                  + port
                  + " after "
                  + failures
                  + " consecutive failures");
        } else {
          entries.set(i, new Entry(host, port, e.role, e.lastSuccessfulPingMs, failures));
        }
        changed();
        return failures >= MAX_CONSECUTIVE_FAILURES;
      }
    }
    return false;
  }

  /**
   * Use this prober for {@link #refreshPings()}; null (stack stopped) makes the refresh a no-op.
   */
  public void setPingProber(PeerProber prober) {
    this.pingProber = prober;
  }

  /** Returns a snapshot of every cached host, including ones that never answered a ping. */
  public List<Entry> getAll() {
    return Collections.unmodifiableList(new ArrayList<>(entries));
  }

  /**
   * Returns entries that have successfully pinged at least once (and optionally within a window).
   * If withinMs &lt;= 0, returns all that ever succeeded.
   */
  public List<Entry> getPingable(long withinMs) {
    long cutoff = (withinMs > 0) ? (System.currentTimeMillis() - withinMs) : 0;
    List<Entry> out = new ArrayList<>();
    for (Entry e : entries) {
      if (e.lastSuccessfulPingMs > cutoff) {
        out.add(e);
      }
    }
    return out;
  }

  /**
   * Attempt to reach every known entry with the rUDP identity-discovery handshake (the same
   * handshake mesh peers use; it needs no TCP port). This is <em>not</em> the IceBridge control
   * HTTP API and not mesh TELEMETRY.
   *
   * <p>Successful pings update lastSuccessfulPingMs (the role stays as learned from the mesh).
   * Failed pings accrue a consecutive-failure streak ({@link #markFailure}) and evict after {@link
   * #MAX_CONSECUTIVE_FAILURES}. Blocking; call from a background thread.
   */
  public void refreshPings() {
    PeerProber prober = pingProber;
    if (prober == null) {
      LOG.info("IceBridge host refresh: stack not running (nothing to ping with)");
      return;
    }
    List<Entry> snapshot = new ArrayList<>(entries);
    if (snapshot.isEmpty()) {
      LOG.info("IceBridge host refresh: cache empty (nothing to ping)");
      return;
    }
    int ok = 0;
    int fail = 0;
    LOG.info("IceBridge host refresh: rUDP identity ping of " + snapshot.size() + " host(s)");
    for (Entry e : snapshot) {
      try {
        java.util.Optional<ProbedPeer> peer =
            prober.probe(
                e.host,
                e.port,
                System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5));
        if (peer.isPresent()) {
          markSuccess(e.host, e.port, e.role);
          ok++;
          LOG.info("IceBridge host ping OK " + e.host + ":" + e.port);
        } else {
          fail++;
          markFailure(e.host, e.port);
          LOG.warn(
              "IceBridge host ping failed " + e.host + ":" + e.port + " (no rUDP identity proof)");
        }
      } catch (RuntimeException ex) {
        fail++;
        markFailure(e.host, e.port);
        LOG.warn("IceBridge host ping failed " + e.host + ":" + e.port + ": " + ex);
      }
    }
    LOG.info(
        "IceBridge host refresh done: ok=" + ok + " fail=" + fail + " total=" + snapshot.size());
  }

  /**
   * Optional second half of "Refresh / Ping" for USE_REMOTE / in-process clients that have an
   * {@link com.frostwire.search.relay.icebridge.client.IceBridgeClient}: control {@code /health}
   * plus mesh {@link MeshProtocolId#TELEMETRY} PING (single-byte {@code 0x01}) to every looked-up
   * peer. That is what produces {@code TELEMETRY PING} lines on a standalone forwarder's
   * control/mesh logs.
   *
   * @param client live control client, or null to no-op
   */
  public void refreshMeshTelemetry(
      com.frostwire.search.relay.icebridge.client.IceBridgeClient client) {
    if (client == null) {
      LOG.info("IceBridge mesh refresh: no control client (stack not running?)");
      return;
    }
    try {
      if (!client.health()) {
        LOG.warn("IceBridge mesh refresh: control /health failed");
        return;
      }
      LOG.info("IceBridge mesh refresh: control /health OK");
      java.util.List<com.frostwire.search.relay.icebridge.control.PeerInfo> peers =
          client.lookup(50);
      if (peers == null || peers.isEmpty()) {
        LOG.info("IceBridge mesh refresh: lookup empty (no registered peers yet)");
        return;
      }
      int sent = 0;
      int failed = 0;
      byte[] ping = new byte[] {0x01};
      for (com.frostwire.search.relay.icebridge.control.PeerInfo info : peers) {
        if (info == null || info.pub == null || info.pub.isEmpty()) {
          continue;
        }
        byte[] pub;
        try {
          pub = java.util.Base64.getUrlDecoder().decode(info.pub);
        } catch (IllegalArgumentException e) {
          try {
            pub = java.util.Base64.getDecoder().decode(info.pub);
          } catch (IllegalArgumentException e2) {
            failed++;
            continue;
          }
        }
        if (pub.length != 32) {
          failed++;
          continue;
        }
        if (client.send(pub, MeshProtocolId.TELEMETRY, ping)) {
          sent++;
        } else {
          failed++;
        }
      }
      LOG.info(
          "IceBridge mesh refresh: TELEMETRY PING sent="
              + sent
              + " failed="
              + failed
              + " peers="
              + peers.size());
    } catch (Throwable t) {
      LOG.warn("IceBridge mesh refresh failed", t);
    }
  }

  /**
   * One cached relay host: its rUDP endpoint, the role learned for it and its ping history.
   * Immutable; updates replace the entry.
   */
  public static final class Entry {
    /** Host name or IP address of the relay. */
    public final String host;

    /** The relay's rUDP (UDP) port, not a TCP port. */
    public final int port;

    /**
     * Role learned for the host ({@code BOTH}, {@code FORWARDER} or {@code CLIENT}), or null when
     * unknown; stored as an empty field in the cache file.
     */
    public final String role; // "BOTH", "FORWARDER", "CLIENT", or null

    /**
     * Wall-clock time ({@code System.currentTimeMillis()}) of the last successful identity
     * handshake, 0 if it never succeeded.
     */
    public final long lastSuccessfulPingMs;

    /**
     * Number of failed pings in a row since the last success, never negative; at {@link
     * IceBridgeHostCache#MAX_CONSECUTIVE_FAILURES} the entry is evicted.
     */
    public final int consecutiveFailures;

    /**
     * Creates an entry with no recorded failures.
     *
     * @param host host name or IP address
     * @param port rUDP port
     * @param role {@code BOTH}, {@code FORWARDER}, {@code CLIENT} or null when unknown
     * @param lastSuccessfulPingMs wall-clock milliseconds of the last successful ping, 0 for never
     */
    public Entry(String host, int port, String role, long lastSuccessfulPingMs) {
      this(host, port, role, lastSuccessfulPingMs, 0);
    }

    /**
     * Creates an entry with an explicit failure streak.
     *
     * @param host host name or IP address
     * @param port rUDP port
     * @param role {@code BOTH}, {@code FORWARDER}, {@code CLIENT} or null when unknown
     * @param lastSuccessfulPingMs wall-clock milliseconds of the last successful ping, 0 for never
     * @param consecutiveFailures failed pings in a row; negative values are stored as 0
     */
    public Entry(
        String host, int port, String role, long lastSuccessfulPingMs, int consecutiveFailures) {
      this.host = host;
      this.port = port;
      this.role = role;
      this.lastSuccessfulPingMs = lastSuccessfulPingMs;
      this.consecutiveFailures = Math.max(0, consecutiveFailures);
    }

    @Override
    public String toString() {
      return host + ":" + port + (role != null ? " (" + role + ")" : "");
    }
  }
}
