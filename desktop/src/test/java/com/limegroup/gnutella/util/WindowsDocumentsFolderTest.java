/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.limewire.util.CommonUtils;

/** The Documents folder is found whatever letters are in its path, such as the user's name. */
class WindowsDocumentsFolderTest {
  /** Only a Windows build has JNA, so this is what happens there when it is missing. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void withoutJnaThereIsNoAnswerAndTheHomeFolderIsUsed() {
    assertNull(WindowsDocumentsFolder.path());
    assertEquals(
        new File(CommonUtils.getUserHomeDir(), "FrostWire"),
        FrostWireUtils.getFrostWireRootFolder());
  }

  @EnabledOnOs(OS.WINDOWS)
  @EnabledIfEnvironmentVariable(
      named = "CI",
      matches = "true",
      disabledReason = "it moves the Documents folder of the user for a moment")
  @Nested
  class OnWindows {
    static final String FOLDERS =
        "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\User Shell Folders";
    @TempDir Path temp;
    private Path before;

    @BeforeEach
    void keepTheSetting() throws Exception {
      before = temp.resolve("before.reg");
      run("reg", "export", FOLDERS, before.toString(), "/y");
    }

    @AfterEach
    void restoreTheSetting() throws Exception {
      run(
          "reg",
          "delete",
          FOLDERS,
          "/v",
          "Personal",
          "/f"); // import leaves what is not in the file
      run("reg", "import", before.toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Documents", "José Muñoz", "Документы", "ドキュメント"})
    void theFrostWireFolderIsInDocuments(String name) throws Exception {
      Path documents = Files.createDirectory(temp.resolve(name));
      run("reg", "add", FOLDERS, "/v", "Personal", "/t", "REG_SZ", "/d", documents + "", "/f");
      Path answer = temp.resolve("answer");

      // Another process, because Windows may remember the folder in this one.
      run(
          Path.of(System.getProperty("java.home"), "bin", "java").toString(),
          "-Djava.library.path=" + new File("lib/native").getAbsolutePath(),
          "--enable-native-access=ALL-UNNAMED",
          Main.class.getName(),
          answer.toString());

      assertEquals(documents.resolve("FrostWire").toString(), Files.readString(answer));
    }

    private static void run(String... command) throws IOException, InterruptedException {
      ProcessBuilder builder = new ProcessBuilder(command).inheritIO();
      builder.environment().put("CLASSPATH", System.getProperty("java.class.path"));
      assertEquals(0, builder.start().waitFor(), () -> List.of(command).toString());
    }
  }

  /** Writes where FrostWire puts its folder to the file it is given. */
  static final class Main {
    public static void main(String[] args) throws IOException {
      Files.writeString(Path.of(args[0]), FrostWireUtils.getFrostWireRootFolder().getPath());
    }
  }
}
