package com.limegroup.gnutella.gui;

import java.awt.*;
import javax.swing.*;

/**
 * A read-only {@code JEditorPane} that renders HTML like a label: it takes the background and font
 * of a {@code JLabel}, has a 5 pixel margin, and opens clicked links through {@code
 * GUIUtils.getHyperlinkListener()}.
 */
public class HTMLLabel extends JEditorPane {
  /**
   * Creates the label.
   *
   * @param html the HTML text to render
   */
  public HTMLLabel(String html) {
    super("text/html", html);
    setMargin(new Insets(5, 5, 5, 5));
    setEditable(false);
    setCaretPosition(0);
    addHyperlinkListener(GUIUtils.getHyperlinkListener());
    // make it mimic a JLabel
    JLabel label = new JLabel();
    setBackground(label.getBackground());
    setFont(
        new Font(label.getFont().getName(), label.getFont().getStyle(), label.getFont().getSize()));
  }

  /**
   * A read-only label takes no drops. The look and feel gives editor panes a drop target when it
   * installs their UI, at construction and on a theme change, and it would make the window register
   * with the OS for drag-and-drop (frostwire/frostwire#1471).
   */
  @Override
  public void updateUI() {
    super.updateUI();
    setDropTarget(null);
  }
}
