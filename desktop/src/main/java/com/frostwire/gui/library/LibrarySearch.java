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
import com.frostwire.gui.searchfield.JXSearchField.SearchMode;
import com.frostwire.gui.searchfield.SearchField;
import com.frostwire.util.BoundedFileWalker;
import com.frostwire.util.SearchText;
import com.limegroup.gnutella.MediaType;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.search.SearchInformation;
import com.limegroup.gnutella.gui.search.SearchMediator;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import com.limegroup.gnutella.settings.LibrarySettings;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.io.File;
import java.io.FileFilter;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.List;
import javax.swing.*;
import org.limewire.util.StringUtils;

/**
 * The search bar above the Library's table: an instant search field and a status label with the
 * number of results. The field is created on the EDT after the constructor, so calls made before
 * that wait until it exists.
 *
 * @author gubatron
 * @author aldenml
 */
public class LibrarySearch extends JPanel {
  /** Height of the status line above the files table (the number of search results). */
  static final int STATUS_HEIGHT = 24;

  static final int STATUS_LEFT_PADDING = 12;

  private JLabel statusLabel;
  private SearchField searchField;
  private final OnceReady<SearchField> searchFieldReady = new OnceReady<>();
  private SearchRunnable currentSearchRunnable;
  private int resultsCount;
  private String status;

  LibrarySearch() {
    this(SwingUtilities::invokeLater);
  }

  /** Tests pass a scheduler that holds the field's creation, to call in before the field exists. */
  LibrarySearch(java.util.function.Consumer<Runnable> createFieldLater) {
    setLayout(new BorderLayout());
    setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
    setMinimumSize(new Dimension(200, STATUS_HEIGHT));
    setPreferredSize(new Dimension(200, STATUS_HEIGHT));
    statusLabel = new JLabel();
    // Vertically centered in the line instead of pushed down by a top-only padding.
    statusLabel.setVerticalAlignment(SwingConstants.CENTER);
    statusLabel.setBorder(BorderFactory.createEmptyBorder(0, STATUS_LEFT_PADDING, 0, 10));
    add(statusLabel, BorderLayout.CENTER);
    // Defer SearchField creation to avoid EDT violation
    // SearchField class loading and initialization blocks EDT (>2 second EDT block)
    createFieldLater.accept(this::createSearchField);
  }

  private void createSearchField() {
    searchField = new SearchField();
    setupUIListeners();
    searchFieldReady.set(searchField);
  }

  /** Runs the action with the search field once it exists (it is created after construction). */
  public void whenSearchFieldReady(java.util.function.Consumer<SearchField> action) {
    searchFieldReady.whenReady(action);
  }

  /**
   * Switches to the Library, selects Finished Downloads and runs a search. Runs on the EDT, so it
   * may be called from any thread.
   *
   * @param query the text to look for
   * @param displayTextOnSearchBox true to type the query into the search field (cut to 49
   *     characters if it is 50 or longer) and search through it; false to search without showing
   *     the query
   */
  public void searchFor(final String query, final boolean displayTextOnSearchBox) {
    GUIMediator.safeInvokeLater(
        () -> {
          GUIMediator.instance().setWindow(GUIMediator.Tabs.LIBRARY);
          LibraryMediator.instance().getLibraryExplorer().selectFinishedDownloads();
          whenSearchFieldReady(
              field -> {
                SearchLibraryAction searchAction = new SearchLibraryAction();
                if (displayTextOnSearchBox) {
                  if (query.length() < 50) {
                    field.setText(query);
                  } else {
                    field.setText(query.substring(0, 49));
                  }
                  searchAction.actionPerformed(null);
                } else {
                  searchAction.actionPerformed(null, query);
                }
              });
        });
  }

  void addResults(int n) {
    if (n < 0) {
      return;
    }
    resultsCount += n;
    setStatus(resultsCount + " " + I18n.tr("search results"));
  }

  /** Empties the status text and the search field and resets the result count. */
  public void clear() {
    setStatus("");
    // The tree can select a folder (and clear this search) before the field exists, e.g. when
    // Transfers is shown right after start (Icebase #0ecc9b3a9246, frostwire/frostwire#1572).
    whenSearchFieldReady(field -> field.setText(""));
    resultsCount = 0;
  }

  void pushStatus(final String newStatus) {
    GUIMediator.safeInvokeLater(() -> statusLabel.setText(newStatus));
  }

  void revertStatus() {
    GUIMediator.safeInvokeLater(() -> statusLabel.setText(status));
  }

  /**
   * Sets the text of the status label and remembers it. Touches a Swing label, so call it on the
   * EDT.
   *
   * @param status the text, such as the number of results; empty to clear
   */
  public void setStatus(String status) {
    this.status = status;
    statusLabel.setText(status);
  }

  private void setupUIListeners() {
    searchField.setSearchMode(SearchMode.INSTANT);
    searchField.setInstantSearchDelay(50);
    searchField.setPrompt(I18n.tr("Search in Library"));
    Font origFont = searchField.getFont();
    Font newFont = origFont.deriveFont(origFont.getSize2D() + 2f);
    searchField.setFont(newFont);
    // Defer SearchLibraryAction creation to avoid EDT violation with class loading
    searchField.addActionListener(
        new ActionListener() {
          private SearchLibraryAction a;

          @Override
          public void actionPerformed(ActionEvent e) {
            if (a == null) {
              a = new SearchLibraryAction();
            }
            if (searchField.getText().length() == 0) {
              a.perform(".");
            } else {
              a.actionPerformed(null);
            }
          }
        });
    searchField.addFocusListener(
        new FocusAdapter() {
          @Override
          public void focusGained(FocusEvent e) {
            // if there's nothing selected for search, select Audio directory holder.
            if (LibraryMediator.instance().getLibraryExplorer().getSelectedDirectoryHolder()
                == null) {
              LibraryMediator.instance().getLibraryExplorer().selectAudio();
            }
          }
        });
  }

  /** The search field, or null until it is created; prefer {@link #whenSearchFieldReady}. */
  public SearchField getSearchField() {
    return searchField;
  }

  void setSearchPrompt(String string) {
    whenSearchFieldReady(field -> field.setPrompt(string));
  }

  private static final class SearchFileFilter implements FileFilter {
    private final String[] _tokens;

    SearchFileFilter(String query) {
      _tokens = StringUtils.removeDoubleSpaces(normalize(query)).split(" ");
    }

    public boolean accept(File pathname) {
      return accept(pathname, true);
    }

    boolean accept(File pathname, boolean includeAllDirectories) {
      if (!pathname.exists()) {
        return false;
      }
      if (pathname.isDirectory() && includeAllDirectories) {
        return true;
      }
      String name = normalize(pathname.getAbsolutePath());
      for (String token : _tokens) {
        if (!name.contains(token)) {
          return false;
        }
      }
      return true;
    }

    private String normalize(String token) {
      return SearchText.normalize(token);
    }
  }

  private class SearchLibraryAction extends AbstractAction {

    SearchLibraryAction() {
      putValue(Action.NAME, I18n.tr("Search"));
    }

    boolean validate(SearchInformation info) {
      int i = SearchMediator.validateInfo(info);
      return i != SearchMediator.QUERY_EMPTY;
    }

    void perform(String query) {
      if (query.length() == 0) {
        searchField.getToolkit().beep();
        return;
      }
      final SearchInformation info =
          SearchInformation.createKeywordSearch(query, null, MediaType.getAnyTypeMediaType());
      if (!validate(info)) {
        return;
      }
      searchField.addToDictionary();
      // cancel previous search if any
      if (currentSearchRunnable != null) {
        currentSearchRunnable.cancel();
      }
      DirectoryHolder directoryHolder =
          LibraryMediator.instance().getLibraryExplorer().getSelectedDirectoryHolder();
      if (directoryHolder != null) {
        currentSearchRunnable = new SearchFilesRunnable(query);
        DesktopParallelExecutor.execute(currentSearchRunnable);
      }
    }

    @SuppressWarnings("unused")
    public void actionPerformed(ActionEvent e, String query) {
      perform(query);
    }

    public void actionPerformed(ActionEvent e) {
      actionPerformed(e, searchField.getText().trim());
    }
  }

  private abstract static class SearchRunnable implements Runnable {
    boolean canceled;

    void cancel() {
      canceled = true;
    }
  }

  private final class SearchFilesRunnable extends SearchRunnable {
    private final String _query;
    private final DirectoryHolder directoryHolder;

    SearchFilesRunnable(String query) {
      _query = query;
      directoryHolder =
          LibraryMediator.instance().getLibraryExplorer().getSelectedDirectoryHolder();
      // weird case
      canceled = directoryHolder == null;
    }

    public void run() {
      try {
        if (canceled) {
          return;
        }
        // special case for Finished Downloads
        if (_query.equals(".") && directoryHolder instanceof SavedFilesDirectoryHolder) {
          GUIMediator.safeInvokeLater(
              () -> {
                LibraryMediator.instance().updateTableFiles(directoryHolder);
                setStatus("");
                resultsCount = 0;
              });
          return;
        }
        GUIMediator.safeInvokeAndWait(
            () -> {
              LibraryFilesTableMediator.instance().clearTable();
              statusLabel.setText("");
              resultsCount = 0;
            });
        if (directoryHolder instanceof MediaTypeSavedFilesDirectoryHolder) {
          List<File> cache =
              new ArrayList<>(((MediaTypeSavedFilesDirectoryHolder) directoryHolder).getCache());
          if (cache.size() > 0) {
            search(cache);
            return;
          }
        } else if (directoryHolder instanceof SavedFilesDirectoryHolder) {
          List<File> cache =
              new ArrayList<>(((SavedFilesDirectoryHolder) directoryHolder).getCache());
          if (cache.size() > 0) {
            search(cache);
            return;
          }
        }
        Set<File> ignore = TorrentUtil.getIgnorableFiles();
        if (directoryHolder instanceof TorrentDirectoryHolder) {
          search(
              directoryHolder.getDirectory(),
              ignore,
              LibrarySettings.DIRECTORIES_NOT_TO_INCLUDE.getValue());
          return;
        }
        if (directoryHolder instanceof SavedFilesDirectoryHolder) {
          search(
              directoryHolder.getDirectory(),
              ignore,
              LibrarySettings.DIRECTORIES_NOT_TO_INCLUDE.getValue());
          return;
        }
        Set<File> directories = new HashSet<>(LibrarySettings.DIRECTORIES_TO_INCLUDE.getValue());
        directories.removeAll(LibrarySettings.DIRECTORIES_NOT_TO_INCLUDE.getValue());
        for (File dir : directories) {
          if (dir == null) {
            continue;
          }
          if (!dir.equals(LibrarySettings.USER_MUSIC_FOLDER.getValue())
              || !(directoryHolder instanceof MediaTypeSavedFilesDirectoryHolder)
              || ((MediaTypeSavedFilesDirectoryHolder) directoryHolder)
                  .getMediaType()
                  .equals(MediaType.getAudioMediaType())) {
            search(dir, new HashSet<>(), LibrarySettings.DIRECTORIES_NOT_TO_INCLUDE.getValue());
          }
        }
      } catch (Throwable e) {
        // just until we refactor this
        e.printStackTrace();
      }
    }

    /** It searches _query in haystackDir. */
    private void search(File haystackDir, Set<File> excludeFiles, Set<File> excludedSubFolders) {
      if (canceled) {
        return;
      }
      if (haystackDir == null || !haystackDir.isDirectory() || !haystackDir.exists()) {
        return;
      }
      SearchFileFilter searchFilter = new SearchFileFilter(_query);
      File root = haystackDir.getAbsoluteFile();
      // Bounded: symlinked folders are entered once each and the walk is capped, so a symlink loop
      // can't make the search recurse forever (frostwire/frostwire#1336).
      BoundedFileWalker.walk(
          root,
          new BoundedFileWalker.Visitor() {
            private List<File> results = new ArrayList<>();

            @Override
            public boolean isCanceled() {
              // Stop search if the user selected another item in the library tree
              return canceled
                  || !directoryHolder.equals(
                      LibraryMediator.instance().getLibraryExplorer().getSelectedDirectoryHolder());
            }

            @Override
            public boolean enterDirectory(Path dir) {
              File d = dir.toFile();
              return d.equals(root)
                  || (!excludeFiles.contains(d)
                      && !d.isHidden()
                      && !excludedSubFolders.contains(d));
            }

            @Override
            public void file(Path path, BasicFileAttributes attrs) {
              File child = path.toFile();
              if (excludeFiles.contains(child) || child.isHidden()) {
                return;
              }
              if (directoryHolder instanceof FileSettingDirectoryHolder
                  ? searchFilter.accept(child, false)
                  : directoryHolder.accept(child)) {
                results.add(child);
              }
            }

            @Override
            public void leaveDirectory(Path dir) {
              if (results.isEmpty() && !dir.toFile().equals(root)) {
                return;
              }
              final List<LibraryFilesTableDataLine.ResolvedFile> batch =
                  LibraryFilesTableDataLine.resolveAll(results);
              results = new ArrayList<>();
              GUIMediator.safeInvokeLater(
                  () -> {
                    LibraryMediator.instance().addFilesToLibraryTable(batch);
                    if (directoryHolder instanceof SavedFilesDirectoryHolder) {
                      LibraryFilesTableMediator.instance().resetAudioPlayerFileView();
                    }
                  });
            }
          });
    }

    private void search(List<File> cache) {
      if (canceled) {
        return;
      }
      final List<File> results = new ArrayList<>();
      SearchFileFilter searchFilter = new SearchFileFilter(_query);
      for (File file : cache) {
        if (canceled) {
          return;
        }
        /////
        // Stop search if the user selected another item in the library tree
        DirectoryHolder currentDirectoryHolder =
            LibraryMediator.instance().getLibraryExplorer().getSelectedDirectoryHolder();
        if (!directoryHolder.equals(currentDirectoryHolder)) {
          return;
        }
        /////
        if (file.isHidden()) {
          continue;
        }
        if (searchFilter.accept(file)) {
          results.add(file);
        }
      }
      List<LibraryFilesTableDataLine.ResolvedFile> resolved =
          LibraryFilesTableDataLine.resolveAll(results);
      GUIMediator.safeInvokeLater(
          () -> LibraryMediator.instance().addFilesToLibraryTable(resolved));
    }
  }
}
