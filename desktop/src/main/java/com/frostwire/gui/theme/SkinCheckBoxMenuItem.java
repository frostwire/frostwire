package com.frostwire.gui.theme;

import javax.swing.*;

/**
 * A check box menu item that {@link SkinCheckBoxMenuItemUI} recognizes, so it gets the themed look
 * on macOS where other check box items stay native.
 */
public class SkinCheckBoxMenuItem extends JCheckBoxMenuItem {
  /**
   * Creates an item configured from an action.
   *
   * @param a the action the item mirrors
   */
  public SkinCheckBoxMenuItem(Action a) {
    super(a);
  }

  /**
   * Creates a check box item.
   *
   * @param text the label
   * @param b the initial selected state
   */
  public SkinCheckBoxMenuItem(String text, boolean b) {
    super(text, b);
  }
}
