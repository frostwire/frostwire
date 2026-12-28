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

package org.limewire.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.limegroup.gnutella.util.FrostWireUtils;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FrostWire finds the folder it runs from, even when it was moved after Java archived it. */
class CodeLocationTest {
  private static final String CLASS_FILE = "org/limewire/util/CodeLocation.class";

  /** Runs in a child JVM: prints where the JVM and CodeLocation say this class is. */
  public static final class Child {
    public static void main(String[] args) {
      var source = Child.class.getProtectionDomain().getCodeSource().getLocation();
      System.out.println("codeSource=" + source);
      System.out.println("location=" + CodeLocation.of(Child.class));
    }
  }

  @Test
  void aClassDirectoryIsItsRoot() {
    Path root = CodeLocation.of(CodeLocation.class);
    assertTrue(Files.isRegularFile(root.resolve(CLASS_FILE)), "not the root: " + root);
  }

  @Test
  void aJarIsTheJarFileWithItsNameDecoded(@TempDir Path directory) throws Exception {
    Path jar = directory.resolve("My Apps é").resolve("frostwire.jar");
    assertEquals(
        jar, CodeLocation.fromClassUrl("jar:" + jar.toUri() + "!/" + CLASS_FILE, CLASS_FILE));
  }

  @Test
  void aClassOfTheJdkHasNoLocation() {
    assertNull(CodeLocation.of(String.class));
  }

  @Test
  void theJarPathOfFrostWireIsTheFolderOfItsClasses() {
    assertEquals(
        CodeLocation.of(FrostWireUtils.class).getParent().toString(),
        FrostWireUtils.getFrostWireJarPath());
  }

  /**
   * FrostWire 7.2.2 started from one folder, was moved to another, and no longer found Telluride:
   * the archive written by the first run answered null for the location of every class.
   */
  @Test
  void anAppMovedAfterJavaArchivedItsClassesIsFoundWhereItIsNow(@TempDir Path temporary)
      throws Exception {
    Path directory = temporary.toRealPath();
    Path before = Files.createDirectory(directory.resolve("before"));
    Path after = directory.resolve("after");
    Path archive = directory.resolve("frostwire.jsa");
    writeJar(before.resolve("frostwire.jar"));

    run(before.resolve("frostwire.jar"), "-XX:ArchiveClassesAtExit=" + archive);
    assumeTrue(Files.isRegularFile(archive), "this JDK does not write class archives");
    Files.move(before, after);

    Path moved = after.resolve("frostwire.jar");
    List<String> output = run(moved, "-XX:SharedArchiveFile=" + archive);
    assertTrue(output.contains("location=" + moved), String.join("\n", output));
  }

  private static void writeJar(Path jar) throws IOException {
    try (OutputStream file = Files.newOutputStream(jar);
        JarOutputStream out = new JarOutputStream(file)) {
      for (Class<?> type : List.of(CodeLocation.class, Child.class)) {
        String name = type.getName().replace('.', '/') + ".class";
        out.putNextEntry(new JarEntry(name));
        try (InputStream in = type.getResourceAsStream("/" + name)) {
          in.transferTo(out);
        }
        out.closeEntry();
      }
    }
  }

  private static List<String> run(Path jar, String archiveOption) throws Exception {
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    command.add(archiveOption);
    command.add("-Dstdout.encoding=UTF-8");
    command.add("-cp");
    command.add(jar.toString());
    command.add(Child.class.getName());
    Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertTrue(process.waitFor(60, TimeUnit.SECONDS), "the child JVM did not finish");
    assertEquals(0, process.exitValue(), output);
    return output.lines().toList();
  }
}
