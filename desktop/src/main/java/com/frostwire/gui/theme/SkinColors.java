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

package com.frostwire.gui.theme;

import java.awt.Color;
import javax.swing.plaf.ColorUIResource;

/** Palette tokens shared by FrostWire's desktop look-and-feel delegates and painters. */
final class SkinColors {
  public static final Color PROGRESS_BAR_ENABLED_COLOR1 = new ColorUIResource(158, 200, 224);
  public static final Color PROGRESS_BAR_ENABLED_COLOR2 = new ColorUIResource(124, 175, 204);
  public static final Color[] PROGRESS_BAR_ENABLED_GRADIENT_COLORS =
      new Color[] {PROGRESS_BAR_ENABLED_COLOR1, PROGRESS_BAR_ENABLED_COLOR2};
  public static final Color PROGRESS_BAR_DISABLED_COLOR1 = new ColorUIResource(210, 212, 214);
  public static final Color PROGRESS_BAR_DISABLED_COLOR2 = new ColorUIResource(180, 180, 180);
  public static final Color[] PROGRESS_BAR_DISABLED_GRADIENT_COLORS =
      new Color[] {PROGRESS_BAR_DISABLED_COLOR1, PROGRESS_BAR_DISABLED_COLOR2};
  public static final Color PROGRESS_BAR_ENABLED_INDETERMINATE_COLOR1 =
      new ColorUIResource(158, 200, 224);
  public static final Color PROGRESS_BAR_ENABLED_INDETERMINATE_COLOR2 =
      new ColorUIResource(124, 175, 204);
  public static final Color[] PROGRESS_BAR_ENABLED_INDERTERMINATE_GRADIENT_COLORS =
      new Color[] {
        PROGRESS_BAR_ENABLED_INDETERMINATE_COLOR1, PROGRESS_BAR_ENABLED_INDETERMINATE_COLOR2
      };
  public static final Color PROGRESS_BAR_DISABLED_INDETERMINATE_COLOR1 =
      new ColorUIResource(210, 212, 214);
  public static final Color PROGRESS_BAR_DISABLED_INDETERMINATE_COLOR2 =
      new ColorUIResource(180, 180, 180);
  public static final Color[] PROGRESS_BAR_DISABLED_INDERTERMINATE_GRADIENT_COLORS =
      new Color[] {
        PROGRESS_BAR_DISABLED_INDETERMINATE_COLOR1, PROGRESS_BAR_DISABLED_INDETERMINATE_COLOR2
      };
  public static final Color PROGRESS_BAR_ENABLED_BORDER_COLOR = new ColorUIResource(124, 175, 204);
  public static final Color PROGRESS_BAR_DISABLED_BORDER_COLOR = new ColorUIResource(180, 180, 180);
  // general colors
  public static final Color LIGHT_BACKGROUND_COLOR = new ColorUIResource(246, 246, 246);
  public static final Color GENERAL_BORDER_COLOR = new ColorUIResource(201, 201, 201);
  public static final Color GENERAL_FOCUSED_BORDER_COLOR = new ColorUIResource(100, 100, 100);
  public static final Color GENERAL_DISABLED_BACKGROUND_COLOR = new ColorUIResource(246, 246, 246);
  public static final Color DARK_BOX_BACKGROUND_COLOR = new ColorUIResource(238, 241, 242);
  // scrollbar
  public static final Color SCROLL_BUTTON_ARROW_DISABLED_COLOR = new ColorUIResource(199, 199, 199);
  public static final Color SCROLL_BUTTON_ARROW_ENABLED_COLOR = new ColorUIResource(36, 66, 92);
  public static final Color SCROLL_TRACK = new ColorUIResource(0xEFF3F6);
  public static final Color SCROLL_THUMB = new ColorUIResource(0x748C9F);
  public static final Color SCROLL_THUMB_HOVER = new ColorUIResource(0x477999);
  public static final Color BLUE_ACCENT = new ColorUIResource(0x147DB6);
  public static final Color TABLE_HEADER_BACKGROUND = new ColorUIResource(0xEAF1F6);
  public static final Color TABLE_HEADER_HOVER = new ColorUIResource(0xDCEAF4);
  public static final Color TABLE_HEADER_PRESSED = new ColorUIResource(0xC7DFEE);
  public static final Color TABLE_HEADER_BORDER_COLOR = new ColorUIResource(0xC9D8E3);
  public static final Color TABLE_ALTERNATE_ROW_COLOR = new ColorUIResource(243, 245, 247);
  public static final Color TABLE_SELECTED_BACKGROUND_ROW_COLOR =
      new ColorUIResource(213, 221, 225);
  public static final Color TABLE_SELECTED_FOREGROUND_ROW_COLOR = new ColorUIResource(Color.BLACK);

  public static final Color LIGHT_BORDER_COLOR = SkinColors.GENERAL_BORDER_COLOR;
  public static final Color APPLICATION_HEADER_SEPARATOR_COLOR_DEFAULT = new Color(0x295164);
  public static final Color APPLICATION_HEADER_SEPARATOR_COLOR_DARK = SkinColors.LIGHT_BORDER_COLOR;

  public static final Color APPLICATION_HEADER_COLOR1 = new ColorUIResource(64, 113, 155);
  public static final Color APPLICATION_HEADER_COLOR2 = new ColorUIResource(49, 88, 120);
  public static final Color[] APPLICATION_HEADER_GRADIENT_COLORS =
      new Color[] {APPLICATION_HEADER_COLOR1, APPLICATION_HEADER_COLOR2};
  public static final Color TEXT_FONT_FOREGROUND_COLOR = new ColorUIResource(55, 69, 82);
  public static final Color LIGHT_MUTED_FOREGROUND_COLOR = new ColorUIResource(0x6E7F8F);
  public static final Color LIGHT_BUTTON_BORDER_COLOR = new ColorUIResource(0x9CB0BF);
  public static final Color POPUP_MENU_BACKGROUND = new ColorUIResource(Color.WHITE);
  public static final Color POPUP_MENU_BORDER_COLOR = TABLE_HEADER_BORDER_COLOR;
  public static final Color MENU_ITEM_HOVER_BACKGROUND = TABLE_HEADER_HOVER;

  /** Text of a hovered or armed menu item, dark on the light hover pill (about 8:1). */
  public static final Color MENU_ITEM_SELECTED_FOREGROUND = TEXT_FONT_FOREGROUND_COLOR;

  /** Text of a disabled menu item: muted but still readable on white and on the hover pill. */
  public static final Color MENU_ITEM_DISABLED_FOREGROUND = LIGHT_MUTED_FOREGROUND_COLOR;

  /** Accelerator (shortcut) text of menu items, quieter than the item's label. */
  public static final Color MENU_ITEM_ACCELERATOR_FOREGROUND = LIGHT_MUTED_FOREGROUND_COLOR;

  public static final Color TRANSPARENT_COLOR = new ColorUIResource(new Color(255, 255, 255, 0));
  public static final Color APPLICATION_HEADER_DARK_MODE_GRADIENT_COLOR_TOP = new Color(0x263039);
  public static final Color APPLICATION_HEADER_DARK_MODE_GRADIENT_COLOR_BOTTOM =
      new Color(0x1A2026);
  // FlatLaf Dark slate surfaces, borders and controls
  public static final Color DARK_SURFACE_COLOR = new ColorUIResource(0x20272E);
  public static final Color DARK_ELEVATED_SURFACE_COLOR = new ColorUIResource(0x252E37);
  public static final Color DARK_ALTERNATE_ROW_COLOR = new ColorUIResource(0x242C34);
  public static final Color DARK_HEADER_SURFACE_COLOR = new ColorUIResource(0x293643);
  public static final Color DARK_SELECTION_BACKGROUND = new ColorUIResource(0x2F4A5C);
  public static final Color DARK_FOREGROUND_COLOR = new ColorUIResource(0xE3EFF7);
  public static final Color DARK_MUTED_FOREGROUND_COLOR = new ColorUIResource(0x8FA3B5);
  public static final Color DARK_BORDER_COLOR = new ColorUIResource(0x425362);
  public static final Color DARK_ACCENT_COLOR = new ColorUIResource(0x77DFFF);
  public static final Color DARK_BUTTON_BACKGROUND = new ColorUIResource(0x27323D);
  public static final Color DARK_BUTTON_HOVER_BACKGROUND = new ColorUIResource(0x303E4B);
  public static final Color DARK_BUTTON_PRESSED_BACKGROUND = new ColorUIResource(0x384A5A);
  public static final Color DARK_DEFAULT_BUTTON_BACKGROUND = new ColorUIResource(0x245674);
  public static final Color DARK_DEFAULT_BUTTON_HOVER_BACKGROUND = new ColorUIResource(0x2C6688);
  public static final Color DARK_DEFAULT_BUTTON_PRESSED_BACKGROUND = new ColorUIResource(0x1E4963);

  private SkinColors() {}
}
