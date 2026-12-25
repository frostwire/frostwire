/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import net.i2p.I2PAppContext;
import net.i2p.crypto.EncType;
import net.i2p.crypto.KeyFactory;
import net.i2p.crypto.SessionKeyManager;
import net.i2p.router.ClientManagerFacade;
import net.i2p.router.Router;
import net.i2p.router.RouterContext;
import net.i2p.router.crypto.pqc.MLKEMKeyFactory;
import net.i2p.router.crypto.ratchet.ECIESAEADEngine;
import net.i2p.router.crypto.ratchet.Elg2KeyFactory;
import net.i2p.router.transport.crypto.X25519KeyFactory;
import net.i2p.stat.StatManager;
import net.i2p.util.FortunaRandomSource;
import net.i2p.util.RandomSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Regression tests for the local I2P 2.14.1 shutdown patch ({@code tools/i2p-router-patch/}, GitHub
 * #1730): verifies that precalc key-factory workers honor shutdown even before {@code run()} entry,
 * that {@link ECIESAEADEngine} cannot restart workers after shutdown, and that offline {@link
 * Router#shutdown(int)} with an unused {@link SessionKeyManager} does not spawn {@code EDH
 * Precalc}.
 */
class I2pRouterShutdownPatchTest {

  static {
    // As EmbeddedI2pRunner does: the Router class would switch every later test to GMT.
    System.setProperty("I2P_DISABLE_TIMEZONE_OVERRIDE", "true");
  }

  private static final String[] I2P_DIR_KEYS = {
    "i2p.dir.base", "i2p.dir.config", "i2p.dir.router", "i2p.dir.pid", "i2p.dir.log", "i2p.dir.app"
  };

  @BeforeAll
  static void initializeGlobalAppContext(@TempDir Path dir) {
    // Ensure a standalone I2PAppContext owns the JVM-wide global slot so per-test RouterContext
    // instances and their private FortunaRandomSource teardowns never poison other tests.
    Map<String, String> prev = setTempBaseDir(dir);
    try {
      I2PAppContext.getGlobalContext().random();
    } finally {
      restoreBaseDir(prev);
    }
  }

  private static final class HookedRandomSource extends FortunaRandomSource {
    private final Runnable onNextBytes1;

    HookedRandomSource(RouterContext ctx, Runnable onNextBytes1) {
      super(ctx);
      this.onNextBytes1 = onNextBytes1;
    }

    @Override
    public void nextBytes(byte[] buf) {
      if (buf != null && buf.length == 1 && onNextBytes1 != null) {
        onNextBytes1.run();
      }
      super.nextBytes(buf);
    }
  }

  private static final class HookedRouterContext extends RouterContext {
    private volatile RandomSource customRandom;
    private volatile boolean failStatManager;

    HookedRouterContext(Properties props) {
      super(null, props);
    }

    void setCustomRandom(RandomSource r) {
      this.customRandom = r;
    }

    void setFailStatManager(boolean fail) {
      this.failStatManager = fail;
    }

    @Override
    public RandomSource random() {
      RandomSource r = customRandom;
      return r != null ? r : super.random();
    }

    @Override
    public StatManager statManager() {
      if (failStatManager) {
        throw new IllegalStateException("StatManager is shut down");
      }
      return super.statManager();
    }
  }

  private static Properties offlineProperties() {
    Properties p = new Properties();
    p.setProperty("i2p.vmCommSystem", "true");
    p.setProperty("i2p.dummyNetDb", "true");
    p.setProperty("i2p.dummyTunnelManager", "true");
    p.setProperty("i2p.dummyPeerManager", "true");
    p.setProperty("i2p.dummyClientFacade", "false");
    p.setProperty("i2cp.disableInterface", "true");
    p.setProperty("time.disabled", "true");
    p.setProperty("i2np.upnp.enable", "false");
    p.setProperty("i2np.udp.enable", "false");
    p.setProperty("i2np.ntcp.enable", "false");
    p.setProperty("router.sharePercentage", "0");
    return p;
  }

  private static Map<String, String> setTempBaseDir(Path dir) {
    Map<String, String> previous = new HashMap<>();
    String abs = dir.toAbsolutePath().toString();
    for (String key : I2P_DIR_KEYS) {
      previous.put(key, System.getProperty(key));
      System.setProperty(key, abs);
    }
    return previous;
  }

  private static void restoreBaseDir(Map<String, String> previous) {
    for (Map.Entry<String, String> entry : previous.entrySet()) {
      if (entry.getValue() == null) {
        System.clearProperty(entry.getKey());
      } else {
        System.setProperty(entry.getKey(), entry.getValue());
      }
    }
  }

  private static void awaitPreservingInterrupt(CountDownLatch latch) {
    boolean interrupted = false;
    while (true) {
      try {
        assertTrue(latch.await(10, TimeUnit.SECONDS), "timed out waiting for latch");
        break;
      } catch (InterruptedException ie) {
        interrupted = true;
      }
    }
    if (interrupted) {
      Thread.currentThread().interrupt();
    }
  }

  @Test
  void elg2KeyFactoryShutdownBeforeRunEntryDoesNotThrowAtPrecalc154(@TempDir Path dir)
      throws Exception {
    Map<String, String> prev = setTempBaseDir(dir);
    HookedRouterContext ctx = null;
    FortunaRandomSource prng = null;
    try {
      ctx = new HookedRouterContext(offlineProperties());
      prng = new FortunaRandomSource(ctx);
      ctx.setCustomRandom(prng);

      CountDownLatch atPreRun = new CountDownLatch(1);
      CountDownLatch interruptSeen = new CountDownLatch(1);
      CountDownLatch allowRun = new CountDownLatch(1);
      AtomicReference<Throwable> uncaught = new AtomicReference<>();

      Elg2KeyFactory worker =
          new Elg2KeyFactory(ctx) {
            @Override
            public void run() {
              atPreRun.countDown();
              boolean interrupted = false;
              try {
                allowRun.await(10, TimeUnit.SECONDS);
              } catch (InterruptedException ie) {
                interrupted = true;
              }
              interruptSeen.countDown();
              awaitPreservingInterrupt(allowRun);
              if (interrupted) {
                Thread.currentThread().interrupt();
              }
              super.run();
            }
          };
      worker.setUncaughtExceptionHandler((t, e) -> uncaught.set(e));
      worker.start();

      assertTrue(atPreRun.await(10, TimeUnit.SECONDS), "worker did not reach pre-run latch");
      Thread shutdownCaller = new Thread(worker::shutdown, "elg2-shutdown-pos1");
      shutdownCaller.start();

      assertTrue(
          interruptSeen.await(10, TimeUnit.SECONDS), "worker did not observe shutdown interrupt");
      prng.shutdown();
      allowRun.countDown();

      worker.join(10_000);
      shutdownCaller.join(10_000);
      assertFalse(worker.isAlive(), "Elg2KeyFactory worker must exit after shutdown");
      assertNull(uncaught.get(), () -> "unexpected uncaught exception: " + uncaught.get());
    } finally {
      if (ctx != null) {
        ctx.setCustomRandom(null);
      }
      if (prng != null) {
        prng.shutdown();
      }
      restoreBaseDir(prev);
    }
  }

  @Test
  void elg2KeyFactoryShutdownBeforeRunEntryDoesNotReachOrThrowAtPrecalc155(@TempDir Path dir)
      throws Exception {
    Map<String, String> prev = setTempBaseDir(dir);
    HookedRouterContext ctx = null;
    FortunaRandomSource prng = null;
    try {
      ctx = new HookedRouterContext(offlineProperties());

      CountDownLatch atPreRun = new CountDownLatch(1);
      CountDownLatch interruptSeen = new CountDownLatch(1);
      CountDownLatch allowRun = new CountDownLatch(1);
      CountDownLatch reachedLine155 = new CountDownLatch(1);
      CountDownLatch prngShutDown = new CountDownLatch(1);
      AtomicBoolean armed155 = new AtomicBoolean(true);

      prng =
          new HookedRandomSource(
              ctx,
              () -> {
                if (armed155.compareAndSet(true, false)) {
                  reachedLine155.countDown();
                  awaitPreservingInterrupt(prngShutDown);
                }
              });
      ctx.setCustomRandom(prng);

      AtomicReference<Throwable> uncaught = new AtomicReference<>();
      Elg2KeyFactory worker =
          new Elg2KeyFactory(ctx) {
            @Override
            public void run() {
              atPreRun.countDown();
              boolean interrupted = false;
              try {
                allowRun.await(10, TimeUnit.SECONDS);
              } catch (InterruptedException ie) {
                interrupted = true;
              }
              interruptSeen.countDown();
              awaitPreservingInterrupt(allowRun);
              if (interrupted) {
                Thread.currentThread().interrupt();
              }
              super.run();
            }
          };
      worker.setUncaughtExceptionHandler((t, e) -> uncaught.set(e));
      worker.start();

      assertTrue(atPreRun.await(10, TimeUnit.SECONDS), "worker did not reach pre-run latch");
      Thread shutdownCaller = new Thread(worker::shutdown, "elg2-shutdown-pos2");
      shutdownCaller.start();

      assertTrue(
          interruptSeen.await(10, TimeUnit.SECONDS), "worker did not observe shutdown interrupt");
      allowRun.countDown();

      CountDownLatch either = new CountDownLatch(1);
      Thread watchLine155 =
          new Thread(
              () -> {
                try {
                  reachedLine155.await();
                } catch (InterruptedException ignored) {
                }
                either.countDown();
              },
              "watch-line155");
      Thread watchExit =
          new Thread(
              () -> {
                try {
                  worker.join(10_000);
                } catch (InterruptedException ignored) {
                }
                either.countDown();
              },
              "watch-exit");
      watchLine155.setDaemon(true);
      watchExit.setDaemon(true);
      watchLine155.start();
      watchExit.start();

      assertTrue(either.await(10, TimeUnit.SECONDS), "timed out waiting for exit or line 155");
      boolean hit155 = reachedLine155.getCount() == 0;
      prng.shutdown();
      prngShutDown.countDown();

      worker.join(10_000);
      shutdownCaller.join(10_000);
      assertFalse(hit155, "shut-down Elg2KeyFactory must not enter precalc()");
      assertFalse(worker.isAlive(), "Elg2KeyFactory worker must exit after shutdown");
      assertNull(uncaught.get(), () -> "unexpected uncaught exception: " + uncaught.get());
    } finally {
      if (ctx != null) {
        ctx.setCustomRandom(null);
      }
      if (prng != null) {
        prng.shutdown();
      }
      restoreBaseDir(prev);
    }
  }

  @Test
  void x25519KeyFactoryShutdownBeforeRunEntryDoesNotThrow(@TempDir Path dir) throws Exception {
    Map<String, String> prev = setTempBaseDir(dir);
    HookedRouterContext ctx = null;
    FortunaRandomSource prng = null;
    try {
      ctx = new HookedRouterContext(offlineProperties());
      prng = new FortunaRandomSource(ctx);
      ctx.setCustomRandom(prng);

      CountDownLatch atPreRun = new CountDownLatch(1);
      CountDownLatch interruptSeen = new CountDownLatch(1);
      CountDownLatch allowRun = new CountDownLatch(1);
      AtomicReference<Throwable> uncaught = new AtomicReference<>();

      X25519KeyFactory worker =
          new X25519KeyFactory(ctx) {
            @Override
            public void run() {
              atPreRun.countDown();
              boolean interrupted = false;
              try {
                allowRun.await(10, TimeUnit.SECONDS);
              } catch (InterruptedException ie) {
                interrupted = true;
              }
              interruptSeen.countDown();
              awaitPreservingInterrupt(allowRun);
              if (interrupted) {
                Thread.currentThread().interrupt();
              }
              super.run();
            }
          };
      worker.setUncaughtExceptionHandler((t, e) -> uncaught.set(e));
      worker.start();

      assertTrue(atPreRun.await(10, TimeUnit.SECONDS), "worker did not reach pre-run latch");
      Thread shutdownCaller = new Thread(worker::shutdown, "x25519-shutdown");
      shutdownCaller.start();

      assertTrue(
          interruptSeen.await(10, TimeUnit.SECONDS), "worker did not observe shutdown interrupt");
      prng.shutdown();
      allowRun.countDown();

      worker.join(10_000);
      shutdownCaller.join(10_000);
      assertFalse(worker.isAlive(), "X25519KeyFactory worker must exit after shutdown");
      assertNull(uncaught.get(), () -> "unexpected uncaught exception: " + uncaught.get());
    } finally {
      if (ctx != null) {
        ctx.setCustomRandom(null);
      }
      if (prng != null) {
        prng.shutdown();
      }
      restoreBaseDir(prev);
    }
  }

  @Test
  void mlkemKeyFactoryShutdownBeforeRunEntryExitsWithoutThrowing(@TempDir Path dir)
      throws Exception {
    Map<String, String> prev = setTempBaseDir(dir);
    try {
      HookedRouterContext ctx = new HookedRouterContext(offlineProperties());

      CountDownLatch atPreRun = new CountDownLatch(1);
      CountDownLatch interruptSeen = new CountDownLatch(1);
      CountDownLatch allowRun = new CountDownLatch(1);
      AtomicReference<Throwable> uncaught = new AtomicReference<>();

      MLKEMKeyFactory worker =
          new MLKEMKeyFactory(ctx, EncType.MLKEM768_X25519_INT) {
            @Override
            public void run() {
              atPreRun.countDown();
              boolean interrupted = false;
              try {
                allowRun.await(10, TimeUnit.SECONDS);
              } catch (InterruptedException ie) {
                interrupted = true;
              }
              interruptSeen.countDown();
              awaitPreservingInterrupt(allowRun);
              if (interrupted) {
                Thread.currentThread().interrupt();
              }
              super.run();
            }
          };
      worker.setUncaughtExceptionHandler((t, e) -> uncaught.set(e));
      worker.start();

      assertTrue(atPreRun.await(10, TimeUnit.SECONDS), "worker did not reach pre-run latch");
      Thread shutdownCaller = new Thread(worker::shutdown, "mlkem-shutdown");
      shutdownCaller.start();

      assertTrue(
          interruptSeen.await(10, TimeUnit.SECONDS), "worker did not observe shutdown interrupt");
      ctx.setFailStatManager(true);
      allowRun.countDown();

      worker.join(10_000);
      shutdownCaller.join(10_000);
      assertFalse(worker.isAlive(), "MLKEMKeyFactory worker must exit after shutdown");
      assertNull(uncaught.get(), () -> "unexpected uncaught exception: " + uncaught.get());
    } finally {
      restoreBaseDir(prev);
    }
  }

  @Test
  void eciesEngineDoesNotStartWorkersAfterShutdown(@TempDir Path dir) throws Exception {
    Map<String, String> prev = setTempBaseDir(dir);
    try {
      HookedRouterContext ctx = new HookedRouterContext(offlineProperties());
      ECIESAEADEngine engine = new ECIESAEADEngine(ctx);
      engine.shutdown();
      engine.startup();
      KeyFactory hybrid = engine.getHybridKeyFactory(EncType.MLKEM768_X25519);
      assertFalse(
          hybrid instanceof MLKEMKeyFactory,
          "getHybridKeyFactory must not spawn MLKEMKeyFactory after shutdown");
      assertFalse(
          hasLivePrecalcThread(), "no precalc worker thread may be running after engine shutdown");
    } finally {
      restoreBaseDir(prev);
    }
  }

  @Test
  void routerShutdownWithUnusedSessionKeyManagerStartsNoWorker(@TempDir Path dir) throws Exception {
    Path base = Files.createDirectories(dir.resolve("router"));
    Map<String, String> prev = setTempBaseDir(base);
    PrintStream origOut = System.out;
    PrintStream origErr = System.err;
    ScheduledExecutorService poller = Executors.newSingleThreadScheduledExecutor();
    Router router = null;
    try {
      router = new Router(offlineProperties());
      router.setKillVMOnEnd(false);
      router.runRouter();

      ClientManagerFacade cm = router.getContext().clientManager();
      Router r = router;
      CountDownLatch ready = new CountDownLatch(1);
      poller.scheduleAtFixedRate(
          () -> {
            synchronized (cm) {
              if (cm.isAlive() && r.getContext().keyManager().getPublicKey() != null) {
                ready.countDown();
              }
            }
          },
          0,
          10,
          TimeUnit.MILLISECONDS);
      assertTrue(ready.await(20, TimeUnit.SECONDS), "offline router did not reach clientManager");
      poller.shutdownNow();

      assertEquals(
          EncType.ECIES_X25519,
          router.getContext().keyManager().getPublicKey().getType(),
          "router should generate an ECIES_X25519 identity");
      assertFalse(hasLivePrecalcThread(), "no precalc worker should exist before shutdown");

      router.shutdown(Router.EXIT_HARD);

      assertEquals(
          SessionKeyManager.class,
          router.getContext().sessionKeyManager().getClass(),
          "shutdown must not lazily construct RatchetSKM when sessionKeyManager was unused");
      // Calling startup() after shutdown must remain a no-op (on stock 2.14.1, startup() throws
      // IllegalThreadStateException because shutdown2() already started _edhThread).
      router.getContext().eciesEngine().startup();
      assertFalse(hasLivePrecalcThread(), "no precalc worker may remain alive after shutdown");
    } finally {
      poller.shutdownNow();
      System.setOut(origOut);
      System.setErr(origErr);
      restoreBaseDir(prev);
    }
  }

  private static boolean hasLivePrecalcThread() {
    for (Thread t : Thread.getAllStackTraces().keySet()) {
      String name = t.getName();
      if (("EDH Precalc".equals(name) || "XDH Precalc".equals(name) || "MLKEM Precalc".equals(name))
          && t.isAlive()) {
        return true;
      }
    }
    return false;
  }
}
