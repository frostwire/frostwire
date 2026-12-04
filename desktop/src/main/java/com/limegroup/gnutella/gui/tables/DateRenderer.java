package com.limegroup.gnutella.gui.tables;

import com.limegroup.gnutella.gui.GUIUtils;
import java.awt.*;
import java.util.Date;
import javax.swing.*;

/**
 * Renders {@link java.util.Date} values and numbers as a full localized date and time. A {@code
 * Number} is read as epoch milliseconds; any other value is rendered as the superclass would.
 */
public class DateRenderer extends DefaultTableBevelledCellRenderer {

  @Override
  public Component getTableCellRendererComponent(
      JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
    if (value != null) {
      if (value instanceof Date) value = GUIUtils.getFullDateTimeFormat().format((Date) value);
      else if (value instanceof Number)
        value = GUIUtils.getFullDateTimeFormat().format(new Date(((Number) value).longValue()));
    }
    return super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
  }
}
