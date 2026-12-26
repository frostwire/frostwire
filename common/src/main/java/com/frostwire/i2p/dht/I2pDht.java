/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p.dht;

import com.frostwire.util.Logger;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.i2p.I2PException;
import net.i2p.client.I2PClient;
import net.i2p.client.I2PSession;

/**
 * One DHT per engine. A single daemon serializes shutdown, destination changes, contact snapshots
 * and protocol ticks. The caller can revoke permission even during lookupDest.
 */
public final class I2pDht {
  private static final Logger LOG = Logger.getLogger(I2pDht.class);

  /** Live DHT permissions and completion state for a torrent. */
  public enum State {
    /** I2P or DHT use is forbidden. */
    BLOCKED,
    /** A magnet without metadata permits lookups only. */
    MAGNET,
    /** Public torrent with incomplete data. */
    DOWNLOAD,
    /** Public torrent with all data. */
    SEED;

    /** Only public torrents with known metadata may advertise a destination. */
    public boolean canAnnounce() {
      return this == DOWNLOAD || this == SEED;
    }
  }

  /** A download keyed by canonical hex info hash. All callbacks run on the DHT worker. */
  public record Download(
      String hash, Supplier<State> state, BooleanSupplier needsPeers, Consumer<byte[]> connect) {
    /** Recheck torrent policy and metadata on every invocation. */
    public BooleanSupplier allowed() {
      return () -> state.get() != State.BLOCKED;
    }
  }

  /** Time between two rounds of the worker while it has contacts to ask or to answer. */
  static final long BUSY_MS = 1_000;

  /** The same while there is nobody to talk to: enough to notice that I2P or a session is back. */
  static final long IDLE_MS = 10_000;

  private final Supplier<List<Download>> downloads;
  private final ScheduledThreadPoolExecutor worker;
  private volatile Run current;
  private ScheduledFuture<?> timer;

  /**
   * Creates an idle service. The supplier enumerates current downloads only when contacts exist.
   */
  public I2pDht(Supplier<List<Download>> downloads) {
    this.downloads = downloads;
    worker =
        new ScheduledThreadPoolExecutor(
            1,
            r -> {
              Thread t = new Thread(r, "I2P-DHT");
              t.setDaemon(true);
              return t;
            });
    worker.setRemoveOnCancelPolicy(true);
    worker.setKeepAliveTime(1, TimeUnit.SECONDS);
    worker.allowCoreThreadTimeOut(true);
  }

  /** Borrows the current streaming session. Null from the supplier means wait for SAM. */
  public synchronized void startShared(
      Path directory, Supplier<I2PSession> session, BooleanSupplier enabled) {
    start(directory, Objects.requireNonNull(session), null, enabled);
  }

  /** Uses a fresh lookup destination on the external router's standard I2CP endpoint. */
  public synchronized void startExternal(Path directory, String host, BooleanSupplier enabled) {
    if (host == null || host.isEmpty()) throw new IllegalArgumentException("Missing I2CP host");
    start(directory, null, host, enabled);
  }

  private void start(
      Path directory, Supplier<I2PSession> session, String host, BooleanSupplier enabled) {
    stop();
    Run run = new Run(directory, session, host, enabled, downloads);
    current = run;
    schedule(run, 0);
  }

  private synchronized void schedule(Run run, long delay) {
    if (current != run) return;
    if (timer != null) timer.cancel(false);
    timer =
        worker.schedule(
            () -> {
              run.tick(System.nanoTime() / 1_000_000L);
              schedule(run, run.pause());
            },
            delay,
            TimeUnit.MILLISECONDS);
  }

  /** Revokes sends immediately. Listener removal and saving contacts never block the caller. */
  public synchronized void stop() {
    Run old = current;
    if (old == null) return;
    old.stopped = true;
    current = null;
    timer.cancel(false);
    worker.execute(old::close);
  }

  /** Offers one unverified contact for a ping. Invalid, excess and disabled offers are ignored. */
  public void bootstrap(byte[] destination, int queryPort) {
    Run run = current;
    if (run != null && run.offer(destination, queryPort)) schedule(run, 0);
  }

  private record Seed(byte[] hash, int port) {}

  private static final long ANNOUNCE_INTERVAL = 19 * 60_000L; // I2PSnark TrackerClient

  private record Retry(long after, long delay, long nextAnnounce) {}

  static final class Run {
    private final Path directory;
    private final ContactStore store;
    private final Supplier<I2PSession> shared;
    private final String host;
    private final BooleanSupplier enabled;
    private final Supplier<List<Download>> downloads;
    private final ArrayBlockingQueue<Seed> seeds = new ArrayBlockingQueue<>(16);
    // With at most one search per 30 seconds and a 30 minute cap, only 60 retries can
    // still be cooling down. Keep some older entries for torrents in the rotation.
    private static final int MAX_RETRIES = 128;
    private final Map<String, Retry> retries = new LinkedHashMap<>();
    private volatile boolean stopped;
    private I2cpDatagrams transport;
    private DhtNode node;
    private I2PSession borrowed;
    private long nextOpen = Long.MIN_VALUE;
    private long nextScan = Long.MIN_VALUE;
    private long nextSave;
    private byte[] saved;
    private int cursor;
    private boolean retrying;
    private final Opener opener;

    /** Opens a session of its own on an external router. */
    interface Opener {
      I2cpDatagrams open(Properties options, int port, BooleanSupplier active)
          throws I2PException, IOException;
    }

    Run(
        Path directory,
        Supplier<I2PSession> shared,
        String host,
        BooleanSupplier enabled,
        Supplier<List<Download>> downloads) {
      this(
          directory,
          shared,
          host,
          enabled,
          downloads,
          (options, port, active) -> I2cpDatagrams.open(directory, options, port, active));
    }

    Run(
        Path directory,
        Supplier<I2PSession> shared,
        String host,
        BooleanSupplier enabled,
        Supplier<List<Download>> downloads,
        Opener opener) {
      this.opener = opener;
      this.directory = directory;
      store = new ContactStore(directory);
      this.shared = shared;
      this.host = host;
      this.enabled = enabled;
      this.downloads = downloads;
    }

    boolean offer(byte[] destination, int queryPort) {
      return !stopped
          && destination != null
          && destination.length == 32
          && queryPort > 0
          && queryPort < 65535
          && seeds.offer(new Seed(destination.clone(), queryPort));
    }

    /** How long the worker may sleep before the next {@link #tick}. */
    long pause() {
      if (stopped || !enabled.getAsBoolean() || retrying) return IDLE_MS;
      return !seeds.isEmpty() || (node != null && node.hasContacts()) ? BUSY_MS : IDLE_MS;
    }

    private boolean active() {
      return !stopped && enabled.getAsBoolean() && (shared == null || borrowed == shared.get());
    }

    void tick(long now) {
      try {
        if (transport != null && !transport.active()) close();
        if (stopped || !enabled.getAsBoolean()) return;
        if (transport == null) {
          if (now < nextOpen) return;
          int port = ThreadLocalRandom.current().nextInt(10000, 65535);
          if (shared != null) {
            borrowed = shared.get();
            if (borrowed == null || borrowed.isClosed()) return;
            transport = I2cpDatagrams.attach(borrowed, port, this::active);
          } else {
            // A session of our own is only good for asking: without a contact there is nobody to
            // ask, and this router may not even offer I2CP.
            if (seeds.isEmpty() && !store.exists()) return;
            Properties options = new Properties();
            options.setProperty(I2PClient.PROP_TCP_HOST, host);
            options.setProperty(
                I2PClient.PROP_TCP_PORT, Integer.toString(I2PClient.DEFAULT_LISTEN_PORT));
            options.setProperty("i2cp.leaseSetEncType", "4,0");
            transport = opener.open(options, port, this::active);
          }
          node = transport.node();
          retrying = false;
          try {
            store.load(node);
          } catch (IOException failure) {
            LOG.warn("Cannot read I2P DHT contacts");
          }
          saved = node.snapshot();
          nextSave = now + 300_000;
        }
        node.tick();
        if (!transport.active()) return;
        Seed seed = seeds.peek();
        if (seed != null && !node.searching()) {
          if (Arrays.equals(seed.hash, transport.destination()) || node.ping(seed.hash, seed.port))
            seeds.poll();
        }
        if (!node.hasContacts()) retries.clear();
        if (!node.searching() && node.hasContacts() && now >= nextScan) {
          nextScan = now + 30_000;
          scan(now);
        }
        if (now >= nextSave) {
          save();
          nextSave = now + 300_000;
        }
      } catch (I2PException | IOException | RuntimeException failure) {
        LOG.debug("I2P DHT unavailable, will retry");
        close();
        nextOpen = now + 60_000;
        retrying = true;
      }
    }

    private void scan(long now) {
      List<Download> list = downloads.get();
      Set<String> live = new HashSet<>();
      for (Download d : list) {
        if (retries.containsKey(d.hash) && d.state.get() != State.BLOCKED) live.add(d.hash);
      }
      retries.keySet().retainAll(live);
      for (int i = 0; i < list.size(); i++) {
        if (cursor >= list.size()) cursor = 0;
        Download d = list.get(cursor++);
        Retry retry = retries.get(d.hash);
        long nextAnnounce = retry == null ? Long.MIN_VALUE : retry.nextAnnounce;
        State state = d.state.get();
        if (state == State.BLOCKED) continue;
        boolean announce = shared != null && state.canAnnounce() && now >= nextAnnounce;
        boolean lookup =
            state != State.SEED
                && (retry == null || now >= retry.after)
                && d.needsPeers.getAsBoolean();
        if (!announce && !lookup) continue;
        BooleanSupplier allowed =
            () -> {
              if (!transport.active()) return false;
              if (d.state.get() != State.BLOCKED) return true;
              retries.remove(d.hash);
              return false;
            };
        // DhtNode checks permission for each result and the transport rechecks after resolution.
        Consumer<byte[]> connect =
            peer -> {
              if (!lookup) return;
              State current = d.state.get();
              if (current == State.MAGNET || current == State.DOWNLOAD) d.connect.accept(peer);
            };
        if (node.lookup(target(d.hash), allowed, connect, announce ? d.state : null)) {
          if (!allowed.getAsBoolean()) return;
          long delay = retry == null ? 0 : retry.delay;
          long after = retry == null ? Long.MIN_VALUE : retry.after;
          if (lookup) {
            delay = delay == 0 ? 120_000 : Math.min(1_800_000, delay * 2);
            after = now + delay;
          }
          retries.remove(d.hash);
          if (retries.size() >= MAX_RETRIES) retries.remove(retries.keySet().iterator().next());
          retries.put(
              d.hash, new Retry(after, delay, announce ? now + ANNOUNCE_INTERVAL : nextAnnounce));
          return;
        }
      }
    }

    // BEP 52 uses the first 20 bytes for v2-only torrents. Hybrid keys are already v1.
    private static byte[] target(String hash) {
      byte[] result = new byte[20];
      for (int i = 0; i < 20; i++)
        result[i] = (byte) Integer.parseInt(hash.substring(2 * i, 2 * i + 2), 16);
      return result;
    }

    private void save() {
      byte[] snapshot = node.snapshot();
      if (Arrays.equals(saved, snapshot)) return;
      try {
        store.save(node);
        saved = snapshot;
      } catch (IOException failure) {
        LOG.warn("Cannot save I2P DHT contacts");
      }
    }

    void close() {
      if (transport == null) return;
      try {
        transport.close();
      } catch (I2PException | RuntimeException failure) {
        LOG.debug("I2P DHT session already gone");
      }
      transport = null;
      borrowed = null;
      retries.clear();
      nextScan = Long.MIN_VALUE;
      if (node != null) save();
      node = null;
      saved = null;
    }
  }
}
