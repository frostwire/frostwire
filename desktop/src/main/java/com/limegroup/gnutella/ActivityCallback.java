package com.limegroup.gnutella;

import com.frostwire.bittorrent.BTDownload;
import java.io.File;

/**
 * Callback to notify the GUI of asynchronous backend events. The methods in this fall into the
 * following categories:
 *
 * <ul>
 *   <li>Query replies (for displaying results) and query strings (for the monitor)
 *   <li>Update in shared file statistics
 *   <li>Change of connection state
 *   <li>New or dead uploads or downloads
 *   <li>New chat requests and chat messages
 *   <li>Error messages
 * </ul>
 */
public interface ActivityCallback {
  /** Add a file to the download window */
  void addDownload(BTDownload dl);

  /**
   * Notifies the UI that the engine reported new state (progress, speed, status) for a download
   * that was already added with {@link #addDownload}. Called by the download manager from the
   * BTEngine listener thread, so implementations must not assume they run on the EDT.
   *
   * @param dl the download whose state changed
   */
  void updateDownload(BTDownload dl);

  /** Show active downloads */
  void showDownloads();

  /** Tell the GUI to deiconify. */
  void restoreApplication();

  /** Try to download the torrent file */
  void handleTorrent(File torrentFile);

  /**
   * Starts the download flow for a magnet URI received from outside the application (command line,
   * browser handoff or the local control server).
   *
   * @param request the magnet URI, already normalized by the caller @param partialDownload when
   *     true the user is offered the torrent's file list to pick from instead of downloading
   *     everything
   */
  void handleTorrentMagnet(String request, boolean partialDownload);

  /**
   * Returns whether downloads requested by another process through the local control server are
   * currently accepted without further confirmation.
   */
  boolean isRemoteDownloadsAllowed();
}
