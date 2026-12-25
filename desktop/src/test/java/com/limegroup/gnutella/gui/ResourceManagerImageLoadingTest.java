/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.util.BlockedImageDecoder;
import com.frostwire.util.InMemoryImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.MissingResourceException;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ResourceManagerImageLoadingTest {

  @Test
  void themePng_loadsBufferedImageBacked() {
    ImageIcon icon = ResourceManager.getThemeImage("search_result_play_over");

    assertNotNull(icon);
    assertTrue(
        icon.getImage() instanceof BufferedImage,
        "Static theme images must decode eagerly so icon paints are direct blits, got "
            + icon.getImage().getClass());
  }

  @Test
  void themeGif_keepsDeferredLoadingForAnimation() {
    if (GraphicsEnvironment.isHeadless()) {
      return;
    }
    ImageIcon icon = ResourceManager.getThemeImage("indeterminate_small_progress");

    assertNotNull(icon);
    assertFalse(
        icon.getImage() instanceof BufferedImage,
        "Animated GIFs must keep Toolkit loading so the spinner animation is preserved");
  }

  /**
   * The Toolkit loader uses the same native library, and ImageIcon waits forever for it when that
   * library is blocked, so a blocked decoder must give an icon without a picture instead (Icebase
   * #579fe88a559c).
   */
  @Test
  void blockedDecoder_givesAnEmptyIconWithoutTryingTheToolkit(@TempDir Path dir) throws Throwable {
    Path file = Files.write(dir.resolve("background.jpg"), BlockedImageDecoder.DATA);
    BlockedImageDecoder.during(
        () -> assertNull(ResourceManager.createImageIcon(file.toUri().toURL()).getImage()));
  }

  @Test
  void unreadableImage_stillFallsBackToTheToolkit(@TempDir Path dir) throws Exception {
    Path unknown = Files.write(dir.resolve("unknown.jpg"), new byte[] {1, 2, 3, 4});
    assertNotNull(ResourceManager.createImageIcon(unknown.toUri().toURL()).getImage());

    ByteArrayOutputStream png = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(8, 6, BufferedImage.TYPE_INT_RGB), "png", png);
    byte[] cut = Arrays.copyOf(png.toByteArray(), 20); // a PNG that ends inside its header
    assertThrows(IOException.class, () -> InMemoryImageIO.read(cut));
    Path truncated = Files.write(dir.resolve("truncated.png"), cut);
    assertNotNull(ResourceManager.createImageIcon(truncated.toUri().toURL()).getImage());
  }

  @Test
  void missingThemeImage_throws() {
    assertThrows(
        MissingResourceException.class, () -> ResourceManager.getThemeImage("no_such_image_xyz"));
  }
}
