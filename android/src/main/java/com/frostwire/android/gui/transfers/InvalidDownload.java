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

package com.frostwire.android.gui.transfers;

import com.frostwire.android.R;
import com.frostwire.search.SearchResult;
import com.frostwire.transfers.Transfer;
import com.frostwire.transfers.TransferItem;
import com.frostwire.transfers.TransferState;
import java.io.File;
import java.util.Date;
import java.util.List;

/**
 * Placeholder {@code Transfer} shown for a download that could not be started, for example an
 * unsupported result type. It never makes progress: all numeric values are 0, its state is {@code
 * UNKNOWN} and name, size paths and items are null or empty.
 *
 * @author gubatron
 * @author aldenml
 */
public class InvalidDownload implements Transfer, InvalidTransfer {

  private final int reasonResId;
  private final SearchResult sr;

  /**
   * Creates a placeholder for a result that could not be downloaded.
   *
   * @param reasonResId string resource id of the reason shown to the user
   * @param searchResult the result that failed, kept so it can be retried; may be null
   */
  public InvalidDownload(int reasonResId, SearchResult searchResult) {
    this.reasonResId = reasonResId;
    this.sr = searchResult;
  }

  /** Creates a placeholder with the "download type not supported" reason and no search result. */
  public InvalidDownload() {
    this.reasonResId = R.string.download_type_not_supported;
    sr = null;
  }

  @Override
  public String getDisplayName() {
    return null;
  }

  @Override
  public TransferState getState() {
    return TransferState.UNKNOWN;
  }

  @Override
  public int getProgress() {
    return 0;
  }

  @Override
  public long getSize() {
    return 0;
  }

  @Override
  public Date getCreated() {
    return null;
  }

  @Override
  public long getBytesReceived() {
    return 0;
  }

  @Override
  public long getBytesSent() {
    return 0;
  }

  @Override
  public long getDownloadSpeed() {
    return 0;
  }

  @Override
  public long getUploadSpeed() {
    return 0;
  }

  @Override
  public long getETA() {
    return 0;
  }

  @Override
  public boolean isComplete() {
    return false;
  }

  @Override
  public boolean isDownloading() {
    return false;
  }

  @Override
  public List<TransferItem> getItems() {
    return null;
  }

  @Override
  public int getReasonResId() {
    return reasonResId;
  }

  @Override
  public File getSavePath() {
    return null;
  }

  @Override
  public void remove(boolean deleteData) {}

  @Override
  public String getName() {
    return null;
  }

  @Override
  public File previewFile() {
    return null;
  }

  @Override
  public SearchResult getSearchResult() {
    return sr;
  }
}
