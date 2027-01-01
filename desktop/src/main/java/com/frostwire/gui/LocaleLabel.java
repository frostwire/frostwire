/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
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

package com.frostwire.gui;

import com.frostwire.gui.theme.PlatformFonts;
import com.frostwire.util.SafeText;
import com.limegroup.gnutella.gui.PlainText;
import java.awt.*;
import javax.swing.*;

/**
 * A {@link JLabel} for text that may contain characters the current font cannot draw, such as
 * translated strings. All text is passed through {@code SafeText.sanitize}.
 *
 * @author gubatron
 * @author aldenml
 */
public class LocaleLabel extends JLabel {
  private static final Font SAFE_FONT = PlatformFonts.dialog(Font.PLAIN, 12);

  /** Creates an empty label that shows text as it is, never as HTML. */
  public LocaleLabel() {
    PlainText.only(this);
  }

  /**
   * Sets the label text, switching to the dialog font when the parent's font cannot display every
   * character of it.
   *
   * @param text the localized text; its sanitized value is shown
   */
  public void setText(LocaleString text) {
    Font f = getParent() != null ? getParent().getFont() : SAFE_FONT;
    if (!text.canDisplayWith(f)) {
      f = SAFE_FONT;
    }
    changeFont(f);
    setText(text.getValue());
  }

  @Override
  public void setText(String text) {
    super.setText(SafeText.sanitize(text));
  }

  private void changeFont(Font f) {
    if (f != null && !f.equals(getFont())) {
      setFont(f);
    }
  }

  /**
   * A string carrying its sanitized display form, for {@link LocaleLabel#setText(LocaleString)}.
   */
  public static class LocaleString {
    private final String displayValue;
    private Font askedFont;
    private boolean canDisplay;

    /**
     * Sanitizes {@code value} with {@code SafeText.sanitize}; {@link #toString()} returns the
     * sanitized text.
     *
     * @param value raw text, may be a translation
     */
    public LocaleString(String value) {
      this.displayValue = SafeText.sanitize(value);
    }

    String getValue() {
      return displayValue;
    }

    /**
     * Whether {@code font} has every character. It remembers the answer for the last font: a table
     * asks on every repaint, and the font's file may have to be read for it. EDT only.
     */
    boolean canDisplayWith(Font font) {
      if (font == null) {
        return displayValue == null || displayValue.isEmpty();
      }
      if (!font.equals(askedFont)) {
        canDisplay = ask(font);
        askedFont = font;
      }
      return canDisplay;
    }

    private boolean ask(Font font) {
      try {
        return displayValue == null || font.canDisplayUpTo(displayValue) == -1;
      } catch (RuntimeException e) {
        return false;
      }
    }

    @Override
    public String toString() {
      return displayValue;
    }
  }
}
