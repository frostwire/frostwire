/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.limegroup.gnutella.settings.ApplicationSettings;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ResourceManagerLocaleTest {
  /** A failed static initializer would poison ResourceManager for the rest of the process. */
  @Test
  void malformedLanguageDoesNotBreakColdStartup(@TempDir Path home) throws Exception {
    Process probe =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Djava.awt.headless=true",
                "-Duser.home=" + home,
                "-cp",
                System.getProperty("java.class.path"),
                LocaleProbe.class.getName())
            .redirectErrorStream(true)
            .redirectOutput(home.resolve("startup.txt").toFile())
            .start();
    try {
      assertTrue(probe.waitFor(30, TimeUnit.SECONDS));
      assertEquals(0, probe.exitValue());
    } finally {
      probe.destroyForcibly();
    }
  }

  public static final class LocaleProbe {
    public static void main(String[] args) {
      ApplicationSettings.LANGUAGE.setValue("bad_language");
      ApplicationSettings.COUNTRY.setValue("US");
      ApplicationSettings.LOCALE_VARIANT.setValue("");
      assertEquals(Locale.ENGLISH, ResourceManager.getLocale());
      ApplicationSettings.LANGUAGE.setValue("fr");
      ApplicationSettings.COUNTRY.setValue("invalid");
      ResourceManager.resetLocaleOptions();
      assertEquals(Locale.FRENCH, ResourceManager.getLocale());
      ApplicationSettings.COUNTRY.setValue("CA");
      ApplicationSettings.LOCALE_VARIANT.setValue("!");
      ResourceManager.resetLocaleOptions();
      assertEquals(Locale.CANADA_FRENCH, ResourceManager.getLocale());
      ApplicationSettings.LOCALE_VARIANT.setValue("POSIX");
      ResourceManager.resetLocaleOptions();
      assertEquals("fr_CA_POSIX", ResourceManager.getLocale().toString());
    }
  }
}
