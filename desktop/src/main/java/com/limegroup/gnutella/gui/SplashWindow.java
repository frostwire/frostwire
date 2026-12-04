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

package com.limegroup.gnutella.gui;

import com.frostwire.util.InMemoryImageIO;
import com.frostwire.util.Logger;
import com.frostwire.util.OSUtils;
import com.limegroup.gnutella.gui.util.BackgroundExecutorService;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.net.URL;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import javax.swing.*;
import org.limewire.collection.FixedsizeForgetfulHashMap;

/**
 * Window that displays the splash screen. This loads the splash screen image, places it on the
 * center of the screen, and allows dynamic updating of the status text for loading the application.
 */
public final class SplashWindow {
  /** The sole instance of the SplashWindow */
  private static SplashWindow INSTANCE;

  private static final Logger LOG = Logger.getLogger(SplashWindow.class);

  private final AtomicBoolean initialized = new AtomicBoolean(false);

  /**
   * Set when {@link #initialize()} threw: the window and the glass pane may never have been built,
   * so every later call is skipped instead of failing on them. The failure itself already reached
   * the caller of {@link #begin()}.
   */
  private volatile boolean failedToInitialize;

  /** Builds the window; {@link #initialize()} except in tests. */
  private final Runnable initializer;

  /** Constant handle to the glass pane that handles drawing text on top of the splash screen. */
  private volatile StatusComponent glassPane;

  /** The JWindow the splash uses. */
  private volatile JWindow splashWindow;

  /**
   * Cache for OS icons to avoid file I/O during painting. Limited to 20 entries to prevent
   * unbounded growth.
   */
  private final Map<String, BufferedImage> osIconCache = new FixedsizeForgetfulHashMap<>(20);

  private SplashWindow() {
    this.initializer = this::initialize;
  }

  /** For tests: a splash whose build is {@code initializer}. */
  SplashWindow(Runnable initializer) {
    this.initializer = initializer;
  }

  /** Returns the single instance of the SplashWindow. */
  public static synchronized SplashWindow instance() {
    if (INSTANCE == null) {
      INSTANCE = new SplashWindow();
    }
    return INSTANCE;
  }

  /** Determines if the splash is constructed. */
  static synchronized boolean isSplashConstructed() {
    return INSTANCE != null;
  }

  private void initialize() {
    glassPane = new StatusComponent(15);
    var splashLabel =
        new JLabel() {
          @Override
          public void paint(Graphics g) {
            super.paint(g);
            paintOSIcons(g);
          }
        };
    splashWindow = new JWindow();
    glassPane.setProgressPreferredSize(new Dimension(400, 17));
    glassPane.add(Box.createVerticalGlue(), 0);
    glassPane.add(Box.createVerticalStrut(6));
    // glassPane.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));

    // Preload OS icons to avoid file I/O during painting
    BackgroundExecutorService.schedule(this::preloadOSIcons);

    // Already decoded off the EDT (AWT splash, Initializer.switchSplashes): a lookup here.
    Image splashImage = Main.getChosenSplashImage();
    if (splashImage != null) {
      int imgWidth = splashImage.getWidth(null);
      if (imgWidth < 1) imgWidth = 1;
      int imgHeight = splashImage.getHeight(null);
      if (imgHeight < 1) imgHeight = 1;
      Dimension size = new Dimension(imgWidth + 2, imgHeight + 2);
      splashWindow.setSize(size);
      Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
      splashWindow.setLocation(
          (screenSize.width - size.width) / 2, (screenSize.height - size.height) / 2);
      splashLabel.setIcon(new ImageIcon(splashImage));
      splashWindow.getContentPane().add(splashLabel, BorderLayout.CENTER);
      splashWindow.setGlassPane(glassPane);
      // Takes no drops, like every window but the main one (#1471).
      DropTargets.removeAll(splashWindow);
      splashWindow.pack();
    }
  }

  private void preloadOSIcons() {
    // Preload all OS icons into cache to avoid file I/O during paint
    try {
      preloadOSIcon("windows", OSUtils.isWindows());
      preloadOSIcon("android", false);
      preloadOSIcon("mac", OSUtils.isMacOSX());
      preloadOSIcon("linux", OSUtils.isLinux());
    } catch (Throwable t) {
      t.printStackTrace();
    }
  }

  private void preloadOSIcon(String osName, boolean on) {
    String prefix = "org/limewire/gui/images/";
    String suffix = "_desktop_splash.png";
    String on_off = on ? "on" : "off";
    String cacheKey = osName + "_" + on_off;
    cacheIfAbsent(
        osIconCache,
        cacheKey,
        () -> {
          try {
            URL iconURL = ClassLoader.getSystemResource(prefix + osName + "_" + on_off + suffix);
            return iconURL == null ? null : InMemoryImageIO.read(iconURL);
          } catch (Throwable t) {
            t.printStackTrace();
            return null;
          }
        });
  }

  /**
   * Decodes the image outside the cache's monitor and only stores it under it: paintOSIcon reads
   * the cache under the same monitor on the EDT, which waited for every PNG decode while the
   * monitor was held for the whole decode.
   */
  static void cacheIfAbsent(
      Map<String, BufferedImage> cache, String key, Supplier<BufferedImage> decode) {
    synchronized (cache) {
      if (cache.containsKey(key)) {
        return;
      }
    }
    BufferedImage img = decode.get();
    if (img != null) {
      synchronized (cache) {
        cache.putIfAbsent(key, img);
      }
    }
  }

  private void paintOSIcons(Graphics g) {
    try {
      paintOSIcon(
          "windows", OSUtils.isWindows(), 10, 10, g); // +33px to the right each. (icons are 28x28)
      paintOSIcon("android", false, 43, 10, g);
      paintOSIcon("mac", OSUtils.isMacOSX(), 76, 10, g);
      paintOSIcon("linux", OSUtils.isLinux(), 109, 10, g);
    } catch (Throwable t) {
      t.printStackTrace();
    }
  }

  private void paintOSIcon(
      String osName, boolean on, int x, @SuppressWarnings("SameParameterValue") int y, Graphics g) {
    String on_off = on ? "on" : "off";
    String cacheKey = osName + "_" + on_off;
    BufferedImage img;
    synchronized (osIconCache) {
      img = osIconCache.get(cacheKey);
    }
    if (img != null) {
      g.drawImage(img, x, y, null);
    }
  }

  /** Sets the Splash Window to be visible. */
  public void begin() {
    if (initialized.getAndSet(true)) return;
    runLater(
        () -> {
          try {
            initializer.run();
          } catch (Throwable t) {
            failedToInitialize = true;
            throw t;
          }
          splashWindow.toFront();
          splashWindow.setVisible(true);
          glassPane.setVisible(true);
          setStatusText(I18n.tr("Loading FrostWire..."));
        });
  }

  /**
   * Sets the loading status text to display in the splash screen window.
   *
   * @param text the text to display
   */
  void setStatusText(final String text) {
    runLater(
        () -> {
          glassPane.setText(text);
          glassPane.repaint();
        });
  }

  private void runLater(Runnable runner) {
    if (initialized.get())
      GUIMediator.safeInvokeAndWait(
          () -> {
            if (failedToInitialize) {
              LOG.info("Splash failed to initialize, skipping a call to it");
              return;
            }
            runner.run();
          });
  }

  /**
   * Disposes the splash window. Runs on the EDT, waiting for it to finish; skipped when the splash
   * was never initialized or failed to initialize.
   */
  public void dispose() {
    runLater(() -> splashWindow.dispose());
  }

  /** Returns whether the splash window exists and is currently showing. */
  public boolean isShowing() {
    return splashWindow != null && splashWindow.isShowing();
  }

  /**
   * Shows or hides the splash window. Runs on the EDT, waiting for it to finish; skipped when the
   * splash was never initialized or failed to initialize.
   *
   * @param b true to show, false to hide
   */
  public void setVisible(final boolean b) {
    runLater(() -> splashWindow.setVisible(b));
  }

  void toBack() {
    runLater(() -> splashWindow.toBack());
  }
}
