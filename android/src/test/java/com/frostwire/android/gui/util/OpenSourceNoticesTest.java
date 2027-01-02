/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import net.i2p.CoreVersion;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class OpenSourceNoticesTest {

  @Test
  public void rustLicensesFollowTheComponentNotices() throws Exception {
    String text = OpenSourceNotices.load(RuntimeEnvironment.getApplication().getAssets());
    assertTrue(text.contains("Telluride (FrostWire's media extractor): MIT"));
    assertFalse(text.matches("(?s).*Telluride[^\\n]*GPL.*"));
    assertTrue(text.contains("icebridge-rs"));
    int libraries = text.indexOf("RUST LIBRARIES");
    assertTrue(libraries > text.indexOf("Telluride"));
    assertTrue(text.indexOf("\nserde ", libraries) > libraries);
  }

  @Test
  public void theBundledNoticesListTheI2pComponentsAndCarryTheFullLicenseTexts() throws Exception {
    String text = OpenSourceNotices.load(RuntimeEnvironment.getApplication().getAssets());
    assertTrue("a whole notices file, not a stub", text.length() > 60_000);
    // the components of docs/I2P_EMBEDDED_ROUTER_LICENSING.md
    for (String component :
        new String[] {
          "I2P " + CoreVersion.VERSION + " (",
          "UPnP.java",
          "CyberLink",
          "GeoIP",
          "Noise",
          "EdDSA",
          "MiniDNS",
          "ML-KEM",
          "libtorrent",
          "jlibtorrent",
          "OkHttp",
          "Bouncy Castle"
        }) {
      assertTrue(component, text.contains(component));
    }
    // and the texts those components come under
    for (String license :
        new String[] {
          "GNU LESSER GENERAL PUBLIC LICENSE",
          "GNU GENERAL PUBLIC LICENSE",
          "Apache License",
          "CC0 1.0 Universal",
          "The MIT License"
        }) {
      assertTrue(
          license,
          text.toLowerCase(java.util.Locale.ROOT)
              .contains(license.toLowerCase(java.util.Locale.ROOT)));
    }
  }

  @Test(expected = java.io.IOException.class)
  public void aMissingAssetIsAnError() throws Exception {
    OpenSourceNotices.load(failingAssets());
  }

  private static android.content.res.AssetManager failingAssets() {
    return org.mockito.Mockito.mock(
        android.content.res.AssetManager.class,
        invocation -> {
          throw new java.io.FileNotFoundException("no asset");
        });
  }
}
