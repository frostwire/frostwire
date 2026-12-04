package com.frostwire.gui.theme;

import javax.swing.*;

/**
 * A radio button menu item that {@link SkinRadioButtonMenuItemUI} recognizes, so it gets the themed
 * look on macOS where other radio items stay native. Used by the file chooser's view menu.
 */
public class SkinRadioButtonMenuItem extends JRadioButtonMenuItem {
  /**
   * Creates an item configured from an action.
   *
   * @param a the action the item mirrors
   */
  public SkinRadioButtonMenuItem(Action a) {
    super(a);
  }

  /**
   * Creates a radio item.
   *
   * @param text the label
   * @param b the initial selected state
   */
  public SkinRadioButtonMenuItem(String text, boolean b) {
    super(text, b);
  }
}
