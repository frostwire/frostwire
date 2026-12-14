/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.search;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.limegroup.gnutella.MediaType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * frostwire/frostwire#1616: the Library tree's media-type icons were decoded from the jar on the
 * EDT, the first time the tree was painted. The startup preload loads them.
 */
class NamedMediaTypeIconPreloadTest {

  @Test
  void preloadLoadsEveryLibraryTreeIcon() {
    NamedMediaType.preloadLibraryIcons();

    for (MediaType type : NamedMediaType.LIBRARY_TREE_MEDIA_TYPES.get()) {
      assertTrue(
          NamedMediaType.getFromMediaType(type).isIconLoaded(),
          type.getMimeType() + " icon was not preloaded");
    }
  }

  /**
   * The any-type icon ("lime") is pinned in its NamedMediaType, not left to the bounded theme-image
   * cache, which can evict it before the Library needs it hours later.
   */
  @Test
  void preloadPinsTheAnyTypeIcon() throws Exception {
    // Forget the cached instances other tests made, so this one starts without a loaded icon.
    java.lang.reflect.Field cache = NamedMediaType.class.getDeclaredField("CACHED_TYPES");
    cache.setAccessible(true);
    java.util.Map<?, ?> types = (java.util.Map<?, ?>) cache.get(null);
    synchronized (types) {
      types.clear();
    }
    assertFalse(
        NamedMediaType.getFromMediaType(MediaType.getAnyTypeMediaType()).isIconLoaded(),
        "a fresh instance has no icon yet");

    NamedMediaType.preloadLibraryIcons();

    assertTrue(
        NamedMediaType.getFromMediaType(MediaType.getAnyTypeMediaType()).isIconLoaded(),
        "the any-type icon was not pinned");
  }

  @Test
  void startupCallsThePreloadOffTheEdt() throws Exception {
    String initializer =
        Files.readString(
            Path.of("src/main/java/com/limegroup/gnutella/gui/Initializer.java"),
            StandardCharsets.UTF_8);
    assertTrue(initializer.contains("NamedMediaType.preloadLibraryIcons();"));
  }

  /**
   * The search panel's SchemaBox builds its six buttons from the same icons as the Library tree.
   * The preload came after the locales and every locale's flag image, so on a 2-CPU machine the EDT
   * got to the SchemaBox first and decoded the PNGs itself (Icebase #7e027a9f130e, #e623f2f7e124).
   */
  @Test
  void theIconsLoadBeforeTheSlowerEarlyPreloads() throws Exception {
    String initializer =
        Files.readString(
            Path.of("src/main/java/com/limegroup/gnutella/gui/Initializer.java"),
            StandardCharsets.UTF_8);
    int early = initializer.indexOf("private void initializeEarlyUI()");
    int icons = initializer.indexOf("NamedMediaType.preloadLibraryIcons();", early);
    assertTrue(early >= 0 && icons > early);
    for (String slower :
        new String[] {
          "LanguageUtils.preloadLocales();",
          "LanguageFlagFactory.preloadFlags(",
          "ApplicationHeader.preloadImages();",
          "ResourceManager.preloadStartupThemeImages();"
        }) {
      int at = initializer.indexOf(slower, early);
      assertTrue(at > icons, slower + " must come after the media-type icons");
    }
  }

  @Test
  void thePreloadCoversTheMediaTypesTheLibraryTreeShows() throws Exception {
    String explorer =
        Files.readString(
            Path.of("src/main/java/com/frostwire/gui/library/LibraryExplorer.java"),
            StandardCharsets.UTF_8);
    for (String type : new String[] {"Audio", "Video", "Image", "Program", "Document"}) {
      assertTrue(
          explorer.contains("MediaType.get" + type + "MediaType()"),
          "LibraryExplorer no longer shows " + type);
    }
    assertTrue(NamedMediaType.LIBRARY_TREE_MEDIA_TYPES.get().size() == 6);
  }
}
