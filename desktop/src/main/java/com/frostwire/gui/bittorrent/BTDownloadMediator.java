/*
 *     Created by Angel Leon (@gubatron)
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

package com.frostwire.gui.bittorrent;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.PaymentOptions;
import com.frostwire.bittorrent.TorrentNetworkMode;
import com.frostwire.gui.bittorrent.BTDownloadActions.PlaySingleMediaFileAction;
import com.frostwire.gui.components.slides.Slide;
import com.frostwire.gui.components.transfers.TransferDetailFiles;
import com.frostwire.gui.filters.TableLineFilter;
import com.frostwire.gui.library.LibraryFilesTableMediator;
import com.frostwire.gui.library.LibraryMediator;
import com.frostwire.gui.library.LibraryUtils;
import com.frostwire.gui.tabs.TransfersTab;
import com.frostwire.gui.theme.SkinMenu;
import com.frostwire.gui.theme.SkinMenuItem;
import com.frostwire.gui.theme.SkinPopupMenu;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.mp4.Mp4Demuxer;
import com.frostwire.mp4.Mp4Info;
import com.frostwire.search.relay.KarmaChainWriter;
import com.frostwire.search.soundcloud.SoundcloudSearchResult;
import com.frostwire.search.soundcloud.SoundcloudUtils;
import com.frostwire.search.torrent.TorrentItemSearchResult;
import com.frostwire.search.torrent.TorrentSearchResult;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.Hex;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.Logger;
import com.frostwire.util.PlaybackUtil;
import com.frostwire.util.http.HttpClient;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.PaddedPanel;
import com.limegroup.gnutella.gui.VPNDropGuard;
import com.limegroup.gnutella.gui.actions.LimeAction;
import com.limegroup.gnutella.gui.dnd.DNDUtils;
import com.limegroup.gnutella.gui.search.GenericCellEditor;
import com.limegroup.gnutella.gui.tables.AbstractTableMediator;
import com.limegroup.gnutella.gui.tables.LimeJTable;
import com.limegroup.gnutella.gui.tables.LimeTableColumn;
import com.limegroup.gnutella.gui.tables.TableSettings;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.gui.util.CoalescingGate;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import com.limegroup.gnutella.settings.BittorrentSettings;
import com.limegroup.gnutella.settings.QuestionsHandler;
import com.limegroup.gnutella.settings.SharingSettings;
import com.limegroup.gnutella.settings.TablesHandlerSettings;
import com.limegroup.gnutella.util.FrostWireUtils;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.*;
import org.apache.commons.io.FilenameUtils;

/**
 * This class acts as a mediator between all the components of the download window. It also
 * constructs all the download window components.
 *
 * @author gubatron
 * @author aldenml
 */
public final class BTDownloadMediator
    extends AbstractTableMediator<BTDownloadRowFilteredModel, BTDownloadDataLine, BTDownload>
    implements TransfersTab.TransfersFilterModeListener {
  /** Minimum height, in pixels, of the Transfers table's panel. */
  public static final int MIN_HEIGHT = 150;

  private static final Logger LOG = Logger.getLogger(BTDownloadMediator.class);

  /** Instance, for singleton access */
  private static BTDownloadMediator INSTANCE;

  private BTDownloadSelectionListener transferTabSelectionListener;

  /** Variables so only one ActionListener needs to be created for both the buttons & popup menu. */
  private Action retryAction;

  private Action removeAction;
  private Action removeYouTubeAction;
  private Action resumeAction;
  private Action pauseAction;
  private Action exploreAction;
  private Action copyMagnetAction;
  private Action copyHashAction;
  private Action shareTorrentAction;
  private Action showInLibraryAction;
  private Action clearInactiveAction;
  private TransfersFilter transfersFilter;
  private PlaySingleMediaFileAction playSingleMediaFileAction;
  private Action endorseSourcePeerAction;

  private final CoalescingGate clearableScanGate = new CoalescingGate();
  // coalesce selection updates; only last result applies
  private final AtomicInteger selectionSeq = new AtomicInteger();
  private final AtomicInteger endorseSeq = new AtomicInteger();

  /**
   * Constructs all of the elements of the download window, including the table, the buttons, etc.
   */
  private BTDownloadMediator() {
    super("DOWNLOAD_TABLE");
    TABLE.setRowHeight(30);
    GUIMediator.addRefreshListener(this);
    BackgroundQueuedExecutorService.schedule(this::restoreSorting);
  }

  /** Returns the singleton mediator, creating it (and the Transfers table) on first use. */
  public static synchronized BTDownloadMediator instance() {
    if (INSTANCE == null) {
      INSTANCE = new BTDownloadMediator();
    }
    return INSTANCE;
  }

  private static boolean isActive(BTDownload dl) {
    if (dl == null) {
      return false;
    }
    final TransferState state = dl.getState();
    return state == TransferState.CHECKING
        || state == TransferState.DOWNLOADING
        || state == TransferState.DOWNLOADING_METADATA
        || state == TransferState.DOWNLOADING_TORRENT
        || state == TransferState.SEEDING
        || state == TransferState.UPLOADING;
  }

  /**
   * Selects the row of the given transfer and scrolls it into view. Does nothing when the transfer
   * is null or has no row. Touches the table directly, so call it on the EDT.
   *
   * @param lastSelectedDownload the transfer to select, may be null
   */
  public void selectBTDownload(BTDownload lastSelectedDownload) {
    if (lastSelectedDownload == null) {
      return;
    }
    BTDownloadDataLine btDownloadDataLine = DATA_MODEL.get(lastSelectedDownload);
    if (btDownloadDataLine == null) {
      return;
    }
    int row = DATA_MODEL.getRow(btDownloadDataLine);
    if (row == -1) {
      return;
    }
    TABLE.setSelectedRow(row);
    TABLE.ensureRowVisible(row);
  }

  /**
   * Scrolls the table so the given transfer's row is visible, without changing the selection. Does
   * nothing when the transfer is null or has no row. Touches the table directly, so call it on the
   * EDT.
   *
   * @param download the transfer to reveal, may be null
   */
  public void ensureDownloadVisible(BTDownload download) {
    if (download == null) {
      return;
    }
    BTDownloadDataLine btDownloadDataLine = DATA_MODEL.get(download);
    if (btDownloadDataLine == null) {
      return;
    }
    int row = DATA_MODEL.getRow(btDownloadDataLine);
    if (row == -1) {
      return;
    }
    TABLE.validate();
    TABLE.ensureRowVisible(row);
  }

  /** Overridden to have different default values for tooltips. */
  protected void buildSettings() {
    SETTINGS =
        new TableSettings(ID) {
          public boolean getDefaultTooltips() {
            return false;
          }
        };
  }

  /** Sets up drag and drop for the table. */
  protected void setupDragAndDrop() {
    DNDUtils.enableDrag(TABLE);
    TABLE.setTransferHandler(new BTDownloadTransferHandler());
  }

  @Override
  protected void buildListeners() {
    super.buildListeners();
    // YUP, if you try to do this by overriding super.addActions() you will get a crash
    // it's easier to just leave this here, let it go. :) -gubatron Mon Jun 18th 2018
    clearInactiveAction = BTDownloadActions.CLEAR_INACTIVE_ACTION;
    retryAction = BTDownloadActions.RETRY_ACTION;
    removeAction = BTDownloadActions.REMOVE_ACTION;
    removeYouTubeAction = BTDownloadActions.REMOVE_YOUTUBE_ACTION;
    resumeAction = BTDownloadActions.RESUME_ACTION;
    pauseAction = BTDownloadActions.PAUSE_ACTION;
    exploreAction = BTDownloadActions.EXPLORE_ACTION;
    showInLibraryAction = BTDownloadActions.SHOW_IN_LIBRARY_ACTION;
    copyMagnetAction = BTDownloadActions.COPY_MAGNET_ACTION;
    copyHashAction = BTDownloadActions.COPY_HASH_ACTION;
    shareTorrentAction = BTDownloadActions.SHARE_TORRENT_ACTION;
    playSingleMediaFileAction = BTDownloadActions.PLAY_SINGLE_AUDIO_FILE_ACTION;
    endorseSourcePeerAction =
        new AbstractAction(I18n.tr("Endorse Source Peer")) {
          @Override
          public void actionPerformed(java.awt.event.ActionEvent event) {
            endorseSelectedSourcePeer();
          }
        };
    endorseSourcePeerAction.setEnabled(false);
  }

  /** Returns the most prominent actions that operate on the download table. */
  public Action[] getActions() {
    return new Action[] {
      resumeAction,
      pauseAction,
      retryAction,
      showInLibraryAction,
      exploreAction,
      removeAction,
      clearInactiveAction
    };
  }

  /** Set up the necessary constants. */
  protected void setupConstants() {
    MAIN_PANEL = new PaddedPanel();
    transfersFilter = new TransfersFilter();
    DATA_MODEL = new BTDownloadRowFilteredModel(transfersFilter); // new BTDownloadModel();
    TABLE = new LimeJTable(DATA_MODEL);
    TABLE.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
    // the actual download buttons instance.
    BTDownloadButtons downloadButtons = new BTDownloadButtons(this);
    BUTTON_ROW = downloadButtons.getComponent();
  }

  private BTDownload findBTDownload(File saveLocation) {
    if (saveLocation == null) {
      return null;
    }
    try {
      final List<BTDownload> downloads = getDownloads();
      for (BTDownload dl : downloads) {
        File dlSaveLocation = dl.getSaveLocation();
        if (saveLocation.equals(dlSaveLocation)) {
          return dl;
        }
        // special consideration if it is an actual torrent transfer
        if (dl instanceof BittorrentDownload) {
          dlSaveLocation = ((BittorrentDownload) dl).getDl().getContentSavePath();
          if (saveLocation.equals(dlSaveLocation)) {
            return dl;
          }
        }
      }
    } catch (Throwable e) {
      LOG.error("Error looking for transfer by save location", e);
    }
    return null;
  }

  // Linear complexity, take it easy, try no to use on refresh methods, only on actions.
  /**
   * Returns true when the transfer that saves to the given path is currently downloading, seeding
   * or uploading. It scans every row, so call it from user actions rather than from refresh loops.
   *
   * @param saveLocation the file or folder a transfer saves to, may be null
   * @return false when {@code saveLocation} is null, no transfer is active or none saves there
   */
  public boolean isActiveTorrentDownload(File saveLocation) {
    if (saveLocation == null) {
      return false;
    }
    int active = getActiveDownloads() + getActiveUploads();
    if (active == 0) {
      return false;
    }
    final BTDownload btDownload = findBTDownload(saveLocation);
    return isActive(btDownload);
  }

  @Override
  public void onFilterUpdate(TransfersTab.FilterMode mode, String searchKeywords) {
    transfersFilter.update(mode, searchKeywords);
    updateTableFilters();
  }

  @Override
  public void onFilterUpdate(String searchKeywords) {
    transfersFilter.update(searchKeywords);
    updateTableFilters();
  }

  /**
   * Sets the listener told which transfer is selected while the Transfers tab is showing; there is
   * room for only one, so a new call replaces the previous listener.
   *
   * @param transferSelectionListener the listener, or null to stop notifying
   */
  public void setBTDownloadSelectionListener(
      BTDownloadSelectionListener transferSelectionListener) {
    transferTabSelectionListener = transferSelectionListener;
  }

  void updateTableFilters() {
    if (TABLE == null || DATA_MODEL == null) {
      return;
    }
    BTDownload[] selectedDownloaders = getSelectedDownloaders();
    DATA_MODEL.filtersChanged();
    if (selectedDownloaders.length == 1) {
      // try to select again as filtersChanged triggers a table rebuild and selection will be lost
      List<BTDownload> downloads = getDownloads();
      for (BTDownload d : downloads) {
        if (selectedDownloaders[0] == d) {
          selectBTDownload(d);
          ensureDownloadVisible(d);
          return;
        }
      }
    }
  }

  /** Update the splash screen. */
  protected void updateSplashScreen() {
    GUIMediator.setSplashScreenString(I18n.tr("Loading Download Window..."));
  }

  /**
   * Override the default refreshing so that we can set the clear button appropriately. Now
   * delegates expensive state checks to background thread.
   */
  public void doRefresh() {
    if (DATA_MODEL == null) {
      return;
    }
    DATA_MODEL.refresh();

    // Update UI for selected row using cached values from data line
    // Don't call getState() directly as it may trigger expensive JNI calls
    if (TABLE != null) {
      int[] selRows = TABLE.getSelectedRows();
      if (selRows.length > 0) {
        BTDownloadDataLine dataLine = DATA_MODEL.get(selRows[0]);
        if (dataLine != null) {
          BTDownload dl = dataLine.getInitializeObject();
          if (dl != null) {
            // Use cached state from dataLine instead of calling getState()
            // These operations use cached status values already updated by the model refresh
            boolean completed = dl.isCompleted();
            TransferState cachedState = dataLine.getCachedTransferState();
            retryAction.setEnabled(cachedState == TransferState.ERROR_NOT_ENOUGH_PEERS);
            resumeAction.setEnabled(dl.isResumable());
            pauseAction.setEnabled(dl.isPausable());
            exploreAction.setEnabled(completed);
            showInLibraryAction.setEnabled(completed);
          }
        }
      }
    }

    // Perform expensive clearable check in background thread. This runs every refresh tick on the
    // EDT: never queue more than one scan, and never let a saturated executor throw into the EDT.
    if (!clearableScanGate.begin()) {
      return; // the previous scan is still queued or running; the next tick checks again
    }
    try {
      DesktopParallelExecutor.execute(
          () -> {
            try {
              scanForClearableDownloads();
            } finally {
              clearableScanGate.finish();
            }
          });
    } catch (RejectedExecutionException saturated) {
      clearableScanGate.finish(); // skip this tick, a later one retries
    }
  }

  private void scanForClearableDownloads() {
    try {
      int n = DATA_MODEL.getRowCount();
      boolean anyClearable = false;
      for (int i = n - 1; i >= 0; i--) {
        BTDownloadDataLine btDownloadDataLine = DATA_MODEL.get(i);
        if (btDownloadDataLine != null) {
          BTDownload initializeObject = btDownloadDataLine.getInitializeObject();
          if (initializeObject != null && isClearable(initializeObject)) {
            anyClearable = true;
            break;
          }
        }
      }
      // Post result back to EDT
      final boolean finalAnyClearable = anyClearable;
      SwingUtilities.invokeLater(() -> clearInactiveAction.setEnabled(finalAnyClearable));
    } catch (Exception e) {
      System.err.println("Error checking for clearable downloads: " + e.getMessage());
    }
  }

  /**
   * Returns how many unfinished transfers are in the {@code DOWNLOADING} state, from a count the
   * table model recomputes in the background at most every 500 ms, so it can be slightly stale.
   */
  public int getActiveDownloads() {
    return DATA_MODEL.getActiveDownloads();
  }

  /**
   * Returns how many completed transfers are in the {@code SEEDING} state, from a count the table
   * model recomputes in the background at most every 500 ms, so it can be slightly stale.
   */
  public int getActiveUploads() {
    return DATA_MODEL.getActiveUploads();
  }

  /** Returns the number of rows in the Transfers table. */
  public int getTotalDownloads() {
    return DATA_MODEL.getTotalDownloads();
  }

  /**
   * Returns the aggregate amount of bandwidth being consumed by active downloads.
   *
   * @return the total amount of bandwidth being consumed by active downloads.
   */
  private double getBandwidth(boolean download) {
    BTEngine engine = BTEngine.getInstance();
    double totalBandwidth = download ? engine.downloadRate() : engine.uploadRate();
    if (download) {
      double httpBandwidth = 0;
      for (BTDownload btDownload : this.getDownloads()) {
        if (btDownload instanceof HttpDownload
            || btDownload instanceof SoundcloudDownload
            || btDownload instanceof TellurideDownload) {
          httpBandwidth += btDownload.getDownloadSpeed();
        }
      }
      httpBandwidth = httpBandwidth * 1000;
      totalBandwidth += httpBandwidth;
    }
    return totalBandwidth;
  }

  /**
   * Returns the combined download rate in kilobytes per second: libtorrent's session rate plus the
   * speed of the HTTP, SoundCloud and Telluride transfers.
   */
  public double getDownloadsBandwidth() {
    return (getBandwidth(true)) / 1000;
  }

  /** Returns the upload rate of the libtorrent session in kilobytes per second. */
  public double getUploadsBandwidth() {
    return getBandwidth(false) / 1000;
  }

  /**
   * Overrides the default add.
   *
   * <p>Adds a new Downloads to the list of Downloads, obtaining the necessary information from the
   * supplied `Downloader`.
   *
   * <p>If the download is not already in the list, then it is added.
   */
  public void add(BTDownload downloader) {
    if (!DATA_MODEL.contains(downloader)) {
      super.add(downloader, DATA_MODEL.getRowCount());
      if (DATA_MODEL.getRowCount() > 0) {
        int row = DATA_MODEL.getRow(downloader);
        if (row != -1) {
          TABLE.setSelectedRow(row);
          TABLE.ensureSelectionVisible();
        }
      }
    }
  }

  /**
   * Removes the transfer's row, whether shown or filtered out, and removes the transfer itself
   * once, on the background queue, honoring its delete-data and delete-torrent flags. EDT only.
   *
   * @param downloader the transfer to remove.
   */
  public void remove(BTDownload downloader) {
    removeTransfer(DATA_MODEL, downloader);
  }

  static void removeTransfer(BTDownloadRowFilteredModel model, BTDownload downloader) {
    model.removeLine(downloader);
    BackgroundQueuedExecutorService.schedule(downloader::remove);
  }

  /**
   * Drops the row of a transfer the caller already removed, without removing it again. Callers off
   * the EDT that must release a transfer's files before touching them call {@link
   * BTDownload#remove()} themselves, then post this to the EDT.
   */
  public void removeRowOfRemovedTransfer(BTDownload downloader) {
    DATA_MODEL.removeLine(downloader);
  }

  BTDownload[] getSelectedBTDownloads() {
    int[] sel = TABLE.getSelectedRows();
    ArrayList<BTDownload> btdownloadList = new ArrayList<>(sel.length);
    for (int aSel : sel) {
      BTDownloadDataLine btDownloadDataLine = DATA_MODEL.get(aSel);
      if (btDownloadDataLine.getInitializeObject().isCompleted()) {
        btdownloadList.add(btDownloadDataLine.getInitializeObject());
      }
    }
    return btdownloadList.toArray(new BTDownload[0]);
  }

  /** Handles a double-click event in the table. */
  public void handleActionKey() {
    if (playSingleMediaFileAction.isEnabled()) {
      playSingleMediaFileAction.actionPerformed(null);
    }
    if (showInLibraryAction.isEnabled()) {
      showInLibraryAction.actionPerformed(null);
    }
  }

  /**
   * Builds the right-click menu of the Transfers table from the actions enabled for the current
   * selection, including the advanced menu of speed limits.
   */
  protected JPopupMenu createPopupMenu() {
    JPopupMenu menu = new SkinPopupMenu();
    if (playSingleMediaFileAction.isEnabled()) {
      menu.add(new SkinMenuItem(playSingleMediaFileAction));
    }
    menu.add(new SkinMenuItem(resumeAction));
    menu.add(new SkinMenuItem(pauseAction));
    menu.add(new SkinMenuItem(retryAction));
    menu.addSeparator();
    menu.add(new SkinMenuItem(showInLibraryAction));
    menu.add(new SkinMenuItem(exploreAction));
    menu.addSeparator();
    menu.add(new SkinMenuItem(shareTorrentAction));
    menu.add(new SkinMenuItem(copyMagnetAction));
    menu.add(new SkinMenuItem(copyHashAction));
    for (Action action : DesktopIpfs.actionsFor(getSelectedDownloaders())) {
      menu.add(new SkinMenuItem(action));
    }
    if (endorseSourcePeerAction.isEnabled()) {
      menu.addSeparator();
      menu.add(new SkinMenuItem(endorseSourcePeerAction));
    }
    menu.addSeparator();
    menu.add(new SkinMenuItem(removeAction));
    menu.add(new SkinMenuItem(BTDownloadActions.REMOVE_TORRENT_ACTION));
    menu.add(new SkinMenuItem(BTDownloadActions.REMOVE_TORRENT_AND_DATA_ACTION));
    menu.add(new SkinMenuItem(removeYouTubeAction));
    menu.addSeparator();
    menu.add(TransferNetworkMenu.create());
    SkinMenu advancedMenu = BTDownloadMediatorAdvancedMenuFactory.createAdvancedSubMenu();
    if (advancedMenu != null) {
      menu.add(advancedMenu);
    }
    return menu;
  }

  private boolean isHttpTransfer(BTDownload d) {
    return d instanceof SoundcloudDownload
        || d instanceof HttpDownload
        || d instanceof TellurideDownload;
  }

  /** Computes "has media?" flags off the EDT and updates UI if this selection is still current. */
  private void updateMediaUIAsync(BTDownload dl, boolean isTransferFinished) {
    final int seq = selectionSeq.incrementAndGet();
    final File saveLocation = dl.getSaveLocation();

    LibraryUtils.getExecutor()
        .submit(
            () -> {
              boolean isSingleFile = saveLocation != null && saveLocation.isFile();
              boolean hasMediaFiles = false;
              boolean hasMP4s = false;

              try {
                if (dl instanceof SoundcloudDownload) {
                  hasMediaFiles = true;
                } else if (saveLocation != null) {
                  if (saveLocation.isFile()) {
                    hasMediaFiles = PlaybackUtil.isPlayableFile(saveLocation);
                    hasMP4s =
                        org.limewire.util.FileUtils.hasExtension(
                            saveLocation.getAbsolutePath(), "mp4");
                  } else if (saveLocation.isDirectory()) {
                    // directory scans are off-EDT here
                    hasMediaFiles = LibraryUtils.directoryContainsPlayableExtensions(saveLocation);
                    hasMP4s = LibraryUtils.directoryContainsExtension(saveLocation, "mp4");
                  }
                }
              } catch (Throwable t) {
                // swallow and leave defaults (disabled)
              }

              final boolean fHasMediaFiles = hasMediaFiles;
              final boolean fHasMP4s = hasMP4s;
              final boolean fIsSingleFile = isSingleFile;

              GUIMediator.safeInvokeLater(
                  () -> {
                    // Drop stale results if selection changed again
                    if (seq != selectionSeq.get()) return;
                    playSingleMediaFileAction.setEnabled(
                        getSelectedDownloaders().length == 1 && fHasMediaFiles && fIsSingleFile);
                  });
            });
  }

  /**
   * Handles the deselection of all rows in the download table, disabling all necessary buttons and
   * menu items.
   */
  public void handleNoSelection() {
    removeAction.setEnabled(false);
    resumeAction.setEnabled(false);
    retryAction.setEnabled(false);
    clearInactiveAction.setEnabled(false);
    pauseAction.setEnabled(false);
    exploreAction.setEnabled(false);
    showInLibraryAction.setEnabled(false);
    copyMagnetAction.setEnabled(false);
    copyHashAction.setEnabled(false);
    shareTorrentAction.setEnabled(false);
    playSingleMediaFileAction.setEnabled(false);
    BTDownloadActions.REMOVE_TORRENT_ACTION.setEnabled(false);
    BTDownloadActions.REMOVE_TORRENT_AND_DATA_ACTION.setEnabled(false);
    removeYouTubeAction.setEnabled(false);
    endorseSourcePeerAction.setEnabled(false);
    notifyTransferTabSelectionListener(null);
  }

  /**
   * Handles the selection of the specified row in the download window, enabling or disabling
   * buttons and chat menu items depending on the values in the row.
   *
   * @param row the selected row
   */
  public void handleSelection(int row) {
    // Avoid doing heavy work while selection is still adjusting
    if (TABLE.getSelectionModel().getValueIsAdjusting()) {
      return;
    }
    BTDownloadDataLine dataLine = DATA_MODEL.get(row);
    BTDownload dl = dataLine.getInitializeObject();
    boolean pausable = dl.isPausable();
    boolean resumable = dl.isResumable();
    boolean isTransferFinished = dl.isCompleted();

    // Defer expensive filesystem checks off-EDT; pessimistic UI for now
    playSingleMediaFileAction.setEnabled(false);

    removeAction.putValue(Action.NAME, I18n.tr("Cancel Download"));
    removeAction.putValue(LimeAction.SHORT_NAME, I18n.tr("Cancel"));
    removeAction.putValue(Action.SHORT_DESCRIPTION, I18n.tr("Cancel Selected Downloads"));
    exploreAction.setEnabled(dl.isCompleted());
    showInLibraryAction.setEnabled(dl.isCompleted());
    removeAction.setEnabled(true);
    resumeAction.setEnabled(resumable);
    retryAction.setEnabled(dl.getState() == TransferState.ERROR_NOT_ENOUGH_PEERS);
    pauseAction.setEnabled(pausable);
    copyMagnetAction.setEnabled(!isHttpTransfer(dl));
    copyHashAction.setEnabled(!isHttpTransfer(dl));
    updateEndorseActionAsync(dl);

    shareTorrentAction.setEnabled(getSelectedDownloaders().length == 1 && dl.isPausable());
    // Compute media flags asynchronously and update actions when ready
    updateMediaUIAsync(dl, isTransferFinished);
    // Read libtorrent rate limits off the EDT so the right-click menu can show them instantly
    BTDownloadMediatorAdvancedMenuFactory.prefetchSpeedLimits();
    // ... and the network modes of the selected torrents, for the I2P submenu
    TransferNetworkMenu.prefetch();

    removeYouTubeAction.setEnabled(isHttpTransfer(dl));
    BTDownloadActions.REMOVE_TORRENT_ACTION.setEnabled(!isHttpTransfer(dl));
    BTDownloadActions.REMOVE_TORRENT_AND_DATA_ACTION.setEnabled(!isHttpTransfer(dl));
    if (GUIMediator.Tabs.TRANSFERS.equals(GUIMediator.instance().getSelectedTab())) {
      notifyTransferTabSelectionListener(dl);
    }
  }

  /**
   * canEndorseSourcePeer() reads the torrent's info hash from libtorrent and checks the karma
   * chain, so it is decided off the EDT; results for an earlier selection are dropped.
   */
  private void updateEndorseActionAsync(BTDownload dl) {
    endorseSourcePeerAction.setEnabled(false);
    decideLatest(
        endorseSeq,
        () -> canEndorseSourcePeer(dl),
        DesktopParallelExecutor::execute,
        GUIMediator::safeInvokeLater,
        endorseSourcePeerAction::setEnabled);
  }

  /**
   * Builds an HTTP-backed transfer (HTTP, SoundCloud, slide) on a background thread and adds it to
   * the table on the EDT. Their constructors pick a free file name in the save folder: {@link
   * org.limewire.util.FileUtils#buildFile} checks the disk for each candidate, which stalled the
   * EDT on slow or network drives (Icebase #3d3df2cf8612).
   */
  private void addBuiltOffEdt(Supplier<BTDownload> build) {
    buildThenAdd(build, DesktopParallelExecutor::execute, GUIMediator::safeInvokeLater, this::add);
  }

  /** Runs {@code build} on {@code background} and hands its result to {@code add} on {@code ui}. */
  static <T> void buildThenAdd(
      Supplier<T> build, Executor background, Consumer<Runnable> ui, Consumer<T> add) {
    background.execute(
        () -> {
          T built = build.get();
          ui.accept(() -> add.accept(built));
        });
  }

  /**
   * Computes {@code decide} on {@code background} and hands the result to {@code apply} on {@code
   * ui}, unless a newer decision was started on {@code seq} in the meantime.
   */
  static <T> void decideLatest(
      AtomicInteger seq,
      Supplier<T> decide,
      Executor background,
      Consumer<Runnable> ui,
      Consumer<T> apply) {
    final int ticket = seq.incrementAndGet();
    background.execute(
        () -> {
          T result = decide.get();
          ui.accept(
              () -> {
                if (ticket == seq.get()) {
                  apply.accept(result);
                }
              });
        });
  }

  /** Reads libtorrent and the karma chain: not on the EDT. */
  private boolean canEndorseSourcePeer(BTDownload download) {
    return canEndorseSourcePeer(
        download,
        com.limegroup.gnutella.gui.search.DesktopSearchEngines.distributed().karmaChainWriter());
  }

  /** Reads libtorrent and the karma chain: not on the EDT. */
  private static boolean canEndorseSourcePeer(BTDownload download, KarmaChainWriter writer) {
    if (!(download instanceof BittorrentDownload)
        || download.getState() != TransferState.SEEDING
        || !download.isCompleted()) {
      return false;
    }
    com.frostwire.bittorrent.BTDownload torrent = ((BittorrentDownload) download).getDl();
    if (torrent == null) {
      return false;
    }
    byte[] source = torrent.getDistributedSourcePeerPub();
    String infoHash = torrent.getV1InfoHash();
    return source != null
        && infoHash != null
        && writer != null
        && writer.canEndorseSourcePeer(source, Hex.decode(infoHash));
  }

  private void endorseSelectedSourcePeer() {
    BTDownload[] selected = getSelectedDownloaders();
    if (selected.length != 1) {
      return;
    }
    BTDownload download = selected[0];
    // The checks read libtorrent and the karma chain; ask the user only once they pass.
    DesktopParallelExecutor.execute(
        () -> {
          // Endorse with the writer that passed the checks; the relay stack may replace or drop
          // it while the dialog is open (a revoked writer refuses to write).
          KarmaChainWriter writer =
              com.limegroup.gnutella.gui.search.DesktopSearchEngines.distributed()
                  .karmaChainWriter();
          if (!canEndorseSourcePeer(download, writer)) {
            return;
          }
          com.frostwire.bittorrent.BTDownload torrent = ((BittorrentDownload) download).getDl();
          byte[] source = torrent.getDistributedSourcePeerPub();
          String infoHashHex = torrent.getV1InfoHash();
          if (infoHashHex == null) {
            return;
          }
          byte[] infoHash = Hex.decode(infoHashHex);
          GUIMediator.safeInvokeLater(() -> confirmAndEndorse(download, writer, source, infoHash));
        });
  }

  private void confirmAndEndorse(
      BTDownload download, KarmaChainWriter writer, byte[] source, byte[] infoHash) {
    int answer =
        JOptionPane.showConfirmDialog(
            GUIMediator.getAppFrame(),
            I18n.tr("Endorse this source peer for the torrent you are seeding?")
                + "\n\n"
                + download.getDisplayName()
                + "\n"
                + Hex.encode(source),
            I18n.tr("Endorse Source Peer"),
            JOptionPane.YES_NO_OPTION,
            JOptionPane.QUESTION_MESSAGE);
    if (answer != JOptionPane.YES_OPTION) {
      return;
    }
    endorseSourcePeerAction.setEnabled(false);
    DesktopParallelExecutor.execute(
        () -> {
          boolean endorsed = endorseSourcePeer(writer, source, infoHash);
          GUIMediator.safeInvokeLater(
              () -> {
                JOptionPane.showMessageDialog(
                    GUIMediator.getAppFrame(),
                    endorsed
                        ? I18n.tr("Source peer endorsed.")
                        : I18n.tr(
                            "Could not create the endorsement. Karma energy or Bitcoin connectivity"
                                + " may be unavailable."),
                    I18n.tr("Endorse Source Peer"),
                    endorsed ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
                int selectedRow = TABLE.getSelectedRow();
                if (selectedRow >= 0) {
                  handleSelection(selectedRow);
                }
              });
        });
  }

  /** Writes the endorsement the user confirmed; runs off the EDT. False without a writer. */
  static boolean endorseSourcePeer(KarmaChainWriter writer, byte[] source, byte[] infoHash) {
    return writer != null && writer.endorseSourcePeer(source, infoHash);
  }

  private void notifyTransferTabSelectionListener(BTDownload selected) {
    if (transferTabSelectionListener != null) {
      try {
        transferTabSelectionListener.onTransferSelected(selected);
      } catch (Throwable t) {
        LOG.warn("notifyTransferTabSelectionListener() failed: ", t);
      }
    }
  }

  /**
   * Adds a row that fetches the torrent or magnet link and then hands it to the engine. The row is
   * created on the EDT, so this may be called from any thread.
   *
   * @param uri an {@code http(s)} URL of a {@code .torrent} file, or a {@code magnet:} link
   * @param partialDownload true to let the user handpick files before the torrent is added
   */
  public void openTorrentURI(final String uri, final boolean partialDownload) {
    SwingUtilities.invokeLater(
        () -> {
          BTDownload downloader = new TorrentFetcherDownload(uri, partialDownload);
          add(downloader);
        });
  }

  /**
   * Adds a local {@code .torrent} to the libtorrent engine, so that the data found in {@code
   * saveDir} is verified and seeded. The {@code .torrent} is first copied into the configured
   * torrents folder when it lives elsewhere. Does nothing while the VPN drop guard blocks
   * BitTorrent. When called on the EDT it re-schedules itself on a background thread, since adding
   * a torrent reads files; failures are reported with an error dialog.
   *
   * @param torrentFile the {@code .torrent} file to add
   * @param saveDir folder that already holds the torrent's data
   */
  public void openTorrentFileForSeed(final File torrentFile, final File saveDir) {
    // If this is called from a UI thread, it needs to be moved to a background thread, ideally
    // reusing an executor
    if (EventQueue.isDispatchThread()) {
      BackgroundQueuedExecutorService.schedule(() -> openTorrentFileForSeed(torrentFile, saveDir));
      return;
    }

    if (VPNDropGuard.canUseBitTorrent()) {
      try {
        File torrentToAdd = torrentFile;
        try {
          // Ensure the .torrent exists under the configured Torrents directory so it can be
          // discovered/restored
          File torrentsDir =
              com.limegroup.gnutella.settings.SharingSettings.TORRENTS_DIR_SETTING.getValue();
          if (torrentsDir != null) {
            if (!torrentsDir.exists()) {
              // noinspection ResultOfMethodCallIgnored
              torrentsDir.mkdirs();
            }
            File parent = torrentFile.getParentFile();
            // If the .torrent is outside the configured torrentsDir, copy it there
            if (parent == null || !torrentsDir.equals(parent)) {
              File target = new File(torrentsDir, torrentFile.getName());
              try {
                java.nio.file.Files.copy(
                    torrentFile.toPath(),
                    target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                torrentToAdd = target;
              } catch (Throwable ignored) {
                // fall back to original file if copy fails
                torrentToAdd = torrentFile;
              }
            }
          }
        } catch (Throwable ignored) {
          // best effort only
        }
        BTEngine.getInstance().download(torrentToAdd, saveDir, null);
      } catch (Throwable e) {
        GUIMediator.safeInvokeLater(
            () -> {
              LOG.error(
                  "openTorrentFileForSeed(): BTEngine.getInstance().download(torrentFile, saveDir,"
                      + " null) failed: ",
                  e);
              if (!e.toString().contains("No files selected by user")) {
                // could not read torrent file or bad torrent file.
                GUIMediator.showError(
                    I18n.tr(
                        "FrostWire was unable to load the torrent file \"{0}\", - it may be"
                            + " malformed or FrostWire does not have permission to access this"
                            + " file.",
                        torrentFile.getName()),
                    QuestionsHandler.TORRENT_OPEN_FAILURE);
              }
            });
      }
    }
  }

  @Override
  protected void setDefaultRenderers() {
    super.setDefaultRenderers();
    BTDownloadDataLine.STATUS_COLUMN.setCellRenderer(
        new TransferStatusRenderer(BTDownloadDataLine.TRANSFER_STATE_STRING_MAP));
    TABLE.setDefaultRenderer(PaymentOptions.class, new PaymentOptionsRenderer());
    TABLE.setDefaultRenderer(TransferHolder.class, new TransferActionsRenderer());
    TABLE.setDefaultRenderer(SeedingHolder.class, new TransferSeedingRenderer());
    TABLE.setDefaultRenderer(
        TransferDetailFiles.TransferItemHolder.class, new TransferDetailFilesActionsRenderer());
  }

  @Override
  protected void setDefaultEditors() {
    BTDownloadDataLine.PAYMENT_OPTIONS_COLUMN.setCellEditor(
        new GenericCellEditor(getPaymentOptionsRenderer()));
    BTDownloadDataLine.ACTIONS_COLUMN.setCellEditor(
        new GenericCellEditor(getTransferActionsRenderer()));
    BTDownloadDataLine.SEEDING_COLUMN.setCellEditor(new GenericCellEditor(getSeedingRenderer()));
  }

  /**
   * Opens a .torrent file the user picked or dropped. Reading and bdecoding the file (and looking
   * for its seed data next to it) is disk and JNI work, so it happens once, on the background queue
   * (frostwire/frostwire#1468); the file selection dialog and {@code onOpenedForUIThread}, which
   * receives the torrent's info-hash, then run on the EDT.
   */
  public void openTorrentFile(
      final File torrentFile,
      final boolean partialDownload,
      final Consumer<String> onOpenedForUIThread) {
    if (VPNDropGuard.canUseBitTorrent()) {
      readThenShow(
          () -> readTorrentFile(torrentFile),
          BackgroundQueuedExecutorService::schedule,
          GUIMediator::safeInvokeLater,
          opened ->
              showOpenedTorrentFile(torrentFile, partialDownload, opened, onOpenedForUIThread),
          e -> reportTorrentOpenFailure(torrentFile, e));
    }
  }

  /** What {@link #openTorrentFile} reads from the disk before it shows anything. */
  record OpenedTorrentFile(
      PartialFilesDialog.Contents contents, String hash, boolean seedDataNextToIt) {}

  /** Parses {@code torrentFile} and looks for its seed data next to it. Not on the EDT. */
  private static OpenedTorrentFile readTorrentFile(File torrentFile) {
    TorrentInfo info = new TorrentInfo(torrentFile);
    // A file named like the torrent in the same folder means the user wants to seed it.
    File seedData =
        new File(torrentFile.getParentFile(), FilenameUtils.removeExtension(torrentFile.getName()));
    return new OpenedTorrentFile(
        PartialFilesDialog.contentsOf(info),
        TorrentUtil.getInfoHashString(info),
        seedData.exists());
  }

  /**
   * Runs {@code read} on {@code background}, then hands its result to {@code show} on {@code ui},
   * or the exception it threw to {@code onFailure} on {@code ui}.
   */
  static <T> void readThenShow(
      Callable<T> read,
      Executor background,
      Consumer<Runnable> ui,
      Consumer<T> show,
      Consumer<Exception> onFailure) {
    background.execute(
        () -> {
          T result;
          try {
            result = read.call();
          } catch (Exception e) {
            ui.accept(() -> onFailure.accept(e));
            return;
          }
          ui.accept(() -> show.accept(result));
        });
  }

  /** EDT half of {@link #openTorrentFile}, with the file already parsed. */
  private void showOpenedTorrentFile(
      File torrentFile,
      boolean partialDownload,
      OpenedTorrentFile opened,
      Consumer<String> onOpenedForUIThread) {
    try {
      boolean[] filesSelection = null;
      File saveDirFromDialog = null;
      // null: not asked, the engine applies the default for new torrents
      TorrentNetworkMode networkMode = null;
      if (partialDownload) {
        PartialFilesDialog dlg =
            new PartialFilesDialog(
                GUIMediator.getAppFrame(), opened.contents(), torrentFile.getName());
        dlg.setVisible(true);
        filesSelection = dlg.getFilesSelection();
        if (filesSelection == null) {
          return;
        }
        saveDirFromDialog = dlg.getSaveFolder();
        networkMode = dlg.getNetworkMode();
      }
      if (onOpenedForUIThread != null) {
        onOpenedForUIThread.accept(opened.hash());
      }
      final File finalSaveDir = opened.seedDataNextToIt() ? torrentFile.getParentFile() : null;
      // Copying the .torrent and adding it to the session are disk and libtorrent work, and
      // getting the engine waits until startup has set it up: never on the EDT (Icebase
      // #57095c0f3115).
      final File finalSaveDirFromDialog = saveDirFromDialog;
      final boolean[] finalFilesSelection = filesSelection;
      final TorrentNetworkMode finalNetworkMode = networkMode;
      BackgroundQueuedExecutorService.schedule(
          () ->
              addOpenedTorrentFile(
                  torrentFile,
                  finalSaveDir,
                  finalSaveDirFromDialog,
                  finalFilesSelection,
                  finalNetworkMode));
    } catch (Exception e) {
      reportTorrentOpenFailure(torrentFile, e);
    }
  }

  /** Background half of {@link #openTorrentFile}: never call it on the EDT. */
  private void addOpenedTorrentFile(
      File torrentFile,
      File saveDir,
      File saveDirFromDialog,
      boolean[] filesSelection,
      TorrentNetworkMode networkMode) {
    try {
      // Ensure the .torrent exists under the configured Torrents directory
      File torrentToUse = torrentFile;
      try {
        File torrentsDir =
            com.limegroup.gnutella.settings.SharingSettings.TORRENTS_DIR_SETTING.getValue();
        if (torrentsDir != null) {
          if (!torrentsDir.exists()) {
            // noinspection ResultOfMethodCallIgnored
            torrentsDir.mkdirs();
          }
          File parent = torrentFile.getParentFile();
          // If the .torrent is outside the configured torrentsDir, copy it there
          if (parent == null || !torrentsDir.equals(parent)) {
            File target = new File(torrentsDir, torrentFile.getName());
            try {
              java.nio.file.Files.copy(
                  torrentFile.toPath(),
                  target.toPath(),
                  java.nio.file.StandardCopyOption.REPLACE_EXISTING);
              torrentToUse = target;
            } catch (Throwable ignored) {
              // fall back to original file if copy fails
              torrentToUse = torrentFile;
            }
          }
        }
      } catch (Throwable ignored) {
        // best effort only
      }

      if (saveDir == null) {
        BTEngine engine = BTEngine.getInstance();
        if (networkMode != null) {
          // Before the torrent is added, so it is added with the mode
          TorrentNetworkChoice.recordBeforeAdd(
              engine.canonicalInfoHash(new TorrentInfo(torrentToUse)),
              networkMode,
              engine::setNetworkModeBeforeAdd);
        }
        engine.download(torrentToUse, saveDirFromDialog, filesSelection);
      } else {
        final File seedTorrent = torrentToUse;
        GUIMediator.safeInvokeLater(
            () -> GUIMediator.instance().openTorrentForSeed(seedTorrent, saveDir));
      }
    } catch (Exception e) {
      GUIMediator.safeInvokeLater(() -> reportTorrentOpenFailure(torrentFile, e));
    }
  }

  private static void reportTorrentOpenFailure(File torrentFile, Exception e) {
    LOG.error(e.toString(), e);
    if (!e.toString().contains("No files selected by user")) {
      // could not read torrent file or bad torrent file.
      GUIMediator.showError(
          I18n.tr(
              "FrostWire was unable to load the torrent file \"{0}\", - it may be malformed or"
                  + " FrostWire does not have permission to access this file.",
              torrentFile.getName()),
          QuestionsHandler.TORRENT_OPEN_FAILURE);
    }
  }

  /**
   * Starts the download of a torrent search result, as a new fetcher row created on the EDT. Does
   * nothing while the VPN drop guard blocks BitTorrent. When the result is a single file inside a
   * torrent and the download is not partial, only that file is selected.
   *
   * @param sr the search result that supplies the torrent URL, referrer and title
   * @param partialDownload true to let the user handpick the files first
   */
  public void openTorrentSearchResult(final TorrentSearchResult sr, final boolean partialDownload) {
    // Check VPN-Drop protection before initiating torrent search result download
    if (!VPNDropGuard.canUseBitTorrent()) {
      return;
    }
    GUIMediator.safeInvokeLater(
        () -> {
          TorrentFetcherDownload d;
          if (!partialDownload && sr instanceof TorrentItemSearchResult) {
            String relativePath = ((TorrentItemSearchResult) sr).getFilePath();
            d =
                new TorrentFetcherDownload(
                    sr.getTorrentUrl(),
                    sr.getReferrerUrl(),
                    sr.getDisplayName(),
                    false,
                    relativePath,
                    sr.getDistributedSourcePeerPub());
          } else {
            d =
                new TorrentFetcherDownload(
                    sr.getTorrentUrl(),
                    sr.getReferrerUrl(),
                    sr.getDisplayName(),
                    partialDownload,
                    null,
                    sr.getDistributedSourcePeerPub());
          }
          add(d);
        });
  }

  /**
   * Returns the transfers of the rows selected in the table, in table order; empty when nothing is
   * selected. Reads the table, so call it on the EDT.
   */
  public BTDownload[] getSelectedDownloaders() {
    int[] sel = TABLE.getSelectedRows();
    ArrayList<BTDownload> downloaders = new ArrayList<>(sel.length);
    for (int aSel : sel) {
      BTDownloadDataLine line = DATA_MODEL.get(aSel);
      BTDownload downloader = line.getInitializeObject();
      downloaders.add(downloader);
    }
    return downloaders.toArray(new BTDownload[0]);
  }

  /**
   * Returns a snapshot of all the transfers in the table. Rows removed while it iterates are
   * skipped instead of raising an error.
   */
  public List<BTDownload> getDownloads() {
    int count = TABLE.getRowCount();
    List<BTDownload> downloads = new ArrayList<>(count);
    for (int i = 0; i < count; i++) {
      try {
        if (i < DATA_MODEL.getRowCount()) {
          BTDownloadDataLine line = DATA_MODEL.get(i);
          BTDownload downloader = line.getInitializeObject();
          downloads.add(downloader);
        }
      } catch (Throwable t) {
        // saw user with 771 downloads
        // perhaps deleted one, and by the time this finished
        // iterating this threw an IndexOutOfBounds exception
      }
    }
    return downloads;
  }

  /** Returns the bytes downloaded by the libtorrent session in total, as the engine counts them. */
  public long getTotalBytesDownloaded() {
    BTEngine engine = BTEngine.getInstance();
    return engine.totalDownload();
  }

  /** Returns the bytes uploaded by the libtorrent session in total, as the engine counts them. */
  public long getTotalBytesUploaded() {
    BTEngine engine = BTEngine.getInstance();
    return engine.totalUpload();
  }

  private boolean isClearable(BTDownload initializeObject) {
    TransferState state = initializeObject.getState();
    return state != TransferState.SEEDING
        && state != TransferState.CHECKING
        && initializeObject.isCompleted();
  }

  void removeCompleted() {
    int n = DATA_MODEL.getRowCount();
    for (int i = n - 1; i >= 0; i--) {
      BTDownloadDataLine btDownloadDataLine = DATA_MODEL.get(i);
      BTDownload initializeObject = btDownloadDataLine.getInitializeObject();
      if (isClearable(initializeObject)) {
        DATA_MODEL.remove(i);
      }
    }
    updateTableFilters();
  }

  /** Pauses every transfer that has completed, which stops it from seeding. */
  public void stopCompleted() {
    int n = DATA_MODEL.getRowCount();
    for (int i = n - 1; i >= 0; i--) {
      BTDownloadDataLine btDownloadDataLine = DATA_MODEL.get(i);
      BTDownload initializeObject = btDownloadDataLine.getInitializeObject();
      if (initializeObject.isCompleted()) {
        initializeObject.pause();
      }
    }
  }

  /**
   * Returns true when a row for the given hash or URL was added and not removed since.
   *
   * @param hash an info-hash for torrents, or the download URL for SoundCloud transfers
   */
  public boolean isDownloading(String hash) {
    return DATA_MODEL.isDownloading(hash);
  }

  /**
   * Shows a libtorrent download as a new row. The row is built on a background thread, since
   * reading a torrent's state and metadata is slow, and then inserted on the EDT; a duplicate is
   * ignored. Errors are logged.
   *
   * @param dl the libtorrent download to show
   */
  public void addDownload(com.frostwire.bittorrent.BTDownload dl) {
    // Building a row queries libtorrent (name, size, state, ETA, pause/resume), reads the .torrent
    // for payment and license metadata and checks the disk for a preview file: build and
    // initialize the whole line off the EDT, then insert it on the EDT.
    buildThenAdd(
        () -> buildLine(() -> new BittorrentDownload(dl)),
        BackgroundQueuedExecutorService::schedule,
        line -> GUIMediator.safeInvokeLater(() -> addLine(line)));
  }

  /** Builds and initializes a transfer row, which reads libtorrent and the disk. Not on the EDT. */
  static BTDownloadDataLine buildLine(Supplier<? extends BTDownload> construct) {
    BTDownloadDataLine line = new BTDownloadDataLine();
    line.initialize(construct.get());
    return line;
  }

  /** Inserts a row built by {@link #buildLine}, like {@link #add(BTDownload)}. EDT only. */
  private void addLine(BTDownloadDataLine line) {
    BTDownload downloader = line.getInitializeObject();
    if (DATA_MODEL.contains(downloader)) {
      return;
    }
    DATA_MODEL.addHash(downloader.getHash());
    if (addLine(line, DATA_MODEL.getRowCount()) >= 0) {
      int row = DATA_MODEL.getRow(downloader);
      if (row != -1) {
        TABLE.setSelectedRow(row);
        TABLE.ensureSelectionVisible();
      }
    }
  }

  /** Builds a transfer row's object on {@code background} and hands it to {@code adder}. */
  static <T> void buildThenAdd(Supplier<T> build, Executor background, Consumer<T> adder) {
    background.execute(
        () -> {
          try {
            adder.accept(build.get());
          } catch (Throwable e) {
            LOG.error("Error adding bittorrent download", e);
          }
        });
  }

  /**
   * Refreshes the display name, partial flag, size and file list of the row that shows the given
   * torrent, matched by info-hash, for example after its metadata arrived. Does nothing when there
   * is no such row.
   *
   * @param dl the libtorrent download whose row to refresh
   */
  public void updateDownload(com.frostwire.bittorrent.BTDownload dl) {
    try {
      int count = TABLE.getRowCount();
      for (int i = 0; i < count; i++) {
        if (i < DATA_MODEL.getRowCount()) {
          BTDownloadDataLine line = DATA_MODEL.get(i);
          BTDownload downloader = line.getInitializeObject();
          if (downloader instanceof BittorrentDownload bt) {
            if (bt.getHash().equals(dl.getInfoHash())) {
              bt.updateUI(dl);
              break;
            }
          }
        }
      }
    } catch (Throwable e) {
      LOG.error("Error updating bittorrent download", e);
    }
  }

  /** Load from the last settings saved the previous sorting preferences of this mediator. */
  private void restoreSorting() {
    if (EventQueue.isDispatchThread()) {
      throw new RuntimeException(
          "BTDownloadMediator.restoreSorting() cannot be called from the EDT");
    }
    int sortIndex = BittorrentSettings.BTMEDIATOR_COLUMN_SORT_INDEX.getValue();
    boolean sortOrder = BittorrentSettings.BTMEDIATOR_COLUMN_SORT_ORDER.getValue();
    LimeTableColumn column = BTDownloadDataLine.staticGetColumn(sortIndex);
    if (sortIndex != -1
        && column != null
        && TablesHandlerSettings.getVisibility(column.getId(), column.getDefaultVisibility())
            .getValue()) {
      DATA_MODEL.sort(sortIndex); // ascending
      if (!sortOrder) { // descending
        DATA_MODEL.sort(sortIndex);
      }
    } else {
      DATA_MODEL.sort(BTDownloadDataLine.DATE_CREATED_COLUMN.getModelIndex());
    }
  }

  /**
   * Downloads a SoundCloud track, or toggles it off when it is already downloading (its row key is
   * dropped). With a search result the stream URL is resolved on a background thread; otherwise the
   * track page URL is resolved through SoundCloud and every track found is downloaded, with an
   * error dialog when there is none.
   *
   * @param trackUrl SoundCloud page URL, used only when {@code sr} is null
   * @param sr the resolved search result, or null to resolve {@code trackUrl} instead
   * @param fromPastedUrl true when the URL was pasted by the user, which affects how the track list
   *     is parsed
   */
  public void downloadSoundcloudFromTrackUrlOrSearchResult(
      final String trackUrl, final SoundcloudSearchResult sr, boolean fromPastedUrl) {
    if (sr != null) {
      DesktopParallelExecutor.execute(
          () -> {
            LOG.debug("Resolving SoundCloud audio URL");
            final String downloadUrl = sr.getDownloadUrl();
            GUIMediator.safeInvokeLater(
                () -> {
                  if (isDownloading(downloadUrl)) {
                    DATA_MODEL.remove(downloadUrl);
                    doRefresh();
                    return;
                  }
                  addBuiltOffEdt(() -> new SoundcloudDownload(sr));
                });
          });
    } else if (trackUrl != null) {
      DesktopParallelExecutor.execute(
          () -> {
            try {
              String url = trackUrl;
              if (trackUrl.contains("?in=")) {
                url = trackUrl.substring(0, trackUrl.indexOf("?in="));
              }
              String resolveURL = SoundcloudUtils.resolveUrl(url);
              HttpClient client =
                  HttpClientFactory.getInstance(HttpClientFactory.HttpContext.DOWNLOAD);
              String json = client.get(resolveURL, 10000);
              LinkedList<SoundcloudSearchResult> results =
                  SoundcloudUtils.fromJson(json, fromPastedUrl);
              if (results.isEmpty()) {
                GUIMediator.safeInvokeLater(
                    () ->
                        GUIMediator.showError(
                            I18n.tr("Sorry, Couldn't find a valid download location at")
                                + "<br><br><a href=\""
                                + trackUrl
                                + "\">"
                                + trackUrl
                                + "</a>"));
                return;
              }
              for (SoundcloudSearchResult urlSr : results) {
                downloadSoundcloudFromTrackUrlOrSearchResult(trackUrl, urlSr, fromPastedUrl);
              }
            } catch (Throwable e) {
              LOG.error(e.toString(), e);
            }
          });
    }
  }

  /**
   * Downloads the file a promo slide points to; the transfer is created on a background thread and
   * added on the EDT.
   *
   * @param slide the slide to download
   */
  public void openSlide(final Slide slide) {
    addBuiltOffEdt(() -> new SlideDownload(slide));
  }

  /**
   * Downloads a file over HTTP without extra headers.
   *
   * @param httpUrl the URL to download
   * @param title name shown in the Transfers table
   * @param saveFileAs file name to save as
   * @param fileSize expected size in bytes
   * @param extractAudio true to also extract the audio track of the downloaded video
   */
  public void openHttp(
      final String httpUrl,
      final String title,
      final String saveFileAs,
      final long fileSize,
      boolean extractAudio) {
    openHttp(httpUrl, title, saveFileAs, fileSize, extractAudio, null);
  }

  /**
   * Has Telluride download {@code pageUrl} itself: for pages whose video is HLS only, and, with
   * {@code audioOnly}, to keep just the audio of a page that has only muxed files.
   */
  public void openTelluride(
      final String pageUrl, final String title, final String saveFileAs, final boolean audioOnly) {
    addBuiltOffEdt(
        () ->
            new TellurideDownload(
                FrostWireUtils.getTellurideLauncherFile(),
                pageUrl,
                audioOnly,
                title,
                saveFileAs,
                SharingSettings.TORRENT_DATA_DIR_SETTING.getValue(),
                message ->
                    GUIMediator.safeInvokeLater(
                        () ->
                            GUIMediator.showError(
                                I18n.tr("Telluride could not download the video:")
                                    + "\n"
                                    + message))));
  }

  /**
   * Downloads a file over HTTP. The transfer is created on a background thread and added on the
   * EDT. When it completes with {@code extractAudio}, the audio of the video is extracted and the
   * Library's Audio view is opened with its first row selected.
   *
   * @param httpUrl the URL to download
   * @param title name shown in the Transfers table
   * @param saveFileAs file name to save as
   * @param fileSize expected size in bytes
   * @param extractAudio true to also extract the audio track of the downloaded video
   * @param httpHeaders extra request headers, may be null
   */
  public void openHttp(
      final String httpUrl,
      final String title,
      final String saveFileAs,
      final long fileSize,
      boolean extractAudio,
      final Map<String, String> httpHeaders) {
    addBuiltOffEdt(
        () ->
            new HttpDownload(httpUrl, title, saveFileAs, fileSize, null, false, true, httpHeaders) {
              @Override
              protected void onComplete() {
                final File savedFile = getSaveLocation();
                if (savedFile.exists()) {
                  // if extract audio and delete original, we need to do this before the file is
                  // scanned
                  if (extractAudio) {
                    File m4a = extractAudio(savedFile);
                    if (m4a != null) {
                      GUIMediator.safeInvokeLater(
                          () -> {
                            GUIMediator.instance().setWindow(GUIMediator.Tabs.LIBRARY);
                            LibraryMediator.instance().getLibraryExplorer().selectAudio();
                            LibraryMediator.instance().getLibraryExplorer().refreshSelection(true);

                            // Wait for the table to be loaded in order to select the first row
                            BackgroundQueuedExecutorService.schedule(
                                () -> {
                                  Thread.yield();
                                  GUIMediator.safeInvokeLater(
                                      () -> LibraryFilesTableMediator.instance().setSelectedRow(0));
                                });
                          });
                    }
                  }
                }
              }
            });
  }

  /**
   * Download a DASH video-only file, then fetch its hidden m4a sibling and mux both into the saved
   * file so it plays with sound. Runs on the HTTP thread before library scan. On any failure the
   * silent video is kept and the temp audio removed (status quo, never worse).
   */
  public void openHttpWithMuxAudio(
      final String httpUrl,
      final String title,
      final String saveFileAs,
      final long fileSize,
      final Map<String, String> httpHeaders,
      final String muxAudioUrl,
      final String muxAudioExt,
      final long muxAudioFilesize,
      final Map<String, String> muxAudioHeaders) {
    addBuiltOffEdt(
        () ->
            new HttpDownload(httpUrl, title, saveFileAs, fileSize, null, false, true, httpHeaders) {
              @Override
              protected void onComplete() {
                final File savedFile = getSaveLocation();
                if (savedFile.exists() && muxAudioUrl != null && !muxAudioUrl.isEmpty()) {
                  muxDashAudio(savedFile, muxAudioUrl, muxAudioExt, muxAudioHeaders);
                }
              }
            });
  }

  private void muxDashAudio(
      File videoMp4, String audioUrl, String audioExt, Map<String, String> audioHeaders) {
    File mp4 = videoMp4.getAbsoluteFile();
    String suffix = (audioExt != null && !audioExt.isEmpty()) ? audioExt : "m4a";
    File audioTmp =
        new File(mp4.getParentFile(), ".mux-" + mp4.getName() + "." + suffix).getAbsoluteFile();
    File mergedTmp =
        new File(mp4.getParentFile(), ".mux-" + mp4.getName() + ".merged.mp4").getAbsoluteFile();
    // googlevideo throttles long responses shut; resume across attempts.
    boolean done = false;
    for (int attempt = 1; attempt <= 3 && !done; attempt++) {
      try {
        HttpClient client = HttpClientFactory.newInstance(HttpClientFactory.HttpContext.DOWNLOAD);
        client.save(audioUrl, audioTmp, attempt > 1, audioHeaders);
        String videoExt = FilenameUtils.getExtension(mp4.getName());
        if (!com.frostwire.search.telluride.DashMux.muxIfSupported(
            mp4, audioTmp, videoExt, suffix, mergedTmp)) {
          LOG.warn(
              "No muxer for video ."
                  + videoExt
                  + " + audio ."
                  + suffix
                  + "; keeping silent video "
                  + mp4.getAbsolutePath());
          break;
        }
        java.nio.file.Files.move(
            mergedTmp.toPath(), mp4.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        LOG.info("Muxed DASH audio into " + mp4.getAbsolutePath());
        done = true;
      } catch (Throwable t) {
        LOG.warn(
            "DASH audio fetch/mux attempt "
                + attempt
                + "/3 for "
                + mp4.getName()
                + " failed: "
                + t.getMessage());
      }
    }
    try {
      deleteQuietly(audioTmp);
      deleteQuietly(mergedTmp);
    } catch (Throwable ignored) {
    }
    if (!done) {
      LOG.error(
          "Could not mux DASH audio into " + mp4.getAbsolutePath() + " (keeping silent video)");
    }
  }

  private static void deleteQuietly(File f) {
    try {
      if (f != null && f.exists() && !f.delete()) {
        f.deleteOnExit();
      }
    } catch (Throwable ignored) {
    }
  }

  private File extractAudio(File videoMp4) {
    File mp4 = videoMp4.getAbsoluteFile();
    File extractedAudio =
        new File(mp4.getParentFile(), FilenameUtils.getBaseName(mp4.getName()) + ".m4a")
            .getAbsoluteFile();
    Mp4Info inf = Mp4Info.audio(null, null, null, null);
    try {
      Mp4Demuxer.audio(mp4, extractedAudio, inf, null);
    } catch (IOException e) {
      LOG.error(
          "BTDownloadMediator.extractAudioAndRemoveOriginalVideo() error extracting audio from mp4"
              + " file: "
              + mp4.getAbsolutePath(),
          e);
      return null;
    }
    return extractedAudio;
  }

  /** Notified when the transfer selected in the Transfers table changes. */
  public interface BTDownloadSelectionListener {
    /**
     * Called when the selection changes while the Transfers tab is showing.
     *
     * @param selected the selected transfer, or null when nothing is selected
     */
    void onTransferSelected(BTDownload selected);
  }

  /**
   * Filter out all the models who are being seeded.
   *
   * @author gubatron
   */
  private static class TransfersFilter implements TableLineFilter<BTDownloadDataLine> {
    private TransfersTab.FilterMode mode = TransfersTab.FilterMode.ALL;
    private String searchKeywords;

    @Override
    public boolean allow(BTDownloadDataLine line) {
      if (line == null) {
        return false;
      }
      boolean result = false;
      if (mode == TransfersTab.FilterMode.SEEDING) {
        result = line.isSeeding();
      } else if (mode == TransfersTab.FilterMode.DOWNLOADING) {
        result = line.isDownloading();
      } else if (mode == TransfersTab.FilterMode.FINISHED) {
        result = line.isFinished();
      } else if (mode == TransfersTab.FilterMode.ALL) {
        result = true;
      }
      return result && matchKeywords(line, searchKeywords);
    }

    private boolean matchKeywords(BTDownloadDataLine line, String searchKeywords) {
      // "Steve Jobs" iTune's like search.
      if (searchKeywords == null
          || searchKeywords.isEmpty()
          || searchKeywords.trim().equals(TransfersTab.FILTER_TEXT_HINT)) {
        return true;
      }
      String hayStack = line.getDisplayName().toLowerCase();
      final String[] tokens = searchKeywords.split("\\s");
      if (tokens.length == 1) {
        return hayStack.contains(tokens[0].toLowerCase());
      } else {
        for (String needle : tokens) {
          if (!hayStack.contains(needle.toLowerCase())) {
            return false;
          }
        }
      }
      return true;
    }

    void update(TransfersTab.FilterMode mode, String searchKeywords) {
      this.mode = mode;
      this.searchKeywords = searchKeywords;
    }

    void update(String searchKeywords) {
      this.searchKeywords = searchKeywords;
    }
  }
}
