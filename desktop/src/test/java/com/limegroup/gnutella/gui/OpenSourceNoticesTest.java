/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import net.i2p.CoreVersion;
import org.junit.jupiter.api.Test;

class OpenSourceNoticesTest {

  @Test
  void rustLicensesFollowTheComponentNotices() throws Exception {
    String text = OpenSourceNotices.load();
    assertTrue(text.contains("Telluride (FrostWire's media extractor): MIT"));
    assertFalse(text.matches("(?s).*Telluride[^\\n]*GPL.*"));
    assertTrue(text.contains("icebridge-rs"));
    int libraries = text.indexOf("RUST LIBRARIES");
    assertTrue(libraries > text.indexOf("Telluride"));
    assertTrue(text.indexOf("\ntokio ", libraries) > libraries);
  }

  @Test
  void theBundledNoticesListTheShippedComponentsAndCarryTheFullLicenseTexts() throws Exception {
    String text = OpenSourceNotices.load();
    assertTrue(text.length() > 60_000, "a whole notices file, not a stub");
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
          "Netty",
          "Bouncy Castle",
          "FlatLaf",
          "jaudiotagger",
          "MigLayout"
        }) {
      assertTrue(text.contains(component), component);
    }
    String lower = text.toLowerCase(Locale.ROOT);
    for (String license :
        new String[] {
          "gnu lesser general public license",
          "gnu general public license",
          "apache license",
          "cc0 1.0 universal",
          "the mit license"
        }) {
      assertTrue(lower.contains(license), license);
    }
  }

  @Test
  void theDesktopNoticesDoNotListAndroidOnlyLibraries() throws Exception {
    String text = OpenSourceNotices.load();
    assertFalse(text.contains("AndroidX"));
    assertFalse(text.contains("Firebase"));
  }
}
