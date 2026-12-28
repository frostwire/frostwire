/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.table.TableModel;

/**
 * Shows text exactly as it is. Swing draws a label's text as a web page when it starts with {@code
 * <html>}, and loads the pictures in it. Names of torrents, files and peers come from strangers, so
 * whatever shows them must use this class.
 */
public final class PlainText {

  private PlainText() {}

  /**
   * Makes a label, button or cell renderer draw its text as it is. Call it before the text is set.
   *
   * @param component the component
   * @return the same component
   */
  public static <T extends JComponent> T only(T component) {
    component.putClientProperty("html.disable", Boolean.TRUE);
    return component;
  }

  /**
   * Creates a table whose cells draw their text as it is.
   *
   * @param model the rows of the table
   * @return the new table
   */
  public static JTable table(TableModel model) {
    JTable table = new JTable(model);
    only((JComponent) table.getDefaultRenderer(Object.class));
    return table;
  }

  /**
   * Turns text into HTML that shows it as it is, for a component that only draws HTML.
   *
   * @param text the text, may be null
   * @return the text with its special characters escaped and its line breaks kept
   */
  public static String toHtml(String text) {
    if (text == null) {
      return "";
    }
    return text.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("\n", "<br>");
  }
}
