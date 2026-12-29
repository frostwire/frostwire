/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Grzesiek Rzaca (grzesiekrzaca)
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

import com.frostwire.bittorrent.BTEngine;
import com.limegroup.gnutella.gui.util.BackgroundExecutorService;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * Polls whether a VPN is active and tells the registered listeners. VPN-Drop protection depends on
 * it, so {@link VPNDropGuard#start} has the GUI timer call {@link #refresh()} for as long as
 * FrostWire runs, whatever the status bar shows. It is called often, but the check runs at most
 * once per 20 seconds, on a background thread, and the results are delivered on the EDT.
 */
public class VPNStatusRefresher {
  private static VPNStatusRefresher instance;
  // volatile: throttled on the EDT, reset by the background check while the engine isn't set up
  private volatile long lastRefresh = 0;
  private final Set<VPNStatusListener> clients = new CopyOnWriteArraySet<>();
  private boolean active = true;

  VPNStatusRefresher() {}

  /** Returns the singleton, creating it on first call. The lazy creation is synchronized. */
  public static synchronized VPNStatusRefresher getInstance() {
    if (instance == null) {
      instance = new VPNStatusRefresher();
    }
    return instance;
  }

  /**
   * Registers a listener for VPN status results. Safe from any thread, also while a report is being
   * delivered: the startup thread registers the VPN-Drop guard while the EDT may be notifying.
   *
   * @param listener called on the EDT with true when a VPN is active
   */
  public void addRefreshListener(VPNStatusListener listener) {
    clients.add(listener);
  }

  /**
   * Starts a VPN check unless the last one began less than 20 seconds ago or the refresher was shut
   * down. The check runs on a background thread and may block; the BitTorrent engine must be ready,
   * and if it is not, nothing is reported and the next call tries again immediately. Listeners are
   * then notified on the EDT; a listener that throws does not stop the others.
   */
  public void refresh() {
    if (!active) {
      return;
    }
    long now = System.currentTimeMillis();
    long REFRESH_INTERVAL_IN_MILLIS = 20000;
    if (lastRefresh == 0 || (now - lastRefresh >= REFRESH_INTERVAL_IN_MILLIS)) {
      lastRefresh = now;
      BackgroundExecutorService.schedule(
          () -> {
            if (!active) {
              return;
            }
            if (BTEngine.getInstanceIfReady() == null) {
              // The VPN check needs the engine. Until startup sets it up, report nothing rather
              // than a guessed "VPN off" that VPN-Drop protection would act on, and let the next
              // refresh try again instead of waiting out the throttle.
              lastRefresh = 0;
              return;
            }
            // possibly blocking code
            final boolean isVPNActive = VPNs.isVPNActive();
            if (!active) {
              return;
            }
            GUIMediator.safeInvokeLater(
                () -> {
                  if (!active) {
                    return;
                  }
                  notifyListeners(isVPNActive);
                });
          });
    }
  }

  /** Tells every registered listener; one that throws does not stop the others. */
  void notifyListeners(boolean isVPNActive) {
    for (VPNStatusListener client : clients) {
      try {
        client.onStatusUpdated(isVPNActive);
      } catch (Exception e) { // client messed up in some way, but we go on.
        e.printStackTrace();
      }
    }
  }

  /**
   * Stops the refresher for good: later {@link #refresh()} calls do nothing and results of checks
   * already running are dropped.
   */
  public void shutdown() {
    active = false;
  }

  interface VPNStatusListener {
    void onStatusUpdated(boolean vpnIsOn);
  }
}
