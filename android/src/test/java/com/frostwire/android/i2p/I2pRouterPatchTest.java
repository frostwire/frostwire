/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.i2p;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import net.i2p.I2PAppContext;
import net.i2p.router.RouterContext;
import net.i2p.router.crypto.pqc.MLKEMKeyFactory;
import net.i2p.router.crypto.ratchet.ECIESAEADEngine;
import net.i2p.router.crypto.ratchet.Elg2KeyFactory;
import net.i2p.router.transport.crypto.X25519KeyFactory;
import net.i2p.util.FortunaRandomSource;
import net.i2p.util.RandomSource;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Verifies that the Android build compiles and tests against the patched I2P 2.14.1 router classes
 * ({@code tools/i2p-router-patch/}, GitHub #1730) and that {@link Elg2KeyFactory} honors shutdown
 * signaled before {@code run()} entry without throwing an uncaught {@link IllegalStateException}.
 */
public class I2pRouterPatchTest {

  private static final String[] I2P_DIR_KEYS = {
    "i2p.dir.base", "i2p.dir.config", "i2p.dir.router", "i2p.dir.pid", "i2p.dir.log", "i2p.dir.app"
  };

  @Rule public TemporaryFolder tempFolder = new TemporaryFolder();

  @Test
  public void androidClasspathLoadsPatchedI2pShutdownClasses() throws Exception {
    assertNotNull(Elg2KeyFactory.class.getDeclaredField("_isShutdown"));
    assertNotNull(ECIESAEADEngine.class.getDeclaredField("_isShutdown"));
    assertNotNull(X25519KeyFactory.class.getDeclaredField("_isShutdown"));
    assertNotNull(MLKEMKeyFactory.class.getDeclaredField("_isShutdown"));
  }

  @Test
  public void elg2KeyFactoryShutdownBeforeRunEntryDoesNotThrowOnAndroidClasspath()
      throws Exception {
    File dir = tempFolder.newFolder("i2p-android-patch");
    Map<String, String> prev = new HashMap<>();
    String abs = dir.getAbsolutePath();
    for (String key : I2P_DIR_KEYS) {
      prev.put(key, System.getProperty(key));
      System.setProperty(key, abs);
    }
    Properties props = new Properties();
    props.setProperty("i2p.vmCommSystem", "true");
    props.setProperty("i2p.dummyNetDb", "true");
    props.setProperty("i2p.dummyTunnelManager", "true");
    props.setProperty("i2p.dummyPeerManager", "true");
    props.setProperty("i2p.dummyClientFacade", "true");
    props.setProperty("time.disabled", "true");

    FortunaRandomSource prng = null;
    AtomicReference<RandomSource> customRandom = new AtomicReference<>();
    try {
      I2PAppContext.getGlobalContext().random();
      RouterContext ctx =
          new RouterContext(null, props) {
            @Override
            public RandomSource random() {
              RandomSource r = customRandom.get();
              return r != null ? r : super.random();
            }
          };
      prng = new FortunaRandomSource(ctx);
      customRandom.set(prng);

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
              while (true) {
                try {
                  assertTrue(allowRun.await(10, TimeUnit.SECONDS));
                  break;
                } catch (InterruptedException ie) {
                  interrupted = true;
                }
              }
              if (interrupted) {
                Thread.currentThread().interrupt();
              }
              super.run();
            }
          };
      worker.setUncaughtExceptionHandler((t, e) -> uncaught.set(e));
      worker.start();

      assertTrue(atPreRun.await(10, TimeUnit.SECONDS));
      Thread shutdownCaller = new Thread(worker::shutdown, "android-elg2-shutdown");
      shutdownCaller.start();

      assertTrue(interruptSeen.await(10, TimeUnit.SECONDS));
      prng.shutdown();
      allowRun.countDown();

      worker.join(10_000);
      shutdownCaller.join(10_000);
      assertFalse(worker.isAlive());
      assertNull(uncaught.get());
    } finally {
      customRandom.set(null);
      if (prng != null) {
        prng.shutdown();
      }
      for (Map.Entry<String, String> entry : prev.entrySet()) {
        if (entry.getValue() == null) {
          System.clearProperty(entry.getKey());
        } else {
          System.setProperty(entry.getKey(), entry.getValue());
        }
      }
    }
  }
}
