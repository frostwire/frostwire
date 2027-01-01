/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.android.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import com.frostwire.android.core.IceBridgeNative;
import com.frostwire.search.relay.icebridge.IceBridgeConfig;
import com.frostwire.search.relay.icebridge.client.IceBridgeClient;
import java.io.File;
import java.io.IOException;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** Exercises the real control client and Java fallback without loading the JNI library. */
@RunWith(RobolectricTestRunner.class)
@Config(
    sdk = 28,
    application = Application.class,
    instrumentedPackages = "com.frostwire.android.core",
    shadows = LocalRelayTest.Native.class)
public class LocalRelayTest {
  /** Simulates the native handle and lets the test control the HTTP response. */
  @Implements(value = IceBridgeNative.class, isInAndroidSdk = false)
  public static class Native {
    static int starts;
    static int stops;
    static String identity;
    static int role;
    static int udp;
    static String token;
    static int control;
    static Throwable failure;

    @Implementation
    protected static void __staticInitializer__() {}

    @Implementation
    protected static long start(
        String file, int code, String host, int port, int http, String auth, boolean shared)
        throws Throwable {
      starts++;
      if (failure != null) throw failure;
      assertEquals("0.0.0.0", host);
      assertEquals(0, http);
      assertFalse(shared);
      identity = file;
      role = code;
      udp = port;
      token = auth;
      return 42;
    }

    @Implementation
    protected static int udpPort(long handle) {
      assertEquals(42, handle);
      return udp == 0 ? 7123 : udp;
    }

    @Implementation
    protected static int controlPort(long handle) {
      assertEquals(42, handle);
      return control;
    }

    @Implementation
    protected static int sessionCount(long handle) {
      assertEquals(42, handle);
      return 3;
    }

    @Implementation
    protected static void stop(long handle) {
      assertEquals(42, handle);
      stops++;
    }
  }

  /** Isolates each saved identity. */
  @Rule public final TemporaryFolder temp = new TemporaryFolder();

  private File identity;

  /** Starts each case with no native handle. */
  @Before
  public void prepare() throws Exception {
    Native.starts = Native.stops = 0;
    Native.failure = null;
    identity = new File(temp.getRoot(), "identity.dat");
    TestIdentityKeys.save(identity);
  }

  private IceBridgeConfig config(IceBridgeConfig.Role role, int udp) {
    return IceBridgeConfig.newBuilder()
        .identityFile(identity)
        .role(role)
        .relayPort(0)
        .rudpPort(udp)
        .build();
  }

  private void expectJava(boolean enabled) throws Exception {
    AndroidRelayStack.LocalConnection connection =
        AndroidRelayStack.startLocal(config(IceBridgeConfig.Role.CLIENT, 0), enabled, () -> true);
    try (LocalRelay relay = connection.relay();
        IceBridgeClient client = connection.client()) {
      assertNotNull(relay.metrics());
      assertTrue(relay.rudpPort() > 0);
      assertTrue(client.health());
      assertEquals(relay.rudpPort(), client.rudpPort(10000));
    }
    assertEquals(enabled ? 1 : 0, Native.starts);
  }

  /** Off means JNI is never called. */
  @Test
  public void disabledStartsOnlyJava() throws Exception {
    expectJava(false);
  }

  /** Missing ABI or library leaves Java usable. */
  @Test
  public void missingLibraryFallsBack() throws Exception {
    Native.failure = new UnsatisfiedLinkError("missing");
    expectJava(true);
  }

  /** Native bind errors also select Java. */
  @Test
  public void failedStartFallsBack() throws Exception {
    Native.failure = new IOException("bind failed");
    expectJava(true);
  }

  /** A bad control response must release the native handle before retrying. */
  @Test
  public void unhealthyRelayIsStopped() throws Exception {
    try (MockWebServer http = new MockWebServer()) {
      http.start();
      Native.control = http.getPort();
      http.enqueue(new MockResponse.Builder().body("{\"ok\":false}").build());
      expectJava(true);
      assertEquals(1, Native.stops);
    }
  }

  /** Revocation immediately after native start must stop the handle and abort the stack. */
  @Test
  public void cancelledStartupDoesNotRetry() {
    assertThrows(
        IllegalStateException.class,
        () ->
            AndroidRelayStack.startLocal(
                config(IceBridgeConfig.Role.BOTH, 0), true, () -> Native.starts == 0));
    assertEquals(1, Native.starts);
    assertEquals(1, Native.stops);
  }

  /** Each role uses its wire code and a fresh token on the actual control port. */
  @Test
  public void nativeSettingsAndAuthenticatedClient() throws Exception {
    IceBridgeConfig.Role[] roles = {
      IceBridgeConfig.Role.CLIENT, IceBridgeConfig.Role.FORWARDER, IceBridgeConfig.Role.BOTH
    };
    try (MockWebServer http = new MockWebServer()) {
      http.start();
      Native.control = http.getPort();
      String previous = null;
      for (int i = 0; i < roles.length; i++) {
        http.enqueue(new MockResponse.Builder().body("{\"ok\":true}").build());
        http.enqueue(
            new MockResponse.Builder().body("{\"ok\":true,\"data\":{\"rudpPort\":7124}}").build());
        AndroidRelayStack.LocalConnection connection =
            AndroidRelayStack.startLocal(config(roles[i], 7124), true, () -> true);
        try (LocalRelay relay = connection.relay();
            IceBridgeClient client = connection.client()) {
          assertEquals(identity.getAbsolutePath(), Native.identity);
          assertEquals(i, Native.role);
          assertEquals(7124, Native.udp);
          assertEquals(7124, relay.rudpPort());
          assertEquals(Native.control, relay.controlPort());
          assertEquals(3, relay.sessionCount());
          assertTrue(Native.token.matches("[0-9a-fA-F]{64}"));
          assertNotEquals(previous, Native.token);
          previous = Native.token;
          assertEquals(7124, client.rudpPort(10000));
          http.takeRequest();
          assertEquals(Native.token, http.takeRequest().getHeaders().get("X-IceBridge-Token"));
        }
        assertEquals(i + 1, Native.stops);
      }
    }
  }
}
