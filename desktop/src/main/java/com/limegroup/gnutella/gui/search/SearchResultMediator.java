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

package com.limegroup.gnutella.gui.search;

import static com.limegroup.gnutella.gui.I18n.tr;

import com.frostwire.gui.PerformanceMode;
import com.frostwire.gui.bittorrent.TorrentUtil;
import com.frostwire.gui.components.slides.MultimediaSlideshowPanel;
import com.frostwire.gui.filters.TableLineFilter;
import com.frostwire.gui.searchfield.GoogleSearchField;
import com.frostwire.gui.searchfield.SearchField;
import com.frostwire.gui.theme.PlatformFonts;
import com.frostwire.gui.theme.SkinMenu;
import com.frostwire.gui.theme.SkinMenuItem;
import com.frostwire.gui.theme.SkinPopupMenu;
import com.frostwire.gui.theme.ThemeMediator;
import com.frostwire.search.SearchResult;
import com.frostwire.search.torrent.TorrentSearchResult;
import com.frostwire.util.OSUtils;
import com.frostwire.util.UrlUtils;
import com.limegroup.gnutella.MediaType;
import com.limegroup.gnutella.gui.GUIConstants;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.HeartIcon;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.PaddedPanel;
import com.limegroup.gnutella.gui.VPNDropGuard;
import com.limegroup.gnutella.gui.actions.AbstractAction;
import com.limegroup.gnutella.gui.actions.SearchAction;
import com.limegroup.gnutella.gui.dnd.DNDUtils;
import com.limegroup.gnutella.gui.dnd.MulticastTransferHandler;
import com.limegroup.gnutella.gui.tables.*;
import com.limegroup.gnutella.gui.util.PopupUtils;
import com.limegroup.gnutella.settings.SearchSettings;
import com.limegroup.gnutella.util.FrostWireUtils;
import com.limegroup.gnutella.util.QueryUtils;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.border.EmptyBorder;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import net.miginfocom.swing.MigLayout;

/**
 * Mediator of one search tab: owns that search's results table and its data model, the media type
 * selector, the filter panel and sliders, the action buttons, and the stop/start state of the
 * search. One instance exists per open search tab, created by {@link SearchResultDisplayer}. Swing
 * component logic: use on the EDT.
 */
public final class SearchResultMediator
    extends AbstractTableMediator<TableRowFilteredModel, SearchResultDataLine, UISearchResult> {
  private static final String SEARCH_TABLE = "SEARCH_TABLE";

  /** The TableSettings that all ResultPanels will use. */
  private static final TableSettings SEARCH_SETTINGS = new TableSettings("SEARCH_TABLE");

  private static final String FROSTWIRE_FEATURED_DOWNLOADS_URL =
      "https://www.frostwire.com/featured-downloads/?from=desktop-"
          + UrlUtils.encode(
              OSUtils.getFullOS()
                  + "-"
                  + FrostWireUtils.getFrostWireVersion()
                  + "b"
                  + FrostWireUtils.getBuildNumber());

  /** The search info of this class. */
  private final SearchInformation SEARCH_INFO;

  private final List<String> searchTokens;

  /** The download listener. */
  ActionListener DOWNLOAD_LISTENER;

  /** The browse host listener. */
  MouseAdapter TORRENT_DETAILS_LISTENER;

  ActionListener DOWNLOAD_PARTIAL_FILES_LISTENER;
  ActionListener STOP_SEARCH_LISTENER;

  /** The search token of the last search. (Use this to match up results.) */
  private final long token;

  /** The CompositeFilter for this ResultPanel. */
  private CompositeFilter FILTER;

  private ActionListener COPY_MAGNET_ACTION_LISTENER;
  private ActionListener COPY_HASH_ACTION_LISTENER;
  private Box SOUTH_PANEL;
  private SchemaBox schemaBox;
  private SearchOptionsPanel searchOptionsPanel;
  private JScrollPane scrollPaneSearchOptions;

  /** Set when the search finishes, off the EDT; read on the EDT as results are added. */
  private volatile boolean stopped;

  /**
   * Tracks result hashes already added to this panel to avoid duplicates when multiple engines
   * (e.g. Local and Distributed) return the same item.
   */
  private final Set<String> addedHashes = new java.util.HashSet<>();

  /**
   * Specialized constructor for creating a "dummy" result panel. This should only be called once at
   * search window creation-time.
   */
  SearchResultMediator(MultimediaSlideshowPanel slideshowPanel) {
    super(SEARCH_TABLE);
    setupFakeTable(slideshowPanel);
    SEARCH_INFO = SearchInformation.createKeywordSearch("", null, MediaType.getAnyTypeMediaType());
    FILTER = null;
    this.token = 0;
    this.searchTokens = null;
    setButtonEnabled(SearchButtons.TORRENT_DETAILS_BUTTON_INDEX, false);
    // disable dnd for overlay panel
    TABLE.setDragEnabled(false);
    TABLE.setTransferHandler(null);
    SOUTH_PANEL.setVisible(false);
  }

  /**
   * Constructs a new ResultPanel for search results.
   *
   * @param token the guid of the query. Used to match results.
   * @param info the info of the search
   */
  SearchResultMediator(long token, List<String> searchTokens, SearchInformation info) {
    super(SEARCH_TABLE);
    SEARCH_INFO = info;
    this.token = token;
    this.searchTokens = searchTokens;
    setupRealTable();
    resetFilters();
  }

  /** Sets the default renderers to be used in the table. */
  protected void setDefaultRenderers() {
    super.setDefaultRenderers();
    TABLE.setDefaultRenderer(SearchResultNameHolder.class, getNameHolderRenderer());
    TABLE.setDefaultRenderer(SearchResultActionsHolder.class, getSearchResultsActionsRenderer());
    TABLE.setDefaultRenderer(SourceHolder.class, getSourceRenderer());
  }

  /**
   * Installs {@link GenericCellEditor}s on the Actions and Source columns so the icons and the
   * source link inside those cells can be clicked.
   */
  protected void setDefaultEditors() {
    TableColumnModel model = TABLE.getColumnModel();
    TableColumn tc;
    tc = model.getColumn(SearchTableColumns.ACTIONS_IDX);
    tc.setCellEditor(new GenericCellEditor(getSearchResultsActionsRenderer()));
    tc = model.getColumn(SearchTableColumns.SOURCE_IDX);
    tc.setCellEditor(new GenericCellEditor(getSourceRenderer()));
  }

  /** Does nothing. */
  protected void updateSplashScreen() {}

  /** Setup the data model */
  private void setupDataModel() {
    DATA_MODEL = new TableRowFilteredModel(FILTER);
  }

  /** Sets up the constants: FILTER, MAIN_PANEL, DATA_MODEL, TABLE, BUTTON_ROW. */
  protected void setupConstants() {
    FILTER = new CompositeFilter(4);
    MAIN_PANEL = new PaddedPanel(0);
    setupDataModel();
    TABLE = new LimeJTable(DATA_MODEL);
    BUTTON_ROW = new SearchButtons(this).getComponent();
  }

  @Override
  protected void setupDragAndDrop() {
    DNDUtils.enableDrag(TABLE);
    TABLE.setTransferHandler(
        new MulticastTransferHandler(
            new ResultPanelTransferHandler(this), DNDUtils.DEFAULT_TRANSFER_HANDLERS));
  }

  /**
   * Sets SETTINGS to be the static SEARCH_SETTINGS, instead of constructing a new one for each
   * ResultPanel.
   */
  protected void buildSettings() {
    SETTINGS = SEARCH_SETTINGS;
  }

  /** Creates the specialized column preference handler for search columns. */
  protected ColumnPreferenceHandler createDefaultColumnPreferencesHandler() {
    return new SearchColumnPreferenceHandler(TABLE);
  }

  /** Sets all the listeners. */
  protected void buildListeners() {
    super.buildListeners();
    DOWNLOAD_LISTENER = e -> SearchMediator.doDownload(SearchResultMediator.this);
    TORRENT_DETAILS_LISTENER =
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            if (e.getButton() == MouseEvent.BUTTON1) {
              final SearchResultDataLine[] lines = getAllSelectedLines();
              if (lines.length == 1) {
                UISearchResult searchResult = lines[0].getSearchResult();
                searchResult.showSearchResultWebPage(true);
              }
            }
          }
        };
    COPY_MAGNET_ACTION_LISTENER =
        e -> {
          SearchResultDataLine[] lines = getAllSelectedLines();
          StringBuilder sb = new StringBuilder();
          for (SearchResultDataLine line : lines) {
            sb.append(TorrentUtil.getMagnet(line.getInitializeObject()));
            sb.append("\n");
          }
          GUIMediator.setClipboardContent(sb.toString());
        };
    COPY_HASH_ACTION_LISTENER =
        e -> {
          SearchResultDataLine[] lines = getAllSelectedLines();
          StringBuilder sb = new StringBuilder();
          for (SearchResultDataLine line : lines) {
            sb.append(line.getInitializeObject().getHash());
            sb.append("\n");
          }
          GUIMediator.setClipboardContent(sb.toString());
        };
    DOWNLOAD_PARTIAL_FILES_LISTENER =
        e -> {
          SearchResultDataLine[] lines = getAllSelectedLines();
          if (lines.length == 1 && lines[0] != null) {
            final SearchResult sr = lines[0].getInitializeObject().getSearchResult();
            if (sr instanceof TorrentSearchResult) {
              // Check VPN-Drop protection for torrent transfers
              if (!VPNDropGuard.canUseBitTorrent()) {
                return;
              }
              GUIMediator.instance().openTorrentSearchResult((TorrentSearchResult) sr, true);
            }
          }
        };
    STOP_SEARCH_LISTENER =
        e -> {
          SearchMediator.instance().stopSearch();
          updateSearchIcon(false);
          setButtonEnabled(SearchButtons.STOP_SEARCH_BUTTON_INDEX, false);
        };
  }

  /**
   * Creates the specialized SearchResultMenu for right-click popups.
   *
   * <p>Upgraded access from protected to public for SearchResultDisplayer.
   */
  public JPopupMenu createPopupMenu() {
    return createPopupMenu(getAllSelectedLines());
  }

  JPopupMenu createPopupMenu(SearchResultDataLine[] lines) {
    //  do not return a menu if right-clicking on the dummy panel
    if (!isKillable()) return null;
    JPopupMenu menu = new SkinPopupMenu();
    if (lines.length > 0) {
      boolean allWithHash = true;
      for (SearchResultDataLine line : lines) {
        if (line.getHash() == null) {
          allWithHash = false;
          break;
        }
      }
      PopupUtils.addMenuItem(tr("Copy Magnet"), COPY_MAGNET_ACTION_LISTENER, menu, allWithHash);
      PopupUtils.addMenuItem(tr("Copy Hash"), COPY_HASH_ACTION_LISTENER, menu, allWithHash);
      menu.add(createSearchAgainMenu(lines[0]));
    } else {
      SeasonalContentSearchSuggestion.attemptToAddSeasonalContentSearchSuggestion(
          null, menu, searchTokens);
      menu.add(new SkinMenuItem(new RepeatSearchAction()));
      menu.add(new JSeparator(JSeparator.HORIZONTAL));
      menu.add(new SkinMenuItem(new CloseTabAction()));
      menu.add(new SkinMenuItem(new CloseAllTabsAction()));
      menu.add(new SkinMenuItem(new CloseOtherTabsAction()));
      menu.add(new SkinMenuItem(new CloseTabsToTheRight()));
    }
    return (new SearchResultMenu(this)).addToMenu(menu, lines);
  }

  /** Returns a menu with a 'repeat search' and 'repeat search no clear' action. */
  private JMenu createSearchAgainMenu(SearchResultDataLine line) {
    JMenu menu = new SkinMenu(tr("Search More"));
    menu.add(new SkinMenuItem(new RepeatSearchAction()));
    if (line == null) {
      menu.setEnabled(isRepeatSearchEnabled());
      return menu;
    }
    menu.addSeparator();
    String keywords = QueryUtils.createQueryString(line.getFilename());
    SearchInformation info =
        SearchInformation.createKeywordSearch(keywords, null, MediaType.getAnyTypeMediaType());
    if (SearchMediator.validateInfo(info) == SearchMediator.QUERY_VALID) {
      SeasonalContentSearchSuggestion.attemptToAddSeasonalContentSearchSuggestion(
          menu, null, searchTokens);
      menu.add(new SkinMenuItem(new SearchAction(info, tr("Search for Keywords: {0}"))));
    }
    return menu;
  }

  /** Do not allow removal of rows. */
  public void removeSelection() {}

  /** Sets the appropriate buttons to be disabled. */
  public void handleNoSelection() {
    setButtonEnabled(SearchButtons.DOWNLOAD_BUTTON_INDEX, false);
    setButtonEnabled(SearchButtons.TORRENT_DETAILS_BUTTON_INDEX, false);
    setButtonEnabled(SearchButtons.STOP_SEARCH_BUTTON_INDEX, !isStopped());
  }

  /** Sets the appropriate buttons to be enabled. */
  public void handleSelection(int i) {
    setButtonEnabled(SearchButtons.DOWNLOAD_BUTTON_INDEX, true);
    setButtonEnabled(SearchButtons.STOP_SEARCH_BUTTON_INDEX, !isStopped());
    // Buy button only enabled for single selection.
    SearchResultDataLine[] allSelectedLines = getAllSelectedLines();
    setButtonEnabled(SearchButtons.TORRENT_DETAILS_BUTTON_INDEX, allSelectedLines.length == 1);
  }

  @Override
  public void handleMouseDoubleClick() {
    DOWNLOAD_LISTENER.actionPerformed(null);
  }

  /** Forwards the event to DOWNLOAD_LISTENER. */
  public void handleActionKey() {
    DOWNLOAD_LISTENER.actionPerformed(null);
  }

  /** Gets the query of the search. */
  String getQuery() {
    return SEARCH_INFO.getQuery();
  }

  /** Returns the title of the search. */
  String getTitle() {
    return SEARCH_INFO.getTitle();
  }

  /** Determines whether or not this panel is stopped. */
  boolean isStopped() {
    return stopped;
  }

  /**
   * Marks this search as stopped, after which results arriving late are not added (except cloud
   * results). In Lite performance mode, where results were being appended unsorted, it schedules
   * one final sort on the EDT.
   */
  public void stop() {
    boolean wasRunning = !stopped;
    stopped = true;
    if (wasRunning && PerformanceMode.isLite()) {
      // Lite added the results unsorted while they arrived: sort them once, after the ones
      // already queued for the EDT.
      GUIMediator.safeInvokeLater(this::resortNow);
    }
  }

  /**
   * Search results go to their sorted place as they arrive, re-ranking the table on every batch,
   * except in Lite while the search runs: there they are added at the end and sorted once when it
   * finishes (frostwire/frostwire#1555). Clicking a column header still sorts at any time.
   */
  @Override
  protected boolean sortsWhileAdding() {
    return super.sortsWhileAdding() && sortsLive(isStopped(), PerformanceMode.isLite());
  }

  static boolean sortsLive(boolean stopped, boolean lite) {
    return stopped || !lite;
  }

  /** Determines if this can be removed. */
  private boolean isKillable() {
    // the dummy panel has a null filter, and is the only one not killable
    return FILTER != null;
  }

  /**
   * Notification that a filter on this panel has changed.
   *
   * <p>Updates the data model with the new list, maintains the selection, and moves the viewport to
   * the first still visible selected row.
   *
   * <p>Note that the viewport moving cannot be done by just storing the first visible row, because
   * after the filters change, the row might not exist anymore. Thus, it is necessary to store all
   * visible rows and move to the first still-visible one.
   */
  void filterChanged(TableLineFilter<SearchResultDataLine> filter, int depth) {
    FILTER.setFilter(depth, filter);
    refilter();
  }

  /**
   * Installs a filter without rebuilding the table, so callers that set several filters at once can
   * rebuild a single time via {@link #refilter()}.
   */
  void setFilterQuietly(TableLineFilter<SearchResultDataLine> filter, int depth) {
    FILTER.setFilter(depth, filter);
  }

  /**
   * Rebuilds the table against the current filters, keeping the selection and viewport on the first
   * still-visible selected row.
   */
  private void refilter() {
    // store the selection & visible rows
    int[] rows = TABLE.getSelectedRows();
    SearchResultDataLine[] lines = new SearchResultDataLine[rows.length];
    List<SearchResultDataLine> inView = new LinkedList<>();
    for (int i = 0; i < rows.length; i++) {
      int row = rows[i];
      SearchResultDataLine line = DATA_MODEL.get(row);
      lines[i] = line;
      if (TABLE.isRowVisible(row)) inView.add(line);
    }
    // change the table.
    DATA_MODEL.filtersChanged();
    // reselect & move the viewpoint to the first still visible row.
    for (int i = 0; i < rows.length; i++) {
      SearchResultDataLine line = lines[i];
      int row = DATA_MODEL.getRow(line);
      if (row != -1) {
        TABLE.addRowSelectionInterval(row, row);
        if (inView != null && inView.contains(line)) {
          TABLE.ensureRowVisible(row);
          inView = null;
        }
      }
    }
    // update the tab count.
    SearchMediator.setTabDisplayCount(this);
  }

  int totalResults() {
    return DATA_MODEL.getTotalResults();
  }

  /**
   * Repaints the rows that show karma, and re-ranks them when the table is sorted by seeds, since
   * karma orders the distributed results there and loads after their rows were added. Runs on the
   * EDT when cached karma changes.
   */
  void karmaChanged() {
    DATA_MODEL.karmaChanged();
    if (DATA_MODEL.ranksByKarma() && sortsLive(isStopped(), PerformanceMode.isLite())) {
      forceResort();
    }
  }

  /**
   * Determines whether or not repeat search is currently enabled. Repeat search will be disabled
   * if, for example, the original search was performed too recently.
   *
   * @return `true` if the repeat search feature is currently enabled, otherwise `false`
   */
  private boolean isRepeatSearchEnabled() {
    return FILTER != null;
  }

  private void repeatSearch() {
    stopped = false;
    clearTable();
    addedHashes.clear();
    resetFilters();
    schemaBox.resetCounters();
    SearchMediator.setTabDisplayCount(this);
    SearchMediator.instance().repeatSearch(this, SEARCH_INFO);
    setButtonEnabled(SearchButtons.TORRENT_DETAILS_BUTTON_INDEX, false);
    setButtonEnabled(SearchButtons.STOP_SEARCH_BUTTON_INDEX, !isStopped());
  }

  private void resetFilters() {
    FILTER.reset();
    DATA_MODEL.setJunkFilter(null);
  }

  /** Returns true if this is responsible for results with the given GUID */
  boolean matches(long token) {
    return this.token == token;
  }

  /** Returns the search token this is responsible for. */
  long getToken() {
    return token;
  }

  /**
   * Gets all currently selected TableLines.
   *
   * @return empty array if no lines are selected.
   */
  SearchResultDataLine[] getAllSelectedLines() {
    int[] rows = TABLE.getSelectedRows();
    if (rows == null) return new SearchResultDataLine[0];
    SearchResultDataLine[] lines = new SearchResultDataLine[rows.length];
    for (int i = 0; i < rows.length; i++) lines[i] = DATA_MODEL.get(rows[i]);
    return lines;
  }

  /**
   * Sets extra values for non dummy ResultPanels. (Used for all tables that will have results.)
   *
   * <p>Currently: - Sorts the count column, if it is visible and real-time sorting is on. - Adds
   * listeners, so the filters can be displayed when necessary.
   */
  private void setupRealTable() {
    SearchTableColumns columns = DATA_MODEL.getColumns();
    LimeTableColumn countColumn = columns.getColumn(SearchTableColumns.COUNT_IDX);
    if (countColumn != null
        && SETTINGS.REAL_TIME_SORT.getValue()
        && TABLE.isColumnVisible(countColumn.getId())) {
      DATA_MODEL.sort(SearchTableColumns.COUNT_IDX); // ascending
      DATA_MODEL.sort(SearchTableColumns.COUNT_IDX); // descending
    }
  }

  private void setupMainPanelBase() {
    if (SearchSettings.ENABLE_SPAM_FILTER.getValue() && MAIN_PANEL != null) {
      MAIN_PANEL.add(createSchemaBox());
      MAIN_PANEL.add(getScrolledTablePane());
      addButtonRow();
    } else {
      super.setupMainPanel();
    }
  }

  @Override
  protected JComponent getScrolledTablePane() {
    if (TABLE_PANE != null) return TABLE_PANE;
    JPanel tablePane = new JPanel();
    tablePane.setLayout(new BoxLayout(tablePane, BoxLayout.LINE_AXIS));
    TABLE_PANE = tablePane;
    // Defer JScrollPane creation to avoid EDT violation
    // JScrollPane initialization triggers expensive Nimbus theme loading (>2 second EDT block)
    SwingUtilities.invokeLater(
        () -> {
          SCROLL_PANE = new JScrollPane(TABLE);
          SCROLL_PANE.setBorder(
              BorderFactory.createCompoundBorder(
                  BorderFactory.createEmptyBorder(2, 6, 0, 6), SCROLL_PANE.getBorder()));
          tablePane.add(SCROLL_PANE);
          scrollPaneSearchOptions = createSearchOptionsPanel();
          scrollPaneSearchOptions.setVisible(false); // put this in a configuration
          tablePane.add(scrollPaneSearchOptions);
          if (FILTER != null) {
            updateFiltersPanel();
          }
          tablePane.revalidate();
          tablePane.repaint();
        });
    return tablePane;
  }

  private JComponent createSchemaBox() {
    schemaBox = new SchemaBox(this);
    // The main panel's vertical BoxLayout hands spare height to every child that can grow. With
    // Search tools hidden the table asks for little, so this row must not grow past its buttons.
    JPanel panel =
        new JPanel() {
          @Override
          public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
          }
        };
    panel.setLayout(new BoxLayout(panel, BoxLayout.LINE_AXIS));
    panel.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeMediator.LIGHT_BORDER_COLOR));
    JToggleButton buttonOptions = new JToggleButton(tr("Search tools"));
    buttonOptions.setMargin(new Insets(4, 12, 4, 12));
    buttonOptions.setIcon(GUIMediator.getThemeImage("search_tools_left"));
    buttonOptions.setSelectedIcon(GUIMediator.getThemeImage("search_tools_right"));
    buttonOptions.addActionListener(
        e -> {
          // Creation of the options pane is deferred to the next EDT turn.
          if (scrollPaneSearchOptions == null) {
            buttonOptions.setSelected(false);
            return;
          }
          boolean visible = buttonOptions.isSelected();
          scrollPaneSearchOptions.setVisible(visible);
          if (visible) searchOptionsPanel.onOptionsPanelShown();
        });
    JSeparator sep = new JSeparator(SwingConstants.VERTICAL);
    sep.setMaximumSize(new Dimension(2, 100));
    panel.add(schemaBox);
    panel.add(Box.createHorizontalGlue());
    panel.add(sep);
    panel.add(Box.createHorizontalStrut(8));
    panel.add(buttonOptions);
    panel.add(Box.createHorizontalStrut(8));
    return panel;
  }

  /**
   * Restricts the media type selector of this tab to audio and video; see {@link
   * SchemaBox#showOnlyAudioVideoSchemaBox()}.
   */
  public void showOnlyAudioVideoSchemaBox() {
    schemaBox.showOnlyAudioVideoSchemaBox();
  }

  /** Selects the given media type button of this tab, which filters the table to that type. */
  public void selectMediaType(NamedMediaType namedMediaType) {
    schemaBox.selectMediaType(namedMediaType);
  }

  private JScrollPane createSearchOptionsPanel() {
    searchOptionsPanel = new SearchOptionsPanel(this);
    searchOptionsPanel.putClientProperty(
        ThemeMediator.SKIN_PROPERTY_DARK_BOX_BACKGROUND, Boolean.TRUE);
    JScrollPane sp = new JScrollPane(searchOptionsPanel);
    Border border =
        BorderFactory.createCompoundBorder(
            BorderFactory.createEmptyBorder(),
            BorderFactory.createMatteBorder(0, 1, 1, 0, ThemeMediator.LIGHT_BORDER_COLOR));
    sp.setBorder(border);
    sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
    Dimension d = new Dimension(284, 70000);
    sp.setPreferredSize(d);
    sp.setMaximumSize(d);
    return sp;
  }

  /** Overwritten */
  protected void setupMainPanel() {
    // MAIN_PANEL.add(createSecurityWarning()); //No warnings
    setupMainPanelBase();
  }

  /**
   * Creates layout for when there are no searches happening. Ads Slide Show panel Search field
   * Buttons at the bottom for support and android
   */
  private void setupFakeTable(MultimediaSlideshowPanel slideShowPanel) {
    MAIN_PANEL.removeAll();

    // fixes flickering!
    JPanel background =
        new JPanel() {
          public boolean isOptimizedDrawingEnabled() {
            return false;
          }
        };
    background.setOpaque(false);
    if (ThemeMediator.isDarkLafThemeOn()) {
      background.putClientProperty(ThemeMediator.SKIN_PROPERTY_DARK_BOX_BACKGROUND, Boolean.TRUE);
    }
    background.setLayout(new OverlayLayout(background));

    // Search Box
    GoogleSearchField searchBox = new GoogleSearchField();
    searchBox.setPrompt(
        I18n.tr(
            "Search something or paste a torrent URL, magnet URL or video page URL. (Search hints provided by Google)"));
    SearchField.applyModernStyle(searchBox, WELCOME_SEARCH_BOX_HEIGHT);

    // The link bar: Support FrostWire, then FrostWire Android, FrostWire CLI and Telluride CLI
    WelcomePanel centerPanel =
        createWelcomePanel(
            slideShowPanel,
            searchBox,
            createWelcomeLinks(
                url -> () -> GUIMediator.openURL(url), !OSUtils.isWindowsAppStoreInstall()));

    // Defer JScrollPane creation to avoid EDT violation during initialization
    JComponent table = getScrolledTablePane();
    table.setOpaque(false);
    background.add(table);
    MAIN_PANEL.add(background);
    SwingUtilities.invokeLater(
        () -> {
          background.add(createWelcomeScrollPane(centerPanel), 0); // Insert at the beginning
          background.revalidate();
          background.repaint();
        });
    addButtonRow();
  }

  /**
   * The welcome search box: 570px wide when there is room, shrinking to 280px so it never pushes
   * past the edge of a small (800x480) window.
   */
  static final String WELCOME_SEARCH_BOX_CONSTRAINTS = "center, w 280:570:570, growx 0";

  /** Target height of the welcome search box, the same as the header search box. */
  static final int WELCOME_SEARCH_BOX_HEIGHT = 38;

  /** Background of the welcome link bar; white text on it has a 5.5:1 contrast ratio. */
  static final Color WELCOME_BAR_BACKGROUND = new Color(26, 111, 160);

  /** The divider between two links of the welcome bar: white at 55% opacity. */
  static final Color WELCOME_BAR_DIVIDER = new Color(255, 255, 255, 140);

  /** Where Support FrostWire leads: the donation page. */
  static final String SUPPORT_URL = "https://www.frostwire.com/give";

  /** Where FrostWire Android leads: the Android page. */
  static final String ANDROID_URL = "https://www.frostwire.com/android";

  /** Where FrostWire CLI leads: its section of the downloads page. */
  static final String FROSTWIRE_CLI_URL = "https://www.frostwire.com/downloads#fw";

  /** Where Telluride CLI leads: its section of the downloads page. */
  static final String TELLURIDE_CLI_URL = "https://www.frostwire.com/downloads#telluride";

  static final Border WELCOME_LINK_BORDER = new EmptyBorder(5, 20, 5, 20);

  /** Same insets as {@link #WELCOME_LINK_BORDER}, drawn with a white focus ring. */
  static final Border WELCOME_LINK_FOCUSED_BORDER =
      BorderFactory.createCompoundBorder(
          BorderFactory.createLineBorder(Color.WHITE, 2), new EmptyBorder(3, 18, 3, 18));

  /** Action map key of the keyboard action that opens a welcome link. */
  static final String WELCOME_LINK_OPEN = "welcomeLinkOpen";

  /**
   * Scrolls a welcome control into view when it gets the keyboard focus, and rings focused links.
   */
  static final FocusListener WELCOME_FOCUS =
      new FocusAdapter() {
        @Override
        public void focusGained(FocusEvent e) {
          JComponent c = (JComponent) e.getComponent();
          if (c instanceof JLabel) {
            c.setBorder(WELCOME_LINK_FOCUSED_BORDER);
          }
          // Ask the parent: JTextField overrides scrollRectToVisible to scroll its own text, so
          // calling it on the field would never move the enclosing viewport.
          if (c.getParent() instanceof JComponent parent) {
            parent.scrollRectToVisible(c.getBounds());
          } else {
            c.scrollRectToVisible(new Rectangle(c.getWidth(), c.getHeight()));
          }
        }

        @Override
        public void focusLost(FocusEvent e) {
          if (e.getComponent() instanceof JLabel) {
            ((JLabel) e.getComponent()).setBorder(WELCOME_LINK_BORDER);
          }
        }
      };

  /**
   * Lays out the welcome screen: the slideshow, the search box under it and, docked at the bottom,
   * one bar with {@code links} from the left, a divider between two links. Call on the EDT.
   */
  static WelcomePanel createWelcomePanel(
      Component slideshow, JComponent searchBox, List<? extends JComponent> links) {
    WelcomePanel centerPanel = new WelcomePanel();
    centerPanel.add(slideshow, "center");
    searchBox.addFocusListener(WELCOME_FOCUS);
    centerPanel.add(searchBox, WELCOME_SEARCH_BOX_CONSTRAINTS);
    centerPanel.searchBox = searchBox;
    JPanel bar = new JPanel(new MigLayout("ins 0, gap 0, fillx", "", "[fill]"));
    bar.setOpaque(true);
    bar.setBackground(WELCOME_BAR_BACKGROUND);
    for (int i = 0; i < links.size(); i++) {
      if (i > 0) {
        bar.add(welcomeBarDivider());
      }
      bar.add(links.get(i));
    }
    bar.add(Box.createHorizontalGlue(), "pushx, growx");
    centerPanel.add(bar, "south");
    return centerPanel;
  }

  /** A thin, decorative divider between two links of the welcome bar. */
  private static JLabel welcomeBarDivider() {
    JLabel divider = new JLabel("|");
    divider.setForeground(WELCOME_BAR_DIVIDER);
    divider.setBorder(new EmptyBorder(5, 0, 5, 0));
    divider.setFocusable(false);
    return divider;
  }

  /**
   * The welcome bar's links, left to right: Support FrostWire with a heart, FrostWire Android (left
   * out when {@code withAndroid} is false, as in the Microsoft Store build), FrostWire CLI and
   * Telluride CLI. {@code opener} turns a link's URL into what clicking it runs.
   */
  static List<JLabel> createWelcomeLinks(Function<String, Runnable> opener, boolean withAndroid) {
    List<JLabel> links = new ArrayList<>();
    JLabel support =
        welcomeLink(tr("Support FrostWire"), WELCOME_BAR_BACKGROUND, opener.apply(SUPPORT_URL));
    support.setIcon(HeartIcon.filled(14));
    support.setIconTextGap(6);
    links.add(support);
    if (withAndroid) {
      links.add(
          welcomeLink(tr("FrostWire Android"), WELCOME_BAR_BACKGROUND, opener.apply(ANDROID_URL)));
    }
    links.add(
        welcomeLink(tr("FrostWire CLI"), WELCOME_BAR_BACKGROUND, opener.apply(FROSTWIRE_CLI_URL)));
    links.add(
        welcomeLink(tr("Telluride CLI"), WELCOME_BAR_BACKGROUND, opener.apply(TELLURIDE_CLI_URL)));
    return links;
  }

  /**
   * Wraps the welcome screen in a transparent scroll pane that shows scroll bars only when the
   * window is too small for it. Creating a JScrollPane can be slow on first use, so startup calls
   * this from a deferred EDT task.
   */
  static JScrollPane createWelcomeScrollPane(WelcomePanel centerPanel) {
    JScrollPane scrollPane = new JScrollPane(centerPanel);
    scrollPane.setOpaque(false);
    scrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
    scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
    scrollPane.getViewport().setOpaque(false);
    scrollPane.getViewport().setBackground(Color.WHITE);
    scrollPane.setBorder(BorderFactory.createEmptyBorder(28, 10, 4, 10));
    return scrollPane;
  }

  /**
   * The welcome screen's content. It follows the viewport's width down to its minimum width, so the
   * search box and links shrink first, and fills the viewport's height when it fits; below those
   * sizes the scroll pane scrolls it instead of clipping it.
   */
  static final class WelcomePanel extends JPanel implements Scrollable {
    private static final int UNIT_INCREMENT = 16;

    /** Space kept free on each side of the search box when it is narrowed to the viewport. */
    private static final int SEARCH_BOX_VIEWPORT_MARGIN = 8;

    /**
     * Narrowest and widest search box, as in {@link
     * SearchResultMediator#WELCOME_SEARCH_BOX_CONSTRAINTS}.
     */
    private static final int SEARCH_BOX_MIN_WIDTH = 280;

    private static final int SEARCH_BOX_MAX_WIDTH = 570;

    /** The welcome search box, kept within the visible width; {@code null} until it is added. */
    private JComponent searchBox;

    WelcomePanel() {
      super(new MigLayout("fill, wrap"));
      setOpaque(false);
    }

    /**
     * Lays the panel out, then narrows the search box to the viewport's visible width (never below
     * 280px), centered where the layout put it. When the slides make the panel wider than the
     * viewport, the whole box then fits on screen and focusing it scrolls all of it into view.
     */
    @Override
    public void doLayout() {
      super.doLayout();
      JComponent box = searchBox;
      Container parent = SwingUtilities.getUnwrappedParent(this);
      if (box == null || box.getParent() != this || !(parent instanceof JViewport)) {
        return;
      }
      int visible = parent.getWidth() - 2 * SEARCH_BOX_VIEWPORT_MARGIN;
      int target = Math.max(SEARCH_BOX_MIN_WIDTH, Math.min(SEARCH_BOX_MAX_WIDTH, visible));
      int width = box.getWidth();
      if (width > target) {
        box.setBounds(box.getX() + (width - target) / 2, box.getY(), target, box.getHeight());
      }
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
      return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
      return UNIT_INCREMENT;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
      int extent = orientation == SwingConstants.VERTICAL ? visibleRect.height : visibleRect.width;
      return Math.max(UNIT_INCREMENT, extent - UNIT_INCREMENT);
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
      Container parent = SwingUtilities.getUnwrappedParent(this);
      return parent instanceof JViewport && parent.getWidth() >= getMinimumSize().width;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
      Container parent = SwingUtilities.getUnwrappedParent(this);
      return parent instanceof JViewport && parent.getHeight() >= getPreferredSize().height;
    }
  }

  /**
   * A colored welcome-screen link that shows a hand cursor and opens {@code url} when clicked. Its
   * own background keeps it readable on every theme.
   */
  static JLabel welcomeLink(String text, Color background, String url) {
    return welcomeLink(text, background, () -> GUIMediator.openURL(url));
  }

  /**
   * A colored welcome-screen link that runs {@code open} when clicked, or when Enter or Space is
   * pressed while it has the keyboard focus. Tab reaches it, and a white ring shows its focus.
   */
  static JLabel welcomeLink(String text, Color background, Runnable open) {
    JLabel link = new JLabel(text);
    link.setBackground(background);
    link.setForeground(Color.WHITE);
    link.setOpaque(true);
    link.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    // Defer font loading to avoid EDT violation
    SwingUtilities.invokeLater(() -> link.setFont(PlatformFonts.sansSerif(Font.BOLD, 12)));
    link.setBorder(WELCOME_LINK_BORDER);
    link.setFocusable(true);
    link.getAccessibleContext().setAccessibleName(text);
    link.addFocusListener(WELCOME_FOCUS);
    link.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            open.run();
          }
        });
    InputMap keys = link.getInputMap(JComponent.WHEN_FOCUSED);
    keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), WELCOME_LINK_OPEN);
    keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), WELCOME_LINK_OPEN);
    link.getActionMap()
        .put(
            WELCOME_LINK_OPEN,
            new javax.swing.AbstractAction() {
              @Override
              public void actionPerformed(ActionEvent e) {
                open.run();
              }
            });
    return link;
  }

  /** Adds the button row and the Spam Button */
  private void addButtonRow() {
    if (BUTTON_ROW != null) {
      SOUTH_PANEL = Box.createVerticalBox();
      SOUTH_PANEL.setOpaque(false);
      SOUTH_PANEL.add(Box.createVerticalStrut(GUIConstants.SEPARATOR));
      JPanel buttonPanel = new JPanel();
      buttonPanel.setLayout(new GridBagLayout());
      GridBagConstraints gbc = new GridBagConstraints();
      gbc.gridx = 1;
      gbc.gridy = 0;
      gbc.anchor = GridBagConstraints.CENTER;
      gbc.fill = GridBagConstraints.NONE;
      gbc.gridwidth = GridBagConstraints.RELATIVE;
      gbc.weightx = 1;
      buttonPanel.add(BUTTON_ROW, gbc);
      buttonPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
      SOUTH_PANEL.add(buttonPanel);
      MAIN_PANEL.add(SOUTH_PANEL);
    }
  }

  /**
   * Called when the tab is closed (after {@link SearchMediator} stops the search); there is nothing
   * to release, so it does nothing.
   */
  public void cleanup() {}

  /**
   * Shows or hides the in-progress animation on this tab's title and enables the stop button only
   * while the search is active.
   *
   * @param active {@code true} while the search is running
   */
  public void updateSearchIcon(boolean active) {
    SearchMediator.getSearchResultDisplayer().updateSearchIcon(this, active);
    setButtonEnabled(SearchButtons.STOP_SEARCH_BUTTON_INDEX, active);
  }

  List<String> getSearchTokens() {
    return searchTokens;
  }

  void updateFiltersPanel() {
    applyPanelFilters(false);
  }

  void resetFiltersPanel() {
    applyPanelFilters(true);
  }

  /**
   * Re-applies the media-type, engine and general filters and rebuilds the table once. Runs on
   * every tab switch, so it must not rebuild per filter: large result sets made that a multi-second
   * EDT stall.
   */
  private void applyPanelFilters(boolean reset) {
    schemaBox.applyFilters();
    if (searchOptionsPanel != null) {
      if (reset) {
        searchOptionsPanel.resetFilters();
      }
      searchOptionsPanel.updateFilters();
    }
    refilter();
  }

  @Override
  public void add(UISearchResult o, int index) {
    String hash = o.getHash();
    if (hash != null && !hash.isEmpty() && !addedHashes.add(hash.toLowerCase(Locale.ROOT))) {
      // A duplicate keeps one row; a distributed peer's copy takes it over, because only that
      // copy names the peer the finished download endorses.
      DATA_MODEL.preferDistributedSource(hash, o);
      return;
    }
    super.add(o, index);
    schemaBox.updateCounters(o);
  }

  private final class RepeatSearchAction extends AbstractAction {
    RepeatSearchAction() {
      putValue(Action.NAME, SearchMediator.REPEAT_SEARCH_STRING);
      setEnabled(isRepeatSearchEnabled());
    }

    public void actionPerformed(ActionEvent e) {
      repeatSearch();
    }
  }

  private static final class CloseTabAction extends AbstractAction {
    CloseTabAction() {
      putValue(Action.NAME, SearchMediator.CLOSE_TAB_STRING);
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      SearchMediator.getSearchResultDisplayer().closeCurrentTab();
    }
  }

  private static final class CloseAllTabsAction extends AbstractAction {
    CloseAllTabsAction() {
      putValue(Action.NAME, SearchMediator.CLOSE_ALL_TABS);
      setEnabled(SearchMediator.getSearchResultDisplayer().tabCount() > 0);
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      SearchMediator.getSearchResultDisplayer().closeAllTabs();
    }
  }

  private static final class CloseOtherTabsAction extends AbstractAction {
    CloseOtherTabsAction() {
      putValue(Action.NAME, SearchMediator.CLOSE_OTHER_TABS_STRING);
      setEnabled(SearchMediator.getSearchResultDisplayer().tabCount() > 1);
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      SearchMediator.getSearchResultDisplayer().closeOtherTabs();
    }
  }

  private static final class CloseTabsToTheRight extends AbstractAction {
    CloseTabsToTheRight() {
      putValue(Action.NAME, SearchMediator.CLOSE_TABS_TO_THE_RIGHT);
      final SearchResultDisplayer searchResultDisplayer = SearchMediator.getSearchResultDisplayer();
      setEnabled(searchResultDisplayer.currentTabIndex() < (searchResultDisplayer.tabCount() - 1));
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      final SearchResultDisplayer searchResultDisplayer = SearchMediator.getSearchResultDisplayer();
      int tabsToRemove =
          searchResultDisplayer.tabCount() - searchResultDisplayer.currentTabIndex() - 1;
      while (tabsToRemove > 0) {
        searchResultDisplayer.closeTabAt(searchResultDisplayer.currentTabIndex() + 1);
        tabsToRemove--;
      }
    }
  }
}
