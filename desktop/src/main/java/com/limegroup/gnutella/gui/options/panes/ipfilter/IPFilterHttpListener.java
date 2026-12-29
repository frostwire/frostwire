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

package com.limegroup.gnutella.gui.options.panes.ipfilter;

import com.frostwire.util.http.HttpClient;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.options.panes.IPFilterPaneItem;
import java.util.List;
import java.util.Map;

/**
 * Shows the progress of a block list download in the pane's progress bar, if the server says how
 * long the list is. The pane itself saves and imports the list, or reports that it failed.
 */
public class IPFilterHttpListener extends HttpClient.HttpClientListenerAdapter {
  private final IPFilterPaneItem ipFilterPaneItem;
  private final String downloadingString = I18n.tr("Downloading");
  private long totalRead = 0;
  private long contentLength = -1;

  /**
   * Creates a listener for one download.
   *
   * @param ipFilterPaneItem the pane whose progress bar is driven
   */
  public IPFilterHttpListener(IPFilterPaneItem ipFilterPaneItem) {
    this.ipFilterPaneItem = ipFilterPaneItem;
  }

  @Override
  public void onData(HttpClient client, byte[] buffer, int offset, int length) {
    totalRead += length;
    if (contentLength != -1) {
      ipFilterPaneItem.updateProgressBar(
          (int) (totalRead * 100.0f / contentLength), downloadingString);
    }
  }

  @Override
  public void onHeaders(HttpClient httpClient, Map<String, List<String>> headerFields) {
    if (headerFields != null && headerFields.containsKey("Content-Length")) {
      List<String> contentLengthHeader = headerFields.get("Content-Length");
      if (contentLengthHeader != null && !contentLengthHeader.isEmpty()) {
        contentLength = Long.parseLong(contentLengthHeader.get(0));
      }
    }
  }
}
