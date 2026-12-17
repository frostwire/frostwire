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

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.EventListener;
import java.util.List;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.metal.MetalLookAndFeel;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The row of buttons under the tables: labels, tooltips, listeners, enabling and glue. */
class ButtonRowTest {

  private static LookAndFeel previous;

  @BeforeAll
  static void metal() throws Exception {
    System.setProperty("java.awt.headless", "true");
    previous = UIManager.getLookAndFeel();
    UIManager.setLookAndFeel(new MetalLookAndFeel());
  }

  @AfterAll
  static void restore() throws Exception {
    UIManager.setLookAndFeel(previous);
  }

  private static void onEdt(Runnable r) throws Exception {
    SwingUtilities.invokeAndWait(r);
  }

  private static int count(ButtonRow row, Class<?> type) {
    int n = 0;
    for (Component c : row.getComponents()) {
      if (type.isInstance(c)) n++;
    }
    return n;
  }

  @Test
  void transferArtworkIsCachedAcrossSizesAndStatesAndStillRunsTheAction() throws Exception {
    DesktopGlyph.preload();
    for (boolean small : new boolean[] {true, false}) {
      for (boolean dark : new boolean[] {true, false}) {
        for (String key :
            List.of(
                "DOWNLOAD_PAUSE",
                "DOWNLOAD_FILE_MORE_SOURCES",
                "MAGNET",
                "LIBRARY_EXPLORE",
                "DOWNLOAD_SHOW_IN_LIBRARY",
                "DOWNLOAD_KILL",
                "DOWNLOAD_CLEAR_INACTIVE")) {
          DesktopGlyph glyph = DesktopGlyph.transferAction(key);
          var icon = glyph.toolbar(small, dark, false);
          assertEquals(small ? 16 : 24, icon.getIconWidth());
          assertSame(icon, glyph.toolbar(small, dark, false));
          assertEquals(icon.getIconWidth(), glyph.toolbar(small, dark, true).getIconWidth());
        }
      }
    }
    SwingUtilities.invokeAndWait(
        () -> {
          List<String> calls = new ArrayList<>();
          Action action =
              new AbstractAction("Retry") {
                public void actionPerformed(ActionEvent event) {
                  calls.add("retry");
                }
              };
          action.putValue(com.limegroup.gnutella.gui.actions.LimeAction.ICON_NAME, "MAGNET");
          JButton button = ButtonRow.transferToolbar(new Action[] {action}).getButtonAtIndex(0);
          var icon = button.getIcon();
          action.setEnabled(false);
          assertFalse(button.isEnabled());
          action.setEnabled(true);
          assertSame(icon, button.getIcon());
          button.doClick(0);
          assertEquals(List.of("retry"), calls);
        });
  }

  @Test
  void libraryToolbarUsesCachedIconsAndPreservesActions() throws Exception {
    DesktopGlyph.preload();
    assertNull(DesktopGlyph.libraryAction("MAGNET"));
    assertNull(DesktopGlyph.transferAction("LIBRARY_SEND"));
    SwingUtilities.invokeAndWait(
        () -> {
          List<String> calls = new ArrayList<>();
          List<String> keys =
              List.of("LIBRARY_LAUNCH", "LIBRARY_EXPLORE", "LIBRARY_SEND", "LIBRARY_DELETE");
          for (String key : keys) {
            Action action =
                new AbstractAction(key) {
                  public void actionPerformed(ActionEvent event) {
                    calls.add(key);
                  }
                };
            action.putValue(com.limegroup.gnutella.gui.actions.LimeAction.ICON_NAME, key);
            JButton button = ButtonRow.libraryToolbar(new Action[] {action}).getButtonAtIndex(0);
            DesktopGlyph glyph = DesktopGlyph.libraryAction(key);
            boolean small = com.limegroup.gnutella.settings.UISettings.SMALL_ICONS.getValue();
            boolean dark = com.frostwire.gui.theme.ThemeMediator.isDarkLafThemeOn();
            assertSame(glyph.toolbar(small, dark, false), button.getIcon());
            action.setEnabled(false);
            assertSame(glyph.toolbar(small, dark, true), button.getDisabledIcon());
            button.doClick(0);
            action.setEnabled(true);
            button.doClick(0);
          }
          assertEquals(keys, calls);
        });
  }

  @Test
  void searchToolbarUsesCachedIconsAndKeepsListeners() throws Exception {
    DesktopGlyph.preload();
    List<String> keys = List.of("SEARCH_DOWNLOAD", "TORRENT_DETAILS", "SEARCH_STOP");
    for (String key : keys) {
      DesktopGlyph glyph = DesktopGlyph.searchAction(key);
      assertNull(DesktopGlyph.transferAction(key));
      for (boolean dark : new boolean[] {true, false}) {
        assertEquals(16, glyph.toolbar(true, dark, false).getIconWidth());
        assertEquals(24, glyph.toolbar(false, dark, false).getIconWidth());
        assertSame(glyph.toolbar(false, dark, true), glyph.toolbar(false, !dark, true));
      }
    }
    assertNull(DesktopGlyph.searchAction("MAGNET"));
    onEdt(
        () -> {
          List<String> clicked = new ArrayList<>();
          ButtonRow row =
              ButtonRow.searchToolbar(
                  new String[] {"Download", "Details", "Stop"},
                  new String[] {null, null, "Stop current search"},
                  new EventListener[] {
                    (ActionListener) e -> clicked.add(keys.get(0)),
                    (ActionListener) e -> clicked.add(keys.get(1)),
                    (ActionListener) e -> clicked.add(keys.get(2))
                  },
                  keys.toArray(new String[0]));
          boolean small = com.limegroup.gnutella.settings.UISettings.SMALL_ICONS.getValue();
          boolean dark = com.frostwire.gui.theme.ThemeMediator.isDarkLafThemeOn();
          for (int i = 0; i < keys.size(); i++) {
            JButton button = row.getButtonAtIndex(i);
            DesktopGlyph glyph = DesktopGlyph.searchAction(keys.get(i));
            assertSame(glyph.toolbar(small, dark, false), button.getIcon());
            assertSame(glyph.toolbar(small, dark, true), button.getDisabledIcon());
            row.setButtonEnabled(i, false);
            button.doClick(0);
            row.setButtonEnabled(i, true);
            button.doClick(0);
          }
          assertEquals("Stop current search", row.getButtonAtIndex(2).getToolTipText());
          assertEquals(keys, clicked);
        });
  }

  @Test
  void buttonsGetTheirLabelsTooltipsAndListeners() throws Exception {
    onEdt(
        () -> {
          List<String> clicked = new ArrayList<>();
          ButtonRow row =
              new ButtonRow(
                  new String[] {"Play", ""},
                  new String[] {"Plays it", null},
                  new EventListener[] {
                    (ActionListener) e -> clicked.add("play"),
                    (ActionListener) e -> clicked.add("other")
                  },
                  BoxLayout.X_AXIS,
                  ButtonRow.NO_GLUE);
          assertEquals("Play", row.getButtonAtIndex(0).getText());
          assertEquals("Plays it", row.getButtonAtIndex(0).getToolTipText());
          assertEquals("", row.getButtonAtIndex(1).getText());
          assertNull(row.getButtonAtIndex(1).getToolTipText());
          row.getButtonAtIndex(1).doClick();
          row.getButtonAtIndex(0).doClick();
          assertEquals(List.of("other", "play"), clicked);
        });
  }

  @Test
  void aMismatchBetweenLabelsTooltipsAndListenersIsRejected() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new ButtonRow(
                new String[] {"a", "b"},
                new String[] {"a"},
                new EventListener[] {(ActionListener) e -> {}, (ActionListener) e -> {}},
                BoxLayout.X_AXIS,
                ButtonRow.NO_GLUE));
  }

  @Test
  void buttonsCanBeEnabledOneByOneOrAllAtOnce() throws Exception {
    onEdt(
        () -> {
          ButtonRow row =
              new ButtonRow(
                  new String[] {"a", "b", "c"},
                  new String[] {null, null, null},
                  new EventListener[] {
                    (ActionListener) e -> {}, (ActionListener) e -> {}, (ActionListener) e -> {}
                  },
                  BoxLayout.X_AXIS,
                  ButtonRow.LEFT_GLUE);
          row.setButtonEnabled(1, false);
          assertTrue(row.getButtonAtIndex(0).isEnabled());
          assertFalse(row.getButtonAtIndex(1).isEnabled());
          row.setButtonsEnabled(false);
          for (int i = 0; i < 3; i++) {
            assertFalse(row.getButtonAtIndex(i).isEnabled());
          }
          row.setButtonsEnabled(true);
          assertTrue(row.getButtonAtIndex(2).isEnabled());
          assertThrows(ArrayIndexOutOfBoundsException.class, () -> row.getButtonAtIndex(3));
          assertThrows(ArrayIndexOutOfBoundsException.class, () -> row.setButtonEnabled(3, true));
        });
  }

  @Test
  void glueSitsOnTheRequestedSide() throws Exception {
    onEdt(
        () -> {
          ActionListener noop = e -> {};
          ButtonRow left = row(ButtonRow.LEFT_GLUE, noop);
          ButtonRow right = row(ButtonRow.RIGHT_GLUE, noop);
          ButtonRow none = row(ButtonRow.NO_GLUE, noop);
          assertTrue(left.getComponent(0) instanceof Box.Filler);
          assertTrue(left.getComponent(left.getComponentCount() - 1) instanceof JButton);
          assertTrue(right.getComponent(0) instanceof JButton);
          assertTrue(right.getComponent(right.getComponentCount() - 1) instanceof Box.Filler);
          assertTrue(none.getComponent(0) instanceof Box.Filler);
          assertTrue(none.getComponent(none.getComponentCount() - 1) instanceof Box.Filler);
          assertEquals(2, count(left, JButton.class));
        });
  }

  private static ButtonRow row(int glue, ActionListener listener) {
    return new ButtonRow(
        new String[] {"a", "b"},
        new String[] {null, null},
        new EventListener[] {listener, listener},
        BoxLayout.X_AXIS,
        glue);
  }

  @Test
  void actionsBecomeButtonsThatRunThem() throws Exception {
    onEdt(
        () -> {
          int[] ran = {0};
          Action act =
              new AbstractAction("Do it") {
                @Override
                public void actionPerformed(ActionEvent e) {
                  ran[0]++;
                }
              };
          Action disabled =
              new AbstractAction("Can't") {
                @Override
                public void actionPerformed(ActionEvent e) {}
              };
          disabled.setEnabled(false);
          ButtonRow row =
              new ButtonRow(new Action[] {act, disabled}, BoxLayout.Y_AXIS, ButtonRow.NO_GLUE);
          assertEquals("Do it", row.getButtonAtIndex(0).getText());
          row.getButtonAtIndex(0).doClick();
          assertEquals(1, ran[0]);
          assertFalse(row.getButtonAtIndex(1).isEnabled());
          assertSame(act, row.getButtonAtIndex(0).getAction());
        });
  }

  @Test
  void aRowWithoutButtonsIsEmptyInsteadOfThrowing() throws Exception {
    onEdt(
        () -> {
          ButtonRow fromKeys =
              new ButtonRow(new String[0], new String[0], new EventListener[0], null);
          assertEquals(0, count(fromKeys, JButton.class));
          ButtonRow fromKeysVertical =
              new ButtonRow(
                  new String[0],
                  new String[0],
                  new EventListener[0],
                  BoxLayout.Y_AXIS,
                  ButtonRow.NO_GLUE);
          assertEquals(0, count(fromKeysVertical, JButton.class));
          ButtonRow fromActions = new ButtonRow(new Action[0], BoxLayout.X_AXIS, ButtonRow.NO_GLUE);
          assertEquals(0, count(fromActions, JButton.class));
        });
  }
}
