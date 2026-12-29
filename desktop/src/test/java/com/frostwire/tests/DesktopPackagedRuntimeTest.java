/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.MethodTypeEntry;
import java.lang.classfile.constantpool.NameAndTypeEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;

class DesktopPackagedRuntimeTest {

  private static final String METRICS = "com.frostwire.search.relay.icebridge.IceBridgeMetrics";
  private static final String CLIENT =
      "com.frostwire.search.relay.icebridge.client.IceBridgeClient";
  private static final String TRANSPORT =
      "com.frostwire.search.relay.icebridge.client.IceBridgeSearchTransport";
  // The search engines' relay wiring holds the transport metrics (frostwire/frostwire#1002).
  private static final String SEARCH_ENGINE = "com.frostwire.search.relay.RelaySearchWiring";
  private static final String ANNOUNCEMENT =
      "com.frostwire.search.relay.icebridge.IceBridgeControlPortAnnouncement";

  private static final Pattern CLASS_IN_DESCRIPTOR = Pattern.compile("L([^;]+);");

  @Test
  void packagedStartupCanConstructMetricsAndWireTransportWithoutDaemon() throws Exception {
    try (URLClassLoader loader = packagedLoader()) {
      Class<?> metricsClass = loader.loadClass(METRICS);
      assertFromApplicationJar(metricsClass, loader);
      Object metrics = metricsClass.getConstructor().newInstance();
      metricsClass.getMethod("incrementTransportPollRuns", long.class).invoke(metrics, 1L);
      assertEquals(1L, metricsClass.getMethod("transportPollRunsCount").invoke(metrics));

      Class<?> clientClass = loader.loadClass(CLIENT);
      Class<?> transportClass = loader.loadClass(TRANSPORT);
      assertFromApplicationJar(clientClass, loader);
      assertFromApplicationJar(transportClass, loader);
      // Constructors and metrics injection must work before a daemon exists. Do not start
      // the poller or register an identity: both would issue control-plane HTTP requests.
      try (AutoCloseable client =
          (AutoCloseable) clientClass.getConstructor(int.class).newInstance(1)) {
        try (AutoCloseable transport =
            (AutoCloseable) transportClass.getConstructor(clientClass).newInstance(client)) {
          transportClass.getMethod("setMetrics", metricsClass).invoke(transport, metrics);
          assertSame(client, transportClass.getMethod("client").invoke(transport));
        }
      }
    }
  }

  @Test
  void packagedTransportAndSearchEngineResolveMetricsSignatures() throws Exception {
    try (URLClassLoader loader = packagedLoader()) {
      // Resolve real bytecode signatures without initializing the UI/settings enum.
      // With metrics excluded, getDeclaredMethods fails with NoClassDefFoundError.
      Class<?> searchEngine = Class.forName(SEARCH_ENGINE, false, loader);
      Class<?> transport = Class.forName(TRANSPORT, false, loader);
      assertTrue(searchEngine.getDeclaredMethods().length > 0);
      assertTrue(transport.getDeclaredMethods().length > 0);
      Class<?> metrics = loader.loadClass(METRICS);
      assertFromApplicationJar(searchEngine, loader);
      assertFromApplicationJar(transport, loader);
      assertFromApplicationJar(metrics, loader);
      assertEquals(void.class, transport.getMethod("setMetrics", metrics).getReturnType());
      assertSame(searchEngine, searchEngine.getMethod("transportMetrics", metrics).getReturnType());
      assertSame(metrics, searchEngine.getMethod("transportMetrics").getReturnType());
      assertSame(metrics, searchEngine.getDeclaredField("transportMetrics").getType());
    }
  }

  /**
   * frostwire/frostwire#1478: the in-process launcher reads the child's control port with this
   * class, so it must not be packed only into icebridge.jar with the daemon classes.
   */
  @Test
  void packagedLauncherCanReadTheChildsControlPortAnnouncement() throws Exception {
    try (URLClassLoader loader = packagedLoader()) {
      Class<?> announcement = loader.loadClass(ANNOUNCEMENT);
      assertFromApplicationJar(announcement, loader);
      assertEquals(
          4321,
          announcement
              .getMethod("parse", CharSequence.class)
              .invoke(null, "ICEBRIDGE_CONTROL_PORT=4321\n"));
    }
  }

  /**
   * build.gradle keeps the relay daemon's classes out of frostwire.jar with a list written by hand.
   * A class on it that the program uses is only missed by people who install FrostWire, as the
   * metrics class was in distributed search. Not seen here: classes loaded by their name, and
   * classes named only in an annotation or a generic type.
   */
  @Test
  void packagedClassesReferOnlyToPackagedFrostWireClasses() throws Exception {
    Path built =
        Path.of(
            Class.forName(METRICS, false, getClass().getClassLoader())
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
    assertTrue(Files.isDirectory(built), "Not the folder of compiled classes: " + built);
    Set<String> missing = new TreeSet<>();
    int read = 0;
    try (ZipFile jar = new ZipFile(packagedJar().toFile())) {
      for (ZipEntry entry : Collections.list(jar.entries())) {
        String name = entry.getName();
        if (!name.endsWith(".class") || !Files.exists(built.resolve(name))) {
          continue; // not ours
        }
        read++;
        try (InputStream in = jar.getInputStream(entry)) {
          for (String used : classesUsedIn(in.readAllBytes())) {
            String file = used + ".class";
            if (jar.getEntry(file) == null && Files.exists(built.resolve(file))) {
              missing.add(name.replace(".class", "") + " uses " + used);
            }
          }
        }
      }
    }
    assertTrue(read > 1000, "read only " + read + " classes");
    assertEquals(Set.of(), missing, "left out of frostwire.jar in build.gradle, but used in it");
  }

  /**
   * A package that lost its last user is code to maintain for nothing. This follows the program
   * from its entry point, class by class. Classes loaded only by their name have to be listed as a
   * start.
   */
  @Test
  void theProgramReachesEachOfItsPackages() throws Exception {
    Set<String> packages = new TreeSet<>();
    Set<String> reached = new HashSet<>();
    ArrayDeque<String> toRead = new ArrayDeque<>();
    toRead.add("com/limegroup/gnutella/gui/Main");
    toRead.add("com/limegroup/gnutella/gui/GUILoader"); // Main starts it by its name
    toRead.add("org/limewire/i18n/Messages"); // the translations, see I18n
    try (ZipFile jar = new ZipFile(packagedJar().toFile())) {
      for (String start : toRead) {
        assertNotNull(jar.getEntry(start + ".class"), start + " is a start, but not in the jar");
      }
      for (ZipEntry entry : Collections.list(jar.entries())) {
        String name = entry.getName();
        if (name.endsWith(".class") && isOurs(name)) {
          packages.add(packageOf(name));
        }
      }
      while (!toRead.isEmpty()) {
        String name = toRead.remove();
        ZipEntry entry = jar.getEntry(name + ".class");
        if (entry == null || !isOurs(name) || !reached.add(name)) {
          continue;
        }
        try (InputStream in = jar.getInputStream(entry)) {
          toRead.addAll(classesUsedIn(in.readAllBytes()));
        }
      }
    }
    reached.forEach(name -> packages.remove(packageOf(name)));
    assertEquals(Set.of(), packages, "nothing in the program uses these packages");
  }

  private static boolean isOurs(String name) {
    return name.startsWith("com/frostwire/")
        || name.startsWith("com/limegroup/")
        || name.startsWith("org/limewire/");
  }

  private static String packageOf(String name) {
    return name.substring(0, name.lastIndexOf('/'));
  }

  /**
   * build.gradle leaves the libraries the relay doesn't use out of icebridge.jar. This follows the
   * relay from its entry point, through the libraries too, so that one it starts to use is noticed
   * here and not by people whose distributed search stops. Not seen here: classes loaded by their
   * name, unless they are listed as a start.
   */
  @Test
  void theRelaysJarHasEveryClassTheRelayReaches() throws Exception {
    ClassLoader everything = getClass().getClassLoader();
    Set<String> missing = new TreeSet<>();
    Set<String> reached = new HashSet<>();
    ArrayDeque<String> toRead = new ArrayDeque<>();
    try (ZipFile jar = new ZipFile(packagedJar().resolveSibling("icebridge.jar").toFile())) {
      toRead.add("com/frostwire/search/relay/icebridge/IceBridgeServer");
      // IdentityKeys looks it up by name, and signs and checks every packet with it.
      toRead.add("org/bouncycastle/jce/provider/BouncyCastleProvider");
      while (!toRead.isEmpty()) {
        String name = toRead.remove();
        if (!reached.add(name)) {
          continue;
        }
        ZipEntry entry = jar.getEntry(name + ".class");
        assertNotNull(entry, "not in icebridge.jar: " + name);
        try (InputStream in = jar.getInputStream(entry)) {
          for (String used : classesUsedIn(in.readAllBytes())) {
            if (jar.getEntry(used + ".class") != null) {
              toRead.add(used);
              continue;
            }
            // A library may name classes of another one that FrostWire never had.
            URL elsewhere = everything.getResource(used + ".class");
            if (elsewhere != null && !elsewhere.getProtocol().equals("jrt")) {
              missing.add(name + " uses " + used);
            }
          }
        }
      }
    }
    assertTrue(reached.size() > 2000, "reached only " + reached.size() + " classes");
    assertEquals(Set.of(), missing, "left out of icebridge.jar in build.gradle, but used in it");
  }

  /**
   * The internal names of the classes a class uses. The class is written again with a new constant
   * pool first: javac leaves the name of a class behind when it only copied a constant from it, and
   * such a class is never loaded.
   */
  private static Set<String> classesUsedIn(byte[] bytecode) {
    ClassFile files =
        ClassFile.of(
            ClassFile.ConstantPoolSharingOption.NEW_POOL,
            ClassFile.StackMapsOption.DROP_STACK_MAPS);
    ClassModel model =
        files.parse(files.transformClass(files.parse(bytecode), ClassTransform.ACCEPT_ALL));
    StringBuilder text = new StringBuilder();
    for (PoolEntry entry : model.constantPool()) {
      if (entry instanceof ClassEntry c) {
        String name = c.asInternalName();
        text.append(name.startsWith("[") ? name : "L" + name + ";");
      } else if (entry instanceof NameAndTypeEntry n) {
        text.append(n.type().stringValue());
      } else if (entry instanceof MethodTypeEntry m) {
        text.append(m.descriptor().stringValue());
      }
    }
    model.fields().forEach(f -> text.append(f.fieldType().stringValue()));
    model.methods().forEach(m -> text.append(m.methodType().stringValue()));
    Set<String> names = new TreeSet<>();
    Matcher matcher = CLASS_IN_DESCRIPTOR.matcher(text);
    while (matcher.find()) {
      names.add(matcher.group(1));
    }
    return names;
  }

  private static Path packagedJar() {
    String jarPath = System.getProperty("fw.test.packagedJar");
    assertNotNull(jarPath, "The test task must supply its freshly built application JAR");
    Path jar = Path.of(jarPath);
    assertTrue(Files.isRegularFile(jar), "Missing packaged application: " + jar);
    return jar;
  }

  private static URLClassLoader packagedLoader() throws Exception {
    Path jar = packagedJar();
    // Only frostwire.jar is visible: neither development output nor icebridge.jar can
    // mask a missing in-process dependency through the test worker's classpath.
    return new URLClassLoader(
        new URL[] {jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
  }

  private static void assertFromApplicationJar(Class<?> type, URLClassLoader loader) {
    assertSame(loader, type.getClassLoader());
    assertEquals(loader.getURLs()[0], type.getProtectionDomain().getCodeSource().getLocation());
  }
}
