package com.limegroup.gnutella.gui.tables;

import javax.swing.*;

/** Simple renderer that centers the data. */
public final class CenteredRenderer extends DefaultTableBevelledCellRenderer {
  /** Creates a renderer that centers its text horizontally. */
  public CenteredRenderer() {
    super();
    setHorizontalAlignment(JLabel.CENTER);
  }
}
