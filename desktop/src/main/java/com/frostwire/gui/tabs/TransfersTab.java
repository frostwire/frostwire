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

package com.frostwire.gui.tabs;

import com.frostwire.gui.bittorrent.*;
import com.frostwire.gui.components.transfers.TransferDetailComponent;
import com.frostwire.gui.theme.PlatformFonts;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.settings.UISettings;
import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
import javax.swing.border.CompoundBorder;
import net.miginfocom.swing.MigLayout;

/**
 * The Transfers tab: a title, a text filter, the All, Downloading, Seeding and Finished toggle
 * buttons, the transfers table and, when the search/transfers split view is off, a detail pane
 * shown under the table for the selected torrent. UI work runs on the EDT.
 *
 * @author gubatron
 * @author aldenml
 */
public final class TransfersTab extends AbstractTab {
  /**
   * Placeholder shown in the filter box while it is empty and unfocused; the box also treats this
   * text as "no filter".
   */
  public static final String FILTER_TEXT_HINT = I18n.tr("filter transfers here");

  private final BTDownloadMediator downloadMediator; // holds the JTable
  private final boolean dedicatedTransfersTabAvailable;

  /** Visible only on non search/transfer split mode and upon a Torrent Download selection. */
  private JSplitPane transferDetailSplitter;

  private TransferDetailComponent transferDetailComponent;
  // it will be a reference to the download mediator above who is the one interested.
  private TransfersFilterModeListener transfersFilterModeListener;
  private JToggleButton filterAllButton;
  private JToggleButton filterDownloadingButton;
  private JToggleButton filterSeedingButton;
  private JToggleButton filterFinishedButton;
  private JPanel mainComponent;
  private JTextArea filterText;
  private int lastSplitterLocationWithDetailsVisible = -1;

  /**
   * Creates the tab and builds its components, so call it on the EDT.
   *
   * @param downloadMediator owns the transfers table and receives the filter and selection events
   */
  public TransfersTab(BTDownloadMediator downloadMediator) {
    super(I18n.tr("Transfers"), I18n.tr("Transfers tab description goes here."), "transfers_tab");
    dedicatedTransfersTabAvailable = !UISettings.UI_SEARCH_TRANSFERS_SPLIT_VIEW.getValue();
    this.downloadMediator = downloadMediator;
    initComponents();
  }

  /**
   * Switches to the given filter by clicking its toggle button, which also notifies the filter
   * listener. Safe from any thread: the click is posted to the EDT.
   *
   * @param mode the filter to select
   */
  public void showTransfers(FilterMode mode) {
    // Defer doClick() to avoid EDT violation when called from background threads
    SwingUtilities.invokeLater(
        () -> {
          if (mode == FilterMode.ALL) {
            filterAllButton.doClick();
          } else if (mode == FilterMode.DOWNLOADING) {
            filterDownloadingButton.doClick();
          } else if (mode == FilterMode.FINISHED) {
            filterFinishedButton.doClick();
          } else if (mode == FilterMode.SEEDING) {
            filterSeedingButton.doClick();
          }
        });
  }

  private void initComponents() {
    mainComponent = new JPanel(new MigLayout("fill, insets 6px 0px 0px 0px, gap 0", "[][][grow]"));
    // removed last parameter: rowConstraints="[][grow]"
    // it was causing the entire transfer tab not to grow vertically on bigger screens
    // Transfers [ text filter]           [filter buttons] row
    mainComponent.add(new JLabel(I18n.tr("Transfers")), "h 30!, gapleft 10px, left");
    mainComponent.add(createTextFilterComponent(), "w 200!, h 30!, gapleft 5px, center, shrink");
    mainComponent.add(createFilterToggleButtons(), "w 500!, h 30!, pad 2 0 0 0, right, wrap");
    if (dedicatedTransfersTabAvailable) {
      transferDetailSplitter = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
      transferDetailSplitter.setDividerLocation(270);
      transferDetailSplitter.setResizeWeight(1); // Top component gets all the weight
      JComponent transfersComponent = downloadMediator.getComponent();
      transfersComponent.setMinimumSize(new Dimension(100, 200));
      transferDetailSplitter.add(transfersComponent);
      transferDetailComponent =
          new TransferDetailComponent(
              new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                  downloadMediator.clearSelection();
                }
              });
      transferDetailSplitter.add(transferDetailComponent);
      mainComponent.add(
          transferDetailSplitter,
          "cell 0 1 3 1, grow, pushy, hmax 10000px, wrap"); // "cell <column> <row> <width>
      // <height>"
    } else {
      mainComponent.add(
          downloadMediator.getComponent(),
          "cell 0 1 3 1, grow, pushy, wrap"); // "cell <column> <row> <width> <height>"
    }
    setTransfersFilterModeListener(downloadMediator);
    downloadMediator.setBTDownloadSelectionListener(new TransferTableSelectionListener());
    // Detect when the Transfers tab becomes visible and show details for any pre-selected torrent.
    // The selection listener above only fires on selection CHANGES. If a torrent was auto-selected
    // while another tab was active, no event ever reached us. We must re-check when this tab shows.
    mainComponent.addHierarchyListener(
        e -> {
          if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0
              && mainComponent.isShowing()) {
            BTDownload[] preSelected = downloadMediator.getSelectedDownloaders();
            if (preSelected.length == 1
                && preSelected[0] instanceof BittorrentDownload bittorrentDownload) {
              showTransferDetailsComponent(bittorrentDownload);
            }
          }
        });
  }

  private void hideTransferDetailsComponent() {
    if (!dedicatedTransfersTabAvailable) {
      return;
    }
    lastSplitterLocationWithDetailsVisible = transferDetailSplitter.getDividerLocation();
    transferDetailComponent.setVisible(false);
  }

  /**
   * @return true when the details panel was hidden and has just been opened, the only time the
   *     split needs a new layout; refreshing a panel that is already open changes no sizes
   */
  private boolean showTransferDetailsComponent(BittorrentDownload selected) {
    if (!dedicatedTransfersTabAvailable) {
      return false;
    }
    boolean transferDetailComponentWasAlreadyVisible = transferDetailComponent.isVisible();
    transferDetailComponent.setVisible(true);
    transferDetailComponent.updateData(selected);
    if (!transferDetailComponentWasAlreadyVisible) {
      placeDetailsDivider(
          transferDetailSplitter,
          transferDetailSplitter.getParent(),
          location -> lastSplitterLocationWithDetailsVisible = location);
    }
    return !transferDetailComponentWasAlreadyVisible;
  }

  /**
   * Where the divider goes when the details open, for a parent this tall: the transfers get two
   * thirds, or all but 500 px on a tall window.
   */
  static int detailsDividerLocation(int parentHeight) {
    return parentHeight > 800 ? parentHeight - 500 : 2 * parentHeight / 3;
  }

  /**
   * Places the divider from the parent's height, once the parent has one. The Transfers tab is
   * added to the window the first time it is shown, and a transfer selected at startup opened the
   * details right then, before the tab was laid out: the parent's height was 0, so the divider went
   * to 0 and the details covered the transfers (frostwire/frostwire#1548).
   */
  static void placeDetailsDivider(
      JSplitPane splitter, Container parent, java.util.function.IntConsumer placed) {
    if (parent.getHeight() > 0) {
      int location = detailsDividerLocation(parent.getHeight());
      splitter.setDividerLocation(location);
      placed.accept(location);
      return;
    }
    parent.addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent e) {
            if (parent.getHeight() > 0) {
              parent.removeComponentListener(this);
              int location = detailsDividerLocation(parent.getHeight());
              splitter.setDividerLocation(location);
              placed.accept(location);
            }
          }
        });
  }

  private void setTransfersFilterModeListener(
      TransfersFilterModeListener transfersFilterModeListener) {
    this.transfersFilterModeListener = transfersFilterModeListener;
  }

  private JTextArea createTextFilterComponent() {
    filterText = new JTextArea();
    filterText.setEditable(true);
    // Defer heavy initialization to avoid EDT violation
    SwingUtilities.invokeLater(
        () -> {
          filterText.setText(FILTER_TEXT_HINT);
          filterText.setFont(PlatformFonts.sansSerif(Font.PLAIN, 12));
          filterText.setForeground(Color.GRAY);
          filterText.addMouseListener(new TextFilterMouseAdapter());
          filterText.addKeyListener(new TextFilterKeyAdapter());
          filterText.addFocusListener(new TextFilterFocusAdapter());
          filterText.selectAll();
          final CompoundBorder compoundBorder =
              BorderFactory.createCompoundBorder(
                  filterText.getBorder(), BorderFactory.createEmptyBorder(4, 2, 2, 2));
          filterText.setBorder(compoundBorder);
        });
    return filterText;
  }

  private JPanel createFilterToggleButtons() {
    JPanel filterButtonsContainer = new JPanel(new MigLayout("align right, ins 0 0 0 8"));
    ButtonGroup filterGroup = new ButtonGroup();
    filterAllButton = new JToggleButton(I18n.tr("All"), true);
    filterDownloadingButton = new JToggleButton(I18n.tr("Downloading"), false);
    filterSeedingButton = new JToggleButton(I18n.tr("Seeding"), false);
    filterFinishedButton = new JToggleButton(I18n.tr("Finished"), false);
    filterAllButton.addActionListener(new OnFilterButtonToggledListener(FilterMode.ALL));
    filterDownloadingButton.addActionListener(
        new OnFilterButtonToggledListener(FilterMode.DOWNLOADING));
    filterSeedingButton.addActionListener(new OnFilterButtonToggledListener(FilterMode.SEEDING));
    filterFinishedButton.addActionListener(new OnFilterButtonToggledListener(FilterMode.FINISHED));
    final Font smallFont = PlatformFonts.sansSerif(Font.PLAIN, 12);
    final Dimension buttonDimension = new Dimension(115, 28);
    applyFontAndDimensionToButtons(
        smallFont,
        buttonDimension,
        filterAllButton,
        filterDownloadingButton,
        filterSeedingButton,
        filterFinishedButton);
    filterGroup.add(filterAllButton);
    filterGroup.add(filterDownloadingButton);
    filterGroup.add(filterSeedingButton);
    filterGroup.add(filterFinishedButton);
    filterButtonsContainer.add(filterAllButton);
    filterButtonsContainer.add(filterDownloadingButton);
    filterButtonsContainer.add(filterSeedingButton);
    filterButtonsContainer.add(filterFinishedButton);
    return filterButtonsContainer;
  }

  private void applyFontAndDimensionToButtons(
      Font font, Dimension dimension, JComponent... buttons) {
    for (JComponent button : buttons) {
      button.setFont(font);
      button.setMinimumSize(dimension);
      button.setMaximumSize(dimension);
      button.setPreferredSize(dimension);
    }
  }

  /** Returns the tab's main panel. */
  public JComponent getComponent() {
    return mainComponent;
  }

  private void onTextFilterKeyTyped() {
    final String text = filterText.getText();
    if (text.isEmpty()) {
      restoreFilterTextHint();
    } else {
      filterText.setForeground(Color.BLACK);
    }
    if (transfersFilterModeListener != null) {
      transfersFilterModeListener.onFilterUpdate(text);
    }
  }

  private void clearFilterTextHint() {
    if (filterText.getText().equals(FILTER_TEXT_HINT)) {
      filterText.setText("");
      filterText.setForeground(Color.BLACK);
    }
  }

  private void restoreFilterTextHint() {
    filterText.setText(FILTER_TEXT_HINT);
    filterText.setForeground(Color.GRAY);
    filterText.selectAll();
  }

  private void onFilterTextFocusLost() {
    if (filterText.getText().isEmpty()) {
      restoreFilterTextHint();
    }
  }

  /** Which transfers the table shows. */
  public enum FilterMode {
    /** Every transfer. */
    ALL,
    /** Transfers that are still downloading. */
    DOWNLOADING,
    /** Transfers that finished downloading and are seeding. */
    SEEDING,
    /** Transfers that have finished. */
    FINISHED
  }

  /** Receives the filter changes made in the Transfers tab. */
  public interface TransfersFilterModeListener {
    /**
     * Called when a filter toggle button is pressed.
     *
     * @param mode the selected filter
     * @param searchKeywords the text in the filter box at that time
     */
    void onFilterUpdate(FilterMode mode, String searchKeywords);

    /**
     * Called on each key press in the filter box.
     *
     * @param searchKeywords the current text of the box, including the placeholder text when it is
     *     showing
     */
    void onFilterUpdate(String searchKeywords);
  }

  private class TransferTableSelectionListener
      implements BTDownloadMediator.BTDownloadSelectionListener {
    /**
     * @param selected null if nothing has been selected, a BTDownload otherwise
     */
    @Override
    public void onTransferSelected(BTDownload selected) {
      if (!dedicatedTransfersTabAvailable) {
        hideTransferDetailsComponent();
        return;
      }
      if (selected == null
          || selected instanceof SoundcloudDownload
          || selected instanceof HttpDownload
          || selected instanceof TorrentFetcherDownload) {
        hideTransferDetailsComponent();
      } else if (selected instanceof BittorrentDownload bittorrentDownload) {
        // Opening the details panel shrinks the table above it and can cover the selected row, so
        // lay the split out now and then scroll to the row. safeInvokeLater runs right away on the
        // EDT, so deferring the scroll through it scrolled before the table shrank. When the panel
        // was already open (a finishing transfer re-selects its row) nothing resized, and
        // validating the split cost 320 ms of EDT CPU (Icebase #90055439c0c4).
        if (showTransferDetailsComponent(bittorrentDownload)) {
          transferDetailSplitter.validate();
        }
        downloadMediator.ensureDownloadVisible(bittorrentDownload);
      }
    }
  }

  private class TextFilterMouseAdapter extends MouseAdapter {
    @Override
    public void mouseClicked(MouseEvent e) {
      clearFilterTextHint();
    }

    @Override
    public void mousePressed(MouseEvent e) {
      clearFilterTextHint();
    }
  }

  private class TextFilterKeyAdapter extends KeyAdapter {
    @Override
    public void keyPressed(KeyEvent e) {
      onTextFilterKeyTyped();
    }

    @Override
    public void keyReleased(KeyEvent e) {
      onTextFilterKeyTyped();
    }
  }

  private class TextFilterFocusAdapter extends FocusAdapter {
    @Override
    public void focusLost(FocusEvent e) {
      onFilterTextFocusLost();
    }
  }

  private class OnFilterButtonToggledListener implements ActionListener {
    private final FilterMode filterMode;

    OnFilterButtonToggledListener(FilterMode filterMode) {
      this.filterMode = filterMode;
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      if (transfersFilterModeListener != null) {
        filterText.setText("");
        transfersFilterModeListener.onFilterUpdate(filterMode, filterText.getText());
      }
    }
  }
}
