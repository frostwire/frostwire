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

package com.frostwire.gui.theme;

import java.awt.*;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.synth.SynthOptionPaneUI;

/**
 * Synth delegate for option panes (JOptionPane dialogs) ({@code OptionPaneUI} key). It adds no
 * painting of its own: the look comes from the Nimbus defaults modified in {@link ThemeMediator},
 * and the class exists so those defaults are bound to a FrostWire delegate whose {@code createUI}
 * enforces creation on the EDT.
 *
 * @author gubatron
 * @author aldenml
 */
public class SkinOptionPaneUI extends SynthOptionPaneUI {
  /**
   * Creates the UI delegate for a option panes (JOptionPane dialogs). Not called directly: {@code
   * UIManager} (through {@code UIDefaults.getUI}) looks this method up reflectively when a
   * component's {@code updateUI()} runs, using the class name that {@link ThemeMediator} registers
   * under the {@code OptionPaneUI} key. Fails with a UI-threading violation exception unless called
   * on the EDT, see {@code ThemeMediator.testComponentCreationThreadingViolation()}.
   *
   * @param comp the component the delegate is created for
   * @return a new delegate, one per component
   */
  public static ComponentUI createUI(JComponent comp) {
    ThemeMediator.testComponentCreationThreadingViolation();
    return new SkinOptionPaneUI();
  }

  @Override
  protected void addMessageComponents(
      Container container,
      GridBagConstraints cons,
      final Object msg,
      int maxll,
      boolean internallyCreated) {
    super.addMessageComponents(container, cons, msg, maxll, internallyCreated);
    if (msg instanceof JLabel) {
      ThemeMediator.fixComponentFont((JLabel) msg, getMessage());
    } else if (msg instanceof JTextField) {
      ThemeMediator.fixKeyStrokes((JTextField) msg);
      ((JTextField) msg)
          .getDocument()
          .addDocumentListener(
              new DocumentListener() {
                public void changedUpdate(DocumentEvent e) {
                  update();
                }

                public void removeUpdate(DocumentEvent e) {
                  update();
                }

                public void insertUpdate(DocumentEvent e) {
                  update();
                }

                private void update() {
                  optionPane.setInputValue(((JTextField) msg).getText());
                }
              });
    }
  }
}
