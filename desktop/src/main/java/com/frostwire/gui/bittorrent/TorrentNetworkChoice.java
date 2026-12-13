/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.TorrentNetworkMode;
import com.limegroup.gnutella.gui.I18n;
import java.awt.Component;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JTextArea;
import javax.swing.UIManager;

/**
 * The text and the combo box of the per-torrent network choice (frostwire/frostwire#1304), shared
 * by Transfer Details and the add-torrent dialog. All text is plain: tooltips are never HTML.
 *
 * <p>Nothing here touches libtorrent or the engine; the callers read and write the mode off the EDT
 * and hand the result to {@link NetworkCombo#setModeQuietly}.
 */
public final class TorrentNetworkChoice {

  /** The choices, in the order the combo shows them; the first is the default. */
  public static final List<TorrentNetworkMode> MODES =
      List.of(
          TorrentNetworkMode.MIXED, TorrentNetworkMode.I2P_ONLY, TorrentNetworkMode.CLEARNET_ONLY);

  private TorrentNetworkChoice() {}

  /**
   * The network new torrents and magnets are added with unless the user picks another one for them:
   * Options > I2P > Default network for new torrents. Mixed when unset or unreadable.
   */
  public static TorrentNetworkMode newTorrentDefault() {
    return TorrentNetworkMode.fromPersisted(
        com.limegroup.gnutella.settings.ConnectionSettings.I2P_DEFAULT_NETWORK_MODE.getValue());
  }

  /** The name of the choice. I2P stays I2P in every language. */
  public static String label(TorrentNetworkMode mode) {
    switch (mode == null ? TorrentNetworkMode.DEFAULT : mode) {
      case I2P_ONLY:
        return I18n.tr("I2P only");
      case CLEARNET_ONLY:
        return I18n.tr("Clearnet only");
      default:
        return I18n.tr("Mixed");
    }
  }

  /** What the choice does, in plain text. */
  public static String tooltip(TorrentNetworkMode mode) {
    switch (mode == null ? TorrentNetworkMode.DEFAULT : mode) {
      case I2P_ONLY:
        return I18n.tr(
            "Only use I2P peers. Needs the I2P router running (status bar or Options > I2P). The regular internet is never used: no web seeds, trackers or DHT.");
      case CLEARNET_ONLY:
        return I18n.tr("Only use regular internet peers. I2P peers are refused for this torrent.");
      default:
        return I18n.tr("Use regular internet and I2P peers, as FrostWire always has.");
    }
  }

  /** The text shown beside the choice while the engine holds an I2P only torrent back. */
  public static String holdText(BTEngine.NetworkHold hold) {
    if (hold == null) {
      return "";
    }
    switch (hold) {
      case I2P_NOT_ENABLED:
        return I18n.tr(
            "On hold: the I2P router is off. Start it from the I2P badge in the status bar or in Options > I2P.");
      case I2P_GETTING_READY:
        return I18n.tr(
            "On hold: the I2P router is getting ready (building its tunnels). This transfer resumes by itself.");
      default:
        return I18n.tr(
            "On hold: the I2P router is not reachable. Start the I2P router from the I2P badge in the status bar, or check the external router in Options > I2P: its SAM bridge must be switched on.");
    }
  }

  /** Options > I2P: what the mixed mode checkbox above does not change. */
  public static String mixedModeNote() {
    return I18n.tr(
        "The mixed mode setting above does not change torrents set to I2P only or Clearnet only: each keeps its own network.");
  }

  /** A read-only, wrapping plain-text note for an options pane (never an HTML label). */
  public static JTextArea plainNote(String text) {
    // Its height is what the text needs: in a vertical box layout a text area would otherwise
    // take all the spare room and leave a blank gap under every note.
    JTextArea note =
        new JTextArea(text) {
          @Override
          public java.awt.Dimension getMaximumSize() {
            return new java.awt.Dimension(super.getMaximumSize().width, getPreferredSize().height);
          }
        };
    note.setEditable(false);
    note.setFocusable(false);
    note.setLineWrap(true);
    note.setWrapStyleWord(true);
    note.setOpaque(false);
    // The Nimbus skin paints a text area's background even when it is not opaque, which showed a
    // lighter box behind every note: a fully transparent background lets the page show through.
    note.setBackground(new java.awt.Color(0, 0, 0, 0));
    note.setBorder(null);
    note.setFont(UIManager.getFont("Label.font"));
    return note;
  }

  /** Where the mode chosen in a dialog is recorded: the engine's {@code setNetworkMode}. */
  @FunctionalInterface
  public interface ModeSink {
    /**
     * Stores the network mode for a torrent.
     *
     * @param canonicalHash the canonical info-hash of the torrent
     * @param mode the chosen mode
     * @return true when the mode was stored
     */
    boolean set(String canonicalHash, TorrentNetworkMode mode);
  }

  /**
   * Records the mode chosen in an add dialog before the torrent is added, so it is added with it.
   * Mixed is recorded too: the default for new torrents may be another mode, and a Mixed choice
   * must not be taken for "no choice". Null means the user was not asked (the engine then applies
   * the default). Reads the hash through libtorrent's torrent info, not on the EDT.
   *
   * @return true when something was recorded
   */
  public static boolean recordBeforeAdd(
      String canonicalHash, TorrentNetworkMode mode, ModeSink sink) {
    if (canonicalHash == null || mode == null) {
      return false;
    }
    return sink.set(canonicalHash, mode);
  }

  /** Options > I2P: what the default for new torrents covers, and what it cannot. */
  public static String newTorrentDefaultNote() {
    return I18n.tr(
        "The default applies to torrents and magnet links you add from now on, and to the metadata download of a magnet, before you can choose files. It does not change the torrents you already have. With I2P only, nothing starts without the I2P router: the torrent waits.");
  }

  /** Options > I2P: the one thing the I2P only default cannot cover. */
  public static String newTorrentDefaultLimitNote() {
    return I18n.tr(
        "Links to .torrent files on websites are still downloaded over your regular connection.");
  }

  /** A combo box of {@link #MODES} that tells its listener only what the user chose. */
  public static final class NetworkCombo extends JComboBox<TorrentNetworkMode> {
    private boolean quiet;
    private Consumer<TorrentNetworkMode> onUserChange = mode -> {};

    /** Creates the combo with every mode of {@link #MODES}, the default first and selected. */
    public NetworkCombo() {
      super(MODES.toArray(new TorrentNetworkMode[0]));
      setRenderer(
          new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                JList<?> list, Object value, int index, boolean selected, boolean focus) {
              Component c = super.getListCellRendererComponent(list, value, index, selected, focus);
              if (value instanceof TorrentNetworkMode mode) {
                setText(label(mode));
                setToolTipText(tooltip(mode));
              }
              return c;
            }
          });
      addActionListener(
          e -> {
            TorrentNetworkMode mode = getMode();
            setToolTipText(tooltip(mode));
            if (!quiet) {
              onUserChange.accept(mode);
            }
          });
      setToolTipText(tooltip(getMode()));
    }

    /** The user's choice reaches {@code listener}; programmatic changes never do. */
    public void onUserChange(Consumer<TorrentNetworkMode> listener) {
      this.onUserChange = listener == null ? mode -> {} : listener;
    }

    /** The selected mode; the default when nothing is selected. */
    public TorrentNetworkMode getMode() {
      Object selected = getSelectedItem();
      return selected instanceof TorrentNetworkMode mode ? mode : TorrentNetworkMode.DEFAULT;
    }

    /** Shows {@code mode} without telling the listener (a refresh, not a choice). */
    public void setModeQuietly(TorrentNetworkMode mode) {
      quiet = true;
      try {
        setSelectedItem(mode == null ? TorrentNetworkMode.DEFAULT : mode);
      } finally {
        quiet = false;
      }
    }
  }
}
