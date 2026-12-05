/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import com.frostwire.concurrent.concurrent.ThreadExecutor;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

/**
 * The notices of the third-party software shipped with FrostWire (I2P, libtorrent, jlibtorrent and
 * the libraries), bundled as the classpath resource {@value #RESOURCE}: the list with each
 * component's license, then the full license texts, in English. {@link #showDialog(Component)}
 * reads it off the EDT and shows it in a scrollable dialog.
 */
public final class OpenSourceNotices {

  /** Classpath location of the notices file. */
  public static final String RESOURCE = "/licenses/NOTICES.txt";

  private OpenSourceNotices() {}

  /**
   * Reads the notices file; blocking, so never on the EDT.
   *
   * @return the whole file as text
   * @throws IOException if the resource is missing or unreadable
   */
  public static String load() throws IOException {
    try (InputStream in = OpenSourceNotices.class.getResourceAsStream(RESOURCE)) {
      if (in == null) {
        throw new IOException("Missing resource " + RESOURCE);
      }
      ByteArrayOutputStream out = new ByteArrayOutputStream(128 * 1024);
      byte[] buffer = new byte[8192];
      int n;
      while ((n = in.read(buffer)) != -1) {
        out.write(buffer, 0, n);
      }
      return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
  }

  /**
   * Loads the notices on a background thread and then shows them in a scrollable message dialog.
   * Call on the EDT; returns at once.
   *
   * @param parent the window the dialog belongs to
   */
  public static void showDialog(Component parent) {
    ThreadExecutor.startThread(
        () -> {
          String text;
          try {
            text = load();
          } catch (IOException e) {
            text = String.valueOf(e.getMessage());
          }
          final String notices = text;
          SwingUtilities.invokeLater(() -> display(parent, notices));
        },
        "open-source-notices");
  }

  private static void display(Component parent, String notices) {
    JTextArea area = new JTextArea(notices, 28, 90);
    area.setEditable(false);
    area.setLineWrap(false);
    area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
    area.setCaretPosition(0);
    JScrollPane scroll = new JScrollPane(area);
    scroll.setPreferredSize(new Dimension(760, 520));
    JOptionPane.showMessageDialog(
        parent, scroll, I18n.tr("Open source licenses"), JOptionPane.PLAIN_MESSAGE);
  }
}
