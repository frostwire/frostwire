/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.client;

import com.frostwire.util.OSUtils;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A program that can be the local IceBridge relay: the file that must exist, and how to run it.
 * Both kinds take the same arguments after {@link #command()}, answer the same control API, and
 * announce their control port the same way.
 */
public final class RelayProgram {
  private static final String RUST_NAME = "icebridge-relay";
  private static final String RUST_MODE = "embedded";

  /** Builds the start of a command line, which can need a file that is not there. */
  @FunctionalInterface
  private interface Command {
    List<String> build() throws IOException;
  }

  /** Tells whether a process runs the program, from its executable and arguments. */
  @FunctionalInterface
  private interface Matcher {
    boolean matches(String executable, List<String> arguments) throws IOException;
  }

  private final File file;
  private final Command command;
  private final Matcher matcher;

  private RelayProgram(File file, Command command, Matcher matcher) {
    if (file == null) {
      throw new IllegalArgumentException("file is null");
    }
    this.file = file;
    this.command = command;
    this.matcher = matcher;
  }

  /**
   * The Java relay, which runs in a JVM of its own.
   *
   * @param jar the {@code icebridge.jar} to run; must not be null
   */
  public static RelayProgram jar(File jar) {
    return new RelayProgram(
        jar, () -> javaCommand(jar), (executable, arguments) -> runsJar(arguments, jar));
  }

  /**
   * The Rust relay, a native program.
   *
   * @param executable the {@code icebridge-relay} to run; must not be null
   */
  public static RelayProgram rust(File executable) {
    return new RelayProgram(
        executable,
        () -> List.of(executable.getAbsolutePath(), RUST_MODE),
        (running, arguments) -> runsRust(running, arguments, executable));
  }

  /** The file name of the Rust relay on this system. */
  public static String rustFileName() {
    return OSUtils.isWindows() ? RUST_NAME + ".exe" : RUST_NAME;
  }

  /** The file that must exist for this program to run. */
  public File file() {
    return file;
  }

  /**
   * The command line up to the relay's own arguments.
   *
   * @throws IOException if the program needs a {@code java} binary and there is none
   */
  List<String> command() throws IOException {
    return command.build();
  }

  @Override
  public String toString() {
    return file.getAbsolutePath();
  }

  /**
   * Whether a running process runs this program's file.
   *
   * @param executable the path of the process's executable
   * @param arguments the process's arguments, without the executable
   * @throws IOException if a path cannot be resolved
   */
  boolean isRunBy(String executable, List<String> arguments) throws IOException {
    return matcher.matches(executable, arguments);
  }

  private static boolean runsJar(List<String> arguments, File jar) throws IOException {
    int argument = arguments.indexOf("-jar") + 1;
    return argument > 0 && argument < arguments.size() && isSameFile(arguments.get(argument), jar);
  }

  private static boolean runsRust(String executable, List<String> arguments, File rust)
      throws IOException {
    return !arguments.isEmpty()
        && arguments.getFirst().equals(RUST_MODE)
        && isSameFile(executable, rust);
  }

  private static boolean isSameFile(String path, File file) throws IOException {
    return new File(path).getCanonicalFile().equals(file.getCanonicalFile());
  }

  private static List<String> javaCommand(File jar) throws IOException {
    List<String> command = new ArrayList<>();
    command.add(resolveJavaBinary());
    command.addAll(jvmOptions(Runtime.getRuntime().availableProcessors()));
    command.add("-jar");
    command.add(jar.getAbsolutePath());
    return command;
  }

  /**
   * JVM options for the child on a computer with one or two CPUs, which is also the computer with
   * little memory to spare. The child is a second JVM next to FrostWire's own, and idles at a small
   * fraction of one CPU, so what it should be is small: one serial collector thread instead of
   * G1's, only the quick compiler, one compiler thread, a heap capped well above what its bounded
   * queues can hold (16 MiB of retained packets, 32 MiB of fragments), small thread stacks.
   * Measured idle on macOS: 95 MB to 72 MB resident and 0.55 s to 0.30 s of CPU in the first 40 s.
   * Other computers keep the JVM defaults. Part of #1512, whose reports come from 1-CPU Windows
   * machines with 50 to 160 MB of free memory.
   *
   * @param cpus the computer's processor count
   */
  static List<String> jvmOptions(int cpus) {
    if (cpus > 2) {
      return List.of();
    }
    return List.of(
        "-XX:+UseSerialGC",
        "-XX:TieredStopAtLevel=1",
        "-XX:CICompilerCount=1",
        "-Xmx256m",
        "-Xss512k",
        "-XX:-UsePerfData");
  }

  /**
   * Resolve the {@code java} binary used to spawn the IceBridge child.
   *
   * <p>Never trusts {@code ProcessHandle.current().info().command()}: native launchers (macOS .app,
   * Windows .exe) boot the JVM in-process via JNI, so the current process image is the application
   * binary itself. Spawning it with {@code -jar} would boot a second full FrostWire instead of the
   * relay daemon — and each copy spawns its own child (fork bomb). Prefer {@code
   * <java.home>/bin/java}; fail closed otherwise.
   */
  static String resolveJavaBinary() throws IOException {
    String javaHome = System.getProperty("java.home", "");
    if (!javaHome.isEmpty()) {
      String exe = OSUtils.isWindows() ? "java.exe" : "java";
      File candidate = new File(javaHome + File.separator + "bin" + File.separator + exe);
      if (isJavaBinary(candidate)) {
        return candidate.getAbsolutePath();
      }
    }
    String current = ProcessHandle.current().info().command().orElse("");
    if (!current.isEmpty() && isJavaBinary(new File(current))) {
      return current;
    }
    throw new IOException(
        "Cannot launch IceBridge child: no java binary found (java.home="
            + javaHome
            + ", current process image="
            + current
            + "). The current image is a native launcher, not java.");
  }

  static boolean isJavaBinary(File f) {
    return f != null
        && f.isFile()
        && f.canExecute()
        && List.of("java", "java.exe", "javaw", "javaw.exe")
            .contains(f.getName().toLowerCase(Locale.ROOT));
  }
}
