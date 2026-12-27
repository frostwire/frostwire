/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ProviderInfo;
import android.os.IBinder;
import androidx.test.core.app.ApplicationProvider;
import com.frostwire.android.gui.MainApplication;
import com.google.android.gms.common.stats.ConnectionTracker;
import java.io.File;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * frostwire/frostwire#1756: on devices without Google's services, Firebase Analytics connected to
 * Play Services and crashed the app with "Failed to find provider
 * com.google.android.gsf.gservices".
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, application = GooglePlayServicesTest.App.class)
public class GooglePlayServicesTest {

  /** FrostWire's application without its startup. */
  public static class App extends MainApplication {
    @Override
    public void onCreate() {}
  }

  private final Context context = ApplicationProvider.getApplicationContext();
  private final Intent analytics =
      new Intent("com.google.android.gms.measurement.START").setPackage("com.google.android.gms");
  private final ServiceConnection connection =
      new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {}

        @Override
        public void onServiceDisconnected(ComponentName name) {}
      };

  @Test
  public void googlesLibraryIsRefusedWithoutGooglesServices() {
    // the way Google's libraries connect
    assertFalse(
        ConnectionTracker.getInstance()
            .bindService(context, analytics, connection, Context.BIND_AUTO_CREATE));

    assertEquals(0, bound());
  }

  @Test
  public void bothWaysToBindAreRefusedWithoutGooglesServices() {
    assertFalse(context.bindService(analytics, connection, Context.BIND_AUTO_CREATE));
    assertFalse(
        context.bindService(analytics, Context.BIND_AUTO_CREATE, Runnable::run, connection));

    assertEquals(0, bound());
  }

  @Test
  public void aServiceGivenByComponentIsRefusedToo() {
    Intent byComponent =
        new Intent().setComponent(new ComponentName("com.google.android.gms", "a.Service"));

    assertFalse(context.bindService(byComponent, connection, Context.BIND_AUTO_CREATE));
  }

  @Test
  public void nothingChangesWithGooglesServices() {
    installGoogleServicesFramework();

    assertTrue(
        ConnectionTracker.getInstance()
            .bindService(context, analytics, connection, Context.BIND_AUTO_CREATE));

    assertEquals(1, bound());
  }

  @Test
  public void otherServicesAreNotAffected() {
    Intent own = new Intent().setComponent(new ComponentName(context, "a.Service"));
    Intent billing = new Intent("a.BIND").setPackage("com.android.vending");

    assertTrue(context.bindService(own, connection, Context.BIND_AUTO_CREATE));
    assertTrue(context.bindService(billing, connection, Context.BIND_AUTO_CREATE));
  }

  /** Without this, Android 11+ hides the provider, and Analytics would stop on every device. */
  @Test
  public void manifestAsksToSeeTheProvider() throws Exception {
    Document manifest =
        DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(new File("AndroidManifest.xml"));
    NodeList queries = manifest.getElementsByTagName("queries");
    assertEquals(1, queries.getLength());
    NodeList providers = ((Element) queries.item(0)).getElementsByTagName("provider");
    assertEquals(1, providers.getLength());
    assertEquals(
        GooglePlayServices.GSERVICES_AUTHORITY,
        ((Element) providers.item(0)).getAttribute("android:authorities"));
  }

  private int bound() {
    return shadowOf((Application) context).getBoundServiceConnections().size();
  }

  private void installGoogleServicesFramework() {
    ProviderInfo provider = new ProviderInfo();
    provider.packageName = "com.google.android.gsf";
    provider.name = "com.google.android.gsf.GservicesProvider";
    provider.authority = GooglePlayServices.GSERVICES_AUTHORITY;
    shadowOf(context.getPackageManager()).addOrUpdateProvider(provider);
  }
}
