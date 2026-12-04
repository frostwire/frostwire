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

package com.frostwire.gui.components.transfers;

import com.frostwire.gui.bittorrent.BittorrentDownload;
import com.frostwire.gui.bittorrent.TransferDetailFilesActionsRenderer;
import com.frostwire.transfers.TransferItem;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.Logger;
import com.frostwire.util.SafeText;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.util.WarmExecutors;
import com.limegroup.gnutella.settings.BittorrentSettings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import javax.swing.*;
import net.miginfocom.swing.MigLayout;

/**
 * Files card of the transfer detail pane: a table of the torrent's files with progress, size, type
 * and download priority, plus a checkbox to show or hide skipped files. Libtorrent is read on a
 * serial background queue; the table is updated on the EDT, and the checkbox only filters a cached
 * holder list.
 */
public final class TransferDetailFiles extends JPanel
    implements TransferDetailComponent.TransferDetailPanel {
  private static final Logger LOG = Logger.getLogger(TransferDetailFiles.class);

  /** Rebuilds of the file rows requested from the EDT. */
  private static final ExecutorService REBUILDS =
      WarmExecutors.serialQueue("TransferDetailFiles-Rebuild");

  private final TransferDetailFilesTableMediator tableMediator;
  private final JCheckBox showSkippedCheckbox;
  private BittorrentDownload btDownload;

  /**
   * Cached full holder list (includes skipped files) for the current torrent. Rebuilt from JNI only
   * when the transfer data changes (new pieces, priority changes). Checkbox clicks merely filter
   * this cached list on the EDT — zero JNI, instant response.
   */
  private List<TransferItemHolder> allHolders = Collections.emptyList();

  private boolean cachedIsPartial = false;

  /**
   * Monotonically-increasing sequence number for rebuildHolders calls. Each invokeLater checks
   * whether a newer rebuild has superseded it, preventing stale updates from out-of-order
   * background completions.
   */
  private volatile long rebuildSequence = 0;

  /**
   * Torrent progress/state captured when {@link #allHolders} was last built. The refresh loop
   * compares these to detect drift while a transfer is still moving; a settled (all-complete,
   * unchanged) torrent skips JNI.
   */
  private int lastBuiltTorrentProgress = -1;

  private TransferState lastBuiltTorrentState;
  private volatile long lastProgressRebuildMillis;

  TransferDetailFiles() {
    tableMediator = new TransferDetailFilesTableMediator();
    showSkippedCheckbox = new JCheckBox(I18n.tr("Show skipped files"));
    showSkippedCheckbox.setSelected(
        BittorrentSettings.SHOW_SKIPPED_FILES_IN_TRANSFER_DETAIL.getValue());
    showSkippedCheckbox.setVisible(false);
    showSkippedCheckbox.addItemListener(
        e -> {
          BittorrentSettings.SHOW_SKIPPED_FILES_IN_TRANSFER_DETAIL.setValue(
              showSkippedCheckbox.isSelected());
          // Checkbox click = instant filter of cached holders. No background thread, no JNI.
          applyFilterOnEdt();
        });

    Runnable refreshCallback =
        () -> {
          if (btDownload != null) {
            rebuildHolders(btDownload);
          }
        };
    TransferDetailFilesActionsRenderer.setOnDownloadStartedCallback(refreshCallback);
    tableMediator.setOnPriorityChangedCallback(refreshCallback);

    setLayout(new MigLayout("fillx, insets 0 0 0 0, wrap 1"));
    add(showSkippedCheckbox, "growx, gapleft 5, gaptop 5");
    add(tableMediator.getComponent(), "gap 0 0 0 0, growx, growy");
  }

  /**
   * Filters the cached {@link #allHolders} based on the current "Show skipped files" setting and
   * updates the table — entirely on the EDT, zero JNI calls.
   */
  private void applyFilterOnEdt() {
    boolean showSkipped = BittorrentSettings.SHOW_SKIPPED_FILES_IN_TRANSFER_DETAIL.getValue();
    showSkippedCheckbox.setVisible(cachedIsPartial);

    if (allHolders.isEmpty()) {
      tableMediator.setHolders(Collections.emptyList());
      return;
    }

    int visibleCount = 0;
    for (TransferItemHolder h : allHolders) {
      if (!h.skipped || showSkipped) {
        visibleCount++;
      }
    }
    List<TransferItemHolder> visible = new ArrayList<>(visibleCount);
    for (TransferItemHolder h : allHolders) {
      if (!h.skipped || showSkipped) {
        visible.add(h);
      }
    }
    tableMediator.setHolders(visible);
  }

  @Override
  public void updateData(BittorrentDownload btDownload) {
    if (btDownload == null || btDownload.getDl() == null) {
      return;
    }
    // If this is the same torrent and we already have cached holders, the
    // refresh loop is just telling us to repaint with current data. The
    // cached holders are already up-to-date (or will be refreshed by the
    // priority-changed / download-started callbacks), unless torrent
    // progress/state drifted while the transfer is still moving.
    if (this.btDownload == btDownload && !allHolders.isEmpty()) {
      refreshStaleProgress(btDownload);
      return;
    }
    // New torrent or first view — rebuild from JNI in background.
    rebuildHolders(btDownload);
  }

  /**
   * Refresh-loop entry: re-applies the skipped-files filter, rebuilding the cached holders first
   * when torrent progress/state drifted while the transfer is still moving. Settled torrents (all
   * files complete, progress and state unchanged) skip JNI entirely.
   */
  private void refreshStaleProgress(BittorrentDownload target) {
    if (target.getDl() == null) {
      SwingUtilities.invokeLater(this::applyFilterOnEdt);
      return;
    }
    if (!SwingUtilities.isEventDispatchThread() && holdersSettled(target)) {
      SwingUtilities.invokeLater(this::applyFilterOnEdt);
      return;
    }
    long now = System.currentTimeMillis();
    if (now - lastProgressRebuildMillis < 2500) {
      SwingUtilities.invokeLater(this::applyFilterOnEdt);
      return;
    }
    lastProgressRebuildMillis = now;
    rebuildHolders(target);
  }

  private boolean holdersSettled(BittorrentDownload target) {
    for (TransferItemHolder holder : allHolders) {
      if (!holder.complete) {
        return false;
      }
    }
    try {
      com.frostwire.bittorrent.BTDownload download = target.getDl();
      return download != null
          && download.getProgress() == lastBuiltTorrentProgress
          && download.getState() == lastBuiltTorrentState;
    } catch (Throwable ignored) {
      return false;
    }
  }

  private void rebuildHolders(BittorrentDownload target) {
    final long mySequence = ++rebuildSequence;
    Runnable task =
        () -> {
          try {
            // All JNI calls happen here, off the EDT.
            boolean newIsPartial = target.getDl().isPartial();
            List<TransferItem> items = target.getDl().getItems();
            List<TransferItemHolder> holders = Collections.emptyList();
            if (items != null && !items.isEmpty()) {
              holders = new ArrayList<>(items.size());
              int i = 0;
              for (TransferItem item : items) {
                holders.add(new TransferItemHolder(i++, item));
              }
            }
            final boolean finalIsPartial = newIsPartial;
            final List<TransferItemHolder> finalHolders = holders;
            int builtProgress = -1;
            TransferState builtState = null;
            try {
              builtProgress = target.getDl().getProgress();
              builtState = target.getDl().getState();
            } catch (Throwable ignored) {
            }
            final int finalBuiltProgress = builtProgress;
            final TransferState finalBuiltState = builtState;
            SwingUtilities.invokeLater(
                () -> {
                  // If a newer rebuild has started (higher sequence number),
                  // this update is stale and should be skipped.
                  if (mySequence != rebuildSequence) {
                    return;
                  }
                  this.btDownload = target;
                  this.cachedIsPartial = finalIsPartial;
                  this.allHolders = finalHolders;
                  this.lastBuiltTorrentProgress = finalBuiltProgress;
                  this.lastBuiltTorrentState = finalBuiltState;
                  showSkippedCheckbox.setVisible(finalIsPartial);
                  applyFilterOnEdt();
                });
          } catch (Throwable e) {
            LOG.error("Error rebuilding transfer file holders", e);
          }
        };

    if (SwingUtilities.isEventDispatchThread()) {
      // Its own worker, already running, so the task starts at once and never waits behind other
      // background work, without starting a thread on the EDT.
      REBUILDS.execute(task);
    } else {
      // Called from TransferDetailComponent's background refresh loop.
      task.run();
    }
  }

  /**
   * A Transfer item does not know its own position within the torrent item list, this class keeps
   * that number and a reference to the transfer item.
   *
   * <p>Also, this is necessary to update the table, since tableMediator.update() doesn't work with
   * plain TransferItems
   */
  public static class TransferItemHolder {
    /** The file this holder describes. */
    public final TransferItem transferItem;

    final int fileOffset;

    // Pre-computed on the background thread so renderers never call JNI on the EDT.
    /** True when the file was fully downloaded when the holder was built. */
    public final boolean complete;

    /** Download progress of the file, 0 to 100 (100 when {@link #complete}). */
    public final int progress;

    /** True when the file is set not to download. */
    public final boolean skipped;

    /**
     * libtorrent file priority, 0 (don't download) to 7 (maximum); see {@link
     * TransferDetailFilesDataLine#priorityToString(int)}.
     */
    public final int priority;

    final String displayName;
    final String fileType;

    TransferItemHolder(int fileOffset, TransferItem transferItem) {
      this.fileOffset = fileOffset;
      this.transferItem = transferItem;
      // isComplete() / getProgress() / isSkipped() / getPriority() call JNI — safe here because
      // TransferItemHolder is always constructed inside a background thread.
      this.complete = transferItem.isComplete();
      this.progress = this.complete ? 100 : transferItem.getProgress();
      this.skipped = transferItem.isSkipped();
      this.priority = transferItem.getPriority();
      String fileName = SafeText.sanitize(transferItem.getName());
      this.displayName = fileName;
      int extensionSeparator = fileName.lastIndexOf('.');
      this.fileType =
          extensionSeparator >= 0 && extensionSeparator + 1 < fileName.length()
              ? fileName.substring(extensionSeparator + 1)
              : "";
    }

    @Override
    public int hashCode() {
      return fileOffset;
    }

    @Override
    public boolean equals(Object obj) {
      return obj instanceof TransferItemHolder
          && ((TransferItemHolder) obj).fileOffset == fileOffset;
    }
  }
}
