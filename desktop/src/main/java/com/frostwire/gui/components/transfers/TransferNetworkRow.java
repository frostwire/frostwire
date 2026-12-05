/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.TorrentNetworkMode;
import com.frostwire.gui.bittorrent.TorrentNetworkChoice;
import com.limegroup.gnutella.gui.SizeStableLabel;
import java.awt.FlowLayout;
import java.util.function.Consumer;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * The "Network" control of Transfer Details (frostwire/frostwire#1304): Mixed, I2P only or Clearnet
 * only, and the reason when the engine holds an I2P only torrent back. It never calls the engine:
 * the panel reads the mode off the EDT and hands it to {@link #show}, and the user's choice reaches
 * {@link #onUserChange}, which the panel runs on a background thread.
 */
final class TransferNetworkRow extends JPanel {
  private final TorrentNetworkChoice.NetworkCombo combo = new TorrentNetworkChoice.NetworkCombo();
  private final JLabel holdLabel = new SizeStableLabel();

  TransferNetworkRow() {
    super(new FlowLayout(FlowLayout.LEFT, 5, 0));
    setOpaque(false);
    add(combo);
    add(holdLabel);
    combo.setEnabled(false);
  }

  /** How long a pick is kept on screen while the refresh still reports the old mode. */
  static final long PICK_GRACE_NANOS = 5_000_000_000L;

  private TorrentNetworkMode pickedMode;
  private long pickedAtNanos;

  /** The user's choice (not a refresh) goes to {@code listener}, on the EDT. */
  void onUserChange(Consumer<TorrentNetworkMode> listener) {
    combo.onUserChange(
        mode -> {
          pickedMode = mode;
          pickedAtNanos = System.nanoTime();
          listener.accept(mode);
        });
  }

  /**
   * Shows the torrent's mode and why it is held, if it is. EDT. The once a second refresh reads the
   * mode off the EDT, so it can still carry the old one just after the user picked another: the
   * pick stays on screen until the engine reports it (or {@link #PICK_GRACE_NANOS} pass), and the
   * list the user has open is never changed under them.
   */
  void show(TorrentNetworkMode mode, BTEngine.NetworkHold hold) {
    combo.setEnabled(true);
    holdLabel.setText(TorrentNetworkChoice.holdText(hold));
    if (pickedMode != null) {
      boolean reported = pickedMode == mode;
      boolean expired = System.nanoTime() - pickedAtNanos > PICK_GRACE_NANOS;
      if (reported || expired) {
        pickedMode = null;
      } else {
        return;
      }
    }
    if (combo.isPopupVisible()) {
      return;
    }
    combo.setModeQuietly(mode);
  }

  /** What the user picks in the list, for tests: selects {@code mode} as a click would. */
  void pick(TorrentNetworkMode mode) {
    combo.setSelectedItem(mode);
  }

  /** Pretends the pick was made {@code nanos} ago, for tests. */
  void ageThePick(long nanos) {
    pickedAtNanos -= nanos;
  }

  /** No torrent to show (or none readable): nothing chosen, nothing to change. EDT. */
  void clear() {
    pickedMode = null;
    combo.setModeQuietly(TorrentNetworkMode.DEFAULT);
    combo.setEnabled(false);
    holdLabel.setText("");
  }

  TorrentNetworkMode mode() {
    return combo.getMode();
  }

  boolean isChoiceEnabled() {
    return combo.isEnabled();
  }

  String holdText() {
    return holdLabel.getText();
  }
}
