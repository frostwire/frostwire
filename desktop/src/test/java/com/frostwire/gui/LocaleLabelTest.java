/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.frostwire.gui.LocaleLabel.LocaleString;
import java.awt.Font;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;

/** The label that draws the names in tables, with the same strings again on every repaint. */
class LocaleLabelTest {
  /** Asking a font means reading it, which can take long on macOS and Windows. */
  @Test
  void aFontIsAskedOnceWhetherItHasTheLettersOfAName() {
    CountingFont font = new CountingFont(Font.PLAIN, true);
    JPanel row = new JPanel();
    LocaleLabel label = new LocaleLabel();
    row.add(label);
    row.setFont(font);
    LocaleString first = new LocaleString("First");
    LocaleString second = new LocaleString("Second");

    for (int repaint = 0; repaint < 3; repaint++) {
      label.setText(first);
      label.setText(second);
    }

    assertEquals(2, font.asked);
    assertEquals("Second", label.getText());
    assertEquals(font, label.getFont());
  }

  @Test
  void anotherFontIsAskedToo() {
    JPanel row = new JPanel();
    LocaleLabel label = new LocaleLabel();
    row.add(label);
    CountingFont without = new CountingFont(Font.BOLD, false);
    CountingFont with = new CountingFont(Font.PLAIN, true);
    LocaleString name = new LocaleString("Name");

    row.setFont(without);
    label.setText(name);
    assertNotEquals(without, label.getFont(), "a font without the letters is not used");

    row.setFont(with);
    label.setText(name);
    assertEquals(1, with.asked);
    assertEquals(with, label.getFont());
  }

  private static final class CountingFont extends Font {
    private static final long serialVersionUID = 1L;
    private final boolean hasAll;
    private int asked;

    CountingFont(int style, boolean hasAll) {
      super(Font.DIALOG, style, 23);
      this.hasAll = hasAll;
    }

    @Override
    public int canDisplayUpTo(String text) {
      asked++;
      return hasAll ? -1 : 0;
    }
  }
}
