/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.android.search;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Application;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.core.IceBridgePortPreferences;
import com.frostwire.android.gui.NetworkManager;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.search.relay.IdentityKeys;
import com.frostwire.search.relay.PeerDirectory;
import com.frostwire.search.relay.PeerDiscoveryScheduler;
import com.frostwire.search.relay.PeerKarmaCache;
import com.frostwire.search.relay.RelaySearchService;
import com.frostwire.search.relay.icebridge.IceBridgeConfig;
import com.frostwire.search.relay.icebridge.IceBridgeServer;
import com.frostwire.search.relay.icebridge.client.IceBridgeClient;
import com.frostwire.search.relay.icebridge.client.IceBridgeSearchTransport;
import com.frostwire.search.relay.icebridge.client.IncomingSearchRequestHandler;
import com.frostwire.search.relay.icebridge.client.PeerRegistrySync;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Configuration readers, guards and shutdown of {@link AndroidRelayStack}, without native code. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class AndroidRelayStackHelpersTest {

  @Rule public TemporaryFolder temp = new TemporaryFolder();

  @After
  public void clearLive() throws Exception {
    Field live = AndroidRelayStack.class.getDeclaredField("live");
    live.setAccessible(true);
    live.set(null, null);
  }

  private static Object invoke(String name, Class<?>[] types, Object... args) throws Exception {
    Method method = AndroidRelayStack.class.getDeclaredMethod(name, types);
    method.setAccessible(true);
    try {
      return method.invoke(null, args);
    } catch (InvocationTargetException e) {
      if (e.getCause() instanceof Exception) throw (Exception) e.getCause();
      throw e;
    }
  }

  @Test
  public void publicCatalogDefaultsToTheSettingAndFailsClosedWhenUnreadable() {
    ConfigurationManager configuration = mock(ConfigurationManager.class);
    try (MockedStatic<ConfigurationManager> config = mockStatic(ConfigurationManager.class)) {
      config.when(ConfigurationManager::instance).thenReturn(configuration);
      when(configuration.getBoolean(Constants.PREF_KEY_ICEBRIDGE_PUBLIC_CATALOG)).thenReturn(true);
      assertTrue(AndroidRelayStack.isPublicCatalogEnabled());
      when(configuration.getBoolean(Constants.PREF_KEY_ICEBRIDGE_PUBLIC_CATALOG)).thenReturn(false);
      assertFalse(AndroidRelayStack.isPublicCatalogEnabled());
      when(configuration.getBoolean(Constants.PREF_KEY_ICEBRIDGE_PUBLIC_CATALOG))
          .thenThrow(new IllegalStateException("preferences unavailable"));
      assertFalse(AndroidRelayStack.isPublicCatalogEnabled());
      assertFalse(
          "an unreadable setting also disables participation",
          AndroidRelayStack.isParticipationEnabled());
    }
  }

  @Test
  public void networkIsDeniedWithNeitherWifiNorAllowedMobileData() {
    ConfigurationManager configuration = mock(ConfigurationManager.class);
    NetworkManager network = mock(NetworkManager.class);
    try (MockedStatic<ConfigurationManager> config = mockStatic(ConfigurationManager.class);
        MockedStatic<NetworkManager> networks = mockStatic(NetworkManager.class)) {
      config.when(ConfigurationManager::instance).thenReturn(configuration);
      networks.when(NetworkManager::instance).thenReturn(network);
      assertFalse("no data connection at all", AndroidRelayStack.isNetworkAllowed());
      when(network.isDataMobileUp()).thenReturn(true);
      assertTrue(AndroidRelayStack.isNetworkAllowed());
      when(configuration.getBoolean(Constants.PREF_KEY_NETWORK_BITTORRENT_ON_VPN_ONLY))
          .thenReturn(true);
      assertFalse("VPN-only without a tunnel", AndroidRelayStack.isNetworkAllowed());
      when(network.isTunnelUp()).thenReturn(true);
      assertTrue(AndroidRelayStack.isNetworkAllowed());
    }
  }

  @Test
  public void configuredRoleParsesCaseInsensitivelyAndDefaultsToBoth() throws Exception {
    ConfigurationManager configuration = mock(ConfigurationManager.class);
    try (MockedStatic<ConfigurationManager> config = mockStatic(ConfigurationManager.class)) {
      config.when(ConfigurationManager::instance).thenReturn(configuration);
      when(configuration.getString(Constants.PREF_KEY_ICEBRIDGE_ROLE)).thenReturn(" client ");
      assertEquals(IceBridgeConfig.Role.CLIENT, invoke("readConfiguredRole", new Class<?>[0]));
      when(configuration.getString(Constants.PREF_KEY_ICEBRIDGE_ROLE)).thenReturn("not-a-role");
      assertEquals(IceBridgeConfig.Role.BOTH, invoke("readConfiguredRole", new Class<?>[0]));
      when(configuration.getString(Constants.PREF_KEY_ICEBRIDGE_ROLE)).thenReturn("");
      assertEquals(IceBridgeConfig.Role.BOTH, invoke("readConfiguredRole", new Class<?>[0]));
      when(configuration.getString(Constants.PREF_KEY_ICEBRIDGE_ROLE)).thenReturn(null);
      assertEquals(IceBridgeConfig.Role.BOTH, invoke("readConfiguredRole", new Class<?>[0]));
      when(configuration.getString(Constants.PREF_KEY_ICEBRIDGE_ROLE))
          .thenThrow(new IllegalStateException("preferences unavailable"));
      assertEquals(IceBridgeConfig.Role.BOTH, invoke("readConfiguredRole", new Class<?>[0]));
    }
  }

  @Test
  public void configuredPortFollowsThePreferenceAndFallsBackWhenUnreadable() throws Exception {
    ConfigurationManager configuration = mock(ConfigurationManager.class);
    try (MockedStatic<ConfigurationManager> config = mockStatic(ConfigurationManager.class)) {
      config.when(ConfigurationManager::instance).thenReturn(configuration);
      for (String raw : new String[] {"6890", "0", "", "garbage", "99999"}) {
        when(configuration.getString(Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT)).thenReturn(raw);
        assertEquals(
            "raw=" + raw,
            IceBridgePortPreferences.configuredPort(raw, true, 0),
            invoke("readConfiguredRudpPort", new Class<?>[0]));
      }
      when(configuration.getString(Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT))
          .thenThrow(new IllegalStateException("preferences unavailable"));
      assertEquals(0, invoke("readConfiguredRudpPort", new Class<?>[0]));
      assertEquals(
          77, invoke("readConfiguredPort", new Class<?>[] {String.class, int.class}, "k", 77));
    }
  }

  @Test
  public void remoteConfigKeepsUrlAndTokenLinesAndSkipsCommentsAndBlanks() throws Exception {
    File file = temp.newFile("icebridge-remote.txt");
    Files.write(
        file.toPath(),
        "# remote mesh\n\n  https://relay.example:8443  \n\ttoken-123\t\n"
            .getBytes(StandardCharsets.UTF_8));
    String[] lines = (String[]) invoke("readRemoteConfigLines", new Class<?>[] {File.class}, file);
    assertArrayEquals(new String[] {"https://relay.example:8443", "token-123"}, lines);
    try {
      invoke("readRemoteConfigLines", new Class<?>[] {File.class}, new File(temp.getRoot(), "no"));
      fail("a missing file is an error the caller logs");
    } catch (java.io.IOException expected) {
      // startup logs and carries on without remote configuration
    }
  }

  @Test
  public void requirePermittedThrowsOnlyAfterRevocation() throws Exception {
    invoke(
        "requirePermitted", new Class<?>[] {BooleanSupplier.class}, (BooleanSupplier) () -> true);
    try {
      invoke(
          "requirePermitted",
          new Class<?>[] {BooleanSupplier.class},
          (BooleanSupplier) () -> false);
      fail("revoked participation must abort startup");
    } catch (IllegalStateException expected) {
      assertTrue(expected.getMessage().contains("revoked"));
    }
  }

  @Test
  public void withdrawTorrentWithoutALiveStackIsANoOp() {
    AndroidRelayStack.withdrawTorrent("abc");
    AndroidRelayStack.withdrawTorrent(null);
    assertNull(AndroidRelayStack.live());
  }

  @Test
  public void anOwnerLosingItsStackToAnotherServiceIsRefusedUntilItIsRevoked() throws Exception {
    AtomicBoolean permitted = new AtomicBoolean(true);
    Fixture fixture = new Fixture(permitted::get);
    ConfigurationManager configuration = mock(ConfigurationManager.class);
    NetworkManager network = mock(NetworkManager.class);
    try (MockedStatic<ConfigurationManager> config = mockStatic(ConfigurationManager.class);
        MockedStatic<NetworkManager> networks = mockStatic(NetworkManager.class)) {
      config.when(ConfigurationManager::instance).thenReturn(configuration);
      networks.when(NetworkManager::instance).thenReturn(network);
      when(configuration.getBoolean(Constants.PREF_KEY_ICEBRIDGE_ENABLED)).thenReturn(true);
      when(network.isDataWIFIUp()).thenReturn(true);
      fixture.makeLive();
      assertSame(fixture.stack, AndroidRelayStack.live());
      assertNull(
          "a permitted live stack is never lent to another owner",
          AndroidRelayStack.start(null, null, null, () -> true));
      assertSame(fixture.stack, AndroidRelayStack.live());
    }
  }

  @Test
  public void catalogBrowsingNeedsATransportAndAnIdentity() throws Exception {
    Fixture fixture = new Fixture(() -> true);
    fixture.transport = null;
    fixture.build();
    assertFalse(fixture.stack.canBrowseCatalog());
    assertTrue(fixture.stack.browseCatalog(new byte[32], 10).isEmpty());
    Fixture other = new Fixture(() -> true);
    other.build();
    assertTrue(other.stack.canBrowseCatalog());
    assertTrue("null peer", other.stack.browseCatalog(null, 10).isEmpty());
    assertTrue("short peer key", other.stack.browseCatalog(new byte[5], 10).isEmpty());
    assertSame(other.localIndex, other.stack.localIndex());
    assertSame(other.identity, other.stack.identity());
    assertSame(other.server, other.stack.server());
    assertSame(other.client, other.stack.client());
    assertSame(other.transport, other.stack.transport());
    assertSame(other.searchService, other.stack.searchService());
    assertSame(other.peerDirectory, other.stack.peerDirectory());
  }

  @Test
  public void deactivateDeniesImmediatelyAndStopsTheInboundEndpoints() throws Exception {
    AtomicBoolean permitted = new AtomicBoolean(true);
    Fixture fixture = new Fixture(permitted::get);
    fixture.build();
    fixture.stack.deactivate();
    verify(fixture.incomingHandler).stop();
    verify(fixture.transport).close();
  }

  @Test
  public void closeOffTheMainThreadShutsEveryOwnedComponentAndClearsTheLiveStack()
      throws Exception {
    Fixture fixture = new Fixture(() -> true);
    fixture.build();
    fixture.makeLive();
    try (MockedStatic<SystemUtils> utils = mockStatic(SystemUtils.class)) {
      utils.when(SystemUtils::isUIThread).thenReturn(false);
      fixture.stack.close();
    }
    fixture.verifyShutdown();
    assertNull(AndroidRelayStack.live());
    // A second close is ignored: cleanup runs once.
    fixture.stack.close();
    verify(fixture.client).close();
  }

  @Test
  public void closeOnTheMainThreadHandsTheBlockingWorkToTheCleanupWorker() throws Exception {
    Fixture fixture = new Fixture(() -> true);
    fixture.build();
    fixture.makeLive();
    try (MockedStatic<SystemUtils> utils = mockStatic(SystemUtils.class)) {
      utils.when(SystemUtils::isUIThread).thenReturn(true);
      fixture.stack.close();
    }
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (AndroidRelayStack.live() != null && System.nanoTime() < deadline) {
      Thread.sleep(10);
    }
    assertNull("cleanup worker must clear the live stack", AndroidRelayStack.live());
    fixture.verifyShutdown();
  }

  @Test
  public void closingAStackThatIsNotLiveLeavesTheComponentsAlone() throws Exception {
    Fixture fixture = new Fixture(() -> true);
    fixture.build();
    try (MockedStatic<SystemUtils> utils = mockStatic(SystemUtils.class)) {
      utils.when(SystemUtils::isUIThread).thenReturn(false);
      fixture.stack.close();
    }
    verify(fixture.client, org.mockito.Mockito.never()).close();
  }

  @Test
  public void failuresWhileClosingOneComponentDoNotSkipTheRest() throws Exception {
    Fixture fixture = new Fixture(() -> true);
    fixture.build();
    fixture.makeLive();
    doThrow(new IllegalStateException("client")).when(fixture.client).close();
    doThrow(new IllegalStateException("server")).when(fixture.server).close();
    doThrow(new IllegalStateException("scheduler")).when(fixture.peerDiscoveryScheduler).stop();
    doThrow(new IllegalStateException("sync")).when(fixture.peerRegistrySync).close();
    try (MockedStatic<SystemUtils> utils = mockStatic(SystemUtils.class)) {
      utils.when(SystemUtils::isUIThread).thenReturn(false);
      fixture.stack.close();
    }
    verify(fixture.karmaCache).close();
    assertNull(AndroidRelayStack.live());
  }

  /** Builds a stack from mocks through the private constructor. */
  private final class Fixture {
    final BooleanSupplier permitted;
    final AtomicBoolean active = new AtomicBoolean(true);
    AndroidLocalIndex localIndex = mock(AndroidLocalIndex.class);
    IdentityKeys identity = mock(IdentityKeys.class);
    IceBridgeServer server = mock(IceBridgeServer.class);
    IceBridgeClient client = mock(IceBridgeClient.class);
    IceBridgeSearchTransport transport = mock(IceBridgeSearchTransport.class);
    RelaySearchService searchService = mock(RelaySearchService.class);
    IncomingSearchRequestHandler incomingHandler = mock(IncomingSearchRequestHandler.class);
    PeerDirectory peerDirectory = mock(PeerDirectory.class);
    PeerRegistrySync peerRegistrySync = mock(PeerRegistrySync.class);
    PeerDiscoveryScheduler peerDiscoveryScheduler = mock(PeerDiscoveryScheduler.class);
    AndroidLanBeacon lanBeacon = mock(AndroidLanBeacon.class);
    BTEngine btEngine = mock(BTEngine.class);
    AndroidSharedTorrentIndexer indexer = mock(AndroidSharedTorrentIndexer.class);
    PeerKarmaCache karmaCache = mock(PeerKarmaCache.class);
    AndroidRelayStack stack;

    Fixture(BooleanSupplier permitted) {
      this.permitted = permitted;
    }

    void build() throws Exception {
      Constructor<?> ctor = AndroidRelayStack.class.getDeclaredConstructors()[0];
      ctor.setAccessible(true);
      stack =
          (AndroidRelayStack)
              ctor.newInstance(
                  localIndex,
                  identity,
                  server,
                  client,
                  transport,
                  searchService,
                  incomingHandler,
                  peerDirectory,
                  peerRegistrySync,
                  peerDiscoveryScheduler,
                  lanBeacon,
                  null,
                  null,
                  null,
                  null,
                  btEngine,
                  indexer,
                  null,
                  null,
                  karmaCache,
                  active,
                  permitted);
    }

    void makeLive() throws Exception {
      if (stack == null) build();
      Field live = AndroidRelayStack.class.getDeclaredField("live");
      live.setAccessible(true);
      live.set(null, stack);
    }

    void verifyShutdown() {
      verify(client).close();
      verify(server).close();
      verify(indexer).close();
      verify(peerDiscoveryScheduler).stop();
      verify(lanBeacon).close();
      verify(peerRegistrySync).close();
      verify(karmaCache).close();
      verify(incomingHandler).stop();
      verify(transport).close();
      assertFalse(active.get());
    }
  }
}
