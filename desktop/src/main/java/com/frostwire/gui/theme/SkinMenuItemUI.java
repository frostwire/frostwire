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

import com.apple.laf.AquaMenuItemUI;
import com.frostwire.util.OSUtils;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.Painter;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.border.AbstractBorder;
import javax.swing.plaf.BorderUIResource;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.synth.SynthMenuItemUI;

/**
 * Menu item delegate ({@code MenuItemUI} key). It adds no painting: the hover highlight comes from
 * {@link SkinMenuItemBackgroundPainter}. On macOS only {@link SkinMenuItem} instances use it, other
 * menu items keep the Aqua look.
 */
public final class SkinMenuItemUI extends SynthMenuItemUI {
  /**
   * Property prefixes of the Aqua menu delegates: {@code AquaMenuItemUI} reads one per item kind
   * and {@code AquaMenuUI} reads {@code Menu}.
   */
  private static final String[] AQUA_PREFIXES = {
    "MenuItem", "CheckBoxMenuItem", "RadioButtonMenuItem", "Menu"
  };

  /**
   * Supplies the defaults that Aqua's menu delegates normally get from their own look and feel, so
   * plain menu items in popups (macOS, default theme) match the themed ones: white background, the
   * theme's hover pill with dark text when armed, muted disabled text and a visible check mark.
   * Only the Nimbus defaults get them; the native screen menu bar does not paint with them.
   */
  static void installAquaDefaults(UIDefaults defaults) {
    for (String prefix : AQUA_PREFIXES) {
      // AquaMenuItemUI paints green (black when armed) for an item whose borderPainted is false.
      defaults.put(prefix + ".borderPainted", Boolean.TRUE);
      defaults.put(prefix + ".background", SkinColors.POPUP_MENU_BACKGROUND);
      defaults.put(prefix + ".foreground", SkinColors.TEXT_FONT_FOREGROUND_COLOR);
      defaults.put(prefix + ".selectionForeground", SkinColors.MENU_ITEM_SELECTED_FOREGROUND);
      defaults.put(prefix + ".disabledForeground", SkinColors.MENU_ITEM_DISABLED_FOREGROUND);
    }
    defaults.put("PopupMenu.background", SkinColors.POPUP_MENU_BACKGROUND);
    defaults.put(
        "PopupMenu.border",
        new BorderUIResource.CompoundBorderUIResource(
            BorderFactory.createLineBorder(SkinColors.POPUP_MENU_BORDER_COLOR),
            BorderFactory.createEmptyBorder(4, 0, 4, 0)));
    // Aqua paints the armed item with this border (component null): the same pill as Nimbus items.
    SkinMenuItemBackgroundPainter pill =
        new SkinMenuItemBackgroundPainter(SkinMenuItemBackgroundPainter.State.MouseOver);
    defaults.put(
        "MenuItem.selectedBackgroundPainter",
        new AbstractBorder() {
          @Override
          public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
            if (g instanceof Graphics2D g2) {
              g2.translate(x, y);
              pill.paint(g2, null, width, height);
              g2.translate(-x, -y);
            }
          }
        });
    // Without a Synth context Nimbus' check icon asks for the [Enabled] painter, which draws no
    // check, so Aqua items never showed theirs. This one draws the selected painter only for a
    // selected item; Nimbus items, which resolve [Enabled] only when unchecked, are unchanged.
    for (String prefix : new String[] {"CheckBoxMenuItem", "RadioButtonMenuItem"}) {
      defaults.put(prefix + "[Enabled].checkIconPainter", new SelectedCheckPainter(prefix));
    }
  }

  /**
   * Check mark painter for the context-free {@code [Enabled]} lookup: delegates to the Nimbus
   * {@code [Enabled+Selected]} (or {@code [Disabled+Selected]}) painter when the item is selected
   * and paints nothing otherwise. The keys are built once; painting only looks them up.
   */
  private static final class SelectedCheckPainter implements Painter<JComponent> {
    private final String enabledKey;
    private final String disabledKey;

    SelectedCheckPainter(String prefix) {
      enabledKey = prefix + "[Enabled+Selected].checkIconPainter";
      disabledKey = prefix + "[Disabled+Selected].checkIconPainter";
    }

    @Override
    @SuppressWarnings("unchecked")
    public void paint(Graphics2D g, JComponent c, int width, int height) {
      if (c instanceof AbstractButton button
          && button.isSelected()
          && UIManager.get(button.isEnabled() ? enabledKey : disabledKey)
              instanceof Painter<?> painter
          && painter != this) {
        ((Painter<JComponent>) painter).paint(g, c, width, height);
      }
    }
  }

  /**
   * Creates the UI delegate for a menu item. Not called directly: {@code UIManager} (through {@code
   * UIDefaults.getUI}) looks this method up reflectively when a component's {@code updateUI()}
   * runs, using the class name that {@link ThemeMediator} registers under the {@code MenuItemUI}
   * key. Fails with a UI-threading violation exception unless called on the EDT, see {@code
   * ThemeMediator.testComponentCreationThreadingViolation()}. On macOS it returns the Aqua delegate
   * ({@code AquaMenuItemUI}) for any component that is not a {@link SkinMenuItem}; otherwise a new
   * instance of this class.
   *
   * @param comp the component the delegate is created for
   * @return a new delegate, one per component
   */
  public static ComponentUI createUI(JComponent comp) {
    ThemeMediator.testComponentCreationThreadingViolation();
    if (OSUtils.isMacOSX() && !(comp instanceof SkinMenuItem)) {
      return AquaMenuItemUI.createUI(comp);
    } else {
      return new SkinMenuItemUI();
    }
  }
}
