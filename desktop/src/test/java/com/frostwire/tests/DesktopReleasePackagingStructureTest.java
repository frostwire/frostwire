/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.limegroup.gnutella.util.FrostWireUtils;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class DesktopReleasePackagingStructureTest {

  private static final Path DESKTOP = Path.of(System.getProperty("user.dir"));

  @Test
  void releaseJvmDefaultsDoNotExposeDebugListeners() throws Exception {
    String build = Files.readString(DESKTOP.resolve("build.gradle"));
    String defaults =
        build.substring(
            build.indexOf("applicationDefaultJvmArgs"), build.indexOf("// Remote management"));

    assertFalse(defaults.contains("jmxremote.port"));
    assertFalse(defaults.contains("agentlib:jdwp"));
    assertFalse(defaults.contains("-Ddebug=1"));
    assertFalse(defaults.contains("fw.running.from.ide"));
    assertTrue(defaults.contains("-Dfw.running.from.distribution=true"));
    assertTrue(build.contains("if (project.hasProperty('debug'))"));
    assertTrue(build.contains("tasks.named('run')"));
    assertTrue(build.contains("jvmArgs '-Ddebug=1'"));
  }

  @Test
  void releaseMetadataMatchesCurrentVersion() throws Exception {
    String build = Files.readString(DESKTOP.resolve("build.gradle"));
    String changelog = Files.readString(DESKTOP.resolve("changelog.txt"));
    String frostWireUtils =
        Files.readString(
            DESKTOP.resolve("src/main/java/com/limegroup/gnutella/util/FrostWireUtils.java"));
    String mcpConstants =
        Files.readString(
            DESKTOP.resolve("../common/src/main/java/com/frostwire/mcp/MCPConstants.java"));

    // FrostWireUtils.FROSTWIRE_VERSION is the single source of truth for the app version.
    Matcher version = Pattern.compile("FROSTWIRE_VERSION = \"([^\"]+)\"").matcher(frostWireUtils);
    assertTrue(version.find());
    assertEquals(FrostWireUtils.getFrostWireVersion(), version.group(1));
    // Dated once the release is cut ("FrostWire X.Y.Z MMM/DD/YYYY"), "UNRELEASED" before.
    assertTrue(changelog.stripLeading().startsWith("FrostWire " + version.group(1) + " "));
    // No second copy: build.gradle derives its version from FrostWireUtils, and the MCP
    // server is handed the version at construction instead of keeping a constant.
    assertFalse(build.matches("(?s).*\\nversion\\s*=\\s*['\"]\\d.*"));
    assertTrue(build.contains("FROSTWIRE_VERSION"));
    assertFalse(mcpConstants.contains("SERVER_VERSION"));
  }

  @Test
  void productionBuildHidesDiagnosticLocalSearch() throws Exception {
    String buildConfig =
        Files.readString(DESKTOP.resolve("src/main/java/com/frostwire/BuildConfig.java"));
    String searchEngine =
        Files.readString(
            DESKTOP.resolve(
                "src/main/java/com/limegroup/gnutella/gui/search/DesktopSearchEngines.java"));
    String searchEngineAdapter =
        Files.readString(
            DESKTOP.resolve(
                "src/main/java/com/limegroup/gnutella/gui/search/DesktopSearchEngineAdapter.java"));

    assertTrue(
        buildConfig.contains(
            "CommonUtils.isRunningFromGradle() || CommonUtils.isRunningFromIntelliJ()"));
    assertTrue(
        searchEngineAdapter.contains("return id != SearchEngineID.LOCAL_ID || BuildConfig.DEBUG;"));
    assertTrue(searchEngine.contains("if (!BuildConfig.DEBUG)"));
    assertTrue(searchEngine.contains("SearchEnginesSettings.LOCAL_SEARCH_ENABLED.setValue(false)"));

    String settingsAdapter =
        Files.readString(
            DESKTOP.resolve(
                "src/main/java/com/frostwire/mcp/desktop/adapters/SettingsAdapter.java"));
    assertTrue(settingsAdapter.contains("if (BuildConfig.DEBUG)"));
  }

  @Test
  void macStartupUsesJavaDesktopUrlHandlerOnly() throws Exception {
    String initializer =
        Files.readString(
            DESKTOP.resolve("src/main/java/com/limegroup/gnutella/gui/Initializer.java"));
    String macEventHandler =
        Files.readString(
            DESKTOP.resolve("src/main/java/com/limegroup/gnutella/gui/MacEventHandler.java"));

    assertFalse(initializer.contains("GURLHandler"));
    assertTrue(initializer.contains("MacEventHandler.instance()"));
    assertTrue(macEventHandler.contains("setOpenURIHandler"));
    assertTrue(macEventHandler.contains("java.awt.desktop.OpenURIHandler"));
    assertTrue(
        macEventHandler.contains(
            "GUIMediator.instance().openTorrentURI(UrlUtils.normalizeTorrentLink(uri), false)"));
    assertFalse(
        Files.exists(DESKTOP.resolve("src/main/java/com/limegroup/gnutella/gui/GURLHandler.java")));
    assertFalse(Files.exists(DESKTOP.resolve("lib/native-src/osx/GURLjnilib.c")));
    assertFalse(Files.exists(DESKTOP.resolve("lib/native/libGURL.dylib")));
    assertFalse(Files.readString(DESKTOP.resolve("lib/native-src/osx/build.sh")).contains("GURL"));
  }

  @Test
  void macNativeIconsUseChooserViewForRichIcons() throws Exception {
    String nativeFileIconController =
        Files.readString(
            DESKTOP.resolve(
                "src/main/java/com/limegroup/gnutella/gui/NativeFileIconController.java"));

    // FileSystemView returns only generic icons on JDK 26; macOS must keep the
    // JFileChooser native view (rich per-type Aqua icons), resolved via
    // ResourceManager.getNativeUI which degrades gracefully without the
    // --add-exports flag the mac bundle ships.
    assertTrue(
        nativeFileIconController.contains("if (OSUtils.isWindows()) return constructFSVView()"));
    assertTrue(nativeFileIconController.contains("return constructFileChooserView()"));
    assertFalse(nativeFileIconController.contains("OSUtils.isWindows() || OSUtils.isMacOSX()"));
  }

  @Test
  void distributionPackagesIceBridgeBesideTheApplicationJar() throws Exception {
    String build = Files.readString(DESKTOP.resolve("build.gradle"));
    String initializer =
        Files.readString(
            DESKTOP.resolve("src/main/java/com/limegroup/gnutella/gui/Initializer.java"));

    assertTrue(build.contains("from(icebridgeJar)"));
    assertTrue(build.contains("into 'lib'"));
    assertTrue(initializer.contains("CodeLocation.of(Initializer.class)"));
    assertTrue(initializer.contains("resolveSibling(\"icebridge.jar\")"));
  }

  @Test
  void applicationJarExcludesDaemonOnlyIceBridgeClasses() throws Exception {
    String build = Files.readString(DESKTOP.resolve("build.gradle"));
    String jarBlock = build.substring(build.indexOf("archiveFileName = 'frostwire.jar'"));

    // Daemon-only tree ships in icebridge.jar (launched via `java -jar`);
    // frostwire.jar keeps only the in-process client surface.
    assertTrue(jarBlock.contains("def icebridge = 'com/frostwire/search/relay/icebridge/'"));
    assertTrue(jarBlock.contains("'IceBridgeServer*'"));
    assertTrue(jarBlock.contains("'control/ControlServer*'"));
    assertTrue(jarBlock.contains("'peer/**'"));
    assertTrue(jarBlock.contains("'udp/**'"));
    assertTrue(
        build.contains(
            "attributes 'Main-Class': 'com.frostwire.search.relay.icebridge.IceBridgeServer'"));
  }
}
