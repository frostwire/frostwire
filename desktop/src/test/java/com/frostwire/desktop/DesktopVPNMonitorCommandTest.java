/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A netstat or ip that never ended kept the VPN check waiting for ever, so VPN-Drop protection went
 * on believing that the VPN was connected. The commands here are this Java running a source file.
 */
class DesktopVPNMonitorCommandTest {
  private static final String JAVA =
      Path.of(System.getProperty("java.home"), "bin", "java").toString();

  @TempDir Path folder;

  private String program(String body) throws Exception {
    Path source = folder.resolve("Command.java");
    Files.writeString(
        source,
        "class Command { public static void main(String[] a) throws Exception { " + body + " } }");
    return source.toString();
  }

  @Test
  void aCommandThatNeverEndsIsKilledAndCountsAsNoOutput() throws Exception {
    Path pid = folder.resolve("pid");
    String hangs =
        program(
            "java.nio.file.Files.writeString(java.nio.file.Path.of(\""
                + pid.toString().replace("\\", "\\\\")
                + "\"), \"\" + ProcessHandle.current().pid());"
                + "System.out.println(\"0/1 utun1\"); Thread.sleep(60_000);");
    String output =
        assertTimeoutPreemptively(
            Duration.ofSeconds(30),
            () -> DesktopVPNMonitor.readProcessOutput(JAVA, hangs, true, Duration.ofSeconds(8)));
    assertEquals("", output);
    Optional<ProcessHandle> command = ProcessHandle.of(Long.parseLong(Files.readString(pid)));
    if (command.isPresent()) {
      command.get().onExit().get(10, TimeUnit.SECONDS);
    }
  }

  @Test
  void aCommandThatEndsGivesAllItsLines() throws Exception {
    String prints = program("System.out.println(\"one\"); System.out.println(\"two\");");
    assertEquals(
        "one\r\ntwo",
        DesktopVPNMonitor.readProcessOutput(JAVA, prints, true, Duration.ofSeconds(60)));
  }
}
