package com.frostwire.android.gui.transfers;

import com.frostwire.bittorrent.BTDownload;
import com.frostwire.transfers.Transfer;
import com.frostwire.transfers.TransferItem;
import com.frostwire.util.Logger;
import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Static helpers that collect, across all BitTorrent transfers in the {@code TransferManager}, the
 * files that are skipped or still incomplete. Used to find files that other parts of the app should
 * ignore, such as incomplete data on disk.
 *
 * @author gubatron
 * @author aldenml
 */
public final class Transfers {

  private static final Logger LOG = Logger.getLogger(Transfers.class);

  private Transfers() {}

  /**
   * Returns the files the user skipped (excluded from download) in any current torrent transfer.
   * The name is misspelled but kept for existing callers.
   */
  public static Set<File> getSkipedFiles() {
    Set<File> set = new HashSet<>();
    List<Transfer> transfers = TransferManager.instance().getTransfers();

    for (Transfer t : transfers) {
      if (t instanceof UIBittorrentDownload) {
        set.addAll(getSkippedFiles(((UIBittorrentDownload) t).getDl()));
      }
    }

    return set;
  }

  /**
   * Returns the files skipped in one torrent download; an item whose state cannot be read is logged
   * and left out.
   *
   * @param dl the download whose items are inspected
   */
  public static Set<File> getSkippedFiles(BTDownload dl) {
    Set<File> set = new HashSet<>();
    List<TransferItem> items = dl.getItems();
    for (TransferItem item : items) {
      try {
        if (item.isSkipped()) {
          set.add(item.getFile());
        }
      } catch (Throwable e) {
        LOG.error("Error getting file information", e);
      }
    }
    return set;
  }

  /** Returns the incomplete files of every current torrent transfer. */
  public static Set<File> getIncompleteFiles() {
    Set<File> set = new HashSet<>();
    List<Transfer> transfers = TransferManager.instance().getTransfers();

    for (Transfer t : transfers) {
      if (t instanceof UIBittorrentDownload) {
        set.addAll(((UIBittorrentDownload) t).getDl().getIncompleteFiles());
      }
    }

    return set;
  }

  /**
   * Returns the union of the incomplete and the skipped files of all current torrent transfers,
   * that is the files that should be ignored.
   */
  public static Set<File> getIgnorableFiles() {
    Set<File> set = getIncompleteFiles();
    set.addAll(getSkipedFiles());
    return set;
  }
}
