/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.android.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import android.app.Application;
import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.NetworkManager;
import com.frostwire.bittorrent.BTEngine;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Real startup of the relay stack against a mocked engine: every phase, failure and shutdown. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class AndroidRelayStackStartupTest {

  @Rule public TemporaryFolder temp = new TemporaryFolder();

  /**
   * A test that closes a stack leaves its publication workers draining; on a slow runner they need
   * longer than the stack's own 2 s wait, and the next test's start() is refused ("Previous startup
   * is still draining"). Every test begins once the previous one has fully drained.
   */
  @Before
  public void waitForThePreviousStackToDrain() throws InterruptedException {
    long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(60);
    while (AndroidRelayStack.retiring() && System.nanoTime() < deadline) {
      Thread.sleep(50);
    }
    assertTrue("the previous stack never finished draining", !AndroidRelayStack.retiring());
  }

  private static final class Recorder implements AndroidRelayStack.StartupObserver {
    final List<RelayStartupTracker.Phase> phases = new ArrayList<>();
    final List<Throwable> failures = new ArrayList<>();

    @Override
    public void phase(RelayStartupTracker.Phase phase) {
      phases.add(phase);
    }

    @Override
    public void failed(Throwable error) {
      failures.add(error);
    }
  }

  @Test
  public void startupThatCannotLoadItsIdentityIsReportedAndCleanedUp() throws Exception {
    Context context = ApplicationProvider.getApplicationContext();
    // A directory where identity.dat should be: loading or creating the identity cannot succeed.
    File home = temp.newFolder("home");
    assertTrue(new File(home, com.frostwire.search.relay.RelayConstants.IDENTITY_FILE).mkdirs());
    ConfigurationManager configuration = mock(ConfigurationManager.class);
    NetworkManager network = mock(NetworkManager.class);
    Recorder observer = new Recorder();
    try (MockedStatic<ConfigurationManager> config = mockStatic(ConfigurationManager.class);
        MockedStatic<NetworkManager> networks = mockStatic(NetworkManager.class)) {
      config.when(ConfigurationManager::instance).thenReturn(configuration);
      networks.when(NetworkManager::instance).thenReturn(network);
      when(configuration.getBoolean(Constants.PREF_KEY_ICEBRIDGE_ENABLED)).thenReturn(true);
      when(network.isDataWIFIUp()).thenReturn(true);
      AndroidRelayStack stack =
          AndroidRelayStack.start(context, home, mock(BTEngine.class), () -> true, observer);
      assertNull(stack);
    }
    assertNull(AndroidRelayStack.live());
    assertEquals(List.of(RelayStartupTracker.Phase.IDENTITY), observer.phases);
    assertEquals(1, observer.failures.size());
    assertNotNull(observer.failures.get(0));
    // The failed generation drained, so the next attempt really starts instead of being refused.
    Recorder retry = new Recorder();
    try (MockedStatic<ConfigurationManager> config = mockStatic(ConfigurationManager.class);
        MockedStatic<NetworkManager> networks = mockStatic(NetworkManager.class)) {
      config.when(ConfigurationManager::instance).thenReturn(configuration);
      networks.when(NetworkManager::instance).thenReturn(network);
      assertNull(AndroidRelayStack.start(context, home, mock(BTEngine.class), () -> true, retry));
    }
    assertEquals(List.of(RelayStartupTracker.Phase.IDENTITY), retry.phases);
  }

  @Test
  public void startupWithoutAnObserverStillReturnsNullOnFailure() throws Exception {
    Context context = ApplicationProvider.getApplicationContext();
    File home = temp.newFolder("home2");
    assertTrue(new File(home, com.frostwire.search.relay.RelayConstants.IDENTITY_FILE).mkdirs());
    ConfigurationManager configuration = mock(ConfigurationManager.class);
    NetworkManager network = mock(NetworkManager.class);
    try (MockedStatic<ConfigurationManager> config = mockStatic(ConfigurationManager.class);
        MockedStatic<NetworkManager> networks = mockStatic(NetworkManager.class)) {
      config.when(ConfigurationManager::instance).thenReturn(configuration);
      networks.when(NetworkManager::instance).thenReturn(network);
      when(configuration.getBoolean(Constants.PREF_KEY_ICEBRIDGE_ENABLED)).thenReturn(true);
      when(network.isDataWIFIUp()).thenReturn(true);
      assertNull(AndroidRelayStack.start(context, home, mock(BTEngine.class), () -> true));
    }
    assertNull(AndroidRelayStack.live());
  }

  /** A home directory holding a saved identity, so startup does not spend seconds mining one. */
  private File homeWithIdentity(String name) throws Exception {
    File home = temp.newFolder(name);
    java.security.KeyPair kp =
        java.security.KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    byte[] enc = kp.getPrivate().getEncoded();
    byte[] pubEnc = kp.getPublic().getEncoded();
    com.frostwire.search.relay.IdentityKeys keys =
        TestIdentityKeys.fromSeedWithoutNative(
            java.util.Arrays.copyOfRange(enc, enc.length - 32, enc.length),
            java.util.Arrays.copyOfRange(pubEnc, pubEnc.length - 32, pubEnc.length));
    com.frostwire.search.relay.IdentityKeys.save(
        keys, new File(home, com.frostwire.search.relay.RelayConstants.IDENTITY_FILE));
    return home;
  }

  /** Runs {@code body} against a configured, enabled participation environment. */
  private interface Body {
    void run(Context context, ConfigurationManager configuration) throws Exception;
  }

  private void withParticipation(Body body) throws Exception {
    Context context = ApplicationProvider.getApplicationContext();
    ConfigurationManager configuration = mock(ConfigurationManager.class);
    NetworkManager network = mock(NetworkManager.class);
    try (MockedStatic<ConfigurationManager> config = mockStatic(ConfigurationManager.class);
        MockedStatic<NetworkManager> networks = mockStatic(NetworkManager.class)) {
      config.when(ConfigurationManager::instance).thenReturn(configuration);
      networks.when(NetworkManager::instance).thenReturn(network);
      when(configuration.getBoolean(Constants.PREF_KEY_ICEBRIDGE_ENABLED)).thenReturn(true);
      when(network.isDataWIFIUp()).thenReturn(true);
      body.run(context, configuration);
    }
  }

  private static void shutDown(AndroidRelayStack stack) {
    if (stack == null) return;
    try (MockedStatic<com.frostwire.android.util.SystemUtils> utils =
        mockStatic(com.frostwire.android.util.SystemUtils.class)) {
      utils.when(com.frostwire.android.util.SystemUtils::isUIThread).thenReturn(false);
      stack.close();
    }
  }

  @Test
  public void anEmbeddedNodeStartsEveryPhaseThenClosesCleanly() throws Exception {
    File home = homeWithIdentity("embedded");
    Recorder observer = new Recorder();
    withParticipation(
        (context, configuration) -> {
          AndroidRelayStack stack =
              AndroidRelayStack.start(context, home, mock(BTEngine.class), () -> true, observer);
          try {
            assertNotNull("startup failures: " + observer.failures, stack);
            assertSame(stack, AndroidRelayStack.live());
            assertEquals(
                List.of(
                    RelayStartupTracker.Phase.IDENTITY,
                    RelayStartupTracker.Phase.INDEX,
                    RelayStartupTracker.Phase.KARMA,
                    RelayStartupTracker.Phase.SERVER,
                    RelayStartupTracker.Phase.TRANSPORT,
                    RelayStartupTracker.Phase.DISCOVERY),
                observer.phases);
            assertTrue(observer.failures.isEmpty());
            assertNotNull("the embedded node runs its own server", stack.server());
            assertNotNull(stack.client());
            assertNotNull(stack.transport());
            assertNotNull(stack.identity());
            assertNotNull(stack.searchService());
            assertNotNull(stack.peerDirectory());
            assertNotNull(stack.localIndex());
            assertTrue(stack.canBrowseCatalog());
            assertTrue(
                "an unknown peer has no catalog", stack.browseCatalog(new byte[32], 50).isEmpty());
            assertNull(
                "the live stack is never lent to a second owner",
                AndroidRelayStack.start(context, home, mock(BTEngine.class), () -> true));
          } finally {
            shutDown(stack);
          }
          assertNull(AndroidRelayStack.live());
        });
  }

  @Test
  public void aRemoteIceBridgeConfiguredInAFileReplacesTheEmbeddedServer() throws Exception {
    File home = homeWithIdentity("remote");
    java.nio.file.Files.write(
        new File(home, "icebridge-remote.txt").toPath(),
        "# forwarder\nhttp://127.0.0.1:1\nsecret\n"
            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    Recorder observer = new Recorder();
    withParticipation(
        (context, configuration) -> {
          AndroidRelayStack stack =
              AndroidRelayStack.start(context, home, mock(BTEngine.class), () -> true, observer);
          try {
            assertNotNull("startup failures: " + observer.failures, stack);
            assertNull("a remote forwarder owns the mesh", stack.server());
            assertNotNull(stack.client());
          } finally {
            shutDown(stack);
          }
          assertNull(AndroidRelayStack.live());
        });
  }

  @Test
  public void remotePreferencesAndTheClientRoleAreHonoured() throws Exception {
    File home = homeWithIdentity("remote-prefs");
    Recorder observer = new Recorder();
    withParticipation(
        (context, configuration) -> {
          when(configuration.getBoolean(Constants.PREF_KEY_ICEBRIDGE_USE_REMOTE)).thenReturn(true);
          when(configuration.getString(Constants.PREF_KEY_ICEBRIDGE_REMOTE_URL, ""))
              .thenReturn("http://127.0.0.1:1");
          when(configuration.getString(Constants.PREF_KEY_ICEBRIDGE_REMOTE_TOKEN, ""))
              .thenReturn("");
          when(configuration.getString(Constants.PREF_KEY_ICEBRIDGE_ROLE)).thenReturn("client");
          AndroidRelayStack stack =
              AndroidRelayStack.start(context, home, mock(BTEngine.class), () -> true, observer);
          try {
            assertNotNull("startup failures: " + observer.failures, stack);
            assertNull(stack.server());
          } finally {
            shutDown(stack);
          }
        });
  }

  @Test
  public void participationRevokedMidStartupAbortsAndCleansUp() throws Exception {
    File home = homeWithIdentity("revoked");
    Recorder observer = new Recorder();
    java.util.concurrent.atomic.AtomicInteger checks =
        new java.util.concurrent.atomic.AtomicInteger();
    withParticipation(
        (context, configuration) -> {
          AndroidRelayStack stack =
              AndroidRelayStack.start(
                  context,
                  home,
                  mock(BTEngine.class),
                  () -> checks.incrementAndGet() < 8,
                  observer);
          assertNull(stack);
        });
    assertEquals(1, observer.failures.size());
    assertTrue(observer.failures.get(0) instanceof IllegalStateException);
    assertNull(AndroidRelayStack.live());
  }
}
