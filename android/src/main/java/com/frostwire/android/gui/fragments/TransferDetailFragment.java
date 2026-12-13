/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa)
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

package com.frostwire.android.gui.fragments;

import android.app.Activity;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.core.view.MenuProvider;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.NetworkManager;
import com.frostwire.android.gui.adapters.menu.CancelMenuAction;
import com.frostwire.android.gui.adapters.menu.CopyToClipboardMenuAction;
import com.frostwire.android.gui.adapters.menu.PauseDownloadMenuAction;
import com.frostwire.android.gui.adapters.menu.ResumeDownloadMenuAction;
import com.frostwire.android.gui.adapters.menu.SeedAction;
import com.frostwire.android.gui.adapters.menu.SendBitcoinTipAction;
import com.frostwire.android.gui.adapters.menu.SendFiatTipAction;
import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.android.gui.views.AbstractFragment;
import com.frostwire.bittorrent.PaymentOptions;
import com.frostwire.transfers.TransferState;

/**
 * Container screen for the details of one torrent. It owns the toolbar menu (pause, resume or seed;
 * delete; clear; copy magnet; copy info hash; donate through PayPal or bitcoin when the torrent
 * carries payment options) and delegates each item to the corresponding menu action. The Status,
 * Files, Peers, Pieces, Trackers and Details tabs are separate fragments.
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public final class TransferDetailFragment extends AbstractFragment {

  private UIBittorrentDownload uiBittorrentDownload;
  private MenuItem pauseResumeMenuItem;

  /**
   * Creates the fragment with the {@code fragment_transfer_detail} layout; required by the
   * FragmentManager.
   */
  public TransferDetailFragment() {
    super(R.layout.fragment_transfer_detail);
  }

  /**
   * Sets the torrent this screen controls; the menu does nothing until it is set.
   *
   * @param uiBittorrentDownload the torrent to show and act on
   */
  public void setUiBittorrentDownload(UIBittorrentDownload uiBittorrentDownload) {
    this.uiBittorrentDownload = uiBittorrentDownload;
  }

  @Override
  public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
    super.onViewCreated(view, savedInstanceState);
    requireActivity()
        .addMenuProvider(
            new MenuProvider() {
              @Override
              public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater menuInflater) {
                menuInflater.inflate(R.menu.fragment_transfer_detail_menu, menu);
                pauseResumeMenuItem =
                    menu.findItem(R.id.fragment_transfer_detail_menu_pause_resume_seed);
              }

              @Override
              public void onPrepareMenu(@NonNull Menu menu) {
                if (uiBittorrentDownload == null) {
                  return;
                }
                updatePauseResumeSeedMenuAction();
                MenuItem fiatMenuItem =
                    menu.findItem(R.id.fragment_transfer_detail_menu_donate_fiat);
                MenuItem bitcoinMenuItem =
                    menu.findItem(R.id.fragment_transfer_detail_menu_donate_bitcoin);
                if (!uiBittorrentDownload.hasPaymentOptions()) {
                  fiatMenuItem.setVisible(false);
                  bitcoinMenuItem.setVisible(false);
                } else {
                  PaymentOptions po = uiBittorrentDownload.getPaymentOptions();
                  fiatMenuItem.setVisible(po.paypalUrl != null);
                  bitcoinMenuItem.setVisible(po.bitcoin != null);
                }
              }

              @Override
              public boolean onMenuItemSelected(@NonNull MenuItem item) {
                Activity activity = getActivity();
                int itemId = item.getItemId();
                PaymentOptions paymentOptions = uiBittorrentDownload.getPaymentOptions();
                if (itemId == R.id.fragment_transfer_detail_menu_delete) {
                  new CancelMenuAction(activity, uiBittorrentDownload, true, true)
                      .onClick(activity);
                } else if (itemId == R.id.fragment_transfer_detail_menu_pause_resume_seed) {
                  if (isPausable()) {
                    new PauseDownloadMenuAction(activity, uiBittorrentDownload).onClick(activity);
                  } else if (isSeedable()) {
                    new SeedAction(activity, uiBittorrentDownload).onClick(activity);
                  } else if (isResumable()) {
                    new ResumeDownloadMenuAction(
                            activity, uiBittorrentDownload, R.string.resume_torrent_menu_action)
                        .onClick(activity);
                  }
                  updatePauseResumeSeedMenuAction();
                } else if (itemId == R.id.fragment_transfer_detail_menu_clear) {
                  new CancelMenuAction(activity, uiBittorrentDownload, false, false)
                      .onClick(activity);
                } else if (itemId == R.id.fragment_transfer_detail_menu_copy_magnet) {
                  String magnetUri = uiBittorrentDownload.getCachedMagnetUri();
                  if (magnetUri == null || "".equals(magnetUri)) {
                    return true;
                  }
                  new CopyToClipboardMenuAction(
                          activity,
                          R.drawable.contextmenu_icon_magnet,
                          R.string.transfers_context_menu_copy_magnet,
                          R.string.transfers_context_menu_copy_magnet_copied,
                          magnetUri)
                      .onClick(activity);
                } else if (itemId == R.id.fragment_transfer_detail_menu_copy_infohash) {
                  new CopyToClipboardMenuAction(
                          activity,
                          R.drawable.contextmenu_icon_copy,
                          R.string.transfers_context_menu_copy_infohash,
                          R.string.transfers_context_menu_copy_infohash_copied,
                          uiBittorrentDownload.getInfoHash())
                      .onClick(activity);
                } else if (itemId == R.id.fragment_transfer_detail_menu_donate_fiat) {
                  new SendFiatTipAction(activity, paymentOptions.paypalUrl).onClick(activity);
                } else if (itemId == R.id.fragment_transfer_detail_menu_donate_bitcoin) {
                  new SendBitcoinTipAction(activity, paymentOptions.bitcoin).onClick(activity);
                } else {
                  return false;
                }
                return true;
              }
            },
            getViewLifecycleOwner());
  }

  private boolean isPausable() {
    return uiBittorrentDownload != null
        && uiBittorrentDownload.getState() != TransferState.FINISHED
        && (!uiBittorrentDownload.isPaused()
            || uiBittorrentDownload.getState() == TransferState.SEEDING
            || uiBittorrentDownload.getState() == TransferState.WAITING_FOR_I2P);
  }

  private boolean isResumable() {
    if (isPausable()) {
      return false;
    }
    boolean wifiIsUp = NetworkManager.instance().isDataWIFIUp();
    boolean bittorrentOnMobileData =
        !ConfigurationManager.instance().getBoolean(Constants.PREF_KEY_NETWORK_USE_WIFI_ONLY);
    return wifiIsUp || bittorrentOnMobileData;
  }

  private boolean isSeedable() {
    return uiBittorrentDownload != null
        && uiBittorrentDownload.getState() == TransferState.FINISHED;
  }

  /**
   * Updates the icon of the combined pause/resume/seed toolbar item to the action a click would
   * perform now: pause while the torrent is active, resume when paused and allowed by the network
   * settings, or seed when it is finished. Does nothing before the menu was created. Main thread.
   */
  public void updatePauseResumeSeedMenuAction() {
    if (pauseResumeMenuItem == null) {
      return;
    }
    if (isPausable()) {
      pauseResumeMenuItem.setIcon(R.drawable.action_bar_pause);
    }
    if (isResumable()) {
      pauseResumeMenuItem.setIcon(R.drawable.action_bar_resume);
      if (isSeedable()) {
        pauseResumeMenuItem.setIcon(R.drawable.action_bar_seed);
      }
    }
  }
}
