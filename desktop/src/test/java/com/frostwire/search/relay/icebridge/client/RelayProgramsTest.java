/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.limegroup.gnutella.settings.SearchEnginesSettings;
import java.io.File;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Which relay programs a start tries, where the Rust one is, and which processes are ours. */
class RelayProgramsTest {
  private static final File RUST = new File("app", RelayProgram.rustFileName()).getAbsoluteFile();
  private static final File JAR = new File("app", "renamed.jar").getAbsoluteFile();

  @Test
  void theRustProgramIsOffByDefault() {
    assertTrue(SearchEnginesSettings.ICEBRIDGE_USE_RUST_RELAY.isDefault());
    assertFalse(SearchEnginesSettings.ICEBRIDGE_USE_RUST_RELAY.getValue());
  }

  @Test
  void offRunsOnlyTheJarAndStillKnowsTheRustProgram() {
    RelayPrograms programs = RelayPrograms.of(false, RUST, JAR);
    assertEquals(List.of(JAR), files(programs.toRun()));
    assertEquals(List.of(RUST, JAR), files(programs.known()));
    assertEquals(List.of(), files(RelayPrograms.of(false, RUST, null).toRun()));
  }

  @Test
  void onTriesTheRustProgramFirstAndKeepsTheJarToFallBackTo() {
    assertEquals(List.of(RUST, JAR), files(RelayPrograms.of(true, RUST, JAR).toRun()));
    assertEquals(List.of(RUST), files(RelayPrograms.of(true, RUST, null).toRun()));
    assertEquals(List.of(JAR), files(RelayPrograms.of(true, null, JAR).toRun()));
  }

  @Test
  void theRustProgramIsBesideTelluride() {
    File telluride = new File("app", "telluride");
    assertEquals(RUST, RelayPrograms.rustFile(null, telluride));
    assertEquals(RUST, RelayPrograms.rustFile("", telluride));
  }

  @Test
  void withoutTellurideNoFolderIsGuessed() {
    assertNull(RelayPrograms.rustFile(null, null));
  }

  @Test
  void aBuildFromSourceNamesItsOwnRustProgram() {
    File named = new File("target/release/relay");
    assertEquals(named, RelayPrograms.rustFile(named.getPath(), null));
  }

  @Test
  void bothProgramsAreRecognizedAlsoWhenOneIsOff() throws Exception {
    RelayPrograms programs = RelayPrograms.of(false, RUST, JAR);
    assertTrue(programs.include("/jre/bin/java", List.of("-Xmx256m", "-jar", JAR.getPath())));
    assertTrue(programs.include(RUST.getPath(), List.of("embedded", "--rudp-port", "0")));
  }

  @Test
  void programsOfOthersAreNotRecognized() throws Exception {
    RelayPrograms programs = RelayPrograms.of(true, RUST, JAR);
    assertFalse(programs.include("", List.of()));
    assertFalse(programs.include("/jre/bin/java", List.of("-jar")));
    assertFalse(programs.include("/jre/bin/java", List.of("-jar", "/other/icebridge.jar")));
    assertFalse(
        programs.include("/other/" + RelayProgram.rustFileName(), List.of("embedded")),
        "the same name in another folder is another program");
    assertFalse(
        programs.include(RUST.getPath(), List.of("run", "embedded")),
        "a relay that somebody runs as a server is not our child");
    assertFalse(programs.include(RUST.getPath(), List.of()));
  }

  private static List<File> files(List<RelayProgram> programs) {
    return programs.stream().map(RelayProgram::file).toList();
  }
}
