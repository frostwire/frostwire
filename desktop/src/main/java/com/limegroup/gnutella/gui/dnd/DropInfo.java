package com.limegroup.gnutella.gui.dnd;

import java.awt.*;
import java.awt.datatransfer.Transferable;

/** Simple class that exposes information about a drop. */
public interface DropInfo {
  /** Returns the data being dragged or dropped. */
  Transferable getTransferable();

  /** Returns the cursor position, in the coordinates of the drop target component. */
  Point getPoint();
}
