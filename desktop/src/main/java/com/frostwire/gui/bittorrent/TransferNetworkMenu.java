/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import com.frostwire.bittorrent.TorrentNetworkMode;
import com.frostwire.gui.theme.SkinMenu;
import com.frostwire.gui.theme.SkinRadioButtonMenuItem;
import com.frostwire.util.Logger;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.ButtonGroup;
import javax.swing.JRadioButtonMenuItem;

/**
 * The "I2P" submenu of the Transfers right-click menu: Mixed, I2P only or Clearnet only for the
 * selected torrents, the same choice as Transfer Details' Network row. A choice goes through {@link
 * Torrent#writeMode}, which is {@code BTDownload.setNetworkMode}: the one path that records the
 * policy, flushes it and enforces it (I2P only is held when I2P is off or the SAM bridge is
 * unusable, web seeds are dropped, {@code allow_i2p_mixed} follows). Nothing of that policy is
 * repeated here.
 *
 * <p>Reading a torrent's mode goes through libtorrent for its hash, so it is never done while the
 * menu is built: the modes are read in the background when the selection changes and the menu shows
 * what was read. Writes also run in the background.
 */
final class TransferNetworkMenu {
  private static final Logger LOG = Logger.getLogger(TransferNetworkMenu.class);

  /** A torrent as the menu sees it. Reads and writes touch libtorrent: not on the EDT. */
  interface Torrent {
    TorrentNetworkMode readMode();

    boolean writeMode(TorrentNetworkMode mode);
  }

  /** What the menu shows and does for one selection. No Swing, no engine: testable as is. */
  static final class Model {
    private final List<Torrent> torrents;
    private final Map<Torrent, TorrentNetworkMode> known;

    /**
     * @param torrents the BitTorrent downloads of the selection
     * @param known the modes read so far, shared with the readers (concurrent)
     */
    Model(List<Torrent> torrents, Map<Torrent, TorrentNetworkMode> known) {
      this.torrents = List.copyOf(torrents);
      this.known = known;
    }

    /**
     * The BitTorrent downloads among {@code selection}: whatever {@code resolver} maps to a torrent
     * (cloud, HTTP and Telluride transfers map to null).
     */
    static <T> List<Torrent> torrentsOf(T[] selection, Function<? super T, Torrent> resolver) {
      List<Torrent> result = new ArrayList<>();
      for (T item : selection) {
        Torrent torrent = item == null ? null : resolver.apply(item);
        if (torrent != null) {
          result.add(torrent);
        }
      }
      return result;
    }

    /** Only a selection with a BitTorrent download has a network to choose. */
    boolean isEnabled() {
      return !torrents.isEmpty();
    }

    /**
     * The mode every selected torrent has, or null when they differ or one has not been read yet:
     * then no item is checked.
     */
    TorrentNetworkMode checked() {
      TorrentNetworkMode common = null;
      for (Torrent torrent : torrents) {
        TorrentNetworkMode mode = known.get(torrent);
        if (mode == null || (common != null && common != mode)) {
          return null;
        }
        common = mode;
      }
      return common;
    }

    /** Reads the modes not read yet. Not on the EDT. */
    void read() {
      for (Torrent torrent : torrents) {
        try {
          TorrentNetworkMode mode = torrent.readMode();
          if (mode != null) {
            known.put(torrent, mode);
          }
        } catch (Throwable t) {
          LOG.warn("Could not read a torrent's network mode", t);
        }
      }
    }

    /**
     * Applies {@code mode} to every selected torrent. The menu shows the choice at once; the writes
     * are handed to {@code background} in one task, never run by the caller.
     */
    void apply(TorrentNetworkMode mode, Consumer<Runnable> background) {
      if (!isEnabled() || mode == null) {
        return;
      }
      for (Torrent torrent : torrents) {
        known.put(torrent, mode);
      }
      background.accept(
          () -> {
            for (Torrent torrent : torrents) {
              try {
                if (!torrent.writeMode(mode)) {
                  LOG.warn("The network mode " + mode + " could not be recorded for a torrent");
                  known.remove(torrent);
                }
              } catch (Throwable t) {
                LOG.warn("Could not set a torrent's network mode", t);
                known.remove(torrent);
              }
            }
          });
    }
  }

  /** The adapter over the engine's torrent; equal when it wraps the same download. */
  private record EngineTorrent(com.frostwire.bittorrent.BTDownload dl) implements Torrent {
    @Override
    public TorrentNetworkMode readMode() {
      return dl.getNetworkMode();
    }

    @Override
    public boolean writeMode(TorrentNetworkMode mode) {
      return dl.setNetworkMode(mode);
    }
  }

  private static final int MAX_KNOWN = 1000;
  private static final Map<Torrent, TorrentNetworkMode> KNOWN = new ConcurrentHashMap<>();

  /** The menu on screen, refreshed when the modes of its selection arrive. EDT only. */
  private static SkinMenu current;

  private static List<Torrent> selectedTorrents() {
    return Model.torrentsOf(
        BTDownloadMediator.instance().getSelectedDownloaders(),
        d -> {
          if (d instanceof BittorrentDownload bt && bt.getDl() != null) {
            return new EngineTorrent(bt.getDl());
          }
          return null;
        });
  }

  /**
   * Reads the modes of the selected torrents in the background, for the next right-click menu (and
   * for the one on screen). Called when the selection changes. Cheap on the EDT.
   */
  static void prefetch() {
    if (KNOWN.size() > MAX_KNOWN) {
      KNOWN.clear(); // torrents that are gone; the selected ones are read again just below
    }
    final Model model = new Model(selectedTorrents(), KNOWN);
    if (!model.isEnabled()) {
      return;
    }
    BackgroundQueuedExecutorService.schedule(
        () -> {
          model.read();
          GUIMediator.safeInvokeLater(() -> refresh(model));
        });
  }

  /** Builds the submenu for the current selection from the modes already read. EDT, no I/O. */
  static SkinMenu create() {
    final Model model = new Model(selectedTorrents(), KNOWN);
    final SkinMenu menu = new SkinMenu(I18n.tr("I2P"));
    final ButtonGroup group = new ButtonGroup();
    final Map<TorrentNetworkMode, JRadioButtonMenuItem> items =
        new EnumMap<>(TorrentNetworkMode.class);
    for (TorrentNetworkMode mode : TorrentNetworkChoice.MODES) {
      JRadioButtonMenuItem item =
          new SkinRadioButtonMenuItem(TorrentNetworkChoice.label(mode), false);
      item.setToolTipText(TorrentNetworkChoice.tooltip(mode));
      item.addActionListener(e -> model.apply(mode, BackgroundQueuedExecutorService::schedule));
      group.add(item);
      menu.add(item);
      items.put(mode, item);
    }
    menu.putClientProperty(ITEMS, items);
    menu.putClientProperty(GROUP, group);
    menu.putClientProperty(MODEL, model);
    show(menu, model);
    current = menu;
    // Modes not read yet (the right-click came right after the selection) arrive for this menu.
    prefetch();
    return menu;
  }

  private static final String ITEMS = "frostwire.network.items";
  private static final String GROUP = "frostwire.network.group";
  private static final String MODEL = "frostwire.network.model";

  @SuppressWarnings("unchecked")
  private static void show(SkinMenu menu, Model model) {
    Map<TorrentNetworkMode, JRadioButtonMenuItem> items =
        (Map<TorrentNetworkMode, JRadioButtonMenuItem>) menu.getClientProperty(ITEMS);
    ButtonGroup group = (ButtonGroup) menu.getClientProperty(GROUP);
    menu.setEnabled(model.isEnabled());
    TorrentNetworkMode checked = model.checked();
    if (checked == null) {
      group.clearSelection();
    } else {
      items.get(checked).setSelected(true);
    }
  }

  private static void refresh(Model fresh) {
    SkinMenu menu = current;
    if (menu == null) {
      return;
    }
    Model shown = (Model) menu.getClientProperty(MODEL);
    if (shown != null && shown.torrents.equals(fresh.torrents)) {
      show(menu, shown);
    }
  }
}
