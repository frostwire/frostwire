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

package com.limegroup.gnutella.gui.search;

import com.frostwire.util.SafeText;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.PlainText;
import com.limegroup.gnutella.gui.SizeStableLabel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import javax.swing.*;
import net.miginfocom.swing.MigLayout;

/**
 * @author gubatron
 * @author aldenml
 */
final class SearchTabbedPane extends JTabbedPane {
  SearchTabbedPane() {}

  /**
   * A theme switch updates the tabs' UI: the close buttons of open tabs paint the shared cancel
   * icons, so rebuilding those once for the new theme restyles them all (no per-tab work).
   */
  @Override
  public void updateUI() {
    super.updateUI();
    CancelSearchIconProxy.refreshIfThemeChanged();
  }

  @Override
  public void addTab(String title, Icon icon, Component component) {
    super.addTab(title, icon, component);
    int tabIndex = getTabCount() - 1;
    setTabComponentAt(tabIndex, new SearchTabHeader(component, title));
  }

  @Override
  public void setTitleAt(int index, String title) {
    Component c = getTabComponentAt(index);
    if (c instanceof SearchTabHeader) {
      ((SearchTabHeader) c).setTitle(title);
    }
  }

  void setProgressActiveAt(int index, boolean active) {
    Component c = getTabComponentAt(index);
    if (c instanceof SearchTabHeader) {
      ((SearchTabHeader) c).setProgressActive(active);
    }
  }

  void switchToTabByOffset(int offset) {
    int newIndex = tabIndexByOffset(getSelectedIndex(), offset, getTabCount());
    if (newIndex >= 0) {
      setSelectedIndex(newIndex);
    }
  }

  /**
   * The index {@code offset} tabs away from {@code selectedIndex}, wrapping around the {@code
   * tabCount} tabs, or -1 when there are no tabs. Ctrl+Tab with no search open used to take a
   * remainder by zero (Icebase #920f70bc4d73, ArithmeticException, build 338).
   */
  static int tabIndexByOffset(int selectedIndex, int offset, int tabCount) {
    if (tabCount <= 0) {
      return -1;
    }
    return Math.floorMod(Math.max(selectedIndex, 0) + offset, tabCount);
  }

  private final class SearchTabHeader extends JPanel {
    private final Component component;
    private final JLabel labelText;

    SearchTabHeader(Component component, String text) {
      this.component = component;
      setOpaque(false);
      setLayout(new MigLayout("insets 2 2 2 4, gap 4 0"));
      Icon plainIcon = CancelSearchIconProxy.createPlain();
      Icon selectedIcon = CancelSearchIconProxy.createSelected();
      JButton buttonClose = new JButton(plainIcon);
      buttonClose.setRolloverEnabled(true);
      buttonClose.setRolloverIcon(selectedIcon);
      buttonClose.setPressedIcon(selectedIcon);
      buttonClose.setOpaque(false);
      buttonClose.setContentAreaFilled(false);
      buttonClose.setBorderPainted(false);
      // Keyboard users reach it with Tab and press Space; a mouse click must not take the focus
      // from the search box or the results. With no border to paint a focus ring, focus shows as
      // the highlighted icon.
      buttonClose.setFocusPainted(false);
      buttonClose.setRequestFocusEnabled(false);
      buttonClose.addFocusListener(
          new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
              buttonClose.setIcon(selectedIcon);
            }

            @Override
            public void focusLost(FocusEvent e) {
              buttonClose.setIcon(plainIcon);
            }
          });
      buttonClose.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      String closeLabel = I18n.tr("Close Tab");
      buttonClose.setToolTipText(closeLabel);
      buttonClose.getAccessibleContext().setAccessibleName(closeLabel);
      buttonClose.addActionListener(new CloseActionHandler());
      add(buttonClose, "h 17!, w 20!");
      // its "(N results)" count changes with every search result; see SizeStableLabel
      labelText = new SizeStableLabel();
      PlainText.only(labelText);
      labelText.setText(SafeText.sanitize(text.trim()));
      labelText.setOpaque(false);
      labelText.setIconTextGap(6);
      labelText.setHorizontalTextPosition(SwingConstants.LEADING);
      labelText.setAlignmentX(SwingConstants.RIGHT);
      labelText.setIcon(GUIMediator.getThemeImage("indeterminate_small_progress"));
      add(labelText);
    }

    void setTitle(String title) {
      labelText.setText(SafeText.sanitize(title));
    }

    void setProgressActive(boolean active) {
      if (active) {
        labelText.setIcon(GUIMediator.getThemeImage("indeterminate_small_progress"));
      } else {
        labelText.setIcon(null);
      }
    }

    class CloseActionHandler implements ActionListener {
      CloseActionHandler() {}

      public void actionPerformed(ActionEvent evt) {
        int index = SearchMediator.getSearchResultDisplayer().getIndexForTabComponent(component);
        if (index != -1) {
          SearchMediator.getSearchResultDisplayer().killSearchAtIndex(index);
        }
      }
    }
  }
}
