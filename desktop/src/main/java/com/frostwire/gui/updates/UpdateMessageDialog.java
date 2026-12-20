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

package com.frostwire.gui.updates;

import com.limegroup.gnutella.gui.DropTargets;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.HeartIcon;
import com.limegroup.gnutella.gui.I18n;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.util.function.IntConsumer;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.text.DefaultCaret;

/**
 * The "new update available" window: the update message (HTML, with the list of what is new) in a
 * resizable window whose text wraps to its width and scrolls when it is taller than the window. It
 * replaces a JOptionPane, which has a fixed size and one line per {@code <br>}. A heart in the
 * corner opposite the buttons opens the donation page, like the one on the status bar.
 */
final class UpdateMessageDialog {
  /** The result when the window is closed without choosing a button, like JOptionPane's. */
  static final int CLOSED = JOptionPane.CLOSED_OPTION;

  /** The width the text wraps to; a scroll bar, when needed, goes beside it. */
  static final int WIDTH = 540;

  /** The page the heart opens. */
  static final String GIVE_URL = "https://www.frostwire.com/give/?from=desktop-update";

  /**
   * What the window needs around the text: title bar, margins and the row of buttons. The text may
   * take the rest of the screen's height.
   */
  static final int WINDOW_CHROME = 200;

  private static final int MIN_HEIGHT = 150;

  /** The text never has less height than this before it scrolls, however small the screen. */
  private static final int MAX_HEIGHT = 440;

  /** Nor more than this, however tall the screen: past it the window would be a column. */
  private static final int TALLEST = 720;

  private UpdateMessageDialog() {}

  /**
   * Shows the window and waits for the choice. Call on the EDT.
   *
   * @param options the button labels, left to right; the last one is the default button and the
   *     first one is what Escape chooses
   * @return the index of the chosen option, or {@link #CLOSED}
   */
  static int show(String title, String html, String[] options) {
    int[] choice = {CLOSED};
    JDialog dialog = new JDialog((java.awt.Frame) null, title, true);
    dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
    dialog.setResizable(true);
    JPanel content =
        content(
            html,
            options,
            index -> {
              choice[0] = index;
              dialog.dispose();
            });
    dialog.setContentPane(content);
    // A window that takes no drops: the JDK's drag and drop setup is slow on first use.
    DropTargets.removeAll(dialog);
    JButton[] buttons = buttonsOf(content);
    if (buttons.length > 0) {
      dialog.getRootPane().setDefaultButton(buttons[buttons.length - 1]);
    }
    dialog
        .getRootPane()
        .registerKeyboardAction(
            e -> dialog.dispose(),
            KeyStroke.getKeyStroke("ESCAPE"),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
    dialog.pack();
    // Never narrower than the row of buttons, which does not wrap.
    dialog.setMinimumSize(new Dimension(buttonRowWidth(content) + 40, 220));
    dialog.setLocationRelativeTo(null);
    dialog.setAlwaysOnTop(true);
    dialog.setVisible(true);
    return choice[0];
  }

  /**
   * The message above a row of buttons; {@code onChoice} gets the index of the clicked button. The
   * heart opens {@link #GIVE_URL}, and the text grows up to the screen's height before it scrolls.
   */
  static JPanel content(String html, String[] options, IntConsumer onChoice) {
    return content(
        html,
        options,
        onChoice,
        () -> GUIMediator.openURL(GIVE_URL),
        maxTextHeight(usableScreenHeight()));
  }

  /**
   * The message above a row of buttons, with the heart running {@code onDonate} and the text
   * scrolling past {@code maxTextHeight}.
   */
  static JPanel content(
      String html, String[] options, IntConsumer onChoice, Runnable onDonate, int maxTextHeight) {
    JEditorPane text = new JEditorPane("text/html", html);
    // Open at the top: the caret starts at the end of the text, and images that finish loading
    // later would otherwise scroll the view down to it.
    ((DefaultCaret) text.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
    text.setCaretPosition(0);
    text.setEditable(false);
    // No caret blinking in the read-only text; the buttons take the keyboard focus.
    text.setFocusable(false);
    text.setOpaque(false);
    text.setBorder(new EmptyBorder(0, 0, 0, 0));
    // Use the theme's font instead of the HTML kit's default serif.
    text.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
    Font font = UIManager.getFont("Label.font");
    if (font != null) {
      text.setFont(font);
    }
    // The text is see-through, so it takes the label color of the window behind it, not the
    // editor color meant for white editing surfaces (dark on dark in the Dark theme). A plain
    // Color, so the editor's UI does not put its own color back.
    Color foreground = UIManager.getColor("Label.foreground");
    if (foreground != null) {
      text.setForeground(new Color(foreground.getRGB(), true));
    }
    JScrollPane scroll = new JScrollPane(text);
    scroll.setBorder(new EmptyBorder(0, 0, 0, 0));
    // The Default (Synth) theme frames the viewport with a line the text pokes past. Not a
    // UIResource, so a theme switch keeps it off.
    scroll.setViewportBorder(new EmptyBorder(0, 0, 0, 0));
    scroll.setOpaque(false);
    scroll.getViewport().setOpaque(false);
    scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
    int textHeight = textHeightForWidth(text, WIDTH) + 4;
    int height = Math.max(MIN_HEIGHT, Math.min(maxTextHeight, textHeight));
    // When the text scrolls, the scroll bar takes room of its own instead of covering the text.
    int scrollBar =
        textHeight > maxTextHeight ? scroll.getVerticalScrollBar().getPreferredSize().width : 0;
    scroll.setPreferredSize(new Dimension(WIDTH + scrollBar, height));

    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    buttons.setOpaque(false);
    for (int i = 0; i < options.length; i++) {
      final int index = i;
      JButton button = new JButton(options[i]);
      button.addActionListener(
          new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
              onChoice.accept(index);
            }
          });
      buttons.add(button);
    }

    JPanel footer = new JPanel(new BorderLayout());
    footer.setOpaque(false);
    footer.add(heart(onDonate), BorderLayout.WEST);
    footer.add(buttons, BorderLayout.EAST);

    JPanel panel = new JPanel(new BorderLayout(0, 14));
    panel.setBorder(new EmptyBorder(16, 18, 14, 18));
    panel.add(scroll, BorderLayout.CENTER);
    panel.add(footer, BorderLayout.SOUTH);
    return panel;
  }

  /** The status bar's heart: outlined, filled while hovered or focused. */
  private static JButton heart(Runnable onDonate) {
    JButton heart = new JButton(HeartIcon.outline(18));
    heart.setPreferredSize(new Dimension(28, 26));
    heart.setBorder(BorderFactory.createEmptyBorder());
    heart.setContentAreaFilled(false);
    heart.setOpaque(false);
    heart.setRolloverEnabled(true);
    heart.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    heart.getAccessibleContext().setAccessibleName(I18n.tr("Donate"));
    heart.setToolTipText(I18n.tr("Support FrostWire development with a donation"));
    heart.addActionListener(e -> onDonate.run());
    return heart;
  }

  /**
   * How tall the text may grow before it scrolls on a screen {@code usableScreenHeight} pixels high
   * (without taskbar or menu bar): the screen less the window around the text, within limits.
   */
  static int maxTextHeight(int usableScreenHeight) {
    return Math.max(MAX_HEIGHT, Math.min(TALLEST, usableScreenHeight - WINDOW_CHROME));
  }

  /** The height windows can use on the main screen, or 0 without a screen. */
  private static int usableScreenHeight() {
    if (GraphicsEnvironment.isHeadless()) {
      return 0;
    }
    return GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().height;
  }

  /** The height of the text wrapped to {@code width}, whatever the window's limits. */
  static int textHeightForWidth(JEditorPane text, int width) {
    text.setSize(width, Short.MAX_VALUE);
    return text.getPreferredSize().height;
  }

  /** The width the row of buttons and the heart need. */
  static int buttonRowWidth(JPanel content) {
    return footerOf(content).getPreferredSize().width;
  }

  /** The option buttons, left to right, without the heart. */
  static JButton[] buttonsOf(JPanel content) {
    JPanel row =
        (JPanel)
            ((BorderLayout) footerOf(content).getLayout()).getLayoutComponent(BorderLayout.EAST);
    return java.util.Arrays.stream(row.getComponents())
        .filter(JButton.class::isInstance)
        .toArray(JButton[]::new);
  }

  /** The heart that opens the donation page. */
  static JButton heartOf(JPanel content) {
    return (JButton)
        ((BorderLayout) footerOf(content).getLayout()).getLayoutComponent(BorderLayout.WEST);
  }

  private static JPanel footerOf(JPanel content) {
    return (JPanel) ((BorderLayout) content.getLayout()).getLayoutComponent(BorderLayout.SOUTH);
  }
}
