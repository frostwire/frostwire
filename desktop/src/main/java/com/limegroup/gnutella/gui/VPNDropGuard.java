/*
 *     Created by Angel Leon (@gubatron), Grzesiek Rzaca (grzesiekrzaca)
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

package com.limegroup.gnutella.gui;

import static com.limegroup.gnutella.gui.I18n.tr;

import com.frostwire.bittorrent.BTEngine;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.settings.ConnectionSettings;
import java.awt.*;
import javax.swing.*;
import net.miginfocom.swing.MigLayout;

/**
 * Enforces VPN-Drop protection: when the {@code VPN_DROP_PROTECTION} setting is on, BitTorrent must
 * not be used while no VPN is active. Listens to {@link VPNStatusRefresher} and applies the
 * protection on the shared background queue, never on the EDT.
 */
public class VPNDropGuard implements VPNStatusRefresher.VPNStatusListener {
  // Written on the EDT, read where the protection is applied.
  private static volatile boolean lastKnownVPNStatus = false;

  /**
   * Where a status report applies the protection: the shared background queue, never the caller,
   * which is the EDT. Pausing and resuming the engine wait for libtorrent's session thread and
   * froze the window while it was busy (#1535).
   */
  static java.util.function.Consumer<Runnable> background =
      BackgroundQueuedExecutorService::schedule;

  private static boolean canUseBitTorrent(boolean showExplanationDialog) {
    return canUseBitTorrent(showExplanationDialog, null);
  }

  static boolean canUseBitTorrent(boolean showExplanationDialog, Runnable uiCallback) {
    if (ConnectionSettings.VPN_DROP_PROTECTION.getValue() && !VPNs.isVPNActive()) {
      if (showExplanationDialog) {
        showExplanationDialog(uiCallback);
      }
      return false;
    }
    return true;
  }

  private static void showExplanationDialog(final Runnable uiCallback) {
    GUIMediator.safeInvokeLater(
        () -> {
          final JDialog dialog = new JDialog();
          dialog.setTitle(tr("VPN-Drop Protection Active"));
          dialog.setLayout(new FlowLayout()); // gets rid of that default border layout
          dialog.setModal(true);
          dialog.setResizable(false);
          // Icon and labels
          JLabel icon = new JLabel(GUIMediator.getThemeImage("vpn_drop_guard_dialog_icon"));
          icon.setPreferredSize(new Dimension(115, 96));
          JPanel labelPanel = new JPanel(new MigLayout());
          labelPanel.add(
              new JLabel(
                  "<html><p><strong>"
                      + tr("BitTorrent is off because FrostWire does not detect a VPN connection")
                      + "</strong></p></html>"),
              "wrap");
          labelPanel.add(
              new JLabel(
                  "<html><p>"
                      + tr(
                          "Check the status of your VPN connection or disable the VPN-Drop Protection")
                      + ".</p></html>"),
              "wrap");
          // A VPN that is connected but not recognized looks the same as no VPN: say how to get
          // out of it. Plain text that wraps, no HTML view to build.
          labelPanel.add(
              new MultiLineLabel(
                  tr(
                      "If your VPN is connected, FrostWire may not recognize it. Choose Disable VPN-Drop protection below; you can turn it on again in Options"),
                  480),
              "wrap");
          JPanel upperPanel = new JPanel(new MigLayout());
          upperPanel.add(icon);
          upperPanel.add(labelPanel);
          // Buttons
          JButton whatIsAVPN = new JButton(tr("What is a VPN?"));
          whatIsAVPN.addActionListener(
              e -> {
                dialog.dispose();
                GUIMediator.openURL(VPNStatusButton.VPN_URL);
              });
          JButton disableVPNDrop = new JButton(tr("Disable VPN-Drop protection"));
          disableVPNDrop.addActionListener(
              e -> {
                dialog.dispose();
                ConnectionSettings.VPN_DROP_PROTECTION.setValue(false);
                if (uiCallback != null) {
                  try {
                    uiCallback.run();
                  } catch (Throwable ignored) {
                  }
                }
                // Update the status bar checkbox to reflect the disabled state
                GUIMediator.safeInvokeLater(
                    () -> {
                      MainFrame mainFrame = GUIMediator.instance().getMainFrame();
                      if (mainFrame != null) {
                        mainFrame.getStatusLine().updateVPNDropProtectionCheckboxState();
                      }
                    });
                MessageService.instance()
                    .showMessage(tr("VPN-Drop protection disabled. Restarting BitTorrent engine."));
                BackgroundQueuedExecutorService.schedule(
                    () -> {
                      BTEngine engine = BTEngine.getInstanceIfReady();
                      if (engine != null && engine.isPausedCached()) {
                        engine.resume();
                      }
                    });
              });
          JButton ok = new JButton(tr("Ok"));
          ok.addActionListener(e -> dialog.dispose());
          JPanel buttonsPanel = new JPanel(new MigLayout("insets 10px 0 0 0, align right", ""));
          buttonsPanel.add(whatIsAVPN);
          buttonsPanel.add(disableVPNDrop);
          buttonsPanel.add(ok, "growx, shrink 0");
          // Put it all together
          JPanel panel = new JPanel(new MigLayout());
          panel.add(upperPanel, "wrap");
          panel.add(buttonsPanel, "growx");
          // Add it to the dialog
          dialog.add(panel);
          dialog.setPreferredSize(new Dimension(700, 265));
          // Takes no drops: no drag-and-drop registration with the OS when realized (#1471).
          DropTargets.removeAll(dialog);
          dialog.pack();
          dialog.setLocationRelativeTo(
              GUIMediator.getAppFrame()); // centers dialog with respect to parent frame
          dialog.setVisible(true);
        });
  }

  /**
   * Checks whether BitTorrent may be used right now: false when VPN-Drop protection is on and no
   * VPN is active, true otherwise. When false, also shows, later on the EDT, the dialog that
   * explains why and offers to disable the protection. The VPN check is {@code VPNs.isVPNActive()},
   * which never waits for the engine to start.
   *
   * @return true if the caller may start or open a torrent
   */
  public static boolean canUseBitTorrent() {
    return canUseBitTorrent(true);
  }

  /**
   * The same check as {@link #canUseBitTorrent()} for work that starts on its own: it shows no
   * dialog. Call it off the EDT, so the state of the VPN is looked up and not the last one known.
   *
   * @return true unless VPN-Drop protection is on and no VPN is active
   */
  public static boolean isBitTorrentAllowed() {
    return canUseBitTorrent(false);
  }

  /**
   * Applies VPN-Drop protection logic based on cached VPN status and protection setting. Uses the
   * last known VPN status to avoid expensive system calls. This is called both when VPN status
   * changes and when the protection setting changes.
   *
   * <p>Never waits for startup to set up the engine: it runs on the shared background queue (the
   * status bar checkbox). Until the engine is set up there is nothing to pause or resume, and
   * VPNStatusRefresher's first report once it is set up applies the setting.
   */
  public static void applyVPNDropProtection() {
    boolean vpnDropProtectionOn = ConnectionSettings.VPN_DROP_PROTECTION.getValue();
    BTEngine instance = EngineReadiness.engineIfReady();
    if (instance == null) {
      return;
    }

    if (vpnDropProtectionOn) {
      if (lastKnownVPNStatus && instance.isPausedCached()) {
        instance.resume();
      }
      if (!lastKnownVPNStatus && !instance.isPausedCached()) {
        instance.pause();
      }
    } else if (!vpnDropProtectionOn && instance.isPausedCached()) {
      instance.resume();
    }
  }

  @Override
  public void onStatusUpdated(boolean vpnIsOn) {
    lastKnownVPNStatus = vpnIsOn;
    background.accept(VPNDropGuard::applyVPNDropProtection);
  }
}
