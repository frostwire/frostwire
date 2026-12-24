/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import com.frostwire.bittorrent.BTDownload;
import com.frostwire.bittorrent.IpfsTransfers;
import com.frostwire.ipfs.IpfsAddress;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.VPNDropGuard;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import com.limegroup.gnutella.settings.ConnectionSettings;
import com.limegroup.gnutella.settings.IpfsSettings;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.AbstractAction;
import javax.swing.Action;

/**
 * The desktop's side of {@link IpfsTransfers}: what Options &gt; IPFS allows, and the actions of
 * the Transfers right-click menu.
 */
public final class DesktopIpfs {
  private static final IpfsTransfers TRANSFERS =
      new IpfsTransfers(new SettingsPolicy(VPNDropGuard::isBitTorrentAllowed));

  private DesktopIpfs() {}

  /** The saved options and the VPN-Drop protection. */
  static final class SettingsPolicy implements IpfsTransfers.Policy {
    private final BooleanSupplier vpnAllows;

    SettingsPolicy(BooleanSupplier vpnAllows) {
      this.vpnAllows = vpnAllows;
    }

    /**
     * The user's gateway. None while FrostWire uses a proxy: libtorrent asks web seeds through it
     * too, and the proxy's 127.0.0.1 is not the user's.
     */
    @Override
    public IpfsAddress gateway() {
      return IpfsSettings.USE_GATEWAY.getValue()
              && ConnectionSettings.CONNECTION_METHOD.getValue() == ConnectionSettings.C_NO_PROXY
          ? IpfsAddress.parse(IpfsSettings.GATEWAY_ADDRESS.getValue())
          : null;
    }

    @Override
    public boolean onlyLocalGateway() {
      return IpfsSettings.ONLY_LOCAL_GATEWAY.getValue();
    }

    @Override
    public IpfsAddress node() {
      return IpfsSettings.ADD_TO_NODE.getValue()
          ? IpfsAddress.parse(IpfsSettings.NODE_ADDRESS.getValue())
          : null;
    }

    @Override
    public boolean networkAllowed() {
      return vpnAllows.getAsBoolean();
    }
  }

  /**
   * Returns the service that puts the user's gateway among the web seeds of transfers and adds the
   * finished ones to the user's node, as the options say.
   */
  public static IpfsTransfers transfers() {
    return TRANSFERS;
  }

  /** Applies a change of the gateway options to the current transfers. On the EDT. */
  public static void updateWebSeeds() {
    updateWebSeeds(
        BTDownloadMediator.instance().getDataModel(),
        DesktopParallelExecutor::execute,
        transfer -> {
          if (transfer instanceof BittorrentDownload torrent) {
            TRANSFERS.updateWebSeeds(torrent.getDl());
          }
        });
  }

  /** Also the transfers the table's filter hides. */
  static void updateWebSeeds(
      BTDownloadRowFilteredModel table,
      Executor background,
      Consumer<com.frostwire.gui.bittorrent.BTDownload> update) {
    List<com.frostwire.gui.bittorrent.BTDownload> transfers = table.snapshotAllDownloads();
    background.execute(() -> transfers.forEach(update));
  }

  /** What the user must know before adding anything, also shown when a torrent is refused. */
  public static String publicWarning() {
    return I18n.tr(
        "Everything you add to IPFS becomes public: anyone can find it and download it, and it cannot be taken back. Torrents set to I2P only are never added.");
  }

  /**
   * A torrent as the menu sees it.
   *
   * @param name the name shown in the Transfers table
   * @param canBeAdded whether everything selected of it is downloaded and it isn't a private one
   * @param cid the CID it got from the user's node, or null
   * @param dl the torrent
   */
  record Torrent(String name, boolean canBeAdded, String cid, BTDownload dl) {}

  /** The torrents of some transfers, only from what is in memory: this runs on the EDT. */
  private static List<Torrent> torrentsOf(
      Iterable<com.frostwire.gui.bittorrent.BTDownload> transfers) {
    List<Torrent> torrents = new ArrayList<>();
    for (com.frostwire.gui.bittorrent.BTDownload transfer : transfers) {
      if (transfer instanceof BittorrentDownload torrent) {
        BTDownload dl = torrent.getDl();
        torrents.add(
            new Torrent(
                torrent.getDisplayName(), dl.isFinishedPublicTorrent(), IpfsTransfers.cid(dl), dl));
      }
    }
    return torrents;
  }

  /** The menu actions for the selected transfers. On the EDT. */
  static List<Action> actionsFor(com.frostwire.gui.bittorrent.BTDownload[] selection) {
    return actions(
        torrentsOf(List.of(selection)), DesktopIpfs::addToNode, GUIMediator::setClipboardContent);
  }

  /**
   * "Add to my IPFS node" for the finished public torrents while the option is on, and "Copy IPFS
   * CID" for the ones that were added.
   */
  static List<Action> actions(
      List<Torrent> torrents, Consumer<List<Torrent>> add, Consumer<String> copy) {
    List<Action> actions = new ArrayList<>();
    List<Torrent> finished = new ArrayList<>();
    StringJoiner cids = new StringJoiner(System.lineSeparator());
    for (Torrent torrent : torrents) {
      if (torrent.canBeAdded()) {
        finished.add(torrent);
      }
      if (torrent.cid() != null) {
        cids.add(torrent.cid());
      }
    }
    if (IpfsSettings.ADD_TO_NODE.getValue() && !finished.isEmpty()) {
      actions.add(action(I18n.tr("Add to my IPFS node"), () -> add.accept(finished)));
    }
    if (cids.length() > 0) {
      actions.add(action(I18n.tr("Copy IPFS CID"), () -> copy.accept(cids.toString())));
    }
    return actions;
  }

  private static Action action(String name, Runnable task) {
    return new AbstractAction(name) {
      @Override
      public void actionPerformed(ActionEvent e) {
        task.run();
      }
    };
  }

  /** {@link IpfsTransfers#add}, which tests replace. */
  interface Adder {
    void add(BTDownload torrent, Consumer<String> done);
  }

  private static void addToNode(List<Torrent> torrents) {
    addToNode(
        VPNDropGuard::canUseBitTorrent,
        DesktopParallelExecutor::execute,
        () ->
            addAll(
                torrents,
                TRANSFERS::add,
                IpfsTransfers::isI2pOnly,
                GUIMediator::showMessage,
                GUIMediator::showError));
  }

  /** Off the EDT: looking for the VPN asks the system, and queueing can start a thread. */
  static void addToNode(BooleanSupplier vpnAllows, Executor background, Runnable add) {
    background.execute(
        () -> {
          if (vpnAllows.getAsBoolean()) {
            add.run();
          }
        });
  }

  /** Adds the torrents and says once, when all are done, what was added and what was not. */
  static void addAll(
      List<Torrent> torrents,
      Adder adder,
      Predicate<BTDownload> refused,
      Consumer<String> success,
      Consumer<String> failure) {
    // The adder runs them one at a time, in order, so nothing here is shared between threads
    List<String> added = new ArrayList<>();
    List<String> failed = new ArrayList<>();
    List<String> i2pOnly = new ArrayList<>();
    for (Torrent torrent : torrents) {
      adder.add(
          torrent.dl(),
          cid -> {
            if (cid != null) {
              added.add(torrent.name() + "\n" + cid);
            } else {
              (refused.test(torrent.dl()) ? i2pOnly : failed).add(torrent.name());
            }
            if (added.size() + failed.size() + i2pOnly.size() < torrents.size()) {
              return;
            }
            if (!added.isEmpty()) {
              success.accept(
                  I18n.tr("Added to your IPFS node:") + "\n\n" + String.join("\n\n", added));
            }
            if (!i2pOnly.isEmpty()) {
              failure.accept(publicWarning() + "\n\n" + String.join("\n", i2pOnly));
            }
            if (!failed.isEmpty()) {
              failure.accept(
                  I18n.tr(
                          "Could not add to your IPFS node. Check that it is running and its address in Options, IPFS:")
                      + "\n\n"
                      + String.join("\n", failed));
            }
          });
    }
  }
}
