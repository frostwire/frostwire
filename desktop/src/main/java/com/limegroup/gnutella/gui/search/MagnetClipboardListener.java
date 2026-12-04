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

package com.limegroup.gnutella.gui.search;

import com.frostwire.gui.tabs.TransfersTab;
import com.frostwire.util.Logger;
import com.frostwire.util.UrlUtils;
import com.limegroup.gnutella.MagnetOptions;
import com.limegroup.gnutella.MediaType;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.GUIUtils;
import com.limegroup.gnutella.gui.util.WarmExecutors;
import com.limegroup.gnutella.util.QueryUtils;
import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.concurrent.ExecutorService;

/**
 * This singleton class listens to window activated events and parses the clipboard to see if a
 * magnet uri is present. If it is it asks the user whether to download the file.
 */
public class MagnetClipboardListener extends WindowAdapter {
  private static final Logger LOG = Logger.getLogger(MagnetClipboardListener.class);
  private static final MagnetClipboardListener instance = new MagnetClipboardListener();

  /**
   * The system clipboard, looked up on first use. Creating it sets up the Windows clipboard (native
   * OLE) and MainFrame, on the EDT, loads this class at startup (Icebase #51520a6e3dc2,
   * frostwire/frostwire#1583); every use is off the EDT.
   */
  private static final class SystemClipboard {
    static final Clipboard INSTANCE = Toolkit.getDefaultToolkit().getSystemClipboard();
  }

  // dummy clipboard content
  private final StringSelection empty = new StringSelection("");

  /**
   * Parses the clipboard and launches magnet downloads. Fed from the EDT on every window
   * activation, so its worker stays warm: a queue whose thread timed out started one from the EDT
   * each time the user came back to FrostWire (#1314, frostwire/frostwire#1466).
   */
  private final ExecutorService clipboardParser = WarmExecutors.serialQueue("clipboard parser");

  private volatile String copiedText;
  private final Runnable parser = this::parseAndLaunch;

  private MagnetClipboardListener() {
    super();
  }

  /** Returns the single instance, which the main frame registers as its window listener. */
  public static MagnetClipboardListener getInstance() {
    return instance;
  }

  /**
   * Handles an array of magnets: The magnets that are downloadable are shown in a dialog where the
   * user can choose which ones he would like to download.
   *
   * <p>Once single search is also started for a magnet that is {@link
   * MagnetOptions#isKeywordTopicOnly()}.
   */
  public static void handleMagnets(final MagnetOptions[] magnets) {
    // get a nicer looking address from the magnet
    // turns out magnets are very liberal.. so display the whole thing
    // final MagnetOptions[] downloadCandidates = extractDownloadableMagnets(magnets);
    // and fire off the download
    Runnable r =
        () -> {
          boolean oneSearchStarted = false;
          for (MagnetOptions magnet : magnets) {
            if (!magnet.isDownloadable() && magnet.isKeywordTopicOnly() && !oneSearchStarted) {
              String query = QueryUtils.createQueryString(magnet.getKeywordTopic());
              SearchInformation info =
                  SearchInformation.createKeywordSearch(
                      query, null, MediaType.getAnyTypeMediaType());
              if (SearchMediator.validateInfo(info) == SearchMediator.QUERY_VALID) {
                oneSearchStarted = true;
                SearchMediator.instance().triggerSearch(info);
              }
            }
          }
          GUIMediator.instance().showTransfers(TransfersTab.FilterMode.DOWNLOADING);
        };
    GUIMediator.safeInvokeLater(r);
  }

  /**
   * Reads the clipboard and returns the torrent address it holds, if any. Only the first line is
   * considered. Blocks on the system clipboard, so call it off the EDT.
   *
   * @return the normalized magnet link or torrent URL; the text itself when it is a SoundCloud
   *     link; {@code ""} when the clipboard has no text; {@code null} when the text is neither (or
   *     reading it failed)
   */
  public static String getMagnetOrTorrentURLFromClipboard() {
    try {
      String clipboardText = GUIUtils.extractStringContentFromClipboard(SystemClipboard.INSTANCE);
      if (clipboardText == null) {
        return "";
      }
      // if the text in the clipboard has several URLs it will only parse the first line.
      if (clipboardText.contains("\n")) {
        clipboardText = clipboardText.split("\n")[0].trim();
      }
      if (UrlUtils.isTorrentLink(clipboardText)) {
        return UrlUtils.normalizeTorrentLink(clipboardText);
      }
      if (clipboardText.matches(".*soundcloud.com.*")) {
        return clipboardText;
      }
    } catch (Throwable e) {
      // not a important error
      LOG.error("Error processing clipboard text", e);
    }
    return null;
  }

  private void parseAndLaunch() {
    String contents = GUIUtils.extractStringContentFromClipboard(SystemClipboard.INSTANCE);
    // could not extract the clipboard as text.
    if (contents == null) return;
    String copied = copiedText;
    if (copied != null && copied.equals(contents)) {
      // it is the magnet we just created
      return;
    }
    // check if the magnet is valid
    final MagnetOptions[] opts = MagnetOptions.parseMagnets(contents);
    if (opts.length == 0) return; // not a valid magnet link
    // at this point we know we have a valid magnet link in the clipboard.
    LOG.info("clipboard contains " + contents);
    // purge the clipboard at this point
    purgeClipboard();
    handleMagnets(opts);
  }

  /** ask the clipboard parser to see if there is a magnet. */
  public void windowActivated(WindowEvent e) {
    clipboardParser.execute(parser);
  }

  /** clears the clipboard from the current string */
  private void purgeClipboard() {
    try {
      SystemClipboard.INSTANCE.setContents(empty, empty);
    } catch (IllegalStateException isx) {
      // do nothing
    }
  }
}
