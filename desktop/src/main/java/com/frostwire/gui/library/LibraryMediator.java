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

import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.util.DividerLocationSettingUpdater;
import com.limegroup.gnutella.settings.UISettings;
import java.awt.*;
import java.io.File;
import java.util.*;
import java.util.List;
import javax.swing.*;

/**
 * Coordinates the Library window: the folder tree ({@link LibraryExplorer}), the cover art panel,
 * the search box ({@link LibrarySearch}) and the files table. The window is built the first time
 * the Library is shown, not at startup. The components are created lazily by their getters, and
 * Swing work is done on the EDT.
 *
 * @author gubatron
 * @author aldenml
 */
public class LibraryMediator {
  private static final String FILES_TABLE_KEY = "LIBRARY_FILES_TABLE";
  private static JPanel MAIN_PANEL;

  /** Singleton instance of this class. */
  private static LibraryMediator INSTANCE;

  private volatile LibraryExplorer libraryExplorer;
  private LibraryCoverArtPanel libraryCoverArtPanel;
  private LibraryLeftPanel libraryLeftPanel;
  private LibrarySearch librarySearch;
  private CardLayout _tablesViewLayout = new CardLayout();
  private JPanel _tablesPanel;
  private final OnDemandView libraryView;
  private final Map<Object, Integer> scrollbarValues;
  private Object lastSelectedKey;
  private AbstractLibraryTableMediator<?, ?, ?> lastSelectedMediator;
  private final Set<Integer> idScanned;
  private AbstractLibraryTableMediator<?, ?, ?> currentMediator;

  private LibraryMediator() {
    GUIMediator.setSplashScreenString(I18n.tr("Loading Library Window..."));
    idScanned = new HashSet<>();
    getComponent(); // creates MAIN_PANEL
    scrollbarValues = new HashMap<>();
    // The folder tree, cover art panel and files table are built the first time the Library is
    // shown or used, not at startup: building them (and loading their classes) in one EDT event
    // while the app starts froze slow computers that never opened the tab (#1530).
    libraryView = new OnDemandView(MAIN_PANEL, this::initializeSplitPane);
  }

  private void initializeSplitPane() {
    JSplitPane splitPane =
        new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, getLibraryLeftPanel(), getLibraryRightPanel());
    splitPane.setContinuousLayout(true);
    splitPane.setResizeWeight(0.5);
    splitPane.addPropertyChangeListener(
        JSplitPane.LAST_DIVIDER_LOCATION_PROPERTY,
        evt -> {
          JSplitPane splitPane1 = (JSplitPane) evt.getSource();
          int current = splitPane1.getDividerLocation();
          if (current > LibraryLeftPanel.MAX_WIDTH) {
            splitPane1.setDividerLocation(LibraryLeftPanel.MAX_WIDTH);
          } else if (current < LibraryLeftPanel.MIN_WIDTH) {
            splitPane1.setDividerLocation(LibraryLeftPanel.MIN_WIDTH);
          }
        });
    DividerLocationSettingUpdater.install(splitPane, UISettings.UI_LIBRARY_MAIN_DIVIDER_LOCATION);
    MAIN_PANEL.add(splitPane);
    MAIN_PANEL.revalidate();
    MAIN_PANEL.repaint();
  }

  /**
   * Returns the singleton mediator, creating it (with an empty main panel) on first use.
   *
   * @return the `LibraryMediator` instance
   */
  public static synchronized LibraryMediator instance() {
    if (INSTANCE == null) {
      INSTANCE = new LibraryMediator();
    }
    return INSTANCE;
  }

  private Object getSelectedKey() {
    return getLibraryExplorer().getSelectedDirectoryHolder();
  }

  /** Returns the folder tree, creating it on first use. */
  public LibraryExplorer getLibraryExplorer() {
    if (libraryExplorer == null) {
      libraryExplorer = new LibraryExplorer();
    }
    return libraryExplorer;
  }

  /**
   * The Library's folder tree if it has been created, else null, without creating it. The Library
   * view is built when it is first shown, so work that only has something to do once it exists (the
   * scan of a finished download) must not build it, least of all off the EDT.
   */
  LibraryExplorer libraryExplorerIfCreated() {
    return libraryExplorer;
  }

  /** Returns the Library's search box, creating it on first use. */
  public LibrarySearch getLibrarySearch() {
    if (librarySearch == null) {
      librarySearch = new LibrarySearch();
    }
    return librarySearch;
  }

  /** Returns the cover art panel, creating it on first use. */
  public LibraryCoverArtPanel getLibraryCoverArtPanel() {
    if (libraryCoverArtPanel == null) {
      libraryCoverArtPanel = new LibraryCoverArtPanel();
    }
    return libraryCoverArtPanel;
  }

  /**
   * Returns the Library's main panel, the component that is added to the Library tab. Its content
   * is built when the tab is first shown.
   */
  public JComponent getComponent() {
    if (MAIN_PANEL == null) {
      MAIN_PANEL = new JPanel(new BorderLayout());
    }
    return MAIN_PANEL;
  }

  private void showView() {
    GUIMediator.safeInvokeAndWait(
        () -> {
          libraryView.ensureBuilt();
          rememberScrollbarsOnMediators();
          _tablesViewLayout.show(_tablesPanel, LibraryMediator.FILES_TABLE_KEY);
        });
    currentMediator = LibraryFilesTableMediator.instance();
  }

  private void rememberScrollbarsOnMediators() {
    AbstractLibraryTableMediator<?, ?, ?> tableMediator;
    tableMediator = LibraryFilesTableMediator.instance();
    if (tableMediator == null) {
      return;
    }
    if (lastSelectedMediator != null && lastSelectedKey != null) {
      scrollbarValues.put(lastSelectedKey, lastSelectedMediator.getScrollbarValue());
    }
    lastSelectedMediator = tableMediator;
    lastSelectedKey = getSelectedKey();
    int lastScrollValue = scrollbarValues.getOrDefault(lastSelectedKey, 0);
    tableMediator.scrollTo(lastScrollValue);
  }

  void updateTableFiles(DirectoryHolder dirHolder) {
    clearLibraryTable();
    showView();
    LibraryFilesTableMediator.instance().updateTableFiles(dirHolder);
  }

  /**
   * Drops the cached file lists of the folder tree's nodes, so the next selection reads the disk
   * again. Does nothing before the Library was first shown, when nothing is cached. Any thread.
   */
  public void clearDirectoryHolderCaches() {
    GUIMediator.safeInvokeLater(
        () -> {
          LibraryExplorer explorer = libraryExplorerIfCreated();
          if (explorer != null) {
            explorer.clearDirectoryHolderCaches();
          }
        });
  }

  void clearLibraryTable() {
    LibraryFilesTableMediator.instance().clearTable();
    getLibrarySearch().clear();
  }

  /** Adds rows for files {@link LibraryFilesTableDataLine#resolve}d off the EDT. EDT only. */
  void addFilesToLibraryTable(List<LibraryFilesTableDataLine.ResolvedFile> files) {
    LibraryFilesTableMediator.instance().addResolvedFiles(files);
    getLibrarySearch().addResults(files.size());
  }

  private JComponent getLibraryLeftPanel() {
    if (libraryLeftPanel == null) {
      libraryLeftPanel = new LibraryLeftPanel(getLibraryExplorer(), getLibraryCoverArtPanel());
    }
    return libraryLeftPanel;
  }

  private JComponent getLibraryRightPanel() {
    JPanel panel = new JPanel(new BorderLayout());
    _tablesViewLayout = new CardLayout();
    _tablesPanel = new JPanel(_tablesViewLayout);
    _tablesPanel.add(LibraryFilesTableMediator.instance().getComponent(), FILES_TABLE_KEY);
    panel.add(getLibrarySearch(), BorderLayout.PAGE_START);
    panel.add(_tablesPanel, BorderLayout.CENTER);
    return panel;
  }

  /**
   * Tells whether {@link #scan} was already asked to scan for the given id.
   *
   * @param id the identifier passed to {@link #scan}, in practice a finished download's hash code
   */
  public boolean isScanned(int id) {
    return idScanned.contains(id);
  }

  /**
   * Scans a finished download's location in the background and adds each file to the cache of the
   * media-type node that accepts it. Files are skipped when the Library's tree has not been built
   * yet, since a node fills its cache when it is first selected.
   *
   * @param hashCode identifier remembered so that {@link #isScanned} can report it
   * @param location a file or folder, whose files are scanned recursively; null is ignored
   */
  public void scan(int hashCode, File location) {
    if (location == null) {
      return;
    }
    idScanned.add(hashCode);
    com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService.schedule(
        () -> scanInternal(hashCode, location));
  }

  private void scanInternal(int hashCode, File location) {
    if (location.isDirectory()) {
      final File[] files = location.listFiles();
      if (files != null) {
        for (File file : files) {
          scanInternal(hashCode, file);
        }
      }
    } else {
      // Without the Library's tree there are no holders whose cache could use the file: a holder
      // fills its cache with a search when its folder is first selected.
      LibraryExplorer explorer = libraryExplorerIfCreated();
      if (explorer == null) {
        return;
      }
      List<MediaTypeSavedFilesDirectoryHolder> holders =
          explorer.getMediaTypeSavedFilesDirectoryHolders();
      for (MediaTypeSavedFilesDirectoryHolder holder : holders) {
        if (holder.accept(location)) {
          holder.getCache().add(location);
        }
      }
    }
  }

  /**
   * If a file has been selected on the right hand side, this method will select such file.
   *
   * <p>If there's a radio station, or if there's more than one file selected, or none, it will
   * return null.
   */
  File getSelectedFile() {
    File toExplore = null;
    DirectoryHolder selectedDirectoryHolder =
        LibraryMediator.instance().getLibraryExplorer().getSelectedDirectoryHolder();
    boolean fileBasedDirectoryHolderSelected =
        selectedDirectoryHolder instanceof SavedFilesDirectoryHolder
            || selectedDirectoryHolder instanceof MediaTypeSavedFilesDirectoryHolder
            || selectedDirectoryHolder instanceof TorrentDirectoryHolder;
    if (fileBasedDirectoryHolderSelected
        && LibraryFilesTableMediator.instance().getSelectedLines().size() == 1) {
      toExplore = LibraryFilesTableMediator.instance().getSelectedLines().get(0).getFile();
    }
    return toExplore;
  }

  /** Plays the current selection of the files table, when there is one. */
  public void playCurrentSelection() {
    if (currentMediator != null) {
      currentMediator.playCurrentSelection();
    }
  }
}
