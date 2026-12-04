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

package com.frostwire.gui.bittorrent;

import com.frostwire.gui.AlphaIcon;
import com.limegroup.gnutella.gui.GUIMediator;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.*;
import net.miginfocom.swing.MigLayout;

/**
 * A clickable tile of the license picker: the license's icon, a bold title and a short description,
 * dimmed while the license is not selected. Clicking toggles it, when the tile is toggleable, and
 * notifies the toggle listener. Created and used on the EDT.
 */
public class LicenseToggleButton extends JPanel {
  private final ImageIcon selectedIcon;
  private final AlphaIcon unselectedIcon;
  private final String title;
  private final JLabel iconLabel;
  private final JLabel titleLabel;
  private final JLabel descriptionLabel;
  private boolean selected;
  private boolean toggleable;
  private final LicenseIcon licenseIcon;
  private LicenseToggleButtonOnToggleListener listener;

  LicenseToggleButton(
      LicenseIcon iconName, String text, String description, boolean selected, boolean toggleable) {
    this.toggleable = toggleable;
    setMeUp();
    licenseIcon = iconName;
    selectedIcon = getIcon(iconName);
    unselectedIcon = new AlphaIcon(selectedIcon, 0.2f);
    iconLabel = new JLabel((selected) ? selectedIcon : unselectedIcon);
    title = text;
    titleLabel = new JLabel("<html><b>" + text + "</b></html>");
    descriptionLabel = new JLabel("<html><small>" + description + "</small></html>");
    setLayout(new MigLayout("fill, wrap 1"));
    add(iconLabel, "top, aligny top, alignx center, wrap");
    add(titleLabel, "top, aligny top, alignx center, wrap");
    add(descriptionLabel, "top, aligny top, pushy, alignx center");
    initEventListeners();
  }

  private static ImageIcon getIcon(LicenseIcon iconName) {
    return GUIMediator.getThemeImage(iconName.toString() + ".png");
  }

  /** Returns the title text, without the HTML markup the tile wraps it in for display. */
  public String getTitle() {
    return title;
  }

  void setToggleable(boolean t) {
    toggleable = t;
  }

  LicenseIcon getLicenseIcon() {
    return licenseIcon;
  }

  /** Returns true when the license (or license term) of this tile is selected. */
  public boolean isSelected() {
    return selected;
  }

  /**
   * Sets the selection state and updates the icon, title and description to the lit or dimmed look,
   * without notifying the toggle listener.
   *
   * @param selected true to show the tile as selected
   */
  public void setSelected(boolean selected) {
    this.selected = selected;
    updateComponents();
  }

  void setOnToggleListener(LicenseToggleButtonOnToggleListener listener) {
    this.listener = listener;
  }

  private void onMouseEntered() {
    if (toggleable) {
      setOpaque(true);
      setBackground(Color.WHITE);
      BasicStroke stroke = new BasicStroke(1.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
      setBorder(BorderFactory.createStrokeBorder(stroke, Color.GRAY));
      updateComponents();
    }
  }

  private void onMouseExited() {
    if (toggleable) {
      setMeUp();
      updateComponents();
    }
  }

  private void onToggle() {
    if (toggleable) {
      selected = !selected;
      updateComponents();
      if (listener != null) {
        listener.onButtonToggled(this);
      }
    }
  }

  private void initEventListeners() {
    addMouseListener(
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            onToggle();
          }

          @Override
          public void mouseEntered(MouseEvent e) {
            onMouseEntered();
          }

          @Override
          public void mouseExited(MouseEvent e) {
            onMouseExited();
          }
        });
  }

  private void updateComponents() {
    if (iconLabel != null && selectedIcon != null && unselectedIcon != null) {
      iconLabel.setIcon((selected) ? selectedIcon : unselectedIcon);
    }
    if (titleLabel != null) {
      titleLabel.setEnabled(selected);
    }
    if (descriptionLabel != null) {
      descriptionLabel.setEnabled(selected);
    }
  }

  private void setMeUp() {
    setBackground(null);
    setOpaque(false);
    setBorder(null);
  }

  /**
   * The license symbols a tile can show. Each constant's name is the base name of the theme image
   * ({@code NAME.png}) that is loaded for it.
   */
  public enum LicenseIcon {
    /** Creative Commons logo, the umbrella of the Creative Commons licenses. */
    CC,
    /** Creative Commons Attribution term: credit the creator. */
    BY,
    /** Creative Commons Share-Alike term: derivatives must use the same license. */
    SA,
    /** Creative Commons NoDerivatives term: no remixing. */
    ND,
    /** Creative Commons NonCommercial term: no commercial use. */
    NC,
    /** Apache License 2.0. */
    APACHE,
    /** BSD license. */
    BSD,
    /** GNU General Public License, version 3. */
    GPL3,
    /** GNU Lesser General Public License, version 3. */
    LGPL3,
    /** Mozilla Public License. */
    MOZILLA,
    /** Generic open source license symbol, for licenses that have no icon of their own. */
    OPENSOURCE,
    /** Creative Commons CC0, a public domain dedication. */
    CC0,
    /** Public domain mark, for works that are not under copyright. */
    PUBLICDOMAIN
  }
}
