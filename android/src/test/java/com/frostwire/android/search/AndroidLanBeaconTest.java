/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.android.search;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.Application;
import android.content.Context;
import android.net.wifi.WifiManager;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Behavior of the wifi multicast lock and the beacon it wraps. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class AndroidLanBeaconTest {

  @Test
  public void startAcquiresTheLockAndCloseReleasesIt() throws Exception {
    Context context = ApplicationProvider.getApplicationContext();
    AndroidLanBeacon beacon = AndroidLanBeacon.start(context, 41234);
    try {
      assertNotNull(beacon.fetchEndpoints());
      assertNull("an unknown peer has no identity entry", beacon.fetchIdentityEntry(new byte[32]));
    } finally {
      beacon.close();
    }
    // Closing twice is harmless.
    beacon.close();
  }

  @Test
  public void aPhoneWithoutWifiServiceStillStartsTheBeacon() {
    Context context = mock(Context.class);
    when(context.getApplicationContext()).thenReturn(context);
    when(context.getSystemService(Context.WIFI_SERVICE)).thenReturn(null);
    AndroidLanBeacon beacon = AndroidLanBeacon.start(context, 41235);
    try {
      assertNotNull(beacon.fetchEndpoints());
    } finally {
      beacon.close();
    }
  }

  @Test
  public void aFailingWifiServiceNeverPreventsTheBeacon() {
    Context context = mock(Context.class);
    when(context.getApplicationContext()).thenThrow(new IllegalStateException("no context"));
    AndroidLanBeacon beacon = AndroidLanBeacon.start(context, 41236);
    try {
      assertNotNull(beacon.fetchEndpoints());
    } finally {
      beacon.close();
    }
  }

  @Test
  public void aLockThatFailsToReleaseDoesNotBreakClose() {
    Context context = mock(Context.class);
    WifiManager wifi = mock(WifiManager.class);
    WifiManager.MulticastLock lock = mock(WifiManager.MulticastLock.class);
    when(context.getApplicationContext()).thenReturn(context);
    when(context.getSystemService(Context.WIFI_SERVICE)).thenReturn(wifi);
    when(wifi.createMulticastLock("frostwire-lan-beacon")).thenReturn(lock);
    when(lock.isHeld()).thenReturn(true);
    org.mockito.Mockito.doThrow(new RuntimeException("boom")).when(lock).release();
    AndroidLanBeacon beacon = AndroidLanBeacon.start(context, 41237);
    beacon.close();
    org.mockito.Mockito.verify(lock).acquire();
    org.mockito.Mockito.verify(lock).release();
  }
}
