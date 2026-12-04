/*
 *  XNap Commons
 *
 *  Copyright (C) 2005  Felix Berger
 *  Copyright (C) 2005  Steffen Pingel
 *
 *  This library is free software; you can redistribute it and/or
 *  modify it under the terms of the GNU Lesser General Public
 *  License as published by the Free Software Foundation; either
 *  version 2.1 of the License, or (at your option) any later version.
 *
 *  This library is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 *  Lesser General Public License for more details.
 *
 *  You should have received a copy of the GNU Lesser General Public
 *  License along with this library; if not, write to the Free Software
 *  Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA  02111-1307  USA
 */
package com.limegroup.gnutella.gui.trees;

import javax.swing.event.EventListenerList;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreePath;

/**
 * AbstractTreeModel provides a base class for tree models that is not based on TreeNode objects.
 *
 * @author Steffen Pingel
 */
public abstract class AbstractTreeModel implements TreeModel {
  private transient EventListenerList listenerList = new EventListenerList();
  StringBuilder root;

  AbstractTreeModel(String root) {
    this.root = new StringBuilder(root);
  }

  /**
   * Replaces the text of the root node in place. The root object stays the same {@code
   * StringBuilder}, so no tree event is fired; repaint the tree to show the new text.
   *
   * @param newText the new root label
   */
  public void changeRootText(String newText) {
    root.setLength(0);
    root.append(newText);
  }

  /**
   * Registers a listener that is notified of the changes this model fires.
   *
   * @param l the listener to add
   */
  public void addTreeModelListener(TreeModelListener l) {
    listenerList.add(TreeModelListener.class, l);
  }

  void fireTreeNodesInserted(TreeModelEvent e) {
    // Guaranteed to return a non-null array
    Object[] listeners = listenerList.getListenerList();
    // Process the listeners last to first, notifying
    // those that are interested in this event
    for (int i = listeners.length - 2; i >= 0; i -= 2) {
      if (listeners[i] == TreeModelListener.class)
        ((TreeModelListener) listeners[i + 1]).treeNodesInserted(e);
    }
  }

  void fireTreeNodesRemoved(TreeModelEvent e) {
    // Guaranteed to return a non-null array
    Object[] listeners = listenerList.getListenerList();
    // Process the listeners last to first, notifying
    // those that are interested in this event
    for (int i = listeners.length - 2; i >= 0; i -= 2) {
      if (listeners[i] == TreeModelListener.class)
        ((TreeModelListener) listeners[i + 1]).treeNodesRemoved(e);
    }
  }

  void fireTreeStructureChanged(TreeModelEvent e) {
    // Guaranteed to return a non-null array
    Object[] listeners = listenerList.getListenerList();
    // Process the listeners last to first, notifying
    // those that are interested in this event
    for (int i = listeners.length - 2; i >= 0; i -= 2) {
      if (listeners[i] == TreeModelListener.class)
        ((TreeModelListener) listeners[i + 1]).treeStructureChanged(e);
    }
  }

  void fireTreeNodesChanged(TreeModelEvent e) {
    // Guaranteed to return a non-null array
    Object[] listeners = listenerList.getListenerList();
    // Process the listeners last to first, notifying
    // those that are interested in this event
    for (int i = listeners.length - 2; i >= 0; i -= 2) {
      if (listeners[i] == TreeModelListener.class)
        ((TreeModelListener) listeners[i + 1]).treeNodesChanged(e);
    }
  }

  /**
   * Returns the child of {@code parent} at {@code index}.
   *
   * @param parent a node of this model, including the root
   * @param index zero-based position among the children of {@code parent}
   */
  public abstract Object getChild(Object parent, int index);

  /**
   * Returns the number of children of {@code node}.
   *
   * @param node a node of this model, including the root
   */
  public abstract int getChildCount(Object node);

  /**
   * Returns the zero-based position of {@code child} among the children of {@code parent}, or -1 if
   * it is not one.
   *
   * @param parent a node of this model
   * @param child the node to look for
   */
  public abstract int getIndexOfChild(Object parent, Object child);

  /**
   * Returns the root node, a {@code StringBuilder} holding the root label; see {@link
   * #changeRootText(String)}.
   */
  public Object getRoot() {
    return root;
  }

  /**
   * Returns whether {@code node} is a leaf, which the tree uses to decide whether to draw an expand
   * handle.
   *
   * @param node a node of this model
   */
  public abstract boolean isLeaf(Object node);

  /**
   * Unregisters a listener.
   *
   * @param l the listener to remove
   */
  public void removeTreeModelListener(TreeModelListener l) {
    listenerList.remove(TreeModelListener.class, l);
  }

  /**
   * Does nothing: this model's nodes are not editable. Subclasses may override.
   *
   * @param path the edited node's path, ignored
   * @param value the new value, ignored
   */
  public void valueForPathChanged(TreePath path, Object value) {}
}
