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

package com.frostwire.desktop;

import com.frostwire.platform.AbstractPlatform;
import com.frostwire.platform.DefaultFileSystem;
import com.frostwire.platform.VPNMonitor;
import com.frostwire.search.engines.SearchEngineAdapter;
import com.limegroup.gnutella.gui.search.DesktopSearchEngines;
import java.awt.*;

/**
 * Desktop implementation of the shared {@code Platform} abstraction: default file system, desktop
 * paths and settings, the desktop VPN monitor and search engine adapter. The UI thread is the AWT
 * event dispatch thread.
 *
 * @author gubatron
 * @author aldenml
 */
public final class DesktopPlatform extends AbstractPlatform {
  private final DesktopVPNMonitor vpn;

  /** Creates the platform and its VPN monitor. */
  public DesktopPlatform() {
    super(new DefaultFileSystem(), new DesktopPaths(), new DesktopSettings());
    this.vpn = new DesktopVPNMonitor();
  }

  @Override
  public VPNMonitor vpn() {
    return vpn;
  }

  @Override
  public SearchEngineAdapter searchEngineAdapter() {
    return DesktopSearchEngines.adapter();
  }

  @Override
  public boolean isUIThread() {
    return EventQueue.isDispatchThread();
  }
}
