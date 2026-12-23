/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.libtorrent;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;

import android.app.Application;
import androidx.test.core.app.ApplicationProvider;
import com.frostwire.android.AndroidPlatform;
import com.frostwire.bittorrent.BTContext;
import com.frostwire.bittorrent.BTDownload;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.BTEngineListener;
import com.frostwire.jlibtorrent.SessionManager;
import com.frostwire.jlibtorrent.SessionParams;
import com.frostwire.jlibtorrent.SettingsPack;
import com.frostwire.jlibtorrent.TorrentBuilder;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.TorrentStatus;
import com.frostwire.jlibtorrent.Vectors;
import com.frostwire.jlibtorrent.swig.create_flags_t;
import com.frostwire.jlibtorrent.swig.entry;
import com.frostwire.jlibtorrent.swig.save_state_flags_t;
import com.frostwire.jlibtorrent.swig.session_params;
import com.frostwire.jlibtorrent.swig.settings_pack;
import com.frostwire.platform.Platform;
import com.frostwire.platform.Platforms;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * A running {@link BTEngine} of its own, not the application's singleton, with its context in a
 * temporary folder and a libtorrent session that listens on 127.0.0.1 only, with DHT, local
 * discovery, UPnP and NAT-PMP off, so no test reaches the network. {@link #close()} stops the
 * session and clears {@link BTEngine#ctx} again.
 */
public final class TestEngine implements AutoCloseable {

  /**
   * How long a wait for the engine lasts. A shared CI runner under coverage instrumentation is
   * several times slower than a laptop, and the 30 seconds this used to be timed out transfers that
   * were still on their way.
   */
  public static final long TIMEOUT_SECONDS = 90;

  public final BTContext ctx;
  public final BTEngine engine;
  public final Events events = new Events();

  private final Path dir;
  private final Platform previousPlatform;

  private TestEngine(Path dir, BTContext ctx, BTEngine engine, Platform previousPlatform) {
    this.dir = dir;
    this.previousPlatform = previousPlatform;
    this.ctx = ctx;
    this.engine = engine;
    engine.setListener(events);
  }

  /** The folder the engine keeps its files in. */
  public Path dir() {
    return dir;
  }

  /** A started engine whose home, torrents and data folders are under {@code dir}. */
  public static TestEngine start(Path dir) throws Exception {
    TestEngine local = create(dir);
    local.engine.start();
    await(local.engine::isRunning, "the session started");
    return local;
  }

  /** An engine with its context set up but no session, as before startup or after shutdown. */
  public static TestEngine create(Path dir) throws Exception {
    Application app = ApplicationProvider.getApplicationContext();
    // Platforms.set keeps the first platform of the sandbox, which an earlier test may have
    // mocked: this engine needs the real one, and puts the other back on close.
    Platform previous = installPlatform(new AndroidPlatform(app));
    BTContext ctx = new BTContext();
    ctx.homeDir = Files.createDirectories(dir.resolve("home")).toFile();
    ctx.torrentsDir = Files.createDirectories(dir.resolve("torrents")).toFile();
    ctx.dataDir = Files.createDirectories(dir.resolve("data")).toFile();
    ctx.interfaces = "127.0.0.1:0";
    ctx.retries = 0;
    ctx.enableDht = false;
    ctx.version[0] = 3;
    ctx.version[1] = 2;
    ctx.version[2] = 1;
    ctx.version[3] = 1;
    writeLocalOnlySettings(new File(ctx.homeDir, "settings.dat"));
    BTEngine.ctx = ctx;
    return new TestEngine(dir, ctx, newEngine(), previous);
  }

  /**
   * The application's engine: the code under test asks {@link BTEngine#getInstance()} for it from
   * any thread, and a static mock of that call would only reach the test's own thread. It is
   * stopped again by {@link #close()}, so every test starts it afresh.
   */
  public static BTEngine newEngine() {
    return BTEngine.getInstance();
  }

  @Override
  public void close() {
    try {
      engine.stop();
    } finally {
      BTEngine.ctx = null;
      installPlatform(previousPlatform);
    }
  }

  /** Makes {@code platform} the current one (or none), returning the one it replaced. */
  @SuppressWarnings("unchecked")
  private static Platform installPlatform(Platform platform) {
    try {
      Field field = Platforms.class.getDeclaredField("platform");
      field.setAccessible(true);
      AtomicReference<Platform> reference = (AtomicReference<Platform>) field.get(null);
      return reference.getAndSet(platform);
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(e);
    }
  }

  /**
   * The session state the engine loads from settings.dat on start: nothing talks to the network.
   */
  private static void writeLocalOnlySettings(File settingsFile) throws Exception {
    session_params params = new session_params(localOnlySettings().swig());
    entry state = session_params.write_session_params(params, save_state_flags_t.all());
    state.set("state_version", "1.2.0.6");
    Files.write(settingsFile.toPath(), Vectors.byte_vector2bytes(state.bencode()));
  }

  public static SettingsPack localOnlySettings() {
    SettingsPack sp = new SettingsPack();
    sp.setString(settings_pack.string_types.listen_interfaces.swigValue(), "127.0.0.1:0");
    sp.setBoolean(settings_pack.bool_types.enable_dht.swigValue(), false);
    sp.setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), false);
    sp.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false);
    sp.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false);
    return sp;
  }

  /** A plain session that seeds {@code ti} from {@code dataDir}; stop it when done. */
  public static SessionManager seed(TorrentInfo ti, File dataDir) {
    SessionManager seeder = new SessionManager(false);
    seeder.start(new SessionParams(localOnlySettings()));
    seeder.download(ti, dataDir);
    await(
        () -> {
          var th = seeder.find(ti);
          return th != null && th.isValid() && th.status(true).isSeeding();
        },
        "the seeder checked its files");
    return seeder;
  }

  /**
   * Writes {@code size} bytes to {@code file}, creating its folders. The same seed always gives the
   * same bytes, and a different seed different ones.
   */
  public static File content(Path file, int size, int seed) throws Exception {
    Files.createDirectories(file.getParent());
    byte[] bytes = new byte[size];
    new Random(seed).nextBytes(bytes);
    Files.write(file, bytes);
    return file.toFile();
  }

  /** The torrent of a file or folder; {@code flags} may be null for the defaults. */
  public static TorrentInfo torrent(File path, create_flags_t flags) throws Exception {
    TorrentBuilder builder = new TorrentBuilder().path(path);
    if (flags != null) {
      builder.flags(flags);
    }
    return TorrentInfo.bdecode(builder.generate().entry().bencode());
  }

  /**
   * Like {@link #await(BooleanSupplier, String)}, and a timeout also says what {@code state}
   * reports (a CI log has no debugger: a transfer whose peer never connected must say so).
   */
  public static void await(BooleanSupplier condition, String what, Supplier<String> state) {
    try {
      await(condition, what);
    } catch (AssertionError e) {
      throw new AssertionError(e.getMessage() + " [" + state.get() + "]", e);
    }
  }

  /** What a failure message says about a torrent: its state, progress, peers and connections. */
  public static String describe(TorrentHandle handle) {
    try {
      if (handle == null || !handle.isValid()) {
        return "the torrent handle is gone";
      }
      TorrentStatus s = handle.status();
      return "state="
          + s.state()
          + " progress="
          + Math.round(s.progress() * 100)
          + "% peers="
          + s.numPeers()
          + " (list "
          + s.listPeers()
          + ") connections="
          + s.numConnections()
          + " seeds="
          + s.numSeeds();
    } catch (Throwable unreadable) {
      return "the torrent could not be read: " + unreadable;
    }
  }

  /** Waits for {@code condition}, failing the test after {@link #TIMEOUT_SECONDS}. */
  public static void await(BooleanSupplier condition, String what) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > deadline) {
        fail("timed out waiting until " + what);
      }
      try {
        Thread.sleep(20);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        fail("interrupted waiting until " + what);
      }
    }
  }

  /** Records what the engine reports to its listener. */
  public static final class Events implements BTEngineListener {
    public final BlockingQueue<BTDownload> added = new LinkedBlockingQueue<>();
    public final BlockingQueue<BTDownload> updated = new LinkedBlockingQueue<>();
    public final BlockingQueue<BTDownload> finished = new LinkedBlockingQueue<>();

    @Override
    public void started(BTEngine engine) {}

    @Override
    public void stopped(BTEngine engine) {}

    @Override
    public void downloadAdded(BTEngine engine, BTDownload dl) {
      added.add(dl);
    }

    @Override
    public void downloadUpdate(BTEngine engine, BTDownload dl) {
      updated.add(dl);
    }

    @Override
    public void downloadFinished(BTEngine engine, BTDownload dl) {
      finished.add(dl);
    }

    /** The next download in {@code queue} named {@code name}, skipping others. */
    public static BTDownload next(BlockingQueue<BTDownload> queue, String name) {
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
      try {
        while (true) {
          long left = deadline - System.nanoTime();
          BTDownload dl = left > 0 ? queue.poll(left, TimeUnit.NANOSECONDS) : null;
          assertNotNull("timed out waiting for a download named " + name, dl);
          if (name.equals(dl.getName())) {
            return dl;
          }
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new AssertionError(e);
      }
    }
  }
}
