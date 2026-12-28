/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/**
 * Decodes images through an in-memory stream.
 *
 * <p>ImageIO.read(InputStream) and ImageIO.read(URL) wrap non-seekable input in a
 * FileCacheImageInputStream by default (ImageIO.getUseCache()), copying the image into a temporary
 * file before decoding it, even when the bytes are already in memory. FrostWire's images (icons,
 * artwork, slides) are small, so that disk write is pure cost and stalls the EDT on slow disks.
 * ImageIO.read(File) reads the file directly and needs no replacement.
 */
public final class InMemoryImageIO {
  private InMemoryImageIO() {}

  /** Decodes {@code data}; returns null when no reader recognizes it, like ImageIO.read. */
  public static BufferedImage read(byte[] data) throws IOException {
    return read(new ByteArrayInputStream(data));
  }

  /** Decodes the resource at {@code url}; returns null when no reader recognizes it. */
  public static BufferedImage read(URL url) throws IOException {
    try (InputStream in = url.openStream()) {
      return read(in);
    }
  }

  /**
   * Decodes {@code in}; returns null when no reader recognizes it. Leaves {@code in} open, as
   * ImageIO.read(InputStream) does.
   *
   * @throws IOException if the image cannot be read, or if its decoder cannot run because its
   *     native library did not load ({@link #isDecoderUnavailable}), for which ImageIO throws an
   *     Error
   */
  public static BufferedImage read(InputStream in) throws IOException {
    // ImageIO.read(ImageInputStream) closes the image stream (not the underlying InputStream).
    try {
      return ImageIO.read(new MemoryCacheImageInputStream(in));
    } catch (LinkageError e) {
      if (!isFailedInitialization(e)) {
        throw e; // a damaged or missing class: DamagedInstallation explains those
      }
      // Windows Application Control can block javajpeg.dll (Icebase #579fe88a559c).
      throw new IOException("The image decoder cannot run", e);
    }
  }

  /**
   * Whether a class could not start: its native library did not load, or its static initializer
   * failed now or earlier (the JVM then says "Could not initialize class X" on every later use).
   */
  private static boolean isFailedInitialization(LinkageError e) {
    return e instanceof UnsatisfiedLinkError
        || e instanceof ExceptionInInitializerError
        || e instanceof NoClassDefFoundError
            && e.getMessage() != null
            && e.getMessage().startsWith("Could not initialize class");
  }

  /**
   * Whether {@code problem}, thrown by a read here, means that the decoder itself cannot run, as
   * opposed to an unreadable image. The Toolkit's image loader must not be tried then: for JPEGs it
   * needs the same native library, and its thread dies without telling who waits for the image.
   */
  public static boolean isDecoderUnavailable(Exception problem) {
    return problem instanceof IOException && problem.getCause() instanceof LinkageError;
  }
}
