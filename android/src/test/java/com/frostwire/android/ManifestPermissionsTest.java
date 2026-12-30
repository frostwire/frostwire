/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Every permission {@code AndroidManifest.xml} asks for has a use here. Permissions used to stay
 * after the feature that needed them was gone: in-app purchases, wallpapers, physical activity.
 */
public final class ManifestPermissionsTest {

  private static final Map<String, String> USED_FOR = new TreeMap<>();

  static {
    String android = "android.permission.";
    USED_FOR.put(android + "INTERNET", "everything on the network");
    USED_FOR.put(android + "ACCESS_NETWORK_STATE", "NetworkManager: Wi-Fi or mobile data");
    USED_FOR.put(android + "CHANGE_WIFI_MULTICAST_STATE", "AndroidLanBeacon: its multicast lock");
    USED_FOR.put(android + "POST_NOTIFICATIONS", "transfers and player notifications, Android 13");
    USED_FOR.put(android + "READ_MEDIA_AUDIO", "library, Android 13");
    USED_FOR.put(android + "READ_MEDIA_VIDEO", "library, Android 13");
    USED_FOR.put(android + "READ_MEDIA_IMAGES", "library, Android 13");
    USED_FOR.put(android + "READ_EXTERNAL_STORAGE", "library, up to Android 12");
    USED_FOR.put(android + "WRITE_EXTERNAL_STORAGE", "saving downloads, up to Android 10");
    USED_FOR.put(android + "FOREGROUND_SERVICE", "both services below");
    USED_FOR.put(android + "FOREGROUND_SERVICE_DATA_SYNC", "EngineForegroundService, declared");
    USED_FOR.put(android + "FOREGROUND_SERVICE_SPECIAL_USE", "EngineForegroundService, Android 14");
    USED_FOR.put(android + "FOREGROUND_SERVICE_MEDIA_PLAYBACK", "MusicPlaybackService");
    USED_FOR.put(android + "WAKE_LOCK", "MusicPlaybackService: ExoPlayer's wake mode");
    USED_FOR.put(android + "RECEIVE_BOOT_COMPLETED", "starting with the phone, Android 8 to 11");
    USED_FOR.put(android + "VIBRATE", "the setting to vibrate when a download finishes");
  }

  @Test
  public void onlyPermissionsWithAUseAreRequested() throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    NodeList nodes =
        factory
            .newDocumentBuilder()
            .parse(manifest())
            .getElementsByTagNameNS("*", "uses-permission");
    TreeSet<String> requested = new TreeSet<>();
    for (int i = 0; i < nodes.getLength(); i++) {
      requested.add(
          ((Element) nodes.item(i))
              .getAttributeNS("http://schemas.android.com/apk/res/android", "name"));
    }
    assertEquals(
        "say above what a new permission is for, and drop one nothing uses",
        USED_FOR.keySet(),
        requested);
  }

  /**
   * Android refuses to run the service as a type the manifest doesn't declare, and then no transfer
   * runs (frostwire/frostwire#1702). Robolectric doesn't check it.
   */
  @Test
  public void theEngineServiceDeclaresTheTypesItRunsAs() throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    String android = "http://schemas.android.com/apk/res/android";
    NodeList services =
        factory.newDocumentBuilder().parse(manifest()).getElementsByTagName("service");
    String types = null;
    for (int i = 0; i < services.getLength(); i++) {
      Element service = (Element) services.item(i);
      if (service.getAttributeNS(android, "name").endsWith(".EngineForegroundService")) {
        types = service.getAttributeNS(android, "foregroundServiceType");
      }
    }
    assertEquals("dataSync before Android 14, specialUse since", "dataSync|specialUse", types);
  }

  private static File manifest() {
    File manifest = new File("AndroidManifest.xml");
    if (!manifest.isFile()) {
      manifest = new File("android/AndroidManifest.xml");
    }
    assertTrue(manifest.getAbsolutePath(), manifest.isFile());
    return manifest;
  }
}
