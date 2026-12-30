/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.frostwire.search.relay.IdentityKeys;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.AnnotatedElementContext;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.TempDirFactory;

/** The launcher with the Rust relay first and {@code icebridge.jar} to fall back to. */
class RustRelayLaunchTest {
  /** Points the tests of the real program to a built {@code icebridge-relay}. */
  private static final String REAL_PROGRAM = "frostwire.icebridge.relay";

  private static final File JAR = new File("build/libs/icebridge.jar");

  @TempDir(factory = FolderWithASpace.class)
  Path temp;

  private File identity;

  @BeforeEach
  void writeIdentity() throws Exception {
    identity = temp.resolve("identity.dat").toFile();
    IdentityKeys.save(IdentityKeys.generate(0), identity);
  }

  @Test
  void aMissingRustProgramFallsBackToTheJarInTheSameStart() throws Exception {
    assertJarRunsAfter(temp.resolve("icebridge-relay").toFile());
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void aRustProgramThatExitsFallsBackToTheJarInTheSameStart() throws Exception {
    assertJarRunsAfter(script("echo 'cannot start' >&2; exit 3"));
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void aRustProgramWithAnImpossiblePortFallsBackToTheJar() throws Exception {
    assertJarRunsAfter(script("echo ICEBRIDGE_CONTROL_PORT=0; exec sleep 60"));
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void aRustProgramThatNeverAnswersFallsBackToTheJarAndIsStopped() throws Exception {
    Path pid = temp.resolve("silent.pid");
    File silent = script("echo $$ > '" + pid + "'; echo ICEBRIDGE_CONTROL_PORT=1; exec sleep 60");
    try (IceBridgeProcessLauncher launcher = launcher(RelayProgram.rust(silent), jar())) {
      assertTrue(launcher.startAndAwaitHealthy(10_000));
      assertRunsTheJar(launcher);
      long silentPid = Long.parseLong(Files.readString(pid).trim());
      assertFalse(ProcessHandle.of(silentPid).map(ProcessHandle::isAlive).orElse(false));
    }
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void twoStartsAtOnceFallBackOnce() throws Exception {
    File silent = script("echo ICEBRIDGE_CONTROL_PORT=1; exec sleep 60");
    try (IceBridgeProcessLauncher launcher = launcher(RelayProgram.rust(silent), jar())) {
      CompletableFuture<Boolean> other = CompletableFuture.supplyAsync(() -> isHealthy(launcher));
      assertTrue(isHealthy(launcher));
      assertTrue(other.join());
      assertRunsTheJar(launcher);
    }
  }

  /** The app closes the launcher only after the start, so the start itself must see the end. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void nothingElseStartsWhenTheAppShutsDownDuringTheStart() throws Exception {
    Path started = temp.resolve("started");
    File hanging = script("touch '" + started + "'; exec sleep 60");
    try (IceBridgeProcessLauncher launcher = launcher(RelayProgram.rust(hanging), jar())) {
      assertFalse(launcher.startAndAwaitHealthy(3_000, () -> !Files.exists(started)));
      assertTrue(Files.exists(started));
      assertFalse(launcher.isAlive());
    }
  }

  @Test
  void theOnlyProgramFailingIsAnError() throws Exception {
    File missing = temp.resolve("icebridge-relay").toFile();
    try (IceBridgeProcessLauncher launcher = launcher(RelayProgram.rust(missing))) {
      IOException error =
          assertThrows(IOException.class, () -> launcher.startAndAwaitHealthy(1_000));
      assertTrue(error.getMessage().contains(missing.getAbsolutePath()), error::toString);
    }
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void theRustProgramGetsTheSharedArguments() throws Exception {
    Path arguments = temp.resolve("arguments");
    File program =
        script(
            "printf '%s\\n' \"$@\" > '"
                + arguments
                + "'; echo ICEBRIDGE_CONTROL_PORT=1; exec sleep 60");
    try (IceBridgeProcessLauncher launcher = launcher(RelayProgram.rust(program), jar())) {
      launcher.start();
      List<String> given = Files.readAllLines(arguments);
      assertEquals(
          List.of(
              "embedded",
              "--rudp-port",
              "0",
              "--relay-port",
              "0",
              "--control-http-port",
              "0",
              "--role",
              "CLIENT",
              "--host",
              "127.0.0.1",
              "--identity-file",
              identity.getAbsolutePath(),
              "--no-dht",
              "--parent-pid",
              String.valueOf(ProcessHandle.current().pid()),
              "--auth-tokens-file"),
          given.subList(0, given.size() - 1));
    }
  }

  @Test
  @SuppressWarnings("try") // closes the launcher early to check its closed state
  void aClosedLauncherStartsNothing() throws Exception {
    IceBridgeProcessLauncher launcher = launcher(jar());
    launcher.close();
    assertThrows(IOException.class, () -> launcher.startAndAwaitHealthy(10_000));
    assertFalse(launcher.isAlive());
  }

  /** The user turned the Rust relay on after a session that ran the jar and was killed. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void aStaleJarChildIsStoppedWhenTheRustProgramIsFirst() throws Exception {
    Process stale = startOrphan(jar());
    try (IceBridgeProcessLauncher launcher =
        launcher(new RelayPrograms(List.of(RelayProgram.rust(script("exit 3"))), List.of(jar())))) {
      assertThrows(IOException.class, () -> launcher.startAndAwaitHealthy(10_000));
      assertTrue(stale.waitFor(5, TimeUnit.SECONDS), "the stale jar child still runs");
    } finally {
      stale.destroyForcibly();
    }
  }

  @Test
  @SuppressWarnings("try") // closes the launcher early to check its closed state
  void theRealRustProgramStartsRespawnsAndStops() throws Exception {
    try (IceBridgeProcessLauncher launcher = launcher(realProgram(), jar())) {
      assertTrue(launcher.startAndAwaitHealthy(15_000));
      ProcessHandle first = child().orElseThrow();
      assertRuns(realProgram().file(), first);
      int port = launcher.rudpPort();

      launcher.startSupervision(200);
      first.destroyForcibly();
      ProcessHandle second = awaitHealthyChildAfter(first, launcher);
      assertRuns(realProgram().file(), second);
      assertEquals(port, launcher.client().rudpPort(2_000));

      launcher.close();
      assertFalse(second.isAlive());
    }
  }

  /** The user turned the Rust relay off after a session that ran it and was killed. */
  @Test
  @DisabledOnOs(value = OS.WINDOWS, disabledReason = "Java cannot read the arguments of a process")
  void aStaleRealRustChildIsStoppedWhenOnlyTheJarRuns() throws Exception {
    Process stale = startOrphan(realProgram());
    try (IceBridgeProcessLauncher launcher =
        launcher(new RelayPrograms(List.of(jar()), List.of(realProgram())))) {
      assertTrue(launcher.startAndAwaitHealthy(15_000));
      assertTrue(stale.waitFor(5, TimeUnit.SECONDS), "the stale Rust child still runs");
    } finally {
      stale.destroyForcibly();
    }
  }

  private void assertJarRunsAfter(File rust) throws Exception {
    try (IceBridgeProcessLauncher launcher = launcher(RelayProgram.rust(rust), jar())) {
      assertTrue(launcher.startAndAwaitHealthy(15_000));
      assertRunsTheJar(launcher);
    }
  }

  private void assertRunsTheJar(IceBridgeProcessLauncher launcher) throws Exception {
    assertTrue(launcher.client().health());
    assertRuns(new File(RelayProgram.resolveJavaBinary()), child().orElseThrow());
  }

  /** Compares executables, which Windows tells about a process, unlike its arguments. */
  private static void assertRuns(File executable, ProcessHandle process) throws IOException {
    assertEquals(
        executable.getCanonicalFile(),
        new File(process.info().command().orElseThrow()).getCanonicalFile());
  }

  private ProcessHandle awaitHealthyChildAfter(
      ProcessHandle first, IceBridgeProcessLauncher launcher) throws Exception {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
    while (System.nanoTime() < deadline) {
      Optional<ProcessHandle> next = child().filter(child -> child.pid() != first.pid());
      if (next.isPresent() && launcher.client().health(500)) {
        return next.get();
      }
      Thread.sleep(50);
    }
    throw new AssertionError("no healthy child replaced " + first.pid());
  }

  private IceBridgeProcessLauncher launcher(RelayProgram... programs) {
    return launcher(RelayPrograms.inOrder(programs));
  }

  private IceBridgeProcessLauncher launcher(RelayPrograms programs) {
    return new IceBridgeProcessLauncher(programs, identity, 0, 0, 0, "CLIENT", "127.0.0.1");
  }

  private static RelayProgram jar() {
    assertTrue(JAR.isFile(), "icebridge.jar must be built first (run icebridgeJar)");
    return RelayProgram.jar(JAR);
  }

  private static RelayProgram realProgram() {
    String path = System.getProperty(REAL_PROGRAM, "");
    assumeTrue(!path.isEmpty(), "-D" + REAL_PROGRAM + " names no icebridge-relay");
    return RelayProgram.rust(new File(path));
  }

  /** A child of an earlier session, which the pid file of our identity names. */
  private Process startOrphan(RelayProgram program) throws Exception {
    List<String> command = new java.util.ArrayList<>(program.command());
    command.addAll(List.of("--rudp-port", "0", "--relay-port", "0", "--control-http-port", "0"));
    command.addAll(List.of("--role", "CLIENT", "--host", "127.0.0.1", "--no-dht"));
    command.addAll(List.of("--identity-file", identity.getAbsolutePath()));
    Process orphan =
        new ProcessBuilder(command)
            .redirectOutput(temp.resolve("orphan.out").toFile())
            .redirectError(temp.resolve("orphan.err").toFile())
            .start();
    Files.writeString(temp.resolve("icebridge-child.pid"), String.valueOf(orphan.pid()));
    return orphan;
  }

  /** The process in the pid file, which a respawn deletes and writes again at any moment. */
  private Optional<ProcessHandle> child() throws IOException {
    try {
      String pid = Files.readString(temp.resolve("icebridge-child.pid")).trim();
      return pid.isEmpty() ? Optional.empty() : ProcessHandle.of(Long.parseLong(pid));
    } catch (NoSuchFileException e) {
      return Optional.empty();
    }
  }

  private static boolean isHealthy(IceBridgeProcessLauncher launcher) {
    try {
      return launcher.startAndAwaitHealthy(5_000);
    } catch (IOException | InterruptedException e) {
      throw new AssertionError(e);
    }
  }

  /** A program that stands in for {@code icebridge-relay}. */
  private File script(String body) throws IOException {
    Path script = temp.resolve("icebridge-relay");
    Files.writeString(script, "#!/bin/sh\n" + body + "\n");
    assertTrue(script.toFile().setExecutable(true));
    return script.toFile();
  }

  /** User folders have spaces in their names, so the tests run in one. */
  static class FolderWithASpace implements TempDirFactory {
    @Override
    public Path createTempDirectory(AnnotatedElementContext element, ExtensionContext extension)
        throws IOException {
      return Files.createTempDirectory("rust relay ");
    }
  }
}
