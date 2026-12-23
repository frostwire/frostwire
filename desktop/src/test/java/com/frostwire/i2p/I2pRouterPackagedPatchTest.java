/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.FieldInstruction;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;

/**
 * Verifies that the packaged desktop JARs ({@code frostwire.jar}, {@code icebridge.jar}, and {@code
 * i2p-router-relocated.jar}) contain the five patched I2P 2.14.1 shutdown classes with no duplicate
 * entries.
 */
class I2pRouterPackagedPatchTest {

  /** Text the patched class must hold; empty for the key factories, checked by their bytecode. */
  private static final Map<String, String> EXPECTED_MARKERS =
      Map.of(
          "net/i2p/router/crypto/ratchet/Elg2KeyFactory.class", "",
          "net/i2p/router/crypto/ratchet/ECIESAEADEngine.class", "_isShutdown",
          "net/i2p/router/transport/crypto/X25519KeyFactory.class", "",
          "net/i2p/router/crypto/pqc/MLKEMKeyFactory.class", "",
          "net/i2p/router/RouterContext.class", "isFinalShutdownInProgress");

  @Test
  void packagedFrostwireJarContainsPatchedI2pClassesWithoutDuplicates() throws Exception {
    String path = System.getProperty("fw.test.packagedJar");
    assertNotNull(path, "fw.test.packagedJar system property must be set by Gradle");
    File frostwireJar = new File(path);
    assertTrue(frostwireJar.isFile(), "packaged frostwire.jar missing: " + frostwireJar);
    assertJarHasPatchedClasses(frostwireJar);

    File icebridgeJar = new File(frostwireJar.getParentFile(), "icebridge.jar");
    assertTrue(icebridgeJar.isFile(), "packaged icebridge.jar missing: " + icebridgeJar);
    assertJarHasPatchedClasses(icebridgeJar);

    File relocatedJar =
        new File(
            frostwireJar.getParentFile().getParentFile(),
            "i2p-router-relocated/i2p-router-relocated.jar");
    assertTrue(relocatedJar.isFile(), "relocated I2P router jar missing: " + relocatedJar);
    assertJarHasPatchedClasses(relocatedJar);
  }

  private static void assertJarHasPatchedClasses(File jarFile) throws Exception {
    Map<String, Integer> counts = new HashMap<>();
    try (ZipFile zip = new ZipFile(jarFile)) {
      Enumeration<? extends ZipEntry> entries = zip.entries();
      while (entries.hasMoreElements()) {
        String name = entries.nextElement().getName();
        if (EXPECTED_MARKERS.containsKey(name)) {
          counts.merge(name, 1, Integer::sum);
        }
      }
      for (Map.Entry<String, String> expected : EXPECTED_MARKERS.entrySet()) {
        String entryName = expected.getKey();
        assertEquals(
            1,
            counts.getOrDefault(entryName, 0),
            jarFile.getName() + " must contain exactly one entry for " + entryName);
        ZipEntry entry = zip.getEntry(entryName);
        assertNotNull(entry, jarFile.getName() + " missing " + entryName);
        try (InputStream in = zip.getInputStream(entry)) {
          byte[] bytecode = in.readAllBytes();
          if (expected.getValue().isEmpty()) {
            assertFalse(
                run2SetsAField(bytecode), jarFile.getName() + ":" + entryName + " is not patched");
            continue;
          }
          String bytecodeUtf8 = new String(bytecode, StandardCharsets.ISO_8859_1);
          assertTrue(
              bytecodeUtf8.contains(expected.getValue()),
              jarFile.getName()
                  + ":"
                  + entryName
                  + " is missing expected patch marker "
                  + expected.getValue());
        }
      }
    }
  }

  /**
   * The stock run2() sets _isRunning, which undoes an earlier shutdown(); the patched one doesn't.
   */
  private static boolean run2SetsAField(byte[] bytecode) {
    MethodModel run2 =
        ClassFile.of().parse(bytecode).methods().stream()
            .filter(m -> m.methodName().equalsString("run2"))
            .findFirst()
            .orElseThrow();
    return run2.code()
        .orElseThrow()
        .elementStream()
        .anyMatch(
            e ->
                e instanceof FieldInstruction f
                    && f.opcode() == Opcode.PUTFIELD
                    && f.name().equalsString("_isRunning"));
  }
}
