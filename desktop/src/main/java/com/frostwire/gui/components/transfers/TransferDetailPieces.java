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

package com.frostwire.gui.components.transfers;

import com.frostwire.bittorrent.PiecePriorities;
import com.frostwire.gui.bittorrent.BittorrentDownload;
import com.frostwire.gui.theme.ThemeMediator;
import com.frostwire.jlibtorrent.FileSlice;
import com.frostwire.jlibtorrent.FileStorage;
import com.frostwire.jlibtorrent.PartialPieceInfo;
import com.frostwire.jlibtorrent.PieceIndexBitfield;
import com.frostwire.jlibtorrent.Priority;
import com.frostwire.jlibtorrent.Sha1Hash;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.TorrentStatus;
import com.frostwire.util.FontWarmUps;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.GUIUtils;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.SizeStableLabel;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.awt.Color;
import java.awt.event.MouseEvent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import net.miginfocom.swing.MigLayout;

/**
 * Pieces card of the transfer detail pane: the piece size, the piece count and a {@link
 * HexHivePanel} drawing every piece. Clicking a piece opens a menu to change its download priority.
 * Refreshed less often in Lite performance mode.
 */
public final class TransferDetailPieces extends JPanel
    implements TransferDetailComponent.TransferDetailPanel {
  private final JLabel pieceSizeLabel;
  private final JLabel totalPiecesLabel;
  private final HexHivePanel hexHivePanel;
  private final HexHiveAdapter hexHivePanelAdapter;
  private boolean pieceSizeAlreadySet = false;
  private BittorrentDownload bittorrentDownload;
  private final PiecePriorities piecePriorities =
      new PiecePriorities(BackgroundQueuedExecutorService::schedule, GUIMediator::safeInvokeLater);

  TransferDetailPieces() {
    super(new MigLayout("fillx, insets 0 0 0 0, gap 0 5px"));
    int backgroundColor =
        ThemeMediator.isLightThemeOn() ? 0xffffff : ThemeMediator.APP_REALLY_DARK_COLOR.getRGB();
    hexHivePanel =
        new HexHivePanel(16, 0x264053, 0xf2f2f2, 0x33b5e5, backgroundColor, 5, 0, 0, 5, true);
    hexHivePanelAdapter = new HexHiveAdapter();
    // Create labels without HTML content to avoid EDT violation
    // their text changes on refresh; see SizeStableLabel
    pieceSizeLabel = new SizeStableLabel();
    totalPiecesLabel = new SizeStableLabel();
    // Bold captions through the font and plain-text values: the piece count changes on every
    // refresh, and every new HTML text is parsed and laid out on the EDT
    // (frostwire/frostwire#1362).
    add(boldCaption(I18n.tr("Total Pieces") + ":"), "split 2, gapleft 10px");
    add(totalPiecesLabel);
    add(boldCaption(I18n.tr("Piece Size") + ":"), "split 2");
    add(pieceSizeLabel, "grow, gapright 10px, wmin 130px, hmax 25px, wrap");
    hexHivePanel.setBackground(new Color(backgroundColor));
    hexHivePanel.setOpaque(true);
    hexHivePanel.setPieceClickListener(this::showPiecePriorityMenu);
    // Defer the JScrollPane creation to keep it out of the constructor's EDT event.
    SwingUtilities.invokeLater(
        () -> {
          JScrollPane jScrollPane = new JScrollPane(hexHivePanel);
          jScrollPane.setOpaque(true);
          jScrollPane.getViewport().setOpaque(true);
          jScrollPane.getViewport().setBackground(new Color(backgroundColor));
          jScrollPane.setBackground(new Color(backgroundColor));
          jScrollPane.setViewportBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
          jScrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
          jScrollPane.setHorizontalScrollBarPolicy(
              ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
          add(jScrollPane, "push, grow, height 240px, gap 10px 10px 0px 5px, span 2");
          revalidate();
          repaint();
        });
  }

  /** The hive redraws less often in Lite (frostwire/frostwire#1555). */
  @Override
  public int refreshEveryTicks() {
    return RefreshCadence.piecesEveryTicks();
  }

  @Override
  public void updateData(BittorrentDownload btDownload) {
    final boolean sameDownload = (bittorrentDownload == btDownload);
    bittorrentDownload = btDownload;
    // Already invoked from BackgroundQueuedExecutorService — JNI calls are safe here.
    hexHivePanelAdapter.updateData(btDownload);
    final String pieceSize = hexHivePanelAdapter.getPieceSizeInHuman();
    final String pieceCounts =
        hexHivePanelAdapter.getFullHexagonsCount()
            + "/"
            + hexHivePanelAdapter.getTotalHexagonsCount();
    final int totalHexs = hexHivePanelAdapter.getTotalHexagonsCount();
    final BittorrentDownload expectedDownload = btDownload;
    SwingUtilities.invokeLater(
        () -> {
          if (bittorrentDownload != expectedDownload) {
            return;
          }
          pieceSizeAlreadySet = sameDownload;
          updatePieceSizeLabel(pieceSize);
          updateTotalPiecesLabel(pieceCounts);
          if (totalHexs >= 0) {
            if (!sameDownload) {
              hexHivePanel.clearRenderCache();
            }
            // revalidates itself when the cubes' layout (its preferred size) changes
            hexHivePanel.updateData(hexHivePanelAdapter);
          }
          repaint();
        });
  }

  /** Pops up the priority menu of a clicked piece, once its state is read off the EDT. */
  private void showPiecePriorityMenu(int piece, MouseEvent event) {
    TorrentHandle handle = hexHivePanelAdapter.torrentHandle;
    BittorrentDownload download = bittorrentDownload;
    if (handle == null || download == null) {
      return;
    }
    PiecePriorities.PieceHandle pieceHandle = PiecePriorities.of(handle);
    int x = event.getX();
    int y = event.getY();
    piecePriorities.lookup(
        pieceHandle,
        piece,
        state -> {
          // the transfer changed or the tab closed while the piece was looked up
          if (bittorrentDownload != download || !hexHivePanel.isShowing()) {
            return;
          }
          PiecePriorityMenu.createMenu(
                  state,
                  priority ->
                      piecePriorities.apply(
                          pieceHandle, piece, priority, () -> refreshIfStillShowing(download)))
              .show(hexHivePanel, x, y);
        });
  }

  /** Redraws the hive with a piece's new priority, runs on the background queue. */
  private void refreshIfStillShowing(BittorrentDownload download) {
    if (bittorrentDownload == download) {
      updateData(download);
    }
  }

  private static JLabel boldCaption(String text) {
    JLabel caption = new JLabel(text);
    caption.setFont(FontWarmUps.boldLabelFont(caption.getFont()));
    return caption;
  }

  private void updatePieceSizeLabel(String pieceSize) {
    if (!pieceSizeAlreadySet) {
      pieceSizeLabel.setText(pieceSize);
      pieceSizeAlreadySet = true;
    }
  }

  private void updateTotalPiecesLabel(String totalPieces) {
    totalPiecesLabel.setText(totalPieces);
  }

  /// /////////////////////////////////////////////////////////////////////////////

  private static final class HexHiveAdapter
      implements HexHivePanel.HexDataAdapter<BittorrentDownload> {
    private BittorrentDownload bittorrentDownload;
    private int totalPieces;
    private int numFullPieces;
    private PieceIndexBitfield pieces;
    private String pieceSizeInHuman;
    // read by the hover thread in describeHex
    private volatile TorrentHandle torrentHandle;
    private volatile TorrentInfo torrentInfo;

    /**
     * Hive marks of the pieces by priority, read by the render thread. Null when every piece is
     * downloaded: then no piece is ever drawn by its priority.
     */
    private volatile byte[] priorityMarks;

    @Override
    public void updateData(BittorrentDownload btDownload) {
      bittorrentDownload = btDownload;
      TorrentHandle torrentHandle = bittorrentDownload.getDl().getTorrentHandle();
      TorrentStatus status = torrentHandle.status(TorrentHandle.QUERY_PIECES);
      TorrentInfo torrentInfo = torrentHandle.torrentFile();
      this.torrentHandle = torrentHandle;
      this.torrentInfo = torrentInfo;
      pieceSizeInHuman = GUIUtils.getBytesInHuman(torrentInfo.pieceSizeForReq(0));
      totalPieces = torrentInfo.numPieces();
      pieces = status.pieces();
      priorityMarks = pieces.isAllSet() ? null : readPriorityMarks(torrentHandle, priorityMarks);
      if (pieces.isAllSet()) {
        numFullPieces = totalPieces;
      } else if (pieces.isNoneSet() || pieces.isEmpty()) {
        numFullPieces = 0;
      } else {
        numFullPieces = 0;
        for (int i = 0; i < pieces.count(); i++) {
          if (pieces.getBit(i)) {
            numFullPieces++;
          }
        }
      }
    }

    @Override
    public int getTotalHexagonsCount() {
      if (bittorrentDownload == null) {
        return 0;
      }
      return totalPieces;
    }

    @Override
    public int getFullHexagonsCount() {
      if (bittorrentDownload == null) {
        return 0;
      }
      return numFullPieces;
    }

    @Override
    public boolean isFull(int hexOffset) {
      return pieces.getBit(hexOffset);
    }

    @Override
    public int priorityMark(int hexOffset) {
      byte[] marks = priorityMarks;
      return marks != null && hexOffset >= 0 && hexOffset < marks.length
          ? marks[hexOffset]
          : PiecePriorities.MARK_NONE;
    }

    /** Reuses {@code previous} when the piece count is the same, this runs on every refresh. */
    private static byte[] readPriorityMarks(TorrentHandle handle, byte[] previous) {
      Priority[] priorities = handle.piecePriorities();
      byte[] marks =
          previous != null && previous.length == priorities.length
              ? previous
              : new byte[priorities.length];
      for (int i = 0; i < priorities.length; i++) {
        marks[i] = (byte) PiecePriorities.mark(priorities[i].swig());
      }
      return marks;
    }

    String getPieceSizeInHuman() {
      return pieceSizeInHuman;
    }

    private static final int MAX_LISTED_FILES = 4;
    private static final int MAX_FILE_NAME_LENGTH = 48;

    @Override
    public Map<String, String> describeHex(int piece) {
      TorrentHandle handle = torrentHandle;
      TorrentInfo info = torrentInfo;
      if (handle == null
          || info == null
          || !handle.isValid()
          || piece < 0
          || piece >= info.numPieces()) {
        return null;
      }
      Map<String, String> rows = new LinkedHashMap<>();
      int pieceSize = info.pieceSize(piece);
      long firstByte = (long) piece * info.pieceLength();
      rows.put(
          I18n.tr("Piece"),
          I18n.tr(
              "#{0} of {1}", String.format("%,d", piece), String.format("%,d", info.numPieces())));
      rows.put(I18n.tr("State"), describeState(handle, piece));
      rows.put(
          I18n.tr("Size"),
          I18n.tr(
              "{0} ({1} bytes)",
              GUIUtils.getBytesInHuman(pieceSize), String.format("%,d", pieceSize)));
      rows.put(
          I18n.tr("Byte range"), String.format("%,d - %,d", firstByte, firstByte + pieceSize - 1));
      int[] availability = handle.pieceAvailability();
      if (availability != null && piece < availability.length) {
        rows.put(I18n.tr("Peers with it"), String.valueOf(availability[piece]));
      }
      rows.put(I18n.tr("Priority"), PiecePriorityMenu.describe(handle.piecePriority(piece)));
      Sha1Hash hash = info.hashForPiece(piece);
      if (hash != null && !hash.isAllZeros()) {
        // v2-only torrents carry no per-piece SHA-1
        rows.put("SHA-1", hash.toHex());
      }
      List<FileSlice> slices = info.mapBlock(piece, 0, pieceSize);
      FileStorage files = info.files();
      StringBuilder fileLines = new StringBuilder();
      int listed = 0;
      int skipped = 0;
      for (FileSlice slice : slices) {
        String path = files.filePath(slice.fileIndex());
        if (path.startsWith(".pad") || path.contains("/.pad/") || path.contains("\\.pad\\")) {
          continue; // BEP 47 padding files aren't real content
        }
        if (listed == MAX_LISTED_FILES) {
          skipped++;
          continue;
        }
        if (listed > 0) {
          fileLines.append('\n');
        }
        fileLines
            .append(abbreviate(files.fileName(slice.fileIndex()), MAX_FILE_NAME_LENGTH))
            .append(" (")
            .append(GUIUtils.getBytesInHuman(slice.size()))
            .append(')');
        listed++;
      }
      if (skipped > 0) {
        fileLines.append('\n').append(I18n.tr("and {0} more", skipped));
      }
      if (listed > 0) {
        rows.put(listed + skipped > 1 ? I18n.tr("Files") : I18n.tr("File"), fileLines.toString());
      }
      return rows;
    }

    private static String describeState(TorrentHandle handle, int piece) {
      if (handle.havePiece(piece)) {
        return I18n.tr("Downloaded and verified");
      }
      for (PartialPieceInfo partial : handle.getDownloadQueue()) {
        if (partial.pieceIndex() == piece) {
          return I18n.tr(
              "Downloading, {0} of {1} blocks ({2} requested)",
              partial.finished(), partial.blocksInPiece(), partial.requested());
        }
      }
      if (handle.piecePriority(piece) == Priority.IGNORE) {
        return I18n.tr("Not downloading");
      }
      return I18n.tr("Missing");
    }

    private static String abbreviate(String text, int maxLength) {
      if (text == null || text.length() <= maxLength) {
        return text;
      }
      int keep = (maxLength - 3) / 2;
      return text.substring(0, keep) + "..." + text.substring(text.length() - keep);
    }
  }
}
