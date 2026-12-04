package com.frostwire.gui.theme;

import java.awt.*;

/**
 * Fixed color values from the older skin API: each method returns a new {@link Color} constant (or
 * the table header color for the two search panel backgrounds). They are not read from the active
 * look and feel.
 */
public class SkinHandler {
  /** Setting for the window 8 Color. */
  public static Color getWindow8Color() {
    return new Color(0, 0, 0);
  }

  /** Setting for the table header background Color. */
  public static Color getTableHeaderBackgroundColor() {
    return new Color(184, 210, 238);
  }

  /** Setting for the top search panel background color. */
  public static Color getSearchPanelBG1() {
    return getTableHeaderBackgroundColor();
  }

  /** Setting for the bottom search panel background color. */
  public static Color getSearchPanelBG2() {
    return getTableHeaderBackgroundColor();
  }

  /** Setting for the search result speed Color. */
  public static Color getSearchResultSpeedColor() {
    return new Color(7, 170, 0);
  }

  /** Setting for the window 4 Color. */
  public static Color getWindow4Color() {
    return new Color(0, 0, 0);
  }
}
