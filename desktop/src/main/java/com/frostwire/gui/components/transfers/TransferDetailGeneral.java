/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa), Jose Molina (@votaguz)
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

import com.frostwire.bittorrent.BTDownload;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.TorrentNetworkMode;
import com.frostwire.gui.bittorrent.BittorrentDownload;
import com.frostwire.gui.theme.ThemeMediator;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.TorrentStatus;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.SafeText;
import com.limegroup.gnutella.gui.DropTargets;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.GUIUtils;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.IconButton;
import com.limegroup.gnutella.gui.LinkLabel;
import com.limegroup.gnutella.gui.SizeStableLabel;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.awt.*;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.io.File;
import java.util.concurrent.TimeUnit;
import javax.swing.*;
import net.miginfocom.swing.MigLayout;

/**
 * General card of the transfer detail pane: name, progress, speeds and limits, sizes, seeds and
 * peers, ratio, save location, info hash, magnet link, a local data recheck and the sequential
 * download toggle. Libtorrent is read off the EDT and the labels are updated on the EDT.
 */
public final class TransferDetailGeneral extends JPanel
    implements TransferDetailComponent.TransferDetailPanel {
  // The value labels change text on every refresh; SizeStableLabel keeps a change that leaves their
  // size alone from re-laying out the whole window (frostwire/frostwire#1342).
  private final JProgressBar completionPercentageProgressbar;
  private final JLabel timeElapsedLabel;
  private final JLabel torrentNameLabel;
  private final JLabel completionPercentageLabel;
  private final JLabel timeLeftLabel;
  private final JLabel downloadSpeedLabel;
  private final JLabel downloadedLabel;
  private final StatusPill statusPill;
  private final SpeedGraphPanel speedGraphPanel;
  private final JLabel downloadSpeedLimitLabel;
  private final JLabel uploadedLabel;
  private final JLabel seedsLabel;
  private final JLabel uploadSpeedLabel;
  private final JLabel totalSizeLabel;
  private final JLabel peersLabel;
  private final JLabel uploadSpeedLimitLabel;
  private final JLabel shareRatioLabel;
  private final JLabel saveLocationLink;
  private final JLabel saveLocationLabel;
  private final JLabel infoHashLabel;
  private final JButton copyInfoHashButton;
  private final JLabel magnetURLLabel;
  private final JButton copyMagnetURLButton;
  private final JButton checkLocalDataButton;
  private final JCheckBox sequentialDownloadCheckbox;
  private final TransferNetworkRow networkRow;
  private final CardLayout recheckCardLayout;
  private final JPanel recheckCardPanel;
  private final JProgressBar recheckProgressBar;
  private volatile RecheckPhase recheckPhase = RecheckPhase.IDLE;
  private volatile BTDownload recheckTarget;
  private volatile long recheckStartNanos;
  private volatile long recheckDoneNanos;
  private volatile String recheckResultText = "";
  private final JLabel createdOnLabel;

  /**
   * The torrent's comment as plain text, wrapped at 600 px. It used to be an HTML label, which
   * parsed an HTML document on the EDT for every transfer shown (frostwire/frostwire#1362) and
   * rendered whatever markup the .torrent's author put in the comment.
   */
  private final JTextArea commentText;

  private ActionListener copyInfoHashActionListener;
  private ActionListener copyMagnetURLActionListener;
  private BTDownload btDownload;

  /** The torrent the speed graph shows; set on the EDT, read by the graph when it paints. */
  private BTDownload graphTarget;

  /** The limits read off the EDT on the last refresh, so the limit dialogs make no native call. */
  private volatile int lastDownloadLimit;

  private volatile int lastUploadLimit;

  TransferDetailGeneral() {
    // MigLayout Notes:
    // insets -> padding for the layout
    // gap -> space/margin _between cells_ in the layout, if you have
    //        a different background in inner components than the
    //        container, the opaque background of the container will leak in between
    //        cells
    //
    // API inconsistencies:
    // (Layout) insets <top/all left bottom right>
    // (Layout) gap <x y>
    // (Component) gap <left right top bottom> (FML)
    // (Component) pad <top left bottom right> (like insets, why not just re-use insets, FML)
    super(new MigLayout("insets 0 0 0 0, gap 0 0, fillx"));

    Color defaultBG = UIManager.getColor("Panel.background");
    Color defaultFG = UIManager.getColor("Label.foreground");

    Color backgroundColor =
        ThemeMediator.isLightThemeOn() ? defaultBG : ThemeMediator.APP_REALLY_DARK_COLOR;
    Color foregroundColor =
        ThemeMediator.isLightThemeOn() ? defaultFG : ThemeMediator.APP_REALLY_DARK_COLOR;

    setForeground(foregroundColor);
    setBackground(backgroundColor);
    setOpaque(true);
    // Upper panel with Name, Percentage labels [future share button]
    // progress bar
    // slightly darker background color (0xf3f5f7)
    JPanel upperPanel = new JPanel(new MigLayout("insets 17px, gap 0 5px, fill"));
    // upperPanel.setBackground(new Color(0xf3f5f7));
    upperPanel.setForeground(foregroundColor);
    upperPanel.setBackground(backgroundColor);
    upperPanel.setOpaque(true);
    JLabel nameLabel = new JLabel();
    JLabel completeLabel = new JLabel();
    upperPanel.add(nameLabel, "left, gapleft 2px, gapright 10px");
    upperPanel.add(torrentNameLabel = new SizeStableLabel(), "left, gapright 10px");
    upperPanel.add(new JLabel("|"), "left, gapright 10px");
    completionPercentageLabel = new SizeStableLabel();
    // Bold through the font, not HTML: the text changes every second, and every new HTML text is
    // parsed and laid out on the EDT (frostwire/frostwire#1362).
    completionPercentageLabel.setFont(completionPercentageLabel.getFont().deriveFont(Font.BOLD));
    completionPercentageLabel.setText("0%");
    upperPanel.add(completionPercentageLabel, "left, gapright 5px");
    upperPanel.add(completeLabel, "left, gapright 10px");
    upperPanel.add(new JLabel("|"), "left, gapright 10px");
    // The state as a colored badge, where it is seen first (it was a label far to the right).
    statusPill = new StatusPill();
    upperPanel.add(statusPill, "left, pushx, wrap");
    upperPanel.add(completionPercentageProgressbar = new JProgressBar(), "span 7, growx");
    GUIUtils.setBoldText(nameLabel, I18n.tr("Name") + ":");
    GUIUtils.setBoldText(completeLabel, I18n.tr("complete"));
    // 2nd Section (TRANSFER)
    JPanel midPanel = new JPanel(new MigLayout("insets 18px, gap 5px 5px"));
    midPanel.setForeground(foregroundColor);
    midPanel.setBackground(backgroundColor.brighter());
    midPanel.setOpaque(true);
    // time elapsed, time left, download speed
    midPanel.add(new JGrayLabel(I18n.tr("Time elapsed") + ":"), "split 2, gapright 10");
    midPanel.add(timeElapsedLabel = new SizeStableLabel(), "gapright 50");
    midPanel.add(new JGrayLabel(I18n.tr("Time left") + ":"), "split 2, gapright 10");
    midPanel.add(timeLeftLabel = new SizeStableLabel(), "gapright 50");
    midPanel.add(new JGrayLabel(I18n.tr("Download speed") + ":"), "split 2, gapright 10");
    midPanel.add(downloadSpeedLabel = new SizeStableLabel(), "gapright 50, wrap");
    // Downloaded, seeds, download limit
    midPanel.add(new JGrayLabel(I18n.tr("Downloaded") + ":"), "split 2, gapright 10");
    midPanel.add(downloadedLabel = new SizeStableLabel(), "gapright 50");
    midPanel.add(new JGrayLabel(I18n.tr("Seeds") + ":"), "split 2, gapright 10");
    midPanel.add(seedsLabel = new SizeStableLabel(), "gapright 50");
    midPanel.add(new JGrayLabel(I18n.tr("Download limit") + ":"), "split 3, gapright 10");
    midPanel.add(downloadSpeedLimitLabel = new SizeStableLabel(), "gapright 5");
    IconButton downloadSpeedLimitButton = new IconButton("SPEED_LIMIT_SETTINGS", 20, 20);
    downloadSpeedLimitButton.setToolTipText(I18n.tr("Adjust download speed limit"));
    downloadSpeedLimitButton.addActionListener(e -> onAdjustDownloadSpeedLimit());
    midPanel.add(downloadSpeedLimitButton, "gapright 50, wrap");
    // Uploaded, peers, upload speed
    midPanel.add(new JGrayLabel(I18n.tr("Uploaded") + ":"), "split 2, gapright 10");
    midPanel.add(uploadedLabel = new SizeStableLabel(), "gapright 50");
    midPanel.add(new JGrayLabel(I18n.tr("Peers") + ":"), "split 2, gapright 10");
    midPanel.add(peersLabel = new SizeStableLabel(), "gapright 50");
    midPanel.add(new JGrayLabel(I18n.tr("Upload speed") + ":"), "split 2, gapright 10");
    midPanel.add(uploadSpeedLabel = new SizeStableLabel(), "gapright 50, wrap");
    // Total Size, share ratio, upload limit
    midPanel.add(new JGrayLabel(I18n.tr("Total size") + ":"), "split 2, gapright 10");
    midPanel.add(totalSizeLabel = new SizeStableLabel(), "gapright 50");
    midPanel.add(new JGrayLabel(I18n.tr("Share ratio") + ":"), "split 2, gapright 10");
    midPanel.add(shareRatioLabel = new SizeStableLabel(), "gapright 50");
    midPanel.add(new JGrayLabel(I18n.tr("Upload limit") + ":"), "split 3, gapright 10");
    midPanel.add(uploadSpeedLimitLabel = new SizeStableLabel(), "gapright 5");
    IconButton uploadSpeedLimitButton = new IconButton("SPEED_LIMIT_SETTINGS", 20, 20);
    uploadSpeedLimitButton.setToolTipText(I18n.tr("Adjust upload speed limit"));
    uploadSpeedLimitButton.addActionListener(e -> onAdjustUploadSpeedLimit());
    midPanel.add(uploadSpeedLimitButton, "gapright 50, wrap");
    // Per-torrent actions (same engine calls as Transfers > right-click > Advanced).
    midPanel.add(new JGrayLabel(I18n.tr("Actions") + ":"), "split 3, gapright 10");
    recheckCardLayout = new CardLayout();
    recheckCardPanel = new JPanel(recheckCardLayout);
    midPanel.add(recheckCardPanel, "gapright 50");
    recheckCardPanel.add(checkLocalDataButton = new JButton(I18n.tr("Check Local Data")), "button");
    checkLocalDataButton.setToolTipText(I18n.tr("Force a recheck of the downloaded files"));
    checkLocalDataButton.addActionListener(e -> onCheckLocalData());
    recheckProgressBar = new JProgressBar(0, 100);
    recheckProgressBar.setStringPainted(true);
    recheckCardPanel.add(recheckProgressBar, "progress");
    midPanel.add(
        sequentialDownloadCheckbox = new JCheckBox(I18n.tr("Sequential download")),
        "gapright 50, wrap");
    sequentialDownloadCheckbox.setToolTipText(
        I18n.tr("Download pieces in order (helps previewing media)"));
    sequentialDownloadCheckbox.addActionListener(e -> onSequentialDownloadToggled());
    // Which networks this torrent may use (frostwire/frostwire#1304)
    midPanel.add(new JGrayLabel(I18n.tr("Network") + ":"), "split 2, gapright 10");
    networkRow = new TransferNetworkRow();
    networkRow.onUserChange(this::onNetworkChosen);
    midPanel.add(networkRow, "span 3, gapright 50, wrap");
    // The speed graph takes the room right of the transfer values, as tall as they are.
    speedGraphPanel = new SpeedGraphPanel();
    speedGraphPanel.setSource(() -> TransferSpeedSampler.instance().history(graphTarget));
    JPanel transferPanel = new JPanel(new MigLayout("insets 0, gap 0, fill"));
    transferPanel.setForeground(foregroundColor);
    transferPanel.setBackground(backgroundColor.brighter());
    transferPanel.setOpaque(true);
    transferPanel.add(midPanel, "growy, top");
    transferPanel.add(speedGraphPanel, "grow, push, w 300:600:, h 200:240:, gap 0 18 12 12");
    // 3rd Section, "GENERAL"
    // Save location
    // InfoHash
    // Magnet URL
    // Created On
    // Comment
    JPanel lowerPanel = new JPanel(new MigLayout("insets 5px 18px 18px 18px, gap 5px 5px"));
    lowerPanel.setForeground(foregroundColor);
    lowerPanel.setBackground(backgroundColor.brighter());
    lowerPanel.setOpaque(true);
    saveLocationLink = saveLocationLink();
    lowerPanel.add(saveLocationLink, "split 2, gapright 10");
    lowerPanel.add(saveLocationLabel = new SizeStableLabel(), "gapright 60, wrap");
    final ImageIcon copy_paste_gray = GUIMediator.getThemeImage("copy_paste_gray.png");
    final ImageIcon copy_paste = GUIMediator.getThemeImage("copy_paste.png");
    lowerPanel.add(new JGrayLabel(I18n.tr("InfoHash") + ":"), "split 3, gapright 10");
    lowerPanel.add(infoHashLabel = new SizeStableLabel(), "gapright 10");
    lowerPanel.add(copyInfoHashButton = new JButton(copy_paste_gray), "wrap");
    lowerPanel.add(new JGrayLabel(I18n.tr("Magnet URL") + ":"), "split 3, gapright 10");
    lowerPanel.add(magnetURLLabel = new SizeStableLabel(), "gapright 10");
    lowerPanel.add(copyMagnetURLButton = new JButton(copy_paste_gray), "wrap");
    lowerPanel.add(new JGrayLabel(I18n.tr("Created On") + ":"), "split 2, gapright 10");
    lowerPanel.add(createdOnLabel = new SizeStableLabel(), "gapright 60, wrap");
    lowerPanel.add(new JGrayLabel(I18n.tr("Comment") + ":"), "split 2, gapright 10");
    commentText = new JTextArea();
    commentText.setEditable(false);
    commentText.setLineWrap(true);
    commentText.setWrapStyleWord(true);
    commentText.setOpaque(false);
    commentText.setBorder(BorderFactory.createEmptyBorder());
    commentText.setFont(UIManager.getFont("Label.font"));
    lowerPanel.add(commentText, "w 600!, gapright 60, wrap");
    copyInfoHashButton.setPressedIcon(copy_paste);
    copyInfoHashButton.setContentAreaFilled(false);
    copyMagnetURLButton.setContentAreaFilled(false);
    copyMagnetURLButton.setPressedIcon(copy_paste);
    JPanel lowerPortionWhiteBGContainer =
        new JPanel(new MigLayout("insets 0 0 0 0, gap 0 0, fill"));
    lowerPortionWhiteBGContainer.setOpaque(true);
    // Empty border for margins, and line border for visual delimiter
    lowerPortionWhiteBGContainer.setBorder(
        BorderFactory.createCompoundBorder(
            BorderFactory.createEmptyBorder(10, 10, 10, 10),
            BorderFactory.createLineBorder(new Color(0x9297a1))));
    lowerPortionWhiteBGContainer.add(upperPanel, "top, growx, gapbottom 5px, wrap");
    lowerPortionWhiteBGContainer.add(transferPanel, "gap 0 0 0 0, growx, growprioy 0, wrap");
    lowerPortionWhiteBGContainer.add(lowerPanel, "gap 0 0 0 0, grow");
    JScrollPane scrollPane =
        new JScrollPane(
            lowerPortionWhiteBGContainer,
            ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
            ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    scrollPane.setBackground(new Color(0xf3f5f7));
    scrollPane.setOpaque(true);
    scrollPane.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
    scrollPane.setViewportBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
    add(scrollPane, "grow");
    JScrollBar verticalScrollBar = scrollPane.getVerticalScrollBar();
    if (verticalScrollBar != null) {
      // fixes black background issue when scrolling
      verticalScrollBar.addAdjustmentListener(e -> scrollPane.repaint());
    }
  }

  /**
   * A click listener that opens an already resolved file. It must not query the transfer: those
   * getters are synchronous libtorrent calls and the click runs on the EDT.
   */
  static MouseAdapter openOnClick(File target, java.util.function.Consumer<File> opener) {
    return new MouseAdapter() {
      @Override
      public void mouseClicked(MouseEvent e) {
        opener.accept(target);
      }
    };
  }

  @Override
  public void updateData(BittorrentDownload guiBtDownload) {
    if (guiBtDownload == null) {
      return;
    }
    BTDownload btDownload = guiBtDownload.getDl();
    TransferDetailGeneral.this.btDownload = btDownload;
    if (btDownload == null) {
      return;
    }
    String name = SafeText.sanitize(btDownload.getName());
    TorrentHandle torrentHandle = btDownload.getTorrentHandle();
    if (!torrentHandle.isValid()) {
      final BTDownload expectedBtDownload = btDownload;
      GUIMediator.safeInvokeLater(
          () -> {
            if (TransferDetailGeneral.this.btDownload != expectedBtDownload) {
              return;
            }
            clearMetadataLabels(name);
          });
      return;
    }
    // Already invoked from BackgroundQueuedExecutorService — JNI calls are safe here.
    TorrentStatus status = torrentHandle.status();
    TorrentInfo torrentInfo = torrentHandle.torrentFile();
    int progress = btDownload.getProgress();
    long activeDuration = status.activeDuration() / 1000;
    TransferState state = btDownload.getState();
    long downloadSpeed = btDownload.getDownloadSpeed();
    long totalReceived = btDownload.getTotalBytesReceived();
    long downloadLimit = btDownload.getDownloadRateLimit();
    long totalSent = btDownload.getTotalBytesSent();
    int connectedSeeds = btDownload.getConnectedSeeds();
    int totalSeeds = btDownload.getTotalSeeds();
    long uploadSpeed = btDownload.getUploadSpeed();
    long size = btDownload.getSize();
    int connectedPeers = btDownload.getConnectedPeers();
    int totalPeers = btDownload.getTotalPeers();
    long uploadLimit = btDownload.getUploadRateLimit();
    String shareRatio = TransferDetailFormat.shareRatio(totalSent, totalReceived);
    boolean sequential = btDownload.isSequentialDownload();
    String saveLocation = guiBtDownload.getSaveLocation().getAbsolutePath();
    // Resolved here, off the EDT: BTDownload.getName() and getSavePath() are libtorrent status
    // round-trips, so the click listener must not call them (Icebase #91036d0315e4).
    final File saveTarget = new File(btDownload.getSavePath(), btDownload.getName());
    String infoHash = btDownload.getInfoHash();
    String created = GUIUtils.getFullDateTimeFormat().format(btDownload.getCreated());
    String comment = (torrentInfo != null) ? torrentInfo.comment() : "";
    long eta = guiBtDownload.getETA();
    String magnetURI = btDownload.magnetUri();
    final BTDownload expectedBtDownload = btDownload;
    final RecheckSnapshot recheckSnapshot = computeRecheckSnapshot(btDownload, state, status);
    // Memory reads behind one hash lookup, already off the EDT here
    final TorrentNetworkMode networkMode = btDownload.getNetworkMode();
    final BTEngine.NetworkHold networkHold = btDownload.getNetworkHold();

    GUIMediator.safeInvokeLater(
        () -> {
          if (TransferDetailGeneral.this.btDownload != expectedBtDownload) {
            return;
          }
          if (graphTarget != expectedBtDownload) {
            graphTarget = expectedBtDownload;
            speedGraphPanel.repaint();
          }
          lastDownloadLimit = (int) downloadLimit;
          lastUploadLimit = (int) uploadLimit;
          speedGraphPanel.setLimits(downloadLimit, uploadLimit);
          torrentNameLabel.setText(name);
          completionPercentageLabel.setText(progress + "%");
          completionPercentageProgressbar.setMaximum(100);
          completionPercentageProgressbar.setValue(progress);
          timeElapsedLabel.setText(seconds2time(activeDuration));
          if (state.equals(TransferState.DOWNLOADING)) {
            timeLeftLabel.setText(seconds2time(eta));
          } else {
            timeLeftLabel.setText("");
          }
          downloadSpeedLabel.setText(TransferDetailFormat.speed(downloadSpeed));
          downloadedLabel.setText(GUIUtils.getBytesInHuman(totalReceived));
          statusPill.setState(state);
          downloadSpeedLimitLabel.setText(TransferDetailFormat.limit(downloadLimit));
          uploadedLabel.setText(GUIUtils.getBytesInHuman(totalSent));
          seedsLabel.setText(
              String.format(
                  "%d %s %s %d %s",
                  connectedSeeds,
                  I18n.tr("connected"),
                  I18n.tr("of"),
                  totalSeeds,
                  I18n.tr("total")));
          uploadSpeedLabel.setText(TransferDetailFormat.speed(uploadSpeed));
          totalSizeLabel.setText(GUIUtils.getBytesInHuman(size));
          peersLabel.setText(
              String.format(
                  "%d %s %s %d %s",
                  connectedPeers,
                  I18n.tr("connected"),
                  I18n.tr("of"),
                  totalPeers,
                  I18n.tr("total")));
          uploadSpeedLimitLabel.setText(TransferDetailFormat.limit(uploadLimit));
          sequentialDownloadCheckbox.setSelected(sequential);
          networkRow.show(networkMode, networkHold);
          if (recheckSnapshot.showProgress) {
            recheckCardLayout.show(recheckCardPanel, "progress");
            recheckProgressBar.setValue(recheckSnapshot.barValue);
            recheckProgressBar.setString(recheckSnapshot.barText);
          } else {
            recheckCardLayout.show(recheckCardPanel, "button");
            checkLocalDataButton.setEnabled(true);
          }
          shareRatioLabel.setText(shareRatio);
          saveLocationLabel.setText(saveLocation);
          MouseListener[] mouseListeners = saveLocationLink.getMouseListeners();
          if (mouseListeners != null && mouseListeners.length > 0) {
            for (MouseListener l : mouseListeners) {
              saveLocationLink.removeMouseListener(l);
            }
          }
          saveLocationLink.addMouseListener(openOnClick(saveTarget, GUIMediator::launchExplorer));
          infoHashLabel.setText(infoHash);
          if (copyInfoHashActionListener != null) {
            copyInfoHashButton.removeActionListener(copyInfoHashActionListener);
          }
          copyInfoHashActionListener = e -> GUIMediator.setClipboardContent(infoHash);
          copyInfoHashButton.addActionListener(copyInfoHashActionListener);
          if (copyMagnetURLActionListener != null) {
            copyMagnetURLButton.removeActionListener(copyMagnetURLActionListener);
          }
          if (magnetURI.length() > 50) {
            magnetURLLabel.setText(magnetURI.substring(0, 49) + "...");
          } else {
            magnetURLLabel.setText(magnetURI);
          }
          copyMagnetURLActionListener = e -> GUIMediator.setClipboardContent(magnetURI);
          copyMagnetURLButton.addActionListener(copyMagnetURLActionListener);
          createdOnLabel.setText(created);
          setCommentText(SafeText.sanitize(comment));
        });
  }

  private void clearMetadataLabels(String name) {
    torrentNameLabel.setText(name);
    completionPercentageLabel.setText("0%");
    completionPercentageProgressbar.setMaximum(100);
    completionPercentageProgressbar.setValue(0);
    timeElapsedLabel.setText("");
    timeLeftLabel.setText("");
    downloadSpeedLabel.setText("");
    downloadedLabel.setText("");
    statusPill.setState(null);
    downloadSpeedLimitLabel.setText("");
    uploadedLabel.setText("");
    seedsLabel.setText("");
    uploadSpeedLabel.setText("");
    totalSizeLabel.setText("");
    peersLabel.setText("");
    uploadSpeedLimitLabel.setText("");
    sequentialDownloadCheckbox.setSelected(false);
    networkRow.clear();
    recheckPhase = RecheckPhase.IDLE;
    recheckTarget = null;
    recheckCardLayout.show(recheckCardPanel, "button");
    checkLocalDataButton.setEnabled(true);
    shareRatioLabel.setText("");
    saveLocationLabel.setText("");
    MouseListener[] mouseListeners = saveLocationLink.getMouseListeners();
    if (mouseListeners != null && mouseListeners.length > 0) {
      for (MouseListener l : mouseListeners) {
        saveLocationLink.removeMouseListener(l);
      }
    }
    infoHashLabel.setText("");
    if (copyInfoHashActionListener != null) {
      copyInfoHashButton.removeActionListener(copyInfoHashActionListener);
      copyInfoHashActionListener = null;
    }
    magnetURLLabel.setText("");
    if (copyMagnetURLActionListener != null) {
      copyMagnetURLButton.removeActionListener(copyMagnetURLActionListener);
      copyMagnetURLActionListener = null;
    }
    createdOnLabel.setText("");
    setCommentText("");
  }

  /** Replaces the comment only when it changed: a text area rebuilds its document on setText. */
  private void setCommentText(String comment) {
    String text = comment == null ? "" : comment;
    if (!text.equals(commentText.getText())) {
      commentText.setText(text);
      commentText.setCaretPosition(0);
    }
  }

  private void onAdjustDownloadSpeedLimit() {
    if (btDownload == null) {
      return;
    }
    BTDownload target = btDownload;
    // The limit read on the last refresh: reading it here would be a libtorrent call on the EDT.
    int currentKBps = Math.max(0, lastDownloadLimit) / 1024;
    String input =
        DropTargets.showInputDialog(
            this,
            I18n.tr("Enter download speed limit in KB/s (0 = unlimited):"),
            I18n.tr("Download Speed Limit"),
            JOptionPane.PLAIN_MESSAGE,
            currentKBps);
    if (input != null) {
      try {
        int kbps = Integer.parseInt(input.trim());
        if (kbps < 0) {
          kbps = 0;
        }
        int limit = kbps * 1024;
        BackgroundQueuedExecutorService.schedule(() -> target.setDownloadRateLimit(limit));
      } catch (NumberFormatException ignored) {
      }
    }
  }

  private void onAdjustUploadSpeedLimit() {
    if (btDownload == null) {
      return;
    }
    BTDownload target = btDownload;
    int currentKBps = Math.max(0, lastUploadLimit) / 1024;
    String input =
        DropTargets.showInputDialog(
            this,
            I18n.tr("Enter upload speed limit in KB/s (0 = unlimited):"),
            I18n.tr("Upload Speed Limit"),
            JOptionPane.PLAIN_MESSAGE,
            currentKBps);
    if (input != null) {
      try {
        int kbps = Integer.parseInt(input.trim());
        if (kbps < 0) {
          kbps = 0;
        }
        int limit = kbps * 1024;
        BackgroundQueuedExecutorService.schedule(() -> target.setUploadRateLimit(limit));
      } catch (NumberFormatException ignored) {
      }
    }
  }

  private void onCheckLocalData() {
    BTDownload target = btDownload;
    if (target == null || recheckPhase != RecheckPhase.IDLE) {
      return;
    }
    recheckTarget = target;
    recheckPhase = RecheckPhase.WAITING;
    recheckStartNanos = System.nanoTime();
    checkLocalDataButton.setEnabled(false);
    BackgroundQueuedExecutorService.schedule(target::forceRecheck);
  }

  /** The user picked a network mode: libtorrent work, so not on the EDT. */
  private void onNetworkChosen(TorrentNetworkMode mode) {
    BTDownload target = btDownload;
    if (target == null) {
      return;
    }
    BackgroundQueuedExecutorService.schedule(() -> target.setNetworkMode(mode));
  }

  private void onSequentialDownloadToggled() {
    BTDownload target = btDownload;
    if (target == null) {
      return;
    }
    boolean sequential = sequentialDownloadCheckbox.isSelected();
    BackgroundQueuedExecutorService.schedule(() -> target.setSequentialDownload(sequential));
  }

  /**
   * Advances the recheck state machine off the EDT and returns what the progress card should show.
   * Phases: WAITING (clicked, libtorrent not checking yet) to CHECKING (verified slices of the
   * status held on this thread) to DONE (result text held a few seconds) back to IDLE (button).
   */
  private RecheckSnapshot computeRecheckSnapshot(
      BTDownload torrent, TransferState state, TorrentStatus status) {
    RecheckPhase phase = recheckPhase;
    if (recheckTarget != torrent) {
      if (phase != RecheckPhase.IDLE) {
        recheckPhase = RecheckPhase.IDLE;
        recheckTarget = null;
      }
      return RecheckSnapshot.button();
    }
    long now = System.nanoTime();
    switch (phase) {
      case WAITING:
        if (state == TransferState.CHECKING) {
          recheckPhase = RecheckPhase.CHECKING;
          int percent = checkingPercent(status);
          return RecheckSnapshot.progress(checkingText(status, percent), percent);
        }
        if (now - recheckStartNanos > TimeUnit.SECONDS.toNanos(3)) {
          recheckPhase = RecheckPhase.IDLE;
          recheckTarget = null;
        }
        return RecheckSnapshot.button();
      case CHECKING:
        if (state == TransferState.CHECKING) {
          int percent = checkingPercent(status);
          return RecheckSnapshot.progress(checkingText(status, percent), percent);
        }
        recheckPhase = RecheckPhase.DONE;
        recheckDoneNanos = now;
        recheckResultText = I18n.tr("Recheck complete") + " — " + torrent.getProgress() + "%";
        return RecheckSnapshot.progress(recheckResultText, 100);
      case DONE:
        if (now - recheckDoneNanos > TimeUnit.SECONDS.toNanos(4)) {
          recheckPhase = RecheckPhase.IDLE;
          recheckTarget = null;
          return RecheckSnapshot.button();
        }
        return RecheckSnapshot.progress(recheckResultText, 100);
      case IDLE:
      default:
        return RecheckSnapshot.button();
    }
  }

  private static String checkingText(TorrentStatus status, int percent) {
    if (status != null && status.state() == TorrentStatus.State.CHECKING_RESUME_DATA) {
      return I18n.tr("Checking resume data…");
    }
    if (percent < 0) {
      return I18n.tr("Checking files…");
    }
    return I18n.tr("Checking files") + " — " + percent + "%";
  }

  private static int checkingPercent(TorrentStatus status) {
    if (status == null) {
      return 0;
    }
    float progress = status.progress();
    if (progress < 0) {
      return 0;
    }
    if (progress >= 1) {
      return 100;
    }
    return (int) (progress * 100);
  }

  private enum RecheckPhase {
    IDLE,
    WAITING,
    CHECKING,
    DONE
  }

  private static final class RecheckSnapshot {
    final boolean showProgress;
    final int barValue;
    final String barText;

    private RecheckSnapshot(boolean showProgress, int barValue, String barText) {
      this.showProgress = showProgress;
      this.barValue = barValue;
      this.barText = barText;
    }

    static RecheckSnapshot button() {
      return new RecheckSnapshot(false, 0, "");
    }

    static RecheckSnapshot progress(String text, int value) {
      return new RecheckSnapshot(true, Math.max(0, Math.min(100, value)), text);
    }
  }

  /**
   * Converts a value in seconds to: "d:hh:mm:ss" where d=days, hh=hours, mm=minutes, ss=seconds, or
   * "h:mm:ss" where h=hours<24, mm=minutes, ss=seconds, or "m:ss" where m=minutes<60, ss=seconds
   */
  private String seconds2time(long seconds) {
    if (seconds == -1) {
      return "∞";
    }
    long minutes = seconds / 60;
    seconds = seconds - minutes * 60;
    long hours = minutes / 60;
    minutes = minutes - hours * 60;
    long days = hours / 24;
    hours = hours - days * 24;
    // build the numbers into a string
    StringBuilder time = new StringBuilder();
    if (days != 0) {
      time.append(days);
      time.append(":");
      if (hours < 10) time.append("0");
    }
    if (days != 0 || hours != 0) {
      time.append(hours);
      time.append(":");
      if (minutes < 10) time.append("0");
    }
    time.append(minutes);
    time.append(":");
    if (seconds < 10) time.append("0");
    time.append(seconds);
    return time.toString();
  }

  /**
   * "Save location:", which opens the download's folder on click. Plain text drawn as a link, not
   * {@code <html><a href="#">}: an HTML label builds an HTML view on the EDT
   * (frostwire/frostwire#1571).
   */
  static JLabel saveLocationLink() {
    return new LinkLabel(I18n.tr("Save location") + ":");
  }

  private static class JGrayLabel extends JLabel {
    JGrayLabel(String html) {
      super(html);
      // Defer setForeground() to avoid EDT violation
      // Setting foreground on HTML content triggers HTML rendering (>2 second EDT block)
      SwingUtilities.invokeLater(() -> setForeground(Color.GRAY));
    }
  }
}
