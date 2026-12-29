/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.Test;

/**
 * R8 removes the unused code of a library, but its layouts, icons and translations stay in the APK.
 * Five libraries were still declared years after the last code that used them was removed.
 */
public class DeclaredLibrariesAreUsedTest {
  private static final Pattern DECLARATION =
      Pattern.compile("(?m)^\\s*implementation[ (]+(?:platform\\()?['\"]([^:'\"]+:[^:'\"]+)");

  /** What the code, a layout or the manifest mentions when it uses the library. */
  private static final Map<String, String> MENTIONED_AS =
      Map.ofEntries(
          Map.entry("org.jetbrains:annotations", "org.jetbrains.annotations."),
          Map.entry("androidx.activity:activity", "androidx.activity."),
          Map.entry("androidx.appcompat:appcompat", "androidx.appcompat."),
          Map.entry("androidx.core:core", "androidx.core."),
          Map.entry("androidx.preference:preference", "androidx.preference."),
          Map.entry("com.google.android.material:material", "com.google.android.material."),
          Map.entry("com.google.code.gson:gson", "com.google.gson."),
          Map.entry("com.google.guava:guava", "com.google.common."),
          Map.entry("com.google.re2j:re2j", "com.google.re2j."),
          Map.entry("com.squareup.okhttp3:okhttp", "okhttp3."),
          Map.entry("io.coil-kt.coil3:coil", "coil3."),
          Map.entry("io.coil-kt.coil3:coil-network-okhttp", "coil3.network.okhttp."),
          Map.entry("org.jetbrains.kotlin:kotlin-stdlib-jdk8", "kotlin."),
          Map.entry("androidx.datastore:datastore-preferences", "androidx.datastore."),
          Map.entry("androidx.viewpager2:viewpager2", "androidx.viewpager2."),
          Map.entry("com.google.firebase:firebase-crashlytics", "com.google.firebase.crashlytics."),
          Map.entry("androidx.media3:media3-exoplayer", "androidx.media3.exoplayer."),
          Map.entry("androidx.media3:media3-session", "androidx.media3.session."),
          Map.entry("androidx.media3:media3-common", "androidx.media3.common."),
          Map.entry("com.frostwire:icebase-android", "com.frostwire.icebase."),
          Map.entry("com.frostwire:jlibtorrent-android", "com.frostwire.jlibtorrent."),
          Map.entry("net.i2p:i2p", "net.i2p."),
          Map.entry("io.netty:netty-codec-http", "io.netty.handler.codec.http."),
          Map.entry("org.bouncycastle:bcprov-jdk18on", "org.bouncycastle."));

  /** Declared on purpose although nothing mentions them. */
  private static final Map<String, String> NOT_MENTIONED =
      Map.of(
          "com.google.firebase:firebase-bom", "the versions of the Firebase libraries",
          "com.google.firebase:firebase-analytics", "works on its own once it is in the app",
          "androidx.media3:media3-exoplayer-hls", "ExoPlayer finds it by reflection",
          "net.i2p.client:streaming", "the SAM bridge needs it",
          "androidx.exifinterface:exifinterface", "sets the version Coil and Media3 get",
          "androidx.lifecycle:lifecycle-viewmodel-ktx", "sets the version AndroidX libraries get",
          "androidx.vectordrawable:vectordrawable-animated", "sets the version AppCompat gets");

  @Test
  public void everyDeclaredLibraryIsUsed() throws IOException {
    List<String> declared = new ArrayList<>();
    for (Matcher m = DECLARATION.matcher(Files.readString(Path.of("build.gradle"))); m.find(); ) {
      declared.add(m.group(1));
    }
    assertFalse("no library found in build.gradle", declared.isEmpty());

    String code = code();
    List<String> unused = new ArrayList<>();
    for (String library : declared) {
      String mention = MENTIONED_AS.get(library);
      if (!NOT_MENTIONED.containsKey(library) && (mention == null || !code.contains(mention))) {
        unused.add(library);
      }
    }
    assertEquals("remove these, or add them here with their use", List.of(), unused);

    TreeSet<String> gone = new TreeSet<>(MENTIONED_AS.keySet());
    gone.addAll(NOT_MENTIONED.keySet());
    declared.forEach(gone::remove);
    assertEquals("no longer declared: remove them here", new TreeSet<String>(), gone);
  }

  /** The Kotlin plugin pins the compiler to a version that can read kotlin-stdlib metadata. */
  @Test
  public void onlyKotlinPluginIsOnBuildscriptClasspath() throws IOException {
    List<String> declared = new ArrayList<>();
    boolean inBuildscript = false;
    for (String line : Files.readAllLines(Path.of("build.gradle"))) {
      if (line.startsWith("buildscript {")) {
        inBuildscript = true;
      } else if (inBuildscript && line.startsWith("}")) {
        break;
      } else if (inBuildscript && line.trim().startsWith("classpath")) {
        declared.add(line.trim().replaceFirst("^classpath[ (]+['\"]([^:]+:[^:'\"]+).*", "$1"));
      }
    }
    assertEquals(List.of("org.jetbrains.kotlin:kotlin-gradle-plugin"), declared);
  }

  /** Google and Maven Central have names of their own in Gradle. */
  @Test
  public void librariesComeOnlyFromRepositoriesOfReleases() throws IOException {
    TreeSet<String> addresses = new TreeSet<>();
    Matcher m =
        Pattern.compile("maven \\{ url = \"([^\"]+)\"")
            .matcher(Files.readString(Path.of("build.gradle")));
    while (m.find()) {
      addresses.add(m.group(1));
    }
    assertEquals(
        new TreeSet<>(List.of("https://dl.frostwire.com/maven", "https://plugins.gradle.org/m2/")),
        addresses);
  }

  private static String code() throws IOException {
    StringBuilder code = new StringBuilder(Files.readString(Path.of("AndroidManifest.xml")));
    for (String root :
        List.of("src/main/java", "apollo/src", "../common/src/main/java", "res", "apollo/res")) {
      try (Stream<Path> files = Files.walk(Path.of(root))) {
        for (Path file : files.filter(f -> f.toString().matches(".*\\.(java|kt|xml)")).toList()) {
          code.append(Files.readString(file));
        }
      }
    }
    return code.toString();
  }
}
