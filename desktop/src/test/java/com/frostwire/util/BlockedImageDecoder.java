/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;
import javax.imageio.ImageReader;
import javax.imageio.spi.IIORegistry;
import javax.imageio.spi.ImageReaderSpi;
import javax.imageio.stream.ImageInputStream;
import org.junit.jupiter.api.function.Executable;

/**
 * An image format whose decoder cannot start, as Java's JPEG one cannot when Windows blocks
 * javajpeg.dll: ImageIO recognizes {@link #DATA} and then fails with a NoClassDefFoundError.
 * Registered only while {@link #during} runs.
 */
public final class BlockedImageDecoder extends ImageReaderSpi {
  /** An image only this decoder recognizes. */
  public static final byte[] DATA = {'F', 'W', 'B', 'L', 'O', 'C', 'K', 'E', 'D', 0, 0, 0};

  private final LinkageError problem;

  private BlockedImageDecoder(LinkageError problem) {
    super(
        "FrostWire",
        "1.0",
        new String[] {"fwblocked"},
        null,
        null,
        "none",
        new Class<?>[] {ImageInputStream.class},
        null,
        false,
        null,
        null,
        null,
        null,
        false,
        null,
        null,
        null,
        null);
    this.problem = problem;
  }

  /** Runs {@code test} with this decoder registered with ImageIO, failing as in the report. */
  public static void during(Executable test) throws Throwable {
    during(new NoClassDefFoundError("Could not initialize class BlockedReader"), test);
  }

  /** Runs {@code test} with a decoder registered with ImageIO that fails with {@code problem}. */
  static void during(LinkageError problem, Executable test) throws Throwable {
    BlockedImageDecoder decoder = new BlockedImageDecoder(problem);
    IIORegistry registry = IIORegistry.getDefaultInstance();
    registry.registerServiceProvider(decoder, ImageReaderSpi.class);
    try {
      test.execute();
    } finally {
      registry.deregisterServiceProvider(decoder, ImageReaderSpi.class);
    }
  }

  @Override
  public boolean canDecodeInput(Object source) throws IOException {
    if (!(source instanceof ImageInputStream in)) {
      return false;
    }
    byte[] head = new byte[DATA.length];
    in.mark();
    try {
      return in.read(head) == head.length && Arrays.equals(head, DATA);
    } finally {
      in.reset();
    }
  }

  @Override
  public ImageReader createReaderInstance(Object extension) {
    throw problem;
  }

  @Override
  public String getDescription(Locale locale) {
    return "A decoder whose native library is blocked";
  }
}
