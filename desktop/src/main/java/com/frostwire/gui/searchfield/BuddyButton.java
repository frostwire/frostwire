package com.frostwire.gui.searchfield;

import java.awt.*;
import javax.swing.*;
import javax.swing.border.Border;

/**
 * Non focusable, no border, no margin and insets button with no content area filled.
 *
 * @author Peter Weishapl (petw@gmx.net)
 */
public class BuddyButton extends JButton {

  /**
   * Creates a button for use as a buddy of a text field: not focusable, no border, no content area
   * fill, no icon/text gap, with a default (arrow) cursor and zero insets.
   */
  public BuddyButton() {
    this(null);
  }

  private BuddyButton(String text) {
    super(text);
    setFocusable(false);
    setMargin(SearchFieldUI.NO_INSETS);
    // Windows UI will add 1 pixel for width and height, if this is true
    setFocusPainted(false);
    setBorderPainted(false);
    setContentAreaFilled(false);
    setIconTextGap(0);
    setBorder(null);
    setOpaque(false);
    setCursor(Cursor.getDefaultCursor());
  }

  // Windows UI overrides Insets.
  // Who knows what other UIs are doing...
  /**
   * Always returns {@link SearchFieldUI#NO_INSETS}. Some look-and-feels (the Windows one) override
   * the insets of a button, which would add unwanted space around the icon.
   */
  public Insets getInsets() {
    return SearchFieldUI.NO_INSETS;
  }

  /** Same as {@link #getInsets()}; the given {@code insets} object is ignored and not modified. */
  public Insets getInsets(Insets insets) {
    return getInsets();
  }

  /**
   * Returns the zero insets of {@link #getInsets()}, so look-and-feel margins never add space
   * around the icon.
   */
  public Insets getMargin() {
    return getInsets();
  }

  /**
   * Ignores the requested border and installs an empty border instead, so look-and-feels such as
   * Motif cannot give the button a visible border.
   */
  public void setBorder(Border border) {
    // Don't let Motif overwrite my Border
    super.setBorder(BorderFactory.createEmptyBorder());
  }
}
