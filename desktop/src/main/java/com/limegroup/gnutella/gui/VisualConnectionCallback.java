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

package com.limegroup.gnutella.gui;

import com.frostwire.bittorrent.BTDownload;
import com.frostwire.gui.tabs.TransfersTab;
import com.limegroup.gnutella.ActivityCallback;
import java.io.File;
import javax.swing.*;

/**
 * This class is the gateway from the backend to the frontend. It delegates all callbacks to the
 * appropriate frontend classes, and it also handles putting calls onto the Swing thread as
 * necessary.
 *
 * <p>It implements the `ActivityCallback` callback interface, designed to make it easy to swap UIs.
 */
public final class VisualConnectionCallback implements ActivityCallback {
  private static VisualConnectionCallback INSTANCE;

  private VisualConnectionCallback() {}

  /** Returns the singleton, creating it on first call. The lazy creation is not synchronized. */
  public static VisualConnectionCallback instance() {
    if (INSTANCE == null) {
      INSTANCE = new VisualConnectionCallback();
    }
    return INSTANCE;
  }

  /** Show active downloads */
  public void showDownloads() {
    SwingUtilities.invokeLater(
        () -> GUIMediator.instance().showTransfers(TransfersTab.FilterMode.ALL));
  }

  /** Tell the GUI to deiconify. */
  public void restoreApplication() {
    SwingUtilities.invokeLater(GUIMediator::restoreView);
  }

  /** Returns the MainFrame. */
  private MainFrame mf() {
    return GUIMediator.instance().getMainFrame();
  }

  /**
   * Opens a torrent file handed to the app (for example by the OS). Queued on the EDT with {@code
   * SwingUtilities.invokeLater}; safe to call from any thread.
   *
   * @param torrentFile the .torrent file
   */
  public void handleTorrent(final File torrentFile) {
    SwingUtilities.invokeLater(() -> GUIMediator.instance().openTorrentFile(torrentFile, false));
  }

  /**
   * Opens a magnet link handed to the app. Queued on the EDT with {@code
   * SwingUtilities.invokeLater}; safe to call from any thread. Note that {@code partialDownload} is
   * also stored as the remote-downloads-allowed flag of {@code GUIMediator}.
   *
   * @param request the magnet link
   * @param partialDownload true to let the user choose which files to download
   */
  public void handleTorrentMagnet(final String request, final boolean partialDownload) {
    SwingUtilities.invokeLater(
        () -> {
          GUIMediator.instance().setRemoteDownloadsAllowed(partialDownload);
          GUIMediator.instance().openTorrentURI(request, partialDownload);
        });
  }

  @Override
  public void addDownload(BTDownload dl) {
    Runnable doWorkRunnable = new AddDownload(dl);
    GUIMediator.safeInvokeLater(doWorkRunnable);
  }

  @Override
  public void updateDownload(BTDownload dl) {
    // no need of running this in the UI thread
    mf().getBTDownloadMediator().updateDownload(dl);
  }

  /**
   * Returns whether downloads requested from outside are allowed. Waits for the EDT to have created
   * the {@code GUIMediator} first, so it blocks the caller and must not be called from the EDT
   * while it is busy.
   */
  public boolean isRemoteDownloadsAllowed() {
    try {
      SwingUtilities.invokeAndWait(GUIMediator::instance);
    } catch (Exception e) {
      System.out.println("Failed to create GUIMediator");
      e.printStackTrace();
    }
    return GUIMediator.instance().isRemoteDownloadsAllowed();
  }

  private class AddDownload implements Runnable {
    private final BTDownload mgr;

    AddDownload(BTDownload mgr) {
      this.mgr = mgr;
    }

    public void run() {
      mf().getBTDownloadMediator().addDownload(mgr);
    }
  }
}
