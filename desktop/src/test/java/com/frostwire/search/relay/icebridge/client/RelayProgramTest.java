/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The two programs that can be the relay. */
class RelayProgramTest {
  @Test
  void theJarRunsInAJvmWithItsOptionsBeforeTheJar() throws Exception {
    File jar = new File("icebridge.jar");
    List<String> command = RelayProgram.jar(jar).command();
    List<String> options = RelayProgram.jvmOptions(Runtime.getRuntime().availableProcessors());

    assertEquals(RelayProgram.resolveJavaBinary(), command.getFirst());
    assertEquals(options, command.subList(1, 1 + options.size()));
    assertEquals(
        List.of("-jar", jar.getAbsolutePath()),
        command.subList(1 + options.size(), command.size()),
        "JVM options after -jar would be program arguments");
  }

  @Test
  void theRustProgramRunsItselfWithoutAJvm() throws Exception {
    File executable = new File("icebridge-relay");
    assertEquals(
        List.of(executable.getAbsolutePath(), "embedded"), RelayProgram.rust(executable).command());
  }

  @Test
  void aProgramNeedsAFile() {
    assertThrows(IllegalArgumentException.class, () -> RelayProgram.jar(null));
    assertThrows(IllegalArgumentException.class, () -> RelayProgram.rust(null));
  }
}
