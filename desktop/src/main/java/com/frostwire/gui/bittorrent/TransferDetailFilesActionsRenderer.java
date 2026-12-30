/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa), Jose Molina (@votaguz)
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

import com.frostwire.bittorrent.BTDownloadItem;
import com.frostwire.bittorrent.PiecePriorities;
import com.frostwire.gui.AlphaIcon;
import com.frostwire.gui.components.transfers.TransferDetailFiles;
import com.frostwire.transfers.TransferItem;
import com.frostwire.util.MediaSource;
import com.frostwire.util.PlaybackUtil;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.actions.LimeAction;
import com.limegroup.gnutella.gui.search.FWAbstractJPanelTableCellRenderer;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import javax.swing.*;
import net.miginfocom.swing.MigLayout;

/**
 * Table cell renderer and editor-like actions of the file list in Transfer Details. Each row shows
 * play and share icons for a file (lit when the file is complete) or a Download link when the file
 * was skipped. Play and Share are also available as standalone actions for menus.
 */
public class TransferDetailFilesActionsRenderer extends FWAbstractJPanelTableCellRenderer {
  // Lazy-loaded icons to avoid EDT blocking during class loading
  private static ImageIcon play_solid;
  private static AlphaIcon play_transparent;
  private static ImageIcon share_solid;
  private static AlphaIcon share_faded;
  private static volatile boolean iconsLoaded = false;
  private static Runnable onDownloadStartedCallback;

  /** Lazy load icons on first access to avoid EDT blocking during class loading */
  private static synchronized void ensureIconsLoaded() {
    if (iconsLoaded) {
      return;
    }
    try {
      play_solid = GUIMediator.getThemeImage("search_result_play_over");
      play_transparent = new AlphaIcon(play_solid, 0.1f);
      share_solid = GUIMediator.getThemeImage("transfers_sharing_over");
      share_faded = new AlphaIcon(share_solid, 0.1f);
      iconsLoaded = true;
    } catch (Exception e) {
      e.printStackTrace();
    }
  }

  /**
   * Registers the callback that runs on the EDT after a skipped file has been given normal
   * priority, so the owner can refresh its view. Static: it is shared by every renderer instance,
   * and a new callback replaces the previous one.
   *
   * @param callback the callback, or null to clear it
   */
  public static void setOnDownloadStartedCallback(Runnable callback) {
    onDownloadStartedCallback = callback;
  }

  private final JLabel playButton;
  private final JLabel shareButton;
  private final JLabel downloadButton;
  private TransferDetailFiles.TransferItemHolder transferItemHolder;

  /**
   * Creates the renderer with its play, share and download controls; the theme icons are loaded on
   * first use. Create it on the EDT.
   */
  public TransferDetailFilesActionsRenderer() {
    ensureIconsLoaded(); // Ensure icons are loaded on first use
    setBorder(BorderFactory.createEmptyBorder(0, 0, 2, 0));
    setLayout(
        new MigLayout("gap 2px, fillx, center, insets 5px 5px 5px 5px", "[20px!][20px!][80px!]"));
    playButton = new JLabel(play_transparent);
    playButton.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseReleased(MouseEvent e) {
            if (e.getButton() == MouseEvent.BUTTON1) {
              onPlay();
            }
          }
        });
    shareButton = new JLabel(share_faded);
    shareButton.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseReleased(MouseEvent e) {
            if (e.getButton() == MouseEvent.BUTTON1) {
              onShare();
            }
          }
        });
    downloadButton = new JLabel(I18n.tr("Download"));
    downloadButton.setForeground(new Color(0, 102, 204));
    downloadButton.setCursor(new Cursor(Cursor.HAND_CURSOR));
    downloadButton.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseReleased(MouseEvent e) {
            if (e.getButton() == MouseEvent.BUTTON1) {
              onDownload();
            }
          }
        });
    add(playButton, "width 20px!, growx 0, aligny top, push");
    add(shareButton, "width 20px!, growx 0, aligny top, push");
    add(downloadButton, "width 80px!, growx 0, aligny top, push");
  }

  @Override
  protected void updateUIData(Object dataHolder, JTable table, int row, int column) {
    cancelEdit(); // Gubatron: This is what solved the flickering/empty cell bug when the first
    // column cells were clicked on. -Dec 28th 2020
    if (!(dataHolder instanceof TransferDetailFiles.TransferItemHolder)) {
      if (transferItemHolder != null) {
        updateButtons();
      }
      return;
    }
    transferItemHolder = (TransferDetailFiles.TransferItemHolder) dataHolder;
    updateButtons();
  }

  private void onPlay() {
    if (!transferItemHolder.complete) {
      return;
    }
    new PlayAction(transferItemHolder).actionPerformed(null);
  }

  private void onShare() {
    shareItem(transferItemHolder);
  }

  /**
   * Creates and seeds a torrent from the file's on-disk copy. Only complete files are shareable;
   * missing files are refused with a clear error. Shared by the row button and the popup menu.
   */
  static void shareItem(TransferDetailFiles.TransferItemHolder holder) {
    if (holder == null || !holder.complete) {
      return;
    }
    File file = holder.transferItem.getFile();
    if (file == null || !file.exists()) {
      GUIMediator.showError(I18n.tr("Cannot share this file because it no longer exists on disk."));
      return;
    }
    // Hashing the file can take long: like the transfer's own seed action, it waits on the queue
    // for making torrents instead of a thread started on the EDT.
    TorrentUtil.askForPermissionToSeedAndSeedDownloads(
        null,
        () ->
            TorrentMakerQueue.schedule(
                () -> {
                  TorrentUtil.makeTorrentAndDownload(file, null, true);
                  GUIMediator.safeInvokeLater(
                      () -> BTDownloadMediator.instance().updateTableFilters());
                }));
  }

  private void onDownload() {
    if (transferItemHolder == null || !transferItemHolder.skipped) {
      return;
    }
    startDownload(transferItemHolder.transferItem);
  }

  private static void startDownload(TransferItem item) {
    if (!(item instanceof BTDownloadItem)) {
      return;
    }
    BTDownloadItem btItem = (BTDownloadItem) item;
    BackgroundQueuedExecutorService.schedule(
        () -> {
          btItem.setPriority(PiecePriorities.DEFAULT);
          GUIMediator.safeInvokeLater(
              () -> {
                if (onDownloadStartedCallback != null) {
                  onDownloadStartedCallback.run();
                }
              });
        });
  }

  private void updateButtons() {
    if (transferItemHolder == null) {
      return;
    }
    boolean skipped = transferItemHolder.skipped;
    playButton.setVisible(!skipped);
    shareButton.setVisible(!skipped);
    downloadButton.setVisible(skipped);
    if (!skipped) {
      playButton.setIcon(transferItemHolder.complete ? play_solid : play_transparent);
      shareButton.setIcon(transferItemHolder.complete ? share_solid : share_faded);
    }
    playButton.invalidate();
    shareButton.invalidate();
    downloadButton.invalidate();
  }

  /**
   * Action that shows the file in the operating system's file manager. The file system check runs
   * off the EDT as part of the launch.
   */
  public static final class OpenInFolderAction extends AbstractAction {
    private final TransferDetailFiles.TransferItemHolder transferItemHolder;

    /**
     * Creates the "Explore" action for a file of a transfer.
     *
     * @param itemHolder the row's file
     */
    public OpenInFolderAction(TransferDetailFiles.TransferItemHolder itemHolder) {
      transferItemHolder = itemHolder;
      putValue(Action.NAME, I18n.tr("Explore"));
      putValue(LimeAction.SHORT_NAME, I18n.tr("Explore"));
      putValue(Action.SHORT_DESCRIPTION, I18n.tr("Open Folder Containing the File"));
      putValue(LimeAction.ICON_NAME, "LIBRARY_EXPLORE");
    }

    /**
     * Opens the folder that contains the file, if the file still exists.
     *
     * @param ae the event, not used
     */
    public void actionPerformed(ActionEvent ae) {
      File selectedFile = transferItemHolder.transferItem.getFile();
      // isFile() reads the file system, so it runs with the launch, off the EDT
      GUIMediator.launchExplorer(
          () ->
              selectedFile.isFile() && selectedFile.getParentFile() != null ? selectedFile : null);
    }
  }

  /**
   * Action that plays a file of a transfer: media files in the player, other files with the
   * system's default application.
   */
  public static final class PlayAction extends AbstractAction {
    private final TransferDetailFiles.TransferItemHolder transferItemHolder;

    /**
     * Creates the "Play" action for a file of a transfer.
     *
     * @param itemHolder the row's file
     */
    public PlayAction(TransferDetailFiles.TransferItemHolder itemHolder) {
      transferItemHolder = itemHolder;
      putValue(Action.NAME, I18n.tr("Play"));
      putValue(LimeAction.SHORT_NAME, I18n.tr("Play"));
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      File file = transferItemHolder.transferItem.getFile();
      // by name: this runs on the EDT, and playInOS opens the file off it
      // (Icebase #60d22d3398dd, frostwire/frostwire#1581)
      if (PlaybackUtil.isPlayableFile(file.getName())) {
        GUIMediator.instance().playInOS(new MediaSource(file));
      } else {
        GUIMediator.launchFile(file);
      }
    }
  }

  /**
   * Action that creates a torrent from a file of a transfer and seeds it, after asking for
   * permission to seed. Hashing runs on the background queue.
   */
  public static final class ShareAction extends AbstractAction {
    private final TransferDetailFiles.TransferItemHolder transferItemHolder;

    /**
     * Creates the "Share" action for a file of a transfer.
     *
     * @param itemHolder the row's file
     */
    public ShareAction(TransferDetailFiles.TransferItemHolder itemHolder) {
      transferItemHolder = itemHolder;
      putValue(Action.NAME, I18n.tr("Share"));
      putValue(LimeAction.SHORT_NAME, I18n.tr("Share"));
      putValue(Action.SHORT_DESCRIPTION, I18n.tr("Create a torrent from this file and seed it"));
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      shareItem(transferItemHolder);
    }
  }

  /**
   * Action that starts downloading a file that was skipped in a torrent, by raising its priority to
   * normal on a background thread.
   */
  public static final class DownloadAction extends AbstractAction {
    private final TransferDetailFiles.TransferItemHolder transferItemHolder;

    /**
     * Creates the "Download" action for a file of a transfer.
     *
     * @param itemHolder the row's file
     */
    public DownloadAction(TransferDetailFiles.TransferItemHolder itemHolder) {
      transferItemHolder = itemHolder;
      putValue(Action.NAME, I18n.tr("Download"));
      putValue(LimeAction.SHORT_NAME, I18n.tr("Download"));
      putValue(Action.SHORT_DESCRIPTION, I18n.tr("Start downloading this file"));
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      startDownload(transferItemHolder.transferItem);
    }
  }
}
