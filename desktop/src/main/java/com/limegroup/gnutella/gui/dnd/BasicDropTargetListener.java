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

package com.limegroup.gnutella.gui.dnd;

import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.*;
import javax.swing.*;

/**
 * Listener used by LimeDropTarget to enable better LimeTransferHandler methods.
 *
 * <p>This enables the DropInfo to be passed to LimeTransferHandler during drops (and drags, from
 * the dropper's perspective).
 *
 * <p>This class will become obsolete with the advent of Java 1.6, which has a TransferSupport class
 * that takes care of all this.
 */
public class BasicDropTargetListener implements DropTargetListener {
  private boolean actionSupported(int action) {
    return (action & (TransferHandler.COPY_OR_MOVE)) != TransferHandler.NONE;
  }

  /**
   * Accepts the drag when the {@code LimeTransferHandler} of the component under the cursor can
   * import the offered flavors and the action is copy or move, otherwise rejects it.
   *
   * @param e the drag event; its component must be a {@code JComponent} whose transfer handler is a
   *     {@code LimeTransferHandler}
   */
  public void dragEnter(DropTargetDragEvent e) {
    DataFlavor[] flavors = e.getCurrentDataFlavors();
    DropTargetContext ctx = e.getDropTargetContext();
    JComponent c = (JComponent) ctx.getComponent();
    LimeTransferHandler handler = (LimeTransferHandler) c.getTransferHandler();
    DropDragInfo ddi = new DropDragInfo(e);
    if (handler != null && handler.canImport(c, flavors, ddi) && actionSupported(ddi.action))
      e.acceptDrag(ddi.action);
    else e.rejectDrag();
  }

  /**
   * Re-evaluates the drag as {@link #dragEnter(DropTargetDragEvent)} does, as the cursor moves.
   *
   * @param e the drag event
   */
  public void dragOver(DropTargetDragEvent e) {
    DataFlavor[] flavors = e.getCurrentDataFlavors();
    DropTargetContext ctx = e.getDropTargetContext();
    JComponent c = (JComponent) ctx.getComponent();
    LimeTransferHandler handler = (LimeTransferHandler) c.getTransferHandler();
    DropDragInfo ddi = new DropDragInfo(e);
    if (handler != null && handler.canImport(c, flavors, ddi) && actionSupported(ddi.action))
      e.acceptDrag(ddi.action);
    else e.rejectDrag();
  }

  /**
   * Re-evaluates the drag as {@link #dragEnter(DropTargetDragEvent)} does, after the user changed
   * the drop action, for example by pressing a modifier key.
   *
   * @param e the drag event
   */
  public void dropActionChanged(DropTargetDragEvent e) {
    DataFlavor[] flavors = e.getCurrentDataFlavors();
    DropTargetContext ctx = e.getDropTargetContext();
    JComponent c = (JComponent) ctx.getComponent();
    LimeTransferHandler handler = (LimeTransferHandler) c.getTransferHandler();
    DropDragInfo ddi = new DropDragInfo(e);
    if (handler != null && handler.canImport(c, flavors, ddi) && actionSupported(ddi.action))
      e.acceptDrag(ddi.action);
    else e.rejectDrag();
  }

  /**
   * Does nothing.
   *
   * @param e the event
   */
  public void dragExit(DropTargetEvent e) {}

  /**
   * Completes the drop: if the component's {@code LimeTransferHandler} can import it, accepts it
   * and passes the transferable to {@code importData}, reporting its result as the drop's success;
   * a {@code RuntimeException} from the handler reports failure. Otherwise rejects the drop.
   *
   * @param e the drop event
   */
  public void drop(DropTargetDropEvent e) {
    DataFlavor[] flavors = e.getCurrentDataFlavors();
    DropTargetContext ctx = e.getDropTargetContext();
    JComponent c = (JComponent) ctx.getComponent();
    LimeTransferHandler handler = (LimeTransferHandler) c.getTransferHandler();
    DropDropInfo ddi = new DropDropInfo(e);
    if (handler != null && handler.canImport(c, flavors, ddi) && actionSupported(ddi.action)) {
      e.acceptDrop(ddi.action);
      try {
        Transferable t = e.getTransferable();
        e.dropComplete(handler.importData(c, t, ddi));
      } catch (RuntimeException re) {
        e.dropComplete(false);
      }
    } else {
      e.rejectDrop();
    }
  }

  static class DropDragInfo implements DropInfo {
    private final DropTargetDragEvent event;
    final int action;

    DropDragInfo(DropTargetDragEvent event) {
      this.event = event;
      this.action = event.getDropAction();
    }

    public Transferable getTransferable() {
      return event.getTransferable();
    }

    public Point getPoint() {
      return event.getLocation();
    }
  }

  static class DropDropInfo implements DropInfo {
    private final DropTargetDropEvent event;
    final int action;

    DropDropInfo(DropTargetDropEvent event) {
      this.event = event;
      this.action = event.getDropAction();
    }

    public Transferable getTransferable() {
      return event.getTransferable();
    }

    public Point getPoint() {
      return event.getLocation();
    }
  }
}
