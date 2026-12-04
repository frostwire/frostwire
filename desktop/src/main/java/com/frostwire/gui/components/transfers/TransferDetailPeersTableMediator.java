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

import com.frostwire.gui.theme.SkinPopupMenu;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.PaddedPanel;
import com.limegroup.gnutella.gui.actions.LimeAction;
import com.limegroup.gnutella.gui.tables.AbstractTableMediator;
import com.limegroup.gnutella.gui.tables.LimeJTable;
import java.awt.event.ActionEvent;
import java.util.List;
import javax.swing.*;

/**
 * Mediator of the Peers table. Its popup menu offers copying the selected peer's BitTorrent
 * address, IP, or IP and port. Rows are kept tied to the same peer across refreshes. Table work
 * happens on the EDT.
 */
public class TransferDetailPeersTableMediator
    extends AbstractTableMediator<
        TransferDetailPeersModel, TransferDetailPeersDataLine, TransferDetailPeers.PeerItemHolder> {
  TransferDetailPeersTableMediator() {
    super("TRANSFER_DETAIL_PEERS_TABLE_MEDIATOR");
  }

  /** Shows exactly {@code peers}, keeping each row tied to the same peer across refreshes. */
  void syncPeers(List<TransferDetailPeers.PeerItemHolder> peers) {
    KeyedRowSync.sync(DATA_MODEL, peers, holder -> holder.key);
  }

  @Override
  protected void setupConstants() {
    MAIN_PANEL = new PaddedPanel();
    DATA_MODEL = new TransferDetailPeersModel();
    TABLE = new LimeJTable(DATA_MODEL);
    TABLE.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
  }

  @Override
  protected JPopupMenu createPopupMenu() {
    SkinPopupMenu menu = new SkinPopupMenu();
    TransferDetailPeersModel dataModel = getDataModel();
    TransferDetailPeersDataLine transferDetailPeersDataLine = dataModel.get(TABLE.getSelectedRow());

    if (transferDetailPeersDataLine != null
        && transferDetailPeersDataLine.getInitializeObject() != null) {
      TransferDetailPeers.PeerItemHolder peerItemHolder =
          transferDetailPeersDataLine.getInitializeObject();
      menu.add(new CopyBittorrentAddressAction(peerItemHolder));
      menu.add(new CopyIPAction(peerItemHolder));
      menu.add(new CopyIPPortAction(peerItemHolder));
    }

    return menu;
  }

  @Override
  protected void updateSplashScreen() {}

  private static final class CopyBittorrentAddressAction extends AbstractAction {
    private final TransferDetailPeers.PeerItemHolder peerItemHolder;

    public CopyBittorrentAddressAction(TransferDetailPeers.PeerItemHolder itemHolder) {
      peerItemHolder = itemHolder;
      putValue(Action.NAME, I18n.tr("Copy") + " " + I18n.tr("Peer's") + " " + I18n.tr("Address"));
      putValue(LimeAction.SHORT_NAME, getValue(Action.NAME));
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      GUIMediator.setClipboardContent(
          TransferDetailPeersDataLine.getBittorrentAddress(peerItemHolder.peerItem));
    }
  }

  private static final class CopyIPAction extends AbstractAction {
    private final TransferDetailPeers.PeerItemHolder peerItemHolder;

    public CopyIPAction(TransferDetailPeers.PeerItemHolder itemHolder) {
      peerItemHolder = itemHolder;
      putValue(Action.NAME, I18n.tr("Copy") + " " + I18n.tr("Peer's") + " " + I18n.tr("IP"));
      putValue(LimeAction.SHORT_NAME, getValue(Action.NAME));
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      String ipPort = peerItemHolder.peerItem.ip();
      GUIMediator.setClipboardContent(ipPort.substring(0, ipPort.indexOf(":")));
    }
  }

  private static final class CopyIPPortAction extends AbstractAction {
    private final TransferDetailPeers.PeerItemHolder peerItemHolder;

    public CopyIPPortAction(TransferDetailPeers.PeerItemHolder itemHolder) {
      peerItemHolder = itemHolder;
      putValue(
          Action.NAME,
          I18n.tr("Copy") + " " + I18n.tr("Peer's") + " " + I18n.tr("IP") + ":" + I18n.tr("Port"));
      putValue(LimeAction.SHORT_NAME, getValue(Action.NAME));
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      GUIMediator.setClipboardContent(peerItemHolder.peerItem.ip());
    }
  }
}
