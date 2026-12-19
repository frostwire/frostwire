/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.limegroup.gnutella.settings.UISettings;
import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

public class ButtonIconStartupTest {
  /** Count misses too. A warm image cache alone cannot detect a second mapping or size probe. */
  @Test
  void startupReadsTheMappingOnceAndStatusButtonsNeedNoEdtLookups() throws Exception {
    String[] paths = System.getProperty("java.class.path").split(File.pathSeparator);
    URL[] urls = new URL[paths.length];
    for (int i = 0; i < paths.length; i++) {
      urls[i] = Path.of(paths[i]).toUri().toURL();
    }
    List<String> edt = new ArrayList<>();
    List<String> mappings = new ArrayList<>();
    try (URLClassLoader cold =
        new URLClassLoader(urls, ClassLoader.getPlatformClassLoader()) {
          @Override
          public URL getResource(String name) {
            boolean mapping = name.endsWith("/icon_mapping.properties");
            if (mapping) {
              mappings.add(name);
            }
            if ((mapping || name.startsWith("org/limewire/gui/images/"))
                && SwingUtilities.isEventDispatchThread()) {
              edt.add(name);
            }
            return super.getResource(name);
          }
        }) {
      cold.loadClass(Probe.class.getName()).getMethod("run").invoke(null);
    }
    assertTrue(edt.isEmpty(), edt.toString());
    assertEquals(1, mappings.size());
  }

  /** Run with cold caches independently of the test suite's initialization order. */
  public static class Probe {
    public static void run() throws Exception {
      ResourceManager.preloadStartupThemeImages();
      SwingUtilities.invokeAndWait(
          () -> {
            ButtonIconController buttons = new ButtonIconController();
            boolean previous = UISettings.SMALL_ICONS.getValue();
            try {
              for (boolean small : new boolean[] {false, true}) {
                UISettings.SMALL_ICONS.setValue(small);
                buttons.wipeButtonIconCache();
                for (String name :
                    List.of("X", "FACEBOOK", "STATUS_LINE_SETTINGS_BUTTON", "SEEDING")) {
                  assertNotNull(buttons.getIconForButton(name), name);
                }
              }
            } finally {
              UISettings.SMALL_ICONS.setValue(previous);
            }
          });
    }
  }
}
