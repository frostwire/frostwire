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
 *
 *  Adapted version from the XNap Commons project.
 */
package com.limegroup.gnutella.gui.trees;

import java.io.File;
import java.io.FileFilter;
import java.util.*;
import javax.swing.event.TreeModelEvent;
import javax.swing.tree.TreePath;

/**
 * Taken from the XNap Commons project and slightly adapted to use File objects instead of
 * FileNodes.
 *
 * <p>Represents a partial view on the file system. Has one root node which is of type {@link
 * String} and can have an arbitrary number of File nodes underneath.
 *
 * <p>A {@link FileFilter} can be set to control what files will be shown in the tree.
 */
public class FileTreeModel extends AbstractTreeModel {
  /**
   * Orders files by absolute path, ignoring case; the order in which the children of a directory
   * are shown.
   */
  public static final Comparator<File> DEFAULT_COMPARATOR = new FileComparator();

  private final List<File> subRoots;
  private final Hashtable<String, List<File>> subChildren = new Hashtable<>();
  private File cachedDir;
  private boolean cacheSorted;
  private File[] cache;
  private final Comparator<File> comparator = DEFAULT_COMPARATOR;
  private FileFilter filter = new DefaultFilter();
  private final boolean sort = true;

  /**
   * Creates a model whose top-level nodes are the given directories.
   *
   * @param root the label of the root node, which is a {@code String}
   * @param roots the initial top-level directories; may be null for none
   */
  public FileTreeModel(String root, File... roots) {
    super(root);
    if (roots != null) {
      subRoots = new ArrayList<>(roots.length);
      for (File file : roots) {
        addSubRoot(file);
      }
    } else {
      subRoots = new ArrayList<>();
    }
  }

  /**
   * Directory nodes are never leaves here. Answering exactly would list every visible child
   * directory on the EDT just to decide whether to draw an expand handle, which stalls on large or
   * network folders; children are listed when a node is expanded, and an empty folder simply
   * expands to nothing.
   */
  public boolean isLeaf(Object node) {
    if (node instanceof File) {
      return false;
    }
    return getChildCount(node) == 0;
  }

  /**
   * Returns the number of visible subdirectories of a readable directory, or the number of sub
   * roots for the root node; 0 for an unreadable directory. Lists the directory, so it touches the
   * disk.
   *
   * @param node the root or a {@code File} directory
   */
  public int getChildCount(Object node) {
    if (node instanceof File && ((File) node).canRead()) {
      return getSubDirs((File) node, false).length;
    } else if (root.getClass().isInstance(node)) {
      if (node.equals(root)) {
        return subRoots.size();
      }
      return subChildren.get(node).size();
    } else {
      return 0;
    }
  }

  /**
   * Returns the subdirectory at {@code index}, sorted by {@link #DEFAULT_COMPARATOR}, or the sub
   * root at {@code index} for the root node. Lists the directory, so it touches the disk.
   *
   * @param parent the root or a {@code File} directory
   * @param index zero-based position
   * @return the child, or null when {@code index} is out of range
   */
  public Object getChild(Object parent, int index) {
    if (parent instanceof File) {
      File[] children = getSubDirs((File) parent, sort);
      if (index >= children.length) {
        return null;
      }
      return children[index];
    } else if (root.getClass().isInstance(parent)) {
      if (parent.equals(root) && index < subRoots.size()) return subRoots.get(index);
      List<File> v = subChildren.get(parent);
      return (index < v.size()) ? v.get(index) : null;
    } else {
      return null;
    }
  }

  /**
   * Returns the position of {@code child} among the sorted subdirectories of {@code parent},
   * comparing {@code File} children by reference, or its position among the sub roots for the root
   * node.
   *
   * @param parent the root or a {@code File} directory
   * @param child the node to look for
   * @return the position, or -1
   */
  public int getIndexOfChild(Object parent, Object child) {
    if (parent instanceof File) {
      File[] children = getSubDirs((File) parent, sort);
      if (children == null) return -1;
      for (int i = 0; i < children.length; i++) {
        if (children[i] == child) return i;
      }
    } else if (root.getClass().isInstance(parent)) {
      if (parent.equals(root)) {
        return subRoots.indexOf(child);
      }
      return subChildren.get(parent).indexOf(child);
    }
    return -1;
  }

  /** Guaranteed to not return null. */
  private File[] getSubDirs(File f, boolean doSort) {
    if (f == cachedDir && cacheSorted == doSort) return cache;
    File[] children = f.listFiles(filter);
    if (children == null) {
      cache = new File[0];
    } else {
      cache = children;
      if (doSort) {
        Arrays.sort(cache, comparator);
      }
    }
    cachedDir = f;
    cacheSorted = doSort;
    return cache;
  }

  /**
   * Adds a top-level directory under the root and fires a nodes-inserted event; does nothing if it
   * is already a sub root.
   *
   * @param f the directory to add
   */
  public void addSubRoot(File f) {
    if (subRoots.contains(f)) return;
    subRoots.add(f);
    Object[] path = {root};
    int[] indices = {subRoots.size() - 1};
    Object[] children = {f};
    fireTreeNodesInserted(new TreeModelEvent(this, path, indices, children));
  }

  /**
   * Returns whether the file is one of the top-level directories under the root.
   *
   * @param file the directory to test
   */
  public boolean isSubRoot(File file) {
    return subRoots.contains(file);
  }

  /**
   * Removes a top-level directory and fires a nodes-removed event; does nothing if it is not a sub
   * root.
   *
   * @param f the directory to remove
   */
  public void removeSubRoot(File f) {
    int index = subRoots.indexOf(f);
    if (index != -1) {
      subRoots.remove(index);
      fireTreeNodesRemoved(
          new TreeModelEvent(this, new Object[] {root}, new int[] {index}, new Object[] {f}));
    }
  }

  /** Removes all top-level directories and fires a structure-changed event for the root. */
  public void removeSubRoots() {
    /* remove respective Lists in hash tree */
    for (File subRoot : subRoots) subChildren.remove(subRoot);
    subRoots.clear();
    Object[] path = {root};
    fireTreeStructureChanged(new TreeModelEvent(this, path));
  }

  @Override
  public void valueForPathChanged(TreePath path, Object value) {
    fireTreeNodesChanged(new TreeModelEvent(this, path));
  }

  /**
   * Sets a file filter that is used for listing directories in the tree.
   *
   * <p>The default filter excludes hidden files and files that are not directories.
   *
   * @param filter can be <code>null</code>
   */
  public void setFileFilter(FileFilter filter) {
    this.filter = filter;
  }

  static class FileComparator implements Comparator<File> {
    public int compare(File o1, File o2) {
      return o1.getAbsolutePath().compareToIgnoreCase(o2.getAbsolutePath());
    }
  }

  private class DefaultFilter implements FileFilter {
    public boolean accept(File file) {
      return file.isDirectory() && !file.isHidden();
    }
  }
}
