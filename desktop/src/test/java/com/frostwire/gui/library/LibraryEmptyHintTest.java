/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import org.junit.jupiter.api.Test;

/**
 * The Library's files table showed a blank viewport for an empty folder. It now paints one muted,
 * translated line, but only once the folder's listing finished: never while it loads, and never
 * after a clear it can't see the end of (a search).
 */
class LibraryEmptyHintTest {
  private static final String MESSAGE = "The folder you selected is empty.";
  private static final Color LIGHT_INK = LibraryEmptyHint.LIGHT_MUTED_FOREGROUND;
  private static final Color DARK_INK = LibraryEmptyHint.DARK_MUTED_FOREGROUND;
  private static final Color DARK_ROW = new Color(0x1E2228);

  @Test
  void showsOnlyForAFinishedListingWithNoRows() {
    LibraryEmptyHint hint = new LibraryEmptyHint(MESSAGE);
    assertFalse(hint.isShowing(0), "nothing listed yet: still loading");
    hint.setListed(true);
    assertTrue(hint.isShowing(0));
    assertFalse(hint.isShowing(1), "the folder has files");
    hint.setListed(false);
    assertFalse(hint.isShowing(0), "cleared for another view or a search");
  }

  @Test
  void paintsTheLineOnlyWhenShowing() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          DefaultTableModel model = new DefaultTableModel(new Object[] {"Name"}, 0);
          JTable table = new JTable(model);
          table.setSize(400, 240);
          table.setBackground(Color.WHITE);
          LibraryEmptyHint hint = new LibraryEmptyHint(MESSAGE);

          assertFalse(paintsAnything(hint, table), "painted while the folder is loading");
          hint.setListed(true);
          assertTrue(paintsAnything(hint, table), "no hint over an empty listed folder");
          model.addRow(new Object[] {"song.mp3"});
          assertFalse(paintsAnything(hint, table), "painted over a table with rows");
        });
  }

  @Test
  void theAccessibleDescriptionFollowsTheHint() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          DefaultTableModel model = new DefaultTableModel(new Object[] {"Name"}, 0);
          JTable table = new JTable(model);
          LibraryEmptyHint hint = new LibraryEmptyHint(MESSAGE);
          hint.syncAccessibility(table);
          assertNull(table.getAccessibleContext().getAccessibleDescription());
          hint.setListed(true);
          hint.syncAccessibility(table);
          assertEquals(MESSAGE, table.getAccessibleContext().getAccessibleDescription());
          model.addRow(new Object[] {"song.mp3"});
          hint.syncAccessibility(table);
          assertNull(table.getAccessibleContext().getAccessibleDescription());
        });
  }

  @Test
  void usesTheThemesMutedTextOnLightAndDarkTables() {
    assertSame(LIGHT_INK, LibraryEmptyHint.mutedForeground(Color.WHITE));
    assertSame(LIGHT_INK, LibraryEmptyHint.mutedForeground(null));
    assertSame(DARK_INK, LibraryEmptyHint.mutedForeground(DARK_ROW));
    assertEquals(new Color(0x52677A), LIGHT_INK);
    assertEquals(new Color(0xA9BDCE), DARK_INK);
  }

  /**
   * The hint reuses a string every language already translates, and painting it reads no disk and
   * starts no timer.
   */
  @Test
  void reusesAnExistingTranslationAndStaysPaintOnly() throws Exception {
    String pot = Files.readString(Path.of("lib/messagebundles/frostwire.pot"));
    assertTrue(pot.contains("msgid \"" + MESSAGE + "\""), "not in the translation catalog");
    String mediator =
        Files.readString(
                Path.of("src/main/java/com/frostwire/gui/library/LibraryFilesTableMediator.java"))
            .replaceAll("\\s+", "");
    String created = "newLibraryEmptyHint(I18n.tr(\"" + MESSAGE.replace(" ", "") + "\"))";
    assertTrue(mediator.contains(created), "the hint must use the existing translated string");
    String hint =
        Files.readString(Path.of("src/main/java/com/frostwire/gui/library/LibraryEmptyHint.java"));
    for (String forbidden :
        new String[] {"java.io.File", "java.nio.file", "Timer", "<html", "new JLabel", "add("}) {
      assertFalse(hint.contains(forbidden), "LibraryEmptyHint uses " + forbidden);
    }
  }

  /** Paints the hint on a white image and reports whether any pixel changed. */
  private static boolean paintsAnything(LibraryEmptyHint hint, JTable table) {
    BufferedImage image =
        new BufferedImage(table.getWidth(), table.getHeight(), BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    try {
      g.setColor(Color.WHITE);
      g.fillRect(0, 0, image.getWidth(), image.getHeight());
      hint.paint(table, g);
    } finally {
      g.dispose();
    }
    int white = Color.WHITE.getRGB();
    for (int y = 0; y < image.getHeight(); y++) {
      for (int x = 0; x < image.getWidth(); x++) {
        if (image.getRGB(x, y) != white) {
          return true;
        }
      }
    }
    return false;
  }
}
