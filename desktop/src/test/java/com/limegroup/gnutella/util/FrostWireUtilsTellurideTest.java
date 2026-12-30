/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.limegroup.gnutella.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.util.OSUtils;
import java.io.File;
import org.junit.jupiter.api.Test;

/** Telluride is plain telluride (telluride.exe on Windows): no platform in its file name. */
class FrostWireUtilsTellurideTest {
  @Test
  void theProgramHasNoPlatformInItsName() {
    assertEquals(
        OSUtils.isWindows() ? "telluride.exe" : "telluride",
        FrostWireUtils.getTellurideExecutableName());
  }

  @Test
  void anInstalledProgramIsLookedUpBesideTheJarAndNotInTheCurrentFolder() {
    File program = FrostWireUtils.besideTheJar("telluride");
    assertTrue(program.isAbsolute());
    assertEquals(new File(FrostWireUtils.getFrostWireJarPath()), program.getParentFile());
    assertNotEquals(new File("telluride").getAbsoluteFile(), program);
  }

  @Test
  void theDevelopmentBuildRunsTheProgramFromTheTellurideSubmodule() throws Exception {
    File launcher = FrostWireUtils.getTellurideLauncherFile();
    assertNotNull(launcher);
    assertEquals(FrostWireUtils.getTellurideExecutableName(), launcher.getName());
    assertEquals(
        new File("..", "telluride").getCanonicalFile(),
        launcher.getParentFile().getCanonicalFile(),
        "gradlew runs from desktop/, and buildTelluride copies the program into ../telluride");
  }
}
