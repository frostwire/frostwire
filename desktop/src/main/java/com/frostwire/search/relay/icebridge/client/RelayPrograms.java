/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.client;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.stream.Stream;

/**
 * The relay programs of this FrostWire.
 *
 * @param toRun the ones to try, best first
 * @param known all of them, also one that is turned off: a killed session can have left its child
 */
public record RelayPrograms(List<RelayProgram> toRun, List<RelayProgram> known) {
  /** Copies both lists. */
  public RelayPrograms {
    toRun = List.copyOf(toRun);
    known = List.copyOf(known);
  }

  /** Programs that are all to be tried, best first. */
  static RelayPrograms inOrder(RelayProgram... programs) {
    return new RelayPrograms(List.of(programs), List.of(programs));
  }

  /**
   * The Rust relay before the jar, or only the jar.
   *
   * @param useRust whether the Rust relay is turned on
   * @param rust the Rust relay, or null when its place is not known
   * @param jar the {@code icebridge.jar}, or null when there is none
   */
  public static RelayPrograms of(boolean useRust, File rust, File jar) {
    List<RelayProgram> rustRelay = Stream.ofNullable(rust).map(RelayProgram::rust).toList();
    List<RelayProgram> javaRelay = Stream.ofNullable(jar).map(RelayProgram::jar).toList();
    List<RelayProgram> both = Stream.concat(rustRelay.stream(), javaRelay.stream()).toList();
    return new RelayPrograms(useRust ? both : javaRelay, both);
  }

  /**
   * Where the Rust relay should be: beside the telluride program, or where a build from source says
   * it is.
   *
   * @param override the program that a build from source names; null or empty for none
   * @param telluride the telluride program, or null when it was not found
   * @return the file, which can be missing, or null when there is no folder to look in
   */
  public static File rustFile(String override, File telluride) {
    if (override != null && !override.isEmpty()) {
      return new File(override);
    }
    return telluride == null
        ? null
        : new File(telluride.getAbsoluteFile().getParentFile(), RelayProgram.rustFileName());
  }

  /**
   * Whether a running process is one of the known programs. It says nothing about whose child it
   * is.
   *
   * @param executable the path of the process's executable
   * @param arguments the process's arguments, without the executable
   */
  boolean include(String executable, List<String> arguments) throws IOException {
    for (RelayProgram program : known) {
      if (program.isRunBy(executable, arguments)) {
        return true;
      }
    }
    return false;
  }
}
