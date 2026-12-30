/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2026, FrostWire(R). All rights reserved.
 *     Licensed under the GNU General Public License v3; see the LICENSE file.
 */

package org.apache.commons.io;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

class FileUtilsCopyTest {
  @TempDir Path folder;

  /** Another program can cut a file while it is copied. The copy waited forever for the rest. */
  @Test
  @Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
  void aFileThatGetsShorterEndsTheCopyWithAnError() throws IOException {
    Path source = Files.write(folder.resolve("source"), new byte[1000]);
    try (FileChannel in = FileChannel.open(source);
        FileChannel out =
            FileChannel.open(
                folder.resolve("copy"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
      IOException e = assertThrows(IOException.class, () -> FileUtils.transfer(in, out, 1001));
      assertTrue(e.getMessage().contains("1000 of 1001"), e.getMessage());
    }
  }

  @Test
  void aCopyHasTheContentAndDateOfItsFile() throws IOException {
    for (byte[] content : new byte[][] {{}, {1, 2, 3}}) {
      File source = Files.write(folder.resolve("source"), content).toFile();
      assertTrue(source.setLastModified(1_000_000_000_000L));
      File copy = folder.resolve("new folder/copy").toFile();
      FileUtils.copyFile(source, copy);
      assertArrayEquals(content, Files.readAllBytes(copy.toPath()));
      assertEquals(source.lastModified(), copy.lastModified());
    }
  }
}
