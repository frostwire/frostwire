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

package com.frostwire.gui.updates;

/**
 * Holds the latest update announcement received from the update server and exposes its state to the
 * UI: whether the running FrostWire is the latest version. FrostWire does not download installers;
 * when a newer version is out the user is told and sent to the download page on the website, see
 * {@code UpdateManager}. Singleton, see {@link #instance()}.
 *
 * @author gubatron
 * @author aldenml
 */
public final class UpdateMediator {
  private static UpdateMediator instance;
  private UpdateMessage latestMsg;

  private UpdateMediator() {}

  /** Returns the singleton, creating it on first use. Not synchronized: call it from the EDT. */
  public static UpdateMediator instance() {
    if (instance == null) {
      instance = new UpdateMediator();
    }
    return instance;
  }

  /**
   * Returns true when the latest announcement names a version and it is not newer than the running
   * FrostWire, that is, no update is pending. False when nothing was announced yet.
   */
  public boolean isUpdated() {
    return latestMsg != null
        && latestMsg.getVersion() != null
        && !latestMsg.getVersion().trim().equals("")
        && !UpdateManager.isFrostWireOld(latestMsg);
  }

  /**
   * Returns the version of the latest update announcement, or an empty string when there is none.
   */
  public String getLatestVersion() {
    return latestMsg != null ? latestMsg.getVersion() : "";
  }

  /**
   * Forgets the current announcement and starts a forced update check on a new thread, right away.
   */
  public void checkForUpdate() {
    latestMsg = null;
    UpdateManager.scheduleUpdateCheckTask(0, true);
  }

  void setUpdateMessage(UpdateMessage msg) {
    this.latestMsg = msg;
  }
}
