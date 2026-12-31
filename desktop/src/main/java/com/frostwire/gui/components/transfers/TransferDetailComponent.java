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

import com.frostwire.gui.bittorrent.BittorrentDownload;
import com.frostwire.gui.theme.PlatformFonts;
import com.frostwire.util.FontWarmUps;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.LinkLabel;
import com.limegroup.gnutella.gui.RefreshListener;
import com.limegroup.gnutella.gui.VisibleCardLayout;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.settings.UISettings;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseListener;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.*;
import net.miginfocom.swing.MigLayout;

/**
 * The component that holds the different panels to present all the different torrent transfer
 * details.
 */
public final class TransferDetailComponent extends JPanel implements RefreshListener {
  // inner use strings, no need to translate, just to switch cards layout
  private final String GENERAL_CARD = "G";
  private final String FILES_CARD = "F";
  private final String PIECES_CARD = "P";
  private final String TRACKERS_CARD = "T";
  private final String PEERS_CARD = "p";
  // private static final Logger LOG = Logger.getLogger(TransferDetailComponent.class);
  private JToggleButton filesButton;
  private JToggleButton piecesButton;
  private JToggleButton generalButton;
  private JToggleButton trackersButton;
  private JToggleButton peersButton;
  private JPanel detailComponentHolder;
  private HashMap<String, TransferDetailPanel> cardPanelMap;
  private volatile TransferDetailPanel currentComponent;
  private volatile BittorrentDownload selectedBittorrentDownload;
  private final AtomicBoolean updateScheduled = new AtomicBoolean(false);
  private final RefreshCadence refreshCadence = new RefreshCadence();

  /**
   * Builds the header ("Transfer Detail" and a hide link), the General, Files, Pieces, Trackers and
   * Peers toggle buttons and the card holder, and registers for the GUI refresh ticks. The detail
   * holder restores the saved card in a later EDT event. Other cards are built on first use. Call
   * on the EDT.
   *
   * @param hideDetailsActionListener mouse listener attached to the "hide" link
   */
  public TransferDetailComponent(MouseAdapter hideDetailsActionListener) {
    super(new MigLayout("fill, insets 0 0 0 0", "", "[top][grow]"));
    JPanel labelAndLink =
        header(new JLabel(I18n.tr("Transfer Detail")), hideLink(hideDetailsActionListener));
    add(labelAndLink, "left, gapleft 10px, growx");
    add(createDetailSwitcherButtons(), "push, right, wrap");
    add(createDetailComponentHolder(), "hmin 0px, span 2, grow");
    GUIMediator.addRefreshListener(this);
  }

  /**
   * The "hide" link. Plain text drawn as a link, not {@code <html><a href='#'>}: setting HTML text
   * built an HTML view on the EDT, the first time loading Swing's HTML and CSS support, and froze
   * the window (frostwire/frostwire#1571).
   */
  static JLabel hideLink(MouseListener onClick) {
    JLabel hideLink = new LinkLabel(I18n.tr("hide"));
    hideLink.setFont(PlatformFonts.TRANSFER_DETAIL_LINK);
    hideLink.addMouseListener(onClick);
    return hideLink;
  }

  /**
   * "Transfer Detail hide": the title starts at the panel's left edge so that, with the same 10px
   * gap the detail panels use, it lines up with their first label ("Total Pieces", ...). The
   * default FlowLayout centered it and put a 5px gap before it.
   */
  static JPanel header(JLabel title, JLabel hideLink) {
    JPanel labelAndLink = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 5));
    hideLink.setBorder(BorderFactory.createEmptyBorder(2, 8, 0, 0));
    title.setFont(FontWarmUps.boldLabelFont(title.getFont()));
    labelAndLink.add(title);
    labelAndLink.add(hideLink);
    return labelAndLink;
  }

  private JPanel createDetailComponentHolder() {
    detailComponentHolder = new JPanel(new VisibleCardLayout());
    cardPanelMap = new HashMap<>();
    HashMap<String, JToggleButton> cardButtonMap = new HashMap<>();
    cardButtonMap.put(GENERAL_CARD, generalButton);
    cardButtonMap.put(FILES_CARD, filesButton);
    cardButtonMap.put(PIECES_CARD, piecesButton);
    cardButtonMap.put(TRACKERS_CARD, trackersButton);
    cardButtonMap.put(PEERS_CARD, peersButton);
    // A click can arrive before this callback. Keep that selection if it did.
    SwingUtilities.invokeLater(
        () -> {
          if (currentComponent != null) {
            return;
          }
          // Restore last selected tab
          String lastTransferSelected = UISettings.LAST_SELECTED_TRANSFER_DETAIL_JPANEL.getValue();
          JToggleButton buttonToSelect = cardButtonMap.get(lastTransferSelected);
          if (buttonToSelect != null) {
            buttonToSelect.setSelected(true);
            showDetailComponent(lastTransferSelected);
          } else {
            generalButton.setSelected(true);
            showDetailComponent(GENERAL_CARD);
          }
        });
    return detailComponentHolder;
  }

  private JPanel createDetailSwitcherButtons() {
    JPanel detailSwitcherButtonsPanel = new JPanel(new MigLayout("align right, ins 0 0 0 8"));
    ButtonGroup switcherButtonsGroup = new ButtonGroup();
    generalButton = new DetailTab(I18n.tr("General"), false);
    filesButton = new DetailTab(I18n.tr("Files"), true);
    piecesButton = new DetailTab(I18n.tr("Pieces"), false);
    trackersButton = new DetailTab(I18n.tr("Trackers"), false);
    peersButton = new DetailTab(I18n.tr("Peers"), false);
    generalButton.addActionListener(e -> showDetailComponent(GENERAL_CARD));
    filesButton.addActionListener(e -> showDetailComponent(FILES_CARD));
    piecesButton.addActionListener(e -> showDetailComponent(PIECES_CARD));
    trackersButton.addActionListener(e -> showDetailComponent(TRACKERS_CARD));
    peersButton.addActionListener(e -> showDetailComponent(PEERS_CARD));
    switcherButtonsGroup.add(generalButton);
    switcherButtonsGroup.add(filesButton);
    switcherButtonsGroup.add(piecesButton);
    switcherButtonsGroup.add(trackersButton);
    switcherButtonsGroup.add(peersButton);
    detailSwitcherButtonsPanel.add(generalButton);
    detailSwitcherButtonsPanel.add(filesButton);
    detailSwitcherButtonsPanel.add(piecesButton);
    detailSwitcherButtonsPanel.add(trackersButton);
    detailSwitcherButtonsPanel.add(peersButton);
    return detailSwitcherButtonsPanel;
  }

  private void showDetailComponent(final String cardName) {
    // Building all five cards in one startup event also loads the classes of hidden panels.
    TransferDetailPanel panel = cardPanelMap.get(cardName);
    if (panel == null) {
      panel =
          switch (cardName) {
            case GENERAL_CARD -> addCard(cardName, new TransferDetailGeneral());
            case FILES_CARD -> addCard(cardName, new TransferDetailFiles());
            case PIECES_CARD -> addCard(cardName, new TransferDetailPieces());
            case TRACKERS_CARD -> addCard(cardName, new TransferDetailTrackers());
            case PEERS_CARD -> addCard(cardName, new TransferDetailPeers());
            default -> throw new IllegalArgumentException("Unknown transfer detail card");
          };
      cardPanelMap.put(cardName, panel);
    }
    ((CardLayout) detailComponentHolder.getLayout()).show(detailComponentHolder, cardName);
    UISettings.LAST_SELECTED_TRANSFER_DETAIL_JPANEL.setValue(cardName);
    currentComponent = panel;
    BittorrentDownload selected = selectedBittorrentDownload;
    if (selected != null) {
      // Peers and Trackers finish setting up their tables in a queued EDT event.
      SwingUtilities.invokeLater(
          () -> {
            if (currentComponent == cardPanelMap.get(cardName)
                && selectedBittorrentDownload == selected) {
              updateData(selected);
            }
          });
    }
  }

  private <T extends JPanel & TransferDetailPanel> T addCard(String cardName, T card) {
    detailComponentHolder.add(card, cardName);
    detailComponentHolder.revalidate();
    detailComponentHolder.repaint();
    return card;
  }

  /**
   * Let the look and feel draw the text and focus indicator. Reserve the underline for selection.
   */
  static final class DetailTab extends JToggleButton {
    private final Color accent;
    private final Color tint;

    DetailTab(String text, boolean selected) {
      super(text, selected);
      boolean dark = UIManager.getColor("Panel.background").getGreen() < 128;
      accent = new Color(dark ? 0x79CFFF : 0x1674B3);
      tint = new Color(dark ? 0x293D50 : 0xDEEFFB);
      setContentAreaFilled(false);
      setOpaque(false);
      setRolloverEnabled(true);
      setBorder(BorderFactory.createEmptyBorder(5, 12, 6, 12));
      setMinimumSize(new Dimension(72, 28));
    }

    @Override
    protected void paintComponent(Graphics g) {
      if (isSelected() || getModel().isRollover() || isFocusOwner()) {
        g.setColor(tint);
        g.fillRect(0, 0, getWidth(), getHeight());
      }
      super.paintComponent(g);
      if (isSelected()) {
        g.setColor(accent);
        g.fillRect(0, getHeight() - 3, getWidth(), 3);
      }
    }
  }

  @Override
  public void refresh() {
    // we're a Refresh listener of the GUIMediator, invoked every second (every 2 s in Lite)
    // Offload expensive updateData() calls to background thread to avoid EDT blocking
    if (GUIMediator.instance().getSelectedTab() == GUIMediator.Tabs.TRANSFERS
        && isVisible()
        && currentComponent != null
        && selectedBittorrentDownload != null
        && refreshCadence.due(currentComponent.refreshEveryTicks())) {
      if (updateScheduled.compareAndSet(false, true)) {
        final BittorrentDownload btDownloadToUpdate = selectedBittorrentDownload;
        final TransferDetailPanel panelToUpdate = currentComponent;
        BackgroundQueuedExecutorService.schedule(
            () -> {
              try {
                if (selectedBittorrentDownload != btDownloadToUpdate
                    || currentComponent != panelToUpdate) {
                  return;
                }
                panelToUpdate.updateData(btDownloadToUpdate);
              } catch (Throwable e) {
                // Log but don't crash if there's an issue updating details
                System.err.println("Error updating transfer details: " + e.getMessage());
              } finally {
                updateScheduled.set(false);
              }
            });
      }
    }
  }

  // gets invoked when a transfer is selected and called back by our RefreshListener implementation
  /**
   * Remembers the selected transfer and, when the pane is visible, asks the active card to refresh
   * from it. The refresh runs on {@code BackgroundQueuedExecutorService} because reading libtorrent
   * state can take seconds on large torrents, and it is skipped if the selection or the card
   * changed meanwhile.
   *
   * @param btDownload the selected transfer, or null when nothing is selected
   */
  public void updateData(BittorrentDownload btDownload) {
    selectedBittorrentDownload = btDownload;
    // Offload expensive updateData() call to background thread to avoid EDT blocking
    // (JNI calls to libtorrent can take >2 seconds on large torrents)
    if (currentComponent != null && isVisible()) {
      final BittorrentDownload btDownloadToUpdate = btDownload;
      final TransferDetailPanel panelToUpdate = currentComponent;
      BackgroundQueuedExecutorService.schedule(
          () -> {
            try {
              if (selectedBittorrentDownload != btDownloadToUpdate
                  || currentComponent != panelToUpdate) {
                return;
              }
              panelToUpdate.updateData(btDownloadToUpdate);
            } catch (Throwable e) {
              System.err.println("Error updating transfer details: " + e.getMessage());
            }
          });
    }
  }

  interface TransferDetailPanel {
    void updateData(BittorrentDownload btDownload);

    /** Refresh ticks (1 s, 2 s in Lite) between this panel's updates while it shows. */
    default int refreshEveryTicks() {
      return 1;
    }
  }
}
