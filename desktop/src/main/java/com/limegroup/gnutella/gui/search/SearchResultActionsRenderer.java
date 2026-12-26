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

import com.frostwire.gui.AlphaIcon;
import com.frostwire.gui.tabs.TransfersTab;
import com.frostwire.gui.theme.IconRepainter;
import com.frostwire.search.CrawlableSearchResult;
import com.frostwire.search.SearchResult;
import com.frostwire.search.StreamableSearchResult;
import com.frostwire.search.internetarchive.InternetArchiveTorrentSearchResult;
import com.frostwire.search.soundcloud.SoundcloudSearchResult;
import com.frostwire.search.telluride.TellurideSearchResult;
import com.frostwire.search.torrent.TorrentSearchResult;
import com.frostwire.util.Logger;
import com.limegroup.gnutella.MediaType;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.VPNDropGuard;
import com.limegroup.gnutella.gui.icebridge.PeerCatalogWindow;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import javax.swing.*;

/**
 * Renders the Actions column: play, download (or, for preliminary results, a select-content icon)
 * and browse-shared-torrents icons, drawn faded and in full color while the mouse is over the row.
 * Each icon reacts to mouse releases directly, with {@link GenericCellEditor} keeping the cell
 * live. Swing renderer: runs on the EDT.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SearchResultActionsRenderer extends FWAbstractJPanelTableCellRenderer {
  private static final Logger LOG = Logger.getLogger(SearchResultActionsRenderer.class);
  private static final float REST_ALPHA_LIGHT = 0.68f;
  private static final float REST_ALPHA_DARK = 0.72f;
  private static final float DARK_BRIGHTEN_FACTOR = 3.5f;

  /**
   * The four action icons, solid and faded. Immutable, so a set built on one thread can be read on
   * the EDT once published through a volatile field.
   */
  static final class IconSet {
    static final IconSet EMPTY = new IconSet(null, null, null, null, 1f);

    final Icon playSolid;
    final Icon playRest;
    final Icon downloadSolid;
    final Icon downloadRest;
    final Icon detailsSolid;
    final Icon detailsRest;
    final Icon browseSolid;
    final Icon browseRest;

    IconSet(Icon play, Icon download, Icon details, Icon browse, float restAlpha) {
      playSolid = play;
      playRest = faded(play, restAlpha);
      downloadSolid = download;
      downloadRest = faded(download, restAlpha);
      detailsSolid = details;
      detailsRest = faded(details, restAlpha);
      browseSolid = browse;
      browseRest = faded(browse, restAlpha);
    }

    private static Icon faded(Icon icon, float alpha) {
      return icon == null ? null : new AlphaIcon(icon, alpha);
    }

    /** The brightened copy for dark tables. Runs the image filters: call it off the EDT. */
    IconSet brightened() {
      return new IconSet(
          brighten(playSolid),
          brighten(downloadSolid),
          brighten(detailsSolid),
          brighten(browseSolid),
          REST_ALPHA_DARK);
    }

    private static Icon brighten(Icon icon) {
      return icon == null ? null : IconRepainter.brighten(icon, DARK_BRIGHTEN_FACTOR);
    }
  }

  /**
   * Icons for light tables. Set once, on the EDT, by the first renderer; the images come from the
   * theme-image cache the startup thread filled (ResourceManager.SEARCH_RESULT_ROW_THEME_IMAGES).
   */
  private static IconSet lightIcons;

  /**
   * Icons for dark tables, or {@code null} until the background queue has built them. Their image
   * filters run off the EDT; until then dark tables show the light set.
   */
  private static volatile IconSet darkIcons;

  /** Loads the light set on the EDT (cached images, no decoding) and queues the dark one. */
  private static IconSet loadLightIcons() {
    if (lightIcons != null) {
      return lightIcons;
    }
    try {
      lightIcons =
          new IconSet(
              GUIMediator.getThemeImage("search_result_play_over"),
              GUIMediator.getThemeImage("search_result_download_over"),
              GUIMediator.getThemeImage("search_result_details_over"),
              GUIMediator.getThemeImage("search_result_browse_over"),
              REST_ALPHA_LIGHT);
    } catch (Exception e) {
      LOG.warn("Could not load search result action icons", e);
      lightIcons = IconSet.EMPTY;
      return lightIcons;
    }
    final IconSet light = lightIcons;
    BackgroundQueuedExecutorService.schedule(
        () -> {
          try {
            darkIcons = light.brightened();
          } catch (Throwable t) {
            LOG.warn("Could not brighten search result action icons", t);
          }
        });
    return lightIcons;
  }

  private JLabel labelPlay;
  private JLabel labelPartialDownload;
  private JLabel labelDownload;
  private JLabel labelBrowse;
  private UISearchResult uiSearchResult;
  private byte[] browsableHolderPub;
  private boolean showSolid;
  private IconSet icons = IconSet.EMPTY;

  /**
   * Creates the renderer and its four icon labels; the icons are loaded from the theme on first
   * use.
   */
  public SearchResultActionsRenderer() {
    setupUI();
  }

  private void setupUI() {
    icons = loadLightIcons();
    setLayout(new GridBagLayout());
    Cursor hand = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR);
    labelPlay = new JLabel(icons.playRest);
    labelPlay.setCursor(hand);
    labelPlay.setToolTipText(I18n.tr("Play/Preview"));
    labelPlay.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseReleased(MouseEvent e) {
            labelPlay_mouseReleased(e);
          }
        });
    GridBagConstraints c = new GridBagConstraints();
    c.gridx = GridBagConstraints.RELATIVE;
    c.ipadx = 4;
    add(labelPlay, c);
    labelDownload = new JLabel(icons.downloadRest);
    labelDownload.setCursor(hand);
    labelDownload.setToolTipText(I18n.tr("Download"));

    labelDownload.addMouseListener(newDownloadAdapter());
    c = new GridBagConstraints();
    c.gridx = GridBagConstraints.RELATIVE;
    c.ipadx = 4;
    add(labelDownload, c);
    labelPartialDownload = new JLabel(icons.detailsRest);
    labelPartialDownload.setCursor(hand);
    labelPartialDownload.setToolTipText(I18n.tr("Select content to download from this torrent."));
    labelPartialDownload.addMouseListener(newDownloadAdapter());
    c = new GridBagConstraints();
    c.gridx = GridBagConstraints.RELATIVE;
    c.ipadx = 4;
    add(labelPartialDownload, c);
    labelBrowse = new JLabel(icons.browseRest);
    labelBrowse.setCursor(hand);
    labelBrowse.setToolTipText(I18n.tr("Browse Shared Torrents"));
    labelBrowse.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseReleased(MouseEvent e) {
            labelBrowse_mouseReleased(e);
          }
        });
    c = new GridBagConstraints();
    c.gridx = GridBagConstraints.RELATIVE;
    c.ipadx = 4;
    add(labelBrowse, c);
    setEnabled(true);
  }

  private MouseListener newDownloadAdapter() {
    return new MouseAdapter() {
      @Override
      public void mouseReleased(MouseEvent e) {
        labelDownloadAction_mouseReleased(e);
      }
    };
  }

  @Override
  protected void updateUIData(Object dataHolder, JTable table, int row, int column) {
    updateUIData((SearchResultActionsHolder) dataHolder, table, row);
  }

  private void updateUIData(SearchResultActionsHolder actionsHolder, JTable table, int row) {
    cancelEdit();
    if (actionsHolder == null) {
      return;
    }
    uiSearchResult = actionsHolder.getSearchResult();
    if (uiSearchResult == null) {
      return;
    }
    Color tableBg = table != null ? table.getBackground() : null;
    IconSet dark = tableBg != null && tableBg.getGreen() < 128 ? darkIcons : null;
    icons = dark != null ? dark : lightIcons != null ? lightIcons : IconSet.EMPTY;
    showSolid = mouseIsOverRow(table, row);
    boolean playable = isSearchResultPlayable();
    setVisibleIfChanged(labelPlay, playable);
    if (playable) {
      updatePlayButton();
    }
    SearchResult sr = uiSearchResult.getSearchResult();
    // Preliminary results require a secondary search/step (format selection, file selection, etc.)
    boolean isPreliminary =
        sr.isPreliminary()
            || sr instanceof CrawlableSearchResult
            || sr instanceof InternetArchiveTorrentSearchResult;

    setIconIfChanged(labelDownload, showSolid ? icons.downloadSolid : icons.downloadRest);
    setVisibleIfChanged(labelDownload, !isPreliminary);

    // [+] Preliminary Download - shows format/content selection
    setIconIfChanged(labelPartialDownload, showSolid ? icons.detailsSolid : icons.detailsRest);
    setVisibleIfChanged(labelPartialDownload, isPreliminary);

    // Browse Shared Torrents: only when the holder opted in to sharing its catalog
    browsableHolderPub =
        BrowsableHolder.advertisedPub(sr.getSource(), uiSearchResult.getDetailsUrl());
    setIconIfChanged(labelBrowse, showSolid ? icons.browseSolid : icons.browseRest);
    setVisibleIfChanged(labelBrowse, browsableHolderPub != null);
  }

  private static void setVisibleIfChanged(JComponent component, boolean visible) {
    if (component.isVisible() != visible) {
      component.setVisible(visible);
    }
  }

  private static void setIconIfChanged(JLabel label, Icon icon) {
    if (label.getIcon() != icon) {
      label.setIcon(icon);
    }
  }

  private boolean isSearchResultPlayable() {
    SearchResult sr = uiSearchResult.getSearchResult();

    // Partial download results (TelluridePartialUISearchResult, YouTube, etc.) are playable
    if (uiSearchResult instanceof TelluridePartialUISearchResult
        || uiSearchResult instanceof TelluridePlaylistPartialUISearchResult) {
      return true;
    }

    if (sr instanceof SoundcloudSearchResult) {
      return true;
    }
    if (sr instanceof TellurideSearchResult) {
      return true;
    }

    // Streamable results with actual stream URLs
    if (sr instanceof StreamableSearchResult) {
      if (((StreamableSearchResult) sr).getStreamUrl() != null) {
        if (uiSearchResult.getExtension() != null) {
          MediaType mediaType = MediaType.getMediaTypeForExtension(uiSearchResult.getExtension());
          return mediaType != null
              && ((mediaType.equals(MediaType.getAudioMediaType()))
                  || mediaType.equals(MediaType.getVideoMediaType()));
        }
      }
    }
    return false;
  }

  private void updatePlayButton() {
    setIconIfChanged(labelPlay, showSolid ? icons.playSolid : icons.playRest);
  }

  private void labelPlay_mouseReleased(MouseEvent e) {
    if (e.getButton() == MouseEvent.BUTTON1 && uiSearchResult != null) {
      SearchResult searchResult = uiSearchResult.getSearchResult();
      if (searchResult instanceof StreamableSearchResult
          || searchResult instanceof TellurideSearchResult
          || searchResult.isPreliminary()) {
        uiSearchResult.play();
      }
      updatePlayButton();
    }
  }

  private void repaintTable() {
    Component table = SwingUtilities.getAncestorOfClass(JTable.class, this);
    if (table != null) {
      table.repaint();
    }
  }

  private void labelBrowse_mouseReleased(MouseEvent e) {
    if (e.getButton() == MouseEvent.BUTTON1 && browsableHolderPub != null) {
      PeerCatalogWindow.showForPeer(browsableHolderPub);
    }
  }

  /** Handles both preliminary and direct downloads */
  private void labelDownloadAction_mouseReleased(MouseEvent e) {
    if (e.getButton() == MouseEvent.BUTTON1 && uiSearchResult != null) {
      // This renderer moves on to other rows while the VPN check runs: keep the clicked result.
      UISearchResult clicked = uiSearchResult;
      SearchResult sr = clicked.getSearchResult();
      boolean isTorrent = sr instanceof TorrentSearchResult || sr instanceof CrawlableSearchResult;
      // Check VPN-Drop protection for torrent transfers
      if (isTorrent) {
        VPNDropGuard.runIfAllowed(() -> download(clicked, true));
      } else {
        download(clicked, false);
      }
    }
  }

  private void download(UISearchResult result, boolean isTorrent) {
    result.download(isTorrent);
    DownloadedSearchResults.instance().add(DownloadedSearchResults.keyOf(result));
    repaintTable(); // shows the downloaded mark in the Name column
    // Only show Transfers tab for direct downloads, not for preliminary results that trigger
    // secondary searches
    boolean isPreliminary =
        result.getSearchResult().isPreliminary()
            || result instanceof TelluridePartialUISearchResult
            || result instanceof TelluridePlaylistPartialUISearchResult;
    if (!isPreliminary) {
      GUIMediator.instance().showTransfers(TransfersTab.FilterMode.ALL);
    }
  }
}
