package com.limegroup.gnutella.gui.dnd;

import com.limegroup.gnutella.gui.dnd.BasicDropTargetListener.DropDragInfo;
import com.limegroup.gnutella.gui.dnd.BasicDropTargetListener.DropDropInfo;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.*;
import javax.swing.*;

/**
 * DropTargetListener that services a {@link LimeTransferHandler} that is handed to it. This
 * listener can be registered on components that are not JComponents and therefore don't have a
 * {@link JComponent#getTransferHandler()}.
 *
 * <p>{@link LimeTransferHandler LimeTransferHandlers} should not access the JComponent argument
 * handed to them since it will be <code>null</code>.
 */
public class TransferHandlerDropTargetListener implements DropTargetListener {
  private final LimeTransferHandler handler;

  /**
   * Creates a listener that decides drops with a {@code LimeTransferHandler}; the handler receives
   * a null component.
   *
   * @param handler the handler to consult
   * @throws NullPointerException if {@code handler} is null
   */
  public TransferHandlerDropTargetListener(LimeTransferHandler handler) {
    if (handler == null) {
      throw new NullPointerException("handler must not be null");
    }
    this.handler = handler;
  }

  /**
   * Accepts the drag when the handler can import the offered flavors and the action is copy, move
   * or link, otherwise rejects it.
   *
   * @param e the drag event
   */
  public void dragEnter(DropTargetDragEvent e) {
    DataFlavor[] flavors = e.getCurrentDataFlavors();
    DropDragInfo ddi = new DropDragInfo(e);
    if (handler.canImport(null, flavors, ddi) && actionSupported(ddi.action))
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
   * Re-evaluates the drag as {@link #dragEnter(DropTargetDragEvent)} does, as the cursor moves.
   *
   * @param e the drag event
   */
  public void dragOver(DropTargetDragEvent e) {
    DataFlavor[] flavors = e.getCurrentDataFlavors();
    DropDragInfo ddi = new DropDragInfo(e);
    if (handler.canImport(null, flavors, ddi) && actionSupported(ddi.action))
      e.acceptDrag(ddi.action);
    else e.rejectDrag();
  }

  /**
   * Completes the drop: if the handler can import it, accepts it and passes the transferable to
   * {@code importData}, reporting its result as the drop's success; a {@code RuntimeException} from
   * the handler reports failure. Otherwise rejects the drop.
   *
   * @param e the drop event
   */
  public void drop(DropTargetDropEvent e) {
    DataFlavor[] flavors = e.getCurrentDataFlavors();
    DropDropInfo ddi = new DropDropInfo(e);
    if (handler.canImport(null, flavors, ddi) && actionSupported(ddi.action)) {
      e.acceptDrop(ddi.action);
      try {
        Transferable t = e.getTransferable();
        e.dropComplete(handler.importData(null, t, ddi));
      } catch (RuntimeException re) {
        e.dropComplete(false);
      }
    } else {
      e.rejectDrop();
    }
  }

  /**
   * Re-evaluates the drag as {@link #dragEnter(DropTargetDragEvent)} does, after the user changed
   * the drop action.
   *
   * @param e the drag event
   */
  public void dropActionChanged(DropTargetDragEvent e) {
    DataFlavor[] flavors = e.getCurrentDataFlavors();
    DropDragInfo ddi = new DropDragInfo(e);
    if (handler.canImport(null, flavors, ddi) && actionSupported(ddi.action))
      e.acceptDrag(ddi.action);
    else e.rejectDrag();
  }

  private boolean actionSupported(int action) {
    return (action & (TransferHandler.COPY_OR_MOVE | DnDConstants.ACTION_LINK))
        != TransferHandler.NONE;
  }
}
