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

package com.frostwire.gui.library;

import com.frostwire.gui.bittorrent.TorrentUtil;
import com.frostwire.gui.theme.SkinMenuItem;
import com.frostwire.gui.theme.SkinPopupMenu;
import com.frostwire.util.BoundedFileWalker;
import com.limegroup.gnutella.MediaType;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.actions.LimeAction;
import com.limegroup.gnutella.gui.dnd.DNDUtils;
import com.limegroup.gnutella.gui.options.ConfigureOptionsAction;
import com.limegroup.gnutella.gui.options.OptionsConstructor;
import com.limegroup.gnutella.gui.search.NamedMediaType;
import com.limegroup.gnutella.gui.tables.DefaultMouseListener;
import com.limegroup.gnutella.gui.tables.TableSettings;
import com.limegroup.gnutella.gui.util.CoalescingGate;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import com.limegroup.gnutella.settings.LibrarySettings;
import com.limegroup.gnutella.settings.SharingSettings;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import javax.swing.*;
import javax.swing.event.TreeSelectionEvent;
import javax.swing.event.TreeSelectionListener;
import javax.swing.tree.*;

/**
 * The folder tree on the left of the Library: Finished Downloads, Torrents and one node for each
 * media type (audio, video, images, programs, documents). Selecting a node fills the files table,
 * scanning the disk in the background for the media-type nodes. The tree is built lazily on the EDT
 * after the constructor, so selection requests that arrive earlier wait until it exists.
 *
 * @author gubatron
 * @author aldenml
 */
public class LibraryExplorer extends AbstractLibraryListPanel {
  private DefaultTreeModel model;
  private LibraryIconTree tree;
  private TextNode root;
  private final Action refreshAction = new RefreshAction();
  private final Action exploreAction = new ExploreAction();
  private TreeSelectionListener treeSelectionListener;

  /**
   * Set once the tree is built, on the EDT. The view is built lazily and the tree in an invokeLater
   * after the constructor, so a selection requested by the click that first showed the Library
   * (GUIMediator.setWindow) found no tree and threw a NullPointerException (Icebase #b40753ec0d46,
   * build 338). Selections wait for it instead.
   */
  private final OnceReady<JTree> treeReady = new OnceReady<>();

  /**
   * Collapses a burst of media-type rescan requests (e.g. one per completed download) into a single
   * running scan plus one follow-up. Otherwise the bounded DesktopParallelExecutor (4 threads + 4
   * queued) overflows and rejects the excess tasks.
   */
  private final CoalescingGate mediaTypeSearchGate = new CoalescingGate();

  private volatile MediaTypeSavedFilesDirectoryHolder pendingMediaTypeHolder;

  /**
   * The tree's media-type holders, published once the tree is built on the EDT and empty until
   * then. The background scan of a finished download reads them from any thread: it used to walk
   * the Swing tree itself, so a download that finished before the Library view was first shown (the
   * view is built lazily and {@code root} is still null) threw a NullPointerException, and a walk
   * off the EDT can race with the tree being built. The set of holders never changes after the tree
   * is built.
   */
  private volatile List<MediaTypeSavedFilesDirectoryHolder> mediaTypeHolders = List.of();

  LibraryExplorer() {
    // Set layout immediately so the panel can be added to parent
    setLayout(new BorderLayout());
    // Defer expensive UI initialization to avoid EDT violation
    // setupUI triggers >2 second EDT blocking: LibraryFilesTransferHandler creation and JScrollPane
    SwingUtilities.invokeLater(this::setupUI);
  }

  @Override
  public void refresh() {
    if (tree != null) {
      tree.repaint();
    }
  }

  /**
   * Reloads the files of the selected node into the table and resets the search box. Does nothing
   * without a selection or before the tree exists. For a media-type node a background rescan is
   * requested.
   *
   * @param clearCache true to drop the node's cached file list first, so the disk is read again
   */
  public void refreshSelection(boolean clearCache) {
    if (tree == null) {
      return;
    }
    LibraryNode node = (LibraryNode) tree.getLastSelectedPathComponent();
    String searchPrompt;
    if (node == null) {
      return;
    }
    LibraryMediator.instance().clearLibraryTable();
    DirectoryHolder directoryHolder = getSelectedDirectoryHolder();
    // TORRENTS
    if (directoryHolder instanceof TorrentDirectoryHolder) {
      LibraryMediator.instance().updateTableFiles(directoryHolder);
    }
    // SAVED FILES FOLDER
    else if (directoryHolder instanceof SavedFilesDirectoryHolder) {
      if (clearCache) {
        ((SavedFilesDirectoryHolder) directoryHolder).clearCache();
      }
      LibraryMediator.instance().updateTableFiles(directoryHolder);
    }
    // MEDIA TYPES
    else if (directoryHolder instanceof MediaTypeSavedFilesDirectoryHolder) {
      MediaTypeSavedFilesDirectoryHolder mtsfdh =
          (MediaTypeSavedFilesDirectoryHolder) directoryHolder;
      if (clearCache) {
        mtsfdh.clearCache();
      }
      LibraryMediator.instance().updateTableFiles(directoryHolder);
      requestMediaTypeSearch(mtsfdh);
    }
    saveLastSelectedDirectoryHolder();
    searchPrompt = I18n.tr("Search your") + " " + node.getUserObject();
    LibraryMediator.instance().getLibrarySearch().clear();
    LibraryMediator.instance().getLibrarySearch().setSearchPrompt(searchPrompt);
  }

  private void saveLastSelectedDirectoryHolder() {
    int[] selectionRows = tree.getSelectionRows();
    if (selectionRows != null && selectionRows.length == 1) {
      LibrarySettings.LAST_SELECTED_LIBRARY_DIRECTORY_HOLDER_OFFSET.setValue(selectionRows[0]);
    }
  }

  private void setupUI() {
    setMinimumSize(new Dimension(177, 170));
    setPreferredSize(new Dimension(177, 170));
    GUIMediator.addRefreshListener(this);
    setupModel();
    setupTree();
    JScrollPane scrollPane = new JScrollPane(tree);
    // The space below the last entry matches the sidebar instead of the panel behind it.
    tree.syncViewportBackground();
    add(scrollPane);
    revalidate();
    repaint();
    treeReady.set(tree);
  }

  /** Runs the action on the EDT once the tree exists: now when it does, otherwise after setupUI. */
  private void whenTreeBuilt(Runnable action) {
    if (SwingUtilities.isEventDispatchThread()) {
      treeReady.whenReady(builtTree -> action.run());
    } else {
      SwingUtilities.invokeLater(() -> treeReady.whenReady(builtTree -> action.run()));
    }
  }

  private void setupModel() {
    root = new TextNode("root");
    addNodesPerMediaType(root);
    root.add(new DirectoryHolderNode(new TorrentDirectoryHolder()));
    root.add(
        new DirectoryHolderNode(
            new SavedFilesDirectoryHolder(
                SharingSettings.TORRENT_DATA_DIR_SETTING, I18n.tr("Default Save Folder"))));
    model = new DefaultTreeModel(root);
    mediaTypeHolders = mediaTypeHoldersIn(root);
  }

  private void setupTree() {
    tree = new LibraryIconTree(model);
    // The tree restyles itself on theme changes, from the installed look and feel.
    tree.applySidebarStyle(LibraryIconTree.isDarkLookAndFeel());
    tree.fitRowHeight(TableSettings.DEFAULT_TABLE_ROW_HEIGHT.getValue());
    tree.setRootVisible(false);
    tree.setShowsRootHandles(false);
    tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
    tree.setCellRenderer(new NodeRenderer());
    DNDUtils.enableDrag(tree);
    tree.setTransferHandler(new LibraryFilesTransferHandler(tree));
    SkinPopupMenu popup = new SkinPopupMenu();
    popup.add(new SkinMenuItem(refreshAction));
    popup.add(new SkinMenuItem(exploreAction));
    popup.add(
        new SkinMenuItem(
            new ConfigureOptionsAction(
                OptionsConstructor.SHARED_KEY,
                I18n.tr("Configure Options"),
                I18n.tr("You can configure the FrostWire\'s Options."))));
    // Double-clicking an entry refreshes it, like F5.
    tree.addMouseListener(
        new DefaultMouseListener(new TreeMouseObserver(tree, popup, () -> refreshSelection(true))));
    tree.addKeyListener(
        new KeyAdapter() {
          @Override
          public void keyReleased(KeyEvent e) {
            if (LibraryUtils.isRefreshKeyEvent(e)) {
              refreshSelection(true);
            }
          }
        });
    treeSelectionListener = new LibraryExplorerTreeSelectionListener();
    tree.addTreeSelectionListener(treeSelectionListener);
    ToolTipManager.sharedInstance().registerComponent(tree);
  }

  private void addNodesPerMediaType(DefaultMutableTreeNode root) {
    addNodePerMediaType(root, NamedMediaType.getFromMediaType(MediaType.getAudioMediaType()));
    addNodePerMediaType(root, NamedMediaType.getFromMediaType(MediaType.getVideoMediaType()));
    addNodePerMediaType(root, NamedMediaType.getFromMediaType(MediaType.getImageMediaType()));
    addNodePerMediaType(root, NamedMediaType.getFromMediaType(MediaType.getProgramMediaType()));
    addNodePerMediaType(root, NamedMediaType.getFromMediaType(MediaType.getDocumentMediaType()));
  }

  private void addNodePerMediaType(DefaultMutableTreeNode root, NamedMediaType nm) {
    DirectoryHolder directoryHolder = new MediaTypeSavedFilesDirectoryHolder(nm.getMediaType());
    DirectoryHolderNode node = new DirectoryHolderNode(directoryHolder);
    root.add(node);
  }

  DirectoryHolder getSelectedDirectoryHolder() {
    if (tree == null) {
      return null;
    }
    LibraryNode node = (LibraryNode) tree.getLastSelectedPathComponent();
    return node instanceof DirectoryHolderNode
        ? ((DirectoryHolderNode) node).getDirectoryHolder()
        : null;
  }

  /** Clears the tree's selection, if the tree exists. */
  public void clearSelection() {
    if (tree != null) {
      tree.clearSelection();
    }
  }

  void refreshSelection() {
    refreshSelection(false);
  }

  /**
   * Schedules a media-type scan through the coalescing gate so a burst of requests runs at most one
   * scan plus one follow-up, never overloading {@link DesktopParallelExecutor}.
   */
  private void requestMediaTypeSearch(MediaTypeSavedFilesDirectoryHolder holder) {
    if (holder == null) {
      return;
    }
    pendingMediaTypeHolder = holder;
    if (!mediaTypeSearchGate.begin()) {
      return;
    }
    submitMediaTypeSearch();
  }

  private void submitMediaTypeSearch() {
    MediaTypeSavedFilesDirectoryHolder holder = pendingMediaTypeHolder;
    if (holder == null) {
      mediaTypeSearchGate.finish();
      return;
    }
    try {
      DesktopParallelExecutor.execute(
          () -> {
            try {
              new SearchByMediaTypeRunnable(holder).run();
            } finally {
              if (mediaTypeSearchGate.finish()) {
                submitMediaTypeSearch();
              }
            }
          });
    } catch (RejectedExecutionException rejected) {
      // Executor saturated: release the gate so a later request can retry.
      mediaTypeSearchGate.finish();
    }
  }

  private void selectMediaTypeSavedFilesDirectoryHolderbyType(MediaType mediaType) {
    if (tree == null) {
      whenTreeBuilt(() -> selectMediaTypeSavedFilesDirectoryHolderbyType(mediaType));
      return;
    }
    try {
      LibraryNode selectedValue = (LibraryNode) tree.getLastSelectedPathComponent();
      if (selectedValue instanceof DirectoryHolderNode
          && ((DirectoryHolderNode) selectedValue).getDirectoryHolder()
              instanceof MediaTypeSavedFilesDirectoryHolder
          && ((MediaTypeSavedFilesDirectoryHolder)
                  ((DirectoryHolderNode) selectedValue).getDirectoryHolder())
              .getMediaType()
              .equals(mediaType)) {
        // already selected
        try {
          treeSelectionListener.valueChanged(null);
        } catch (Exception e) {
          System.out.println();
        }
        return;
      }
      Enumeration<?> e = root.depthFirstEnumeration();
      while (e.hasMoreElements()) {
        final LibraryNode node = (LibraryNode) e.nextElement();
        if (node instanceof DirectoryHolderNode) {
          DirectoryHolder holder = ((DirectoryHolderNode) node).getDirectoryHolder();
          if (holder instanceof MediaTypeSavedFilesDirectoryHolder
              && ((MediaTypeSavedFilesDirectoryHolder) holder).getMediaType().equals(mediaType)) {
            GUIMediator.safeInvokeAndWait(
                () -> {
                  tree.setSelectionPath(new TreePath(node.getPath()));
                  tree.scrollPathToVisible(new TreePath(node.getPath()));
                });
            return;
          }
        }
      }
    } catch (Throwable e) {
      // study this method
      e.printStackTrace();
    }
  }

  /** Selects the Audio node, which loads its files into the table. */
  public void selectAudio() {
    selectMediaTypeSavedFilesDirectoryHolderbyType(MediaType.getAudioMediaType());
  }

  /**
   * Selects the node at the given row of the tree and scrolls it into view, on the EDT. Waits for
   * the tree to be built; an out-of-range row is ignored.
   *
   * @param index 0-based row of the tree, counting the visible rows from the top
   */
  public void selectDirectoryHolderAt(final int index) {
    if (tree == null) {
      whenTreeBuilt(() -> selectDirectoryHolderAt(index));
      return;
    }
    if (index >= 0 && index < tree.getRowCount()) {
      GUIMediator.safeInvokeLater(
          () -> {
            tree.setSelectionRow(index);
            tree.scrollRowToVisible(index);
          });
    }
  }

  /**
   * Selects the Finished Downloads node and scrolls it into view, on the EDT. Waits for the tree to
   * be built; if that node is already selected the table is refreshed instead.
   */
  public void selectFinishedDownloads() {
    if (tree == null) {
      whenTreeBuilt(this::selectFinishedDownloads);
      return;
    }
    try {
      if (selectionListenerForSameItem(SavedFilesDirectoryHolder.class)) {
        return;
      }
      Enumeration<?> e = root.depthFirstEnumeration();
      while (e.hasMoreElements()) {
        final LibraryNode node = (LibraryNode) e.nextElement();
        if (node instanceof DirectoryHolderNode) {
          DirectoryHolder holder = ((DirectoryHolderNode) node).getDirectoryHolder();
          if (holder instanceof SavedFilesDirectoryHolder) {
            GUIMediator.safeInvokeLater(
                () -> {
                  tree.setSelectionPath(new TreePath(node.getPath()));
                  tree.scrollPathToVisible(new TreePath(node.getPath()));
                });
            return;
          }
        }
      }
    } finally {
      executePendingRunnables();
    }
  }

  private boolean selectionListenerForSameItem(Class<?> clazz) {
    LibraryNode selectedValue = (LibraryNode) tree.getLastSelectedPathComponent();
    if (selectedValue instanceof DirectoryHolderNode
        && clazz.isInstance(((DirectoryHolderNode) selectedValue).getDirectoryHolder())) {
      // already selected
      try {
        treeSelectionListener.valueChanged(null);
      } catch (Exception e) {
        System.out.println();
      }
      return true;
    }
    return false;
  }

  /** The media-type holders of the tree; empty until the tree is built. Safe from any thread. */
  List<MediaTypeSavedFilesDirectoryHolder> getMediaTypeSavedFilesDirectoryHolders() {
    return mediaTypeHolders;
  }

  /** The media-type holders under {@code root}, as an immutable list; empty for a null root. */
  static List<MediaTypeSavedFilesDirectoryHolder> mediaTypeHoldersIn(DefaultMutableTreeNode root) {
    if (root == null) {
      return List.of();
    }
    List<MediaTypeSavedFilesDirectoryHolder> holders = new ArrayList<>();
    Enumeration<?> e = root.depthFirstEnumeration();
    while (e.hasMoreElements()) {
      Object node = e.nextElement();
      if (node instanceof DirectoryHolderNode) {
        DirectoryHolder holder = ((DirectoryHolderNode) node).getDirectoryHolder();
        if (holder instanceof MediaTypeSavedFilesDirectoryHolder) {
          holders.add((MediaTypeSavedFilesDirectoryHolder) holder);
        }
      }
    }
    return List.copyOf(holders);
  }

  /** Cleans the caches of all directory holders and refreshes the current selection. */
  public void clearDirectoryHolderCaches() {
    if (root == null) {
      return; // the tree is built in a later event, and has nothing cached yet
    }
    try {
      Enumeration<?> e = root.depthFirstEnumeration();
      while (e.hasMoreElements()) {
        LibraryNode node = (LibraryNode) e.nextElement();
        if (node instanceof DirectoryHolderNode) {
          DirectoryHolder holder = ((DirectoryHolderNode) node).getDirectoryHolder();
          if (holder instanceof MediaTypeSavedFilesDirectoryHolder) {
            ((MediaTypeSavedFilesDirectoryHolder) holder).clearCache();
          } else if (holder instanceof SavedFilesDirectoryHolder) {
            ((SavedFilesDirectoryHolder) holder).clearCache();
          }
        }
      }
      refreshSelection();
    } catch (Throwable e) {
      // very strange error reported java.lang.LinkageError: javax/swing/tree/TreeNode
      e.printStackTrace();
    }
  }

  private class LibraryExplorerTreeSelectionListener implements TreeSelectionListener {
    public void valueChanged(TreeSelectionEvent e) {
      TreeNode node = (TreeNode) tree.getLastSelectedPathComponent();
      if (node == null) {
        return;
      }
      refreshSelection(false);
    }
  }

  private final class SearchByMediaTypeRunnable implements Runnable {
    private final MediaTypeSavedFilesDirectoryHolder _mtsfdh;

    SearchByMediaTypeRunnable(MediaTypeSavedFilesDirectoryHolder mtsfdh) {
      _mtsfdh = mtsfdh;
    }

    public void run() {
      try {
        GUIMediator.safeInvokeLater(() -> LibraryMediator.instance().clearLibraryTable());
        // Always search the disk — do not skip just because the cache has entries.
        // The cache may only contain files from recently finished torrents (scanInternal)
        // and miss files that were on disk before startup or in directories not covered
        // by scan(). Searching the disk ensures the library tree shows a complete view.
        // Duplicate adds are harmless because HashBasedDataLineModel deduplicates by File key.
        File torrentDataDirFile = SharingSettings.TORRENT_DATA_DIR_SETTING.getValue();
        Set<File> ignore = TorrentUtil.getIgnorableFiles();
        Set<File> directories = new HashSet<>(LibrarySettings.DIRECTORIES_TO_INCLUDE.getValue());
        // Ensure torrent data dir is always searched even if DIRECTORIES_TO_INCLUDE is empty
        if (directories.isEmpty() && torrentDataDirFile != null && torrentDataDirFile.exists()) {
          directories.add(torrentDataDirFile);
        }
        directories.removeAll(LibrarySettings.DIRECTORIES_NOT_TO_INCLUDE.getValue());
        for (File dir : directories) {
          if (dir == null) {
            continue;
          }
          if (dir.equals(torrentDataDirFile)) {
            search(dir, ignore, LibrarySettings.DIRECTORIES_NOT_TO_INCLUDE.getValue());
          } else if (!dir.equals(LibrarySettings.USER_MUSIC_FOLDER.getValue())
              || _mtsfdh.getMediaType().equals(MediaType.getAudioMediaType())) {
            search(dir, new HashSet<>(), LibrarySettings.DIRECTORIES_NOT_TO_INCLUDE.getValue());
          }
        }
        LibraryExplorer.this.executePendingRunnables();
      } catch (Throwable e) {
        // not happy with this, just until time to refactor
        e.printStackTrace();
      }
    }

    private void search(File file, Set<File> ignore, Set<File> exludedSubFolders) {
      if (file == null || !file.isDirectory() || !file.exists()) {
        return;
      }
      // avoids npe if for some reason the directory holder is not selected.
      if (getSelectedDirectoryHolder() == null) {
        selectMediaTypeSavedFilesDirectoryHolderbyType(_mtsfdh.getMediaType());
      }
      File root = file.getAbsoluteFile();
      // Bounded: symlinked folders are entered once each and the walk is capped, so a symlink loop
      // can't recurse forever while filling the cache (frostwire/frostwire#1336).
      BoundedFileWalker.walk(
          root,
          new BoundedFileWalker.Visitor() {
            private List<File> files = new ArrayList<>();

            @Override
            public boolean isCanceled() {
              return !_mtsfdh.equals(getSelectedDirectoryHolder());
            }

            @Override
            public boolean enterDirectory(Path dir) {
              File d = dir.toFile();
              return d.equals(root)
                  || (!ignore.contains(d) && !d.isHidden() && !exludedSubFolders.contains(d));
            }

            @Override
            public void file(Path path, BasicFileAttributes attrs) {
              File f = path.toFile();
              if (!ignore.contains(f) && !f.isHidden() && _mtsfdh.accept(f)) {
                files.add(f);
              }
            }

            @Override
            public void leaveDirectory(Path dir) {
              if (files.isEmpty()) {
                return;
              }
              final List<File> batch = files;
              files = new ArrayList<>();
              _mtsfdh.addToCache(batch);
              List<LibraryFilesTableDataLine.ResolvedFile> resolved =
                  LibraryFilesTableDataLine.resolveAll(batch);
              GUIMediator.safeInvokeLater(
                  () -> LibraryMediator.instance().addFilesToLibraryTable(resolved));
            }
          });
    }
  }

  private class RefreshAction extends AbstractAction {
    RefreshAction() {
      putValue(Action.NAME, I18n.tr("Refresh"));
      putValue(Action.SHORT_DESCRIPTION, I18n.tr("Refresh selected"));
      putValue(LimeAction.ICON_NAME, "LIBRARY_REFRESH");
    }

    public void actionPerformed(ActionEvent e) {
      DirectoryHolder directoryHolder = getSelectedDirectoryHolder();
      if (directoryHolder == null) {
        return;
      }
      refreshSelection(true);
    }
  }

  private class ExploreAction extends AbstractAction {
    ExploreAction() {
      putValue(Action.NAME, I18n.tr("Explore"));
      putValue(Action.SHORT_DESCRIPTION, I18n.tr("Open Library Folder"));
      putValue(LimeAction.ICON_NAME, "LIBRARY_EXPLORE");
    }

    public void actionPerformed(ActionEvent e) {
      DirectoryHolder directoryHolder = getSelectedDirectoryHolder();
      if (directoryHolder == null) {
        return;
      }
      File directory = directoryHolder.getDirectory();
      if (directory != null) {
        GUIMediator.launchExplorer(directory);
      }
    }
  }
}
