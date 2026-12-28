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

package com.limegroup.gnutella;

import com.frostwire.bittorrent.BTDownload;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.BTEngineAdapter;
import com.frostwire.gui.bittorrent.DesktopIpfs;
import com.frostwire.search.relay.BTEngineListenerChain;
import com.frostwire.util.Logger;
import com.limegroup.gnutella.settings.UpdateSettings;
import java.io.File;
import java.util.Objects;

/**
 * Bridges BTEngine download events to the {@link ActivityCallback}: new downloads are added to the
 * transfer UI and engine progress updates are forwarded. Update downloads and internal magnet-fetch
 * pseudo-downloads are filtered out.
 */
public final class DownloadManagerImpl implements DownloadManager {
  private static final Logger LOG = Logger.getLogger(DownloadManagerImpl.class);
  private final ActivityCallback activityCallback;

  /**
   * Creates a manager that reports engine events to the given callback.
   *
   * @param downloadCallback the UI callback that receives added and updated downloads
   */
  public DownloadManagerImpl(ActivityCallback downloadCallback) {
    this.activityCallback = downloadCallback;
  }

  private void addDownload(BTDownload dl) {
    synchronized (this) {
      activityCallback.addDownload(dl);
    }
  }

  private void updateDownload(BTDownload dl) {
    synchronized (this) {
      activityCallback.updateDownload(dl);
    }
  }

  /**
   * Installs the engine listener (chained, preserving any existing one) and asks the engine to
   * restore the downloads saved in a previous session. Failures are logged, never thrown.
   */
  public void loadSavedDownloadsAndScheduleWriting() {
    try {
      BTEngine engine = BTEngine.getInstance();
      BTEngineListenerChain.install(
          engine,
          new BTEngineAdapter() {
            @Override
            public void downloadAdded(BTEngine engine, BTDownload dl) {

              if (engine == null || dl == null) {
                LOG.info(
                    "DownloadManagerImpl::loadSavedDownloadsAndScheduleWriting::BTEngineListener::downloadAdded: engine or dl are null, aborted.");
                return;
              }
              LOG.info(
                  "DownloadManagerImpl::loadSavedDownloadsAndScheduleWriting::BTEngineListener::downloadAdded: name="
                      + dl.getName());
              if (isUserTransfer(dl)) {
                addDownload(dl);
                DesktopIpfs.transfers().updateWebSeeds(dl);
              }
            }

            @Override
            public void downloadFinished(BTEngine engine, BTDownload dl) {
              if (isUserTransfer(dl)) {
                DesktopIpfs.transfers().finished(dl);
              }
            }

            @Override
            public void downloadUpdate(BTEngine engine, BTDownload dl) {
              updateDownload(dl);
            }
          }); // BTEngineListenerChain.install preserves any existing listener
      engine.restoreDownloads();
    } catch (Throwable e) {
      LOG.error("General error loading saved downloads", e);
    }
  }

  /** False for the metadata of a magnet being fetched and for FrostWire's own updates. */
  private static boolean isUserTransfer(BTDownload dl) {
    String name = dl.getName();
    if (name == null || name.contains("fetch_magnet:")) {
      return false;
    }
    File savePath = dl.getSavePath();
    if (savePath.toString().contains("fetch_magnet")) {
      return false;
    }
    // don't add frostwire update downloads to the download manager.
    final File parentFile = savePath.getParentFile();
    // save path must have been a root folder, like D:\, so no parent file.
    if (Objects.requireNonNullElse(parentFile, savePath)
        .getAbsolutePath()
        .equals(UpdateSettings.UPDATES_DIR.getAbsolutePath())) {
      LOG.info(
          "DownloadManagerImpl::isUserTransfer: Update download, not adding to transfer manager: "
              + savePath);
      return false;
    }
    return true;
  }
}
