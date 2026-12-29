/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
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

import static com.frostwire.android.util.SystemUtils.postToHandler;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.MenuProvider;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.frostwire.android.BuildConfig;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.NetworkManager;
import com.frostwire.android.gui.activities.MainActivity;
import com.frostwire.android.gui.activities.SettingsActivity;
import com.frostwire.android.gui.activities.VPNStatusDetailActivity;
import com.frostwire.android.gui.adapters.TransferListAdapter;
import com.frostwire.android.gui.adapters.menu.SeedAction;
import com.frostwire.android.gui.dialogs.HandpickedTorrentDownloadDialogOnFetch;
import com.frostwire.android.gui.fragments.preference.I2pPreferenceFragment;
import com.frostwire.android.gui.fragments.preference.TorrentPreferenceFragment;
import com.frostwire.android.gui.services.AndroidI2pRouter;
import com.frostwire.android.gui.services.Engine;
import com.frostwire.android.gui.tasks.AsyncDownloadSoundcloudFromUrl;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.android.gui.util.TransferUpdateExecutor;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.AbstractFragment;
import com.frostwire.android.gui.views.ClearableEditTextView;
import com.frostwire.android.gui.views.ClickAdapter;
import com.frostwire.android.gui.views.SwipeLayout;
import com.frostwire.android.gui.views.TimerObserver;
import com.frostwire.android.gui.views.TimerService;
import com.frostwire.android.gui.views.TimerSubscription;
import com.frostwire.android.gui.views.TransfersNoSeedsView;
import com.frostwire.android.offers.FWBannerView;
import com.frostwire.android.offers.HeaderBanner;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.i2p.I2pRouterLifecycle;
import com.frostwire.transfers.Transfer;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.Logger;
import com.frostwire.util.Ref;
import com.frostwire.util.StringUtils;
import com.frostwire.util.TaskThrottle;
import com.frostwire.util.UrlUtils;
import com.google.android.material.tabs.TabLayout;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The Transfers screen: tabs (all, downloading, seeding, completed) over a list of the app's
 * transfers, a text box to add a transfer from a URL (torrent, magnet or SoundCloud link), a
 * toolbar menu and a hint view for seeding. A timer subscription refreshes the list periodically:
 * transfers are snapshotted, their cached state updated and sorted in the background, and the
 * result is applied to the adapter on the main thread.
 *
 * @author gubatron
 * @author aldenml
 */
public class TransfersFragment extends AbstractFragment implements TimerObserver, MainFragment {
  private static final Logger LOG = Logger.getLogger(TransfersFragment.class);
  private static final String SELECTED_STATUS_STATE_KEY = "selected_status";
  private static final int TRANSFERS_FRAGMENT_SUBSCRIPTION_INTERVAL_IN_SECS = 2;
  private final Comparator<Transfer> transferComparator;
  private final TransferStatus[] tabPositionToTransferStatus;
  private TabLayout tabLayout;
  private RecyclerView list;
  private TransferListAdapter adapter;
  private RecyclerView.LayoutManager recyclerViewLayoutManager;

  private TextView textDHTPeers;
  private TextView textI2pStatus;
  private I2pRouterLifecycle i2pLifecycle;
  private I2pRouterLifecycle.Listener i2pListener;
  private TextView textDownloads;
  private TextView textUploads;
  private ImageView vpnStatusIcon;
  private TextView vpnRichToast;
  private ClearableEditTextView addTransferUrlTextView;
  private TransferStatus selectedStatus;
  private static TimerSubscription subscription;
  private boolean isVPNactive;
  private static boolean firstTimeShown = true;
  private final Handler vpnRichToastHandler;
  private TransferUpdateExecutor transferUpdateExecutor;
  private boolean showTorrentSettingsOnClick;
  private TransfersNoSeedsView transfersNoSeedsView;
  private HeaderBanner headerBanner;
  private FWBannerView supportBanner;
  // Cached menu visibility states to avoid blocking JNI calls in onPrepareOptionsMenu()
  private volatile boolean cachedHasCompleteOrErrored;
  private volatile boolean cachedHasActive;
  private volatile boolean cachedHasInactive;
  private volatile boolean cachedHasSeeding;
  private volatile boolean cachedHasComplete;
  // Cached DHT state to avoid blocking JNI calls in onCheckDHT()
  private volatile boolean cachedDhtEnabled;
  private volatile long cachedDhtPeers;

  /**
   * Creates the fragment with the {@code fragment_transfers} layout and the "all" tab selected;
   * required by the FragmentManager.
   */
  public TransfersFragment() {
    super(R.layout.fragment_transfers);
    this.transferComparator = new TransferComparator();
    selectedStatus = TransferStatus.ALL;
    vpnRichToastHandler = new Handler(android.os.Looper.getMainLooper());
    tabPositionToTransferStatus =
        new TransferStatus[] {
          TransferStatus.ALL,
          TransferStatus.DOWNLOADING,
          TransferStatus.SEEDING,
          TransferStatus.COMPLETED
        };
  }

  @Override
  public void onViewStateRestored(@Nullable Bundle savedInstanceState) {
    super.onViewStateRestored(savedInstanceState);
    if (savedInstanceState != null) {
      selectedStatus =
          TransferStatus.valueOf(
              savedInstanceState.getString(SELECTED_STATUS_STATE_KEY, TransferStatus.ALL.name()));
    }
    addTransferUrlTextView = findView(getView(), R.id.fragment_transfers_add_transfer_text_input);
    addTransferUrlTextView.replaceSearchIconDrawable(R.drawable.clearable_edittext_add_icon);
    addTransferUrlTextView.setFocusable(true);
    addTransferUrlTextView.setFocusableInTouchMode(true);
    addTransferUrlTextView.setOnKeyListener(new AddTransferTextListener(this));
  }

  @Override
  public void onViewCreated(View view, Bundle savedInstanceState) {
    super.onViewCreated(view, savedInstanceState);
    transferUpdateExecutor = createTransferUpdateExecutor();
    transferUpdateExecutor.initialize();
    initTimerServiceSubscription();
    requireActivity()
        .addMenuProvider(
            new MenuProvider() {
              @Override
              public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater menuInflater) {
                menuInflater.inflate(R.menu.fragment_transfers_menu, menu);
              }

              @Override
              public void onPrepareMenu(@NonNull Menu menu) {
                menu.findItem(R.id.fragment_transfers_menu_pause_stop_all).setVisible(false);
                menu.findItem(R.id.fragment_transfers_menu_clear_all).setVisible(false);
                menu.findItem(R.id.fragment_transfers_menu_resume_all).setVisible(false);
                menu.findItem(R.id.fragment_transfers_menu_seed_all).setVisible(false);
                menu.findItem(R.id.fragment_transfers_menu_stop_seeding_all).setVisible(false);
                updateMenuItemVisibilityFromCache(menu);
              }

              @Override
              public boolean onMenuItemSelected(@NonNull MenuItem item) {
                boolean bittorrentDisconnected =
                    TransferManager.instance().isBittorrentDisconnected();
                setupAdapter(getActivity());
                int itemId = item.getItemId();
                if (itemId == R.id.fragment_transfers_menu_add_transfer) {
                  toggleAddTransferControls();
                  getActivity().invalidateOptionsMenu();
                  return true;
                } else if (itemId == R.id.fragment_transfers_menu_clear_all) {
                  TransferManager.instance().clearComplete();
                  getActivity().invalidateOptionsMenu();
                  onTime(true);
                  return true;
                } else if (itemId == R.id.fragment_transfers_menu_pause_stop_all) {
                  TransferManager.instance().stopHttpTransfers();
                  TransferManager.instance().pauseTorrents();
                  onTime(true);
                  return true;
                } else if (itemId == R.id.fragment_transfers_menu_resume_all) {
                  if (bittorrentDisconnected) {
                    UIUtils.showLongMessage(getActivity(), R.string.cant_resume_torrent_transfers);
                  } else {
                    if (NetworkManager.instance().isInternetDataConnectionUp()) {
                      TransferManager.instance().resumeResumableTransfers();
                      onTime(true);
                    } else {
                      UIUtils.showShortMessage(
                          getActivity(),
                          R.string.please_check_connection_status_before_resuming_download);
                    }
                  }
                  return true;
                } else if (itemId == R.id.fragment_transfers_menu_seed_all) {
                  new SeedAction(getActivity()).onClick();
                  onTime(true);
                  return true;
                } else if (itemId == R.id.fragment_transfers_menu_stop_seeding_all) {
                  TransferManager.instance().stopSeedingTorrents();
                  onTime(true);
                  return true;
                }
                return false;
              }
            },
            getViewLifecycleOwner());
  }

  /** The executor the list's refreshes run on, a test makes them run on its own thread. */
  TransferUpdateExecutor createTransferUpdateExecutor() {
    return new TransferUpdateExecutor();
  }

  private void tryTimerServiceUnsubscribe() {
    if (subscription != null && subscription.isSubscribed()) {
      subscription.unsubscribe();
    }
  }

  private void initTimerServiceSubscription() {
    tryTimerServiceUnsubscribe();
    if (subscription != null) {
      TimerService.reSubscribe(
          this, subscription, TRANSFERS_FRAGMENT_SUBSCRIPTION_INTERVAL_IN_SECS);
    } else {
      subscription = TimerService.subscribe(this, TRANSFERS_FRAGMENT_SUBSCRIPTION_INTERVAL_IN_SECS);
    }
  }

  private void updateMenuItemVisibilityFromCache(Menu menu) {
    TransferManager tm = TransferManager.instance();
    boolean bittorrentDisconnected = tm.isBittorrentDisconnected();
    if (cachedHasCompleteOrErrored) {
      menu.findItem(R.id.fragment_transfers_menu_clear_all).setVisible(true);
    }
    if (!bittorrentDisconnected && cachedHasActive) {
      menu.findItem(R.id.fragment_transfers_menu_pause_stop_all).setVisible(true);
    }
    if (cachedHasInactive) {
      menu.findItem(R.id.fragment_transfers_menu_resume_all).setVisible(true);
    }
    if (!cachedHasSeeding && cachedHasComplete) {
      menu.findItem(R.id.fragment_transfers_menu_seed_all).setVisible(true);
    }
    if (cachedHasSeeding && cachedHasComplete) {
      menu.findItem(R.id.fragment_transfers_menu_seed_all).setVisible(true);
      menu.findItem(R.id.fragment_transfers_menu_stop_seeding_all).setVisible(true);
    }
    if (cachedHasSeeding) {
      menu.findItem(R.id.fragment_transfers_menu_stop_seeding_all).setVisible(true);
    }
  }

  private void updateMenuItemVisibilityCache(final List<Transfer> transfers) {
    if (!transfers.isEmpty()) {
      cachedHasCompleteOrErrored =
          someTransfersComplete(transfers) || someTransfersErrored(transfers);
      cachedHasActive = someTransfersActive(transfers);
      cachedHasInactive = someTransfersInactive(transfers);
      cachedHasSeeding = someTransfersSeeding(transfers);
      cachedHasComplete = someTransfersComplete(transfers);
    } else {
      cachedHasCompleteOrErrored = false;
      cachedHasActive = false;
      cachedHasInactive = false;
      cachedHasSeeding = false;
      cachedHasComplete = false;
    }
  }

  @Override
  public void onResume() {
    super.onResume();
    HeaderBanner.onResumeHideOrUpdate(headerBanner);
    if (supportBanner != null) {
      supportBanner.setCompactMode(true);
      if (!supportBanner.isLoaded()) {
        supportBanner.loadMaxBanner();
      } else {
        supportBanner.setVisibility(View.VISIBLE);
      }
    }
    bindI2pStatus();
    initTimerServiceSubscription();
    // Detail screens stop the list timer while they refresh the shared torrent state cache.
    // Force a list snapshot on return instead of waiting for the throttle's next tick.
    onTime(true);
  }

  @Override
  public void onDestroyView() {
    super.onDestroyView();
    unbindI2pStatus();
    textI2pStatus = null;
    if (subscription != null) {
      subscription.unsubscribe();
    }
    if (transferUpdateExecutor != null) {
      transferUpdateExecutor.shutdown();
    }
    adapter = null;
    HeaderBanner.destroy(headerBanner);
    if (supportBanner != null) {
      supportBanner.destroy();
      supportBanner = null;
    }
  }

  @Override
  public void onSaveInstanceState(Bundle outState) {
    super.onSaveInstanceState(outState);
    outState.putString(SELECTED_STATUS_STATE_KEY, selectedStatus.name());
  }

  @Override
  public void onPause() {
    super.onPause();
    unbindI2pStatus();
    if (adapter != null) {
      adapter.dismissDialogs();
    }
    tryTimerServiceUnsubscribe();
  }

  static class TransfersHolder {
    final List<Transfer> allTransfers;
    final List<Transfer> sortedSelectedStatusTransfers;

    public TransfersHolder(List<Transfer> allTransfers, List<Transfer> selectedStatusTransfers) {
      this.allTransfers = allTransfers;
      this.sortedSelectedStatusTransfers = selectedStatusTransfers;
    }
  }

  private TransfersHolder sortSelectedStatusTransfersInBackground() {
    List<Transfer> allTransfers = TransferManager.instance().getTransfers();
    for (Transfer t : allTransfers) {
      if (t instanceof UIBittorrentDownload) {
        ((UIBittorrentDownload) t).updateCachedState();
      }
    }
    final List<Transfer> selectedStatusTransfers = filter(allTransfers, selectedStatus);
    selectedStatusTransfers.sort(transferComparator);
    return new TransfersHolder(allTransfers, selectedStatusTransfers);
  }

  /**
   * Applies a prepared snapshot to the list without forcing; see {@link
   * #updateTransferList(TransfersHolder, boolean)}.
   *
   * @param transfersHolder the sorted, filtered transfers and the complete list
   */
  public void updateTransferList(TransfersHolder transfersHolder) {
    updateTransferList(transfersHolder, false);
  }

  /**
   * Gives the sorted transfers of the selected tab to the adapter and, on the seeding tab, updates
   * the "no seeds" hint view. Does nothing unless the fragment is added and visible. Must be called
   * on the main thread.
   *
   * @param transfersHolder the sorted, filtered transfers and the complete list
   * @param forceUpdate true when the refresh was requested by a user action; currently only passed
   *     along by the callers and not used here
   */
  public void updateTransferList(TransfersHolder transfersHolder, boolean forceUpdate) {
    if (isVisible() && isAdded()) {
      if (adapter != null) {
        adapter.updateList(transfersHolder.sortedSelectedStatusTransfers);
        android.util.Log.d("TransfersFragment.updateTransferList", "updateList called");
      }
      if (selectedStatus == TransferStatus.SEEDING) {
        TransfersNoSeedsView.Mode mode =
            handlePossibleSeedingSuggestions(transfersHolder.allTransfers);
        transfersNoSeedsView.setMode(mode);
      }
    }
  }

  @Override
  public void onTime() {
    onTime(false);
  }

  /**
   * Refreshes the transfers list. If forceUpdate is true, bypasses the TaskThrottle check to
   * provide immediate feedback for user actions like cancel/remove.
   *
   * @param forceUpdate if true, refresh immediately without throttle (for manual user actions)
   */
  public void onTime(boolean forceUpdate) {
    long onTimeStart = System.currentTimeMillis();
    if (!isVisible()) {
      return;
    }
    if (adapter != null) {
      if (forceUpdate
          || TaskThrottle.isReadyToSubmitTask(
              "TransfersFragment::sortSelectedStatusTransfersInBackground",
              (TRANSFERS_FRAGMENT_SUBSCRIPTION_INTERVAL_IN_SECS * 1000) - 100)) {
        android.util.Log.d(
            "TransfersFragment.onTime", "Starting background work, forceUpdate=" + forceUpdate);
        WeakReference<TransfersFragment> contextRef = Ref.weak(this);
        if (transferUpdateExecutor != null && transferUpdateExecutor.isAvailable()) {
          transferUpdateExecutor.execute(
              () -> {
                long bgStart = System.currentTimeMillis();
                android.util.Log.d("TransfersFragment.onTime", "Background thread started");
                if (!Ref.alive(contextRef)) {
                  Ref.free(contextRef);
                  return;
                }
                TransfersHolder transfersHolder;
                try {
                  long sortStart = System.currentTimeMillis();
                  transfersHolder = contextRef.get().sortSelectedStatusTransfersInBackground();
                  long sortEnd = System.currentTimeMillis();
                  android.util.Log.d(
                      "TransfersFragment.onTime",
                      "sortSelectedStatusTransfersInBackground took "
                          + (sortEnd - sortStart)
                          + "ms");
                } catch (Throwable t) {
                  LOG.error("onTime() " + t.getMessage(), t);
                  Ref.free(contextRef);
                  return;
                }

                if (!Ref.alive(contextRef)) {
                  Ref.free(contextRef);
                  return;
                }
                final TransfersHolder tfCopy = transfersHolder;

                if (contextRef.get().getActivity() == null) {
                  return;
                }

                // Update menu visibility cache from background thread to avoid blocking JNI calls
                // in onPrepareOptionsMenu()
                try {
                  long menuStart = System.currentTimeMillis();
                  contextRef.get().updateMenuItemVisibilityCache(tfCopy.allTransfers);
                  long menuEnd = System.currentTimeMillis();
                  android.util.Log.d(
                      "TransfersFragment.onTime",
                      "updateMenuItemVisibilityCache took " + (menuEnd - menuStart) + "ms");
                } catch (Throwable t) {
                  LOG.error("onTime() failed to update menu cache " + t.getMessage(), t);
                }

                FragmentActivity activity = contextRef.get().getActivity();
                if (activity != null) {
                  android.util.Log.d(
                      "TransfersFragment.onTime",
                      "Posting UI update to main thread, forceUpdate=" + forceUpdate);
                  activity.runOnUiThread(
                      () -> {
                        long uiStart = System.currentTimeMillis();
                        android.util.Log.d(
                            "TransfersFragment.onTime",
                            "UI thread executing updateTransferList, elapsed="
                                + (uiStart - onTimeStart)
                                + "ms");
                        if (!Ref.alive(contextRef)) {
                          Ref.free(contextRef);
                          return;
                        }
                        try {
                          long updateStart = System.currentTimeMillis();
                          contextRef
                              .get()
                              .updateTransferList(tfCopy, forceUpdate); // Pass forceUpdate flag!
                          long updateEnd = System.currentTimeMillis();
                          android.util.Log.d(
                              "TransfersFragment.onTime",
                              "updateTransferList completed in "
                                  + (updateEnd - updateStart)
                                  + "ms, total="
                                  + (updateEnd - onTimeStart)
                                  + "ms");
                        } catch (Throwable t) {
                          LOG.error("onTime() " + t.getMessage(), t);
                          Ref.free(contextRef);
                        }
                      });
                }
              });
        } else {
          LOG.warn("Transfer executor not available, using fallback postToHandler");
          postToHandler(
              SystemUtils.HandlerThreadName.DOWNLOADER,
              () -> {
                long bgStart = System.currentTimeMillis();
                android.util.Log.d("TransfersFragment.onTime", "Background thread started");
                if (!Ref.alive(contextRef)) {
                  Ref.free(contextRef);
                  return;
                }
                TransfersHolder transfersHolder;
                try {
                  long sortStart = System.currentTimeMillis();
                  transfersHolder = contextRef.get().sortSelectedStatusTransfersInBackground();
                  long sortEnd = System.currentTimeMillis();
                  android.util.Log.d(
                      "TransfersFragment.onTime",
                      "sortSelectedStatusTransfersInBackground took "
                          + (sortEnd - sortStart)
                          + "ms");
                } catch (Throwable t) {
                  LOG.error("onTime() " + t.getMessage(), t);
                  Ref.free(contextRef);
                  return;
                }

                if (!Ref.alive(contextRef)) {
                  Ref.free(contextRef);
                  return;
                }
                final TransfersHolder tfCopy = transfersHolder;

                if (contextRef.get().getActivity() == null) {
                  return;
                }

                try {
                  long menuStart = System.currentTimeMillis();
                  contextRef.get().updateMenuItemVisibilityCache(tfCopy.allTransfers);
                  long menuEnd = System.currentTimeMillis();
                  android.util.Log.d(
                      "TransfersFragment.onTime",
                      "updateMenuItemVisibilityCache took " + (menuEnd - menuStart) + "ms");
                } catch (Throwable t) {
                  LOG.error("onTime() failed to update menu cache " + t.getMessage(), t);
                }

                FragmentActivity activity = contextRef.get().getActivity();
                if (activity != null) {
                  android.util.Log.d(
                      "TransfersFragment.onTime",
                      "Posting UI update to main thread, forceUpdate=" + forceUpdate);
                  activity.runOnUiThread(
                      () -> {
                        long uiStart = System.currentTimeMillis();
                        android.util.Log.d(
                            "TransfersFragment.onTime",
                            "UI thread executing updateTransferList, elapsed="
                                + (uiStart - onTimeStart)
                                + "ms");
                        if (!Ref.alive(contextRef)) {
                          Ref.free(contextRef);
                          return;
                        }
                        try {
                          long updateStart = System.currentTimeMillis();
                          contextRef.get().updateTransferList(tfCopy, forceUpdate);
                          long updateEnd = System.currentTimeMillis();
                          android.util.Log.d(
                              "TransfersFragment.onTime",
                              "updateTransferList completed in "
                                  + (updateEnd - updateStart)
                                  + "ms, total="
                                  + (updateEnd - onTimeStart)
                                  + "ms");
                        } catch (Throwable t) {
                          LOG.error("onTime() " + t.getMessage(), t);
                          Ref.free(contextRef);
                        }
                      });
                }
              });
        }
      } else {
        LOG.warn(
            "onTime(): check your logic, TransfersFragment::sortSelectedStatusTransfersInBackground was not submitted, interval of "
                + TRANSFERS_FRAGMENT_SUBSCRIPTION_INTERVAL_IN_SECS * 1000
                + " ms not enough");
      }
    } else if (this.getActivity() != null) {
      // Initialize adapter on background thread to avoid blocking JNI calls in captureUiStates()
      WeakReference<TransfersFragment> contextRef = Ref.weak(this);
      if (transferUpdateExecutor != null && transferUpdateExecutor.isAvailable()) {
        transferUpdateExecutor.execute(
            () -> {
              if (!Ref.alive(contextRef)) {
                Ref.free(contextRef);
                return;
              }
              TransfersFragment fragment = contextRef.get();
              if (fragment == null || fragment.getActivity() == null) {
                Ref.free(contextRef);
                return;
              }
              try {
                // Prepare transfers list and adapter on background thread
                List<Transfer> transfers =
                    filter(TransferManager.instance().getTransfers(), fragment.selectedStatus);
                transfers.sort(fragment.transferComparator);

                // Create adapter on background thread to avoid blocking captureUiStates() on main
                // thread
                FragmentActivity adapterActivity = fragment.getActivity();
                if (adapterActivity == null) {
                  Ref.free(contextRef);
                  return;
                }
                TransferListAdapter newAdapter =
                    new TransferListAdapter(adapterActivity, transfers);

                adapterActivity.runOnUiThread(
                    () -> {
                      TransfersFragment target = Ref.get(contextRef);
                      if (target == null) {
                        Ref.free(contextRef);
                        return;
                      }
                      try {
                        if (target.adapter == null && target.list != null) {
                          target.list.setLayoutManager(target.recyclerViewLayoutManager);
                          target.list.setAdapter(newAdapter);
                          target.adapter = newAdapter;
                        }
                      } catch (Throwable t) {
                        LOG.error("Failed to setup adapter: " + t.getMessage(), t);
                        Ref.free(contextRef);
                      }
                    });
              } catch (Throwable t) {
                LOG.error("Failed to prepare adapter data: " + t.getMessage(), t);
                Ref.free(contextRef);
              }
            });
      } else {
        LOG.warn("Transfer executor not available for adapter init, using fallback postToHandler");
        postToHandler(
            SystemUtils.HandlerThreadName.DOWNLOADER,
            () -> {
              if (!Ref.alive(contextRef)) {
                Ref.free(contextRef);
                return;
              }
              TransfersFragment fragment = contextRef.get();
              if (fragment == null || fragment.getActivity() == null) {
                Ref.free(contextRef);
                return;
              }
              try {
                List<Transfer> transfers =
                    filter(TransferManager.instance().getTransfers(), fragment.selectedStatus);
                transfers.sort(fragment.transferComparator);

                FragmentActivity adapterActivity = fragment.getActivity();
                if (adapterActivity == null) {
                  Ref.free(contextRef);
                  return;
                }
                TransferListAdapter newAdapter =
                    new TransferListAdapter(adapterActivity, transfers);

                adapterActivity.runOnUiThread(
                    () -> {
                      TransfersFragment target = Ref.get(contextRef);
                      if (target == null) {
                        Ref.free(contextRef);
                        return;
                      }
                      try {
                        if (target.adapter == null && target.list != null) {
                          target.list.setLayoutManager(target.recyclerViewLayoutManager);
                          target.list.setAdapter(newAdapter);
                          target.adapter = newAdapter;
                        }
                      } catch (Throwable t) {
                        LOG.error("Failed to setup adapter: " + t.getMessage(), t);
                        Ref.free(contextRef);
                      }
                    });
              } catch (Throwable t) {
                LOG.error("Failed to prepare adapter data: " + t.getMessage(), t);
                Ref.free(contextRef);
              }
            });
      }
    }
    // mark the selected tab
    int i = 0;
    for (TransferStatus transferStatus : tabPositionToTransferStatus) {
      if (transferStatus == selectedStatus) {
        TabLayout.Tab tab = tabLayout.getTabAt(i);
        if (tab != null && !tab.isSelected()) {
          if (SystemUtils.isUIThread()) {
            tab.select();
          } else {
            try {
              FragmentActivity activity = getActivity();
              if (activity != null) {
                activity.runOnUiThread(
                    () -> {
                      try {
                        tab.select();
                      } catch (Throwable t) {
                        if (BuildConfig.DEBUG) {
                          throw t;
                        }
                        LOG.error("onTime() " + t.getMessage(), t);
                      }
                    });
              }
            } catch (Throwable ignored) {
            }
          }
        }
        break;
      }
      i++;
    }
    if (selectedStatus != TransferStatus.SEEDING) {
      transfersNoSeedsView.setMode(TransfersNoSeedsView.Mode.INACTIVE);
    }
    if (getActivity() != null && isVisible()) {
      getActivity().invalidateOptionsMenu();
    }
    if (isBittorrentEngineStarted()) {
      if (TaskThrottle.isReadyToSubmitTask(
          "TransfersFragment::getStatusBarDataBackground",
          TRANSFERS_FRAGMENT_SUBSCRIPTION_INTERVAL_IN_SECS * 1000)) {
        if (transferUpdateExecutor != null && transferUpdateExecutor.isAvailable()) {
          transferUpdateExecutor.execute(
              () -> {
                StatusBarData statusBarData = getStatusBarDataBackground();
                SystemUtils.postToUIThread(() -> updateStatusBar(statusBarData));
              });
        } else {
          SystemUtils.postToHandler(
              SystemUtils.HandlerThreadName.DOWNLOADER,
              () -> {
                StatusBarData statusBarData = getStatusBarDataBackground();
                SystemUtils.postToUIThread(() -> updateStatusBar(statusBarData));
              });
        }
      }
      // Refresh network state on background thread to detect VPN/WiFi protection violations
      // Only refresh if protections are enabled to avoid expensive network interface enumeration
      ConfigurationManager CM = ConfigurationManager.instance();
      boolean vpnGuardEnabled = CM.getBoolean(Constants.PREF_KEY_NETWORK_BITTORRENT_ON_VPN_ONLY);
      boolean wifiOnlyEnabled = CM.getBoolean(Constants.PREF_KEY_NETWORK_USE_WIFI_ONLY);
      if (vpnGuardEnabled || wifiOnlyEnabled) {
        postToHandler(
            SystemUtils.HandlerThreadName.MISC,
            () -> NetworkManager.instance().refreshNetworkState());
      }
      // Update DHT cache on background thread to avoid blocking JNI calls
      if (TaskThrottle.isReadyToSubmitTask(
          "TransfersFragment::checkDHTBackground",
          TRANSFERS_FRAGMENT_SUBSCRIPTION_INTERVAL_IN_SECS * 1000)) {
        if (transferUpdateExecutor != null && transferUpdateExecutor.isAvailable()) {
          transferUpdateExecutor.execute(() -> updateDHTCache());
        } else {
          postToHandler(SystemUtils.HandlerThreadName.DOWNLOADER, () -> updateDHTCache());
        }
      }
      // Update UI with cached DHT state
      onCheckDHT();
    }
  }

  /**
   * Whether libtorrent's session has a context to run in: touching BTEngine loads libtorrent's
   * native library, which a unit test can't, so a test overrides this.
   */
  boolean isBittorrentEngineStarted() {
    return BTEngine.ctx != null;
  }

  private static class StatusBarData {
    final String sDown;
    final String sUp;
    final int downloads;
    final int uploads;

    StatusBarData(String sDown, String sUp, int downloads, int uploads) {
      this.sDown = sDown;
      this.sUp = sUp;
      this.downloads = downloads;
      this.uploads = uploads;
    }
  }

  private StatusBarData getStatusBarDataBackground() {
    //  format strings
    return new StatusBarData(
        UIUtils.rate2speed(TransferManager.instance().getDownloadsBandwidth() >> 10),
        UIUtils.rate2speed(TransferManager.instance().getUploadsBandwidth() / 1024),
        // number of uploads (seeding) and downloads
        TransferManager.instance().getActiveDownloads(),
        TransferManager.instance().getActiveUploads());
  }

  private void updateStatusBar(StatusBarData statusBarData) {
    textDownloads.setText(statusBarData.downloads + " @ " + statusBarData.sDown);
    textUploads.setText(statusBarData.uploads + " @ " + statusBarData.sUp);
    // isTunnelUp is pre-calculated on some other thread, instant call
    updateVPNButtonIfStatusChanged(NetworkManager.instance().isTunnelUp());
  }

  private void updateVPNButtonIfStatusChanged(boolean vpnActive) {
    boolean wasActiveBefore = isVPNactive && !vpnActive;
    isVPNactive = vpnActive;
    if (vpnStatusIcon != null) {
      vpnStatusIcon.setImageResource(
          vpnActive ? R.drawable.notification_vpn_on : R.drawable.notification_vpn_off);
    }
    if (wasActiveBefore) {
      showVPNRichToast();
    }
  }

  /**
   * Updates DHT cache on background thread to avoid blocking JNI calls. Must be called from
   * background thread.
   */
  private void updateDHTCache() {
    try {
      if (!isBittorrentEngineStarted()) {
        cachedDhtEnabled = false;
        cachedDhtPeers = 0;
        return;
      }
      BTEngine btEngine = BTEngine.getInstance();
      cachedDhtEnabled = btEngine.isDhtRunning();
      cachedDhtPeers = btEngine.stats().dhtNodes();
    } catch (Throwable e) {
      LOG.error("Failed to update DHT cache", e);
      cachedDhtEnabled = false;
      cachedDhtPeers = 0;
    }
  }

  /**
   * Shows the embedded I2P router's state in the status bar and follows it while this screen is
   * resumed. The router is never created here: until something created it, it is off.
   */
  private void bindI2pStatus() {
    unbindI2pStatus();
    if (textI2pStatus == null) {
      return;
    }
    AndroidI2pRouter router = AndroidI2pRouter.peek();
    if (router != null) {
      i2pLifecycle = router.lifecycle();
      i2pListener =
          (state, error) -> {
            if (isAdded() && getActivity() != null) {
              requireActivity().runOnUiThread(this::renderI2pStatus);
            }
          };
      i2pLifecycle.addListener(i2pListener);
    }
    renderI2pStatus();
  }

  private void unbindI2pStatus() {
    if (i2pLifecycle != null && i2pListener != null) {
      i2pLifecycle.removeListener(i2pListener);
    }
    i2pLifecycle = null;
    i2pListener = null;
  }

  private void renderI2pStatus() {
    if (textI2pStatus == null) {
      return;
    }
    I2pStatusIndicator indicator =
        I2pStatusIndicator.of(
            i2pLifecycle == null ? null : i2pLifecycle.getState(),
            i2pLifecycle == null ? null : i2pLifecycle.getLastError(),
            AndroidI2pRouter.userWantsItOn());
    textI2pStatus.setVisibility(indicator.visible ? View.VISIBLE : View.GONE);
    textI2pStatus.setTextColor(indicator.color);
    String description =
        indicator.error == null
            ? getString(indicator.descriptionResId)
            : getString(indicator.descriptionResId, indicator.error);
    textI2pStatus.setContentDescription(description);
    androidx.appcompat.widget.TooltipCompat.setTooltipText(textI2pStatus, description);
  }

  private void onCheckDHT() {
    if (textDHTPeers == null || !TransfersFragment.this.isAdded() || !isBittorrentEngineStarted()) {
      return;
    }
    textDHTPeers.setVisibility(View.VISIBLE);
    showTorrentSettingsOnClick = true;
    // No Internet
    if (!NetworkManager.instance().isInternetDataConnectionUp()) {
      textDHTPeers.setText(R.string.check_internet_connection);
      return;
    }
    // Saving Data on Mobile
    if (TransferManager.instance().isMobileAndDataSavingsOn()) {
      textDHTPeers.setText(R.string.bittorrent_off_data_saver_on);
      return;
    }
    // VPN Guard Active
    ConfigurationManager CM = ConfigurationManager.instance();
    boolean vpnGuardEnabled = CM.getBoolean(Constants.PREF_KEY_NETWORK_BITTORRENT_ON_VPN_ONLY);
    NetworkManager nm = NetworkManager.instance();
    boolean hasVpn = nm.isTunnelUp() || nm.isVpnConnected();
    if (vpnGuardEnabled && !hasVpn) {
      textDHTPeers.setText(R.string.bittorrent_off_vpn_required);
      return;
    }
    // BitTorrent Turned off
    if (Engine.instance().isStopped() || Engine.instance().isDisconnected()) {
      // takes you to main settings screen so you can turn it back on.
      showTorrentSettingsOnClick = false;
      textDHTPeers.setText(R.string.bittorrent_off);
      return;
    }
    // Use cached DHT state to avoid blocking JNI calls on main thread
    // No DHT
    if (!cachedDhtEnabled) {
      textDHTPeers.setVisibility(View.INVISIBLE);
      return;
    }
    // DHT On.
    textDHTPeers.setText(
        cachedDhtPeers + " " + TransfersFragment.this.getString(R.string.dht_contacts));
  }

  @Override
  public View getHeader(FragmentActivity activity) {
    LayoutInflater inflater = LayoutInflater.from(activity);
    View header = inflater.inflate(R.layout.view_transfers_header, null, false);
    TextView text = findView(header, R.id.view_transfers_header_text_title);
    text.setText(R.string.transfers);
    return header;
  }

  /**
   * Selects the next tab to the right or left, wrapping around at both ends. Used by swipe
   * gestures; does nothing if the tab does not exist.
   *
   * @param right true for the tab to the right, false for the one to the left
   */
  public void selectStatusTabToThe(boolean right) {
    int currentTabPosition = tabLayout.getSelectedTabPosition();
    int nextTabPosition =
        (right ? ++currentTabPosition : --currentTabPosition) % tabPositionToTransferStatus.length;
    if (nextTabPosition == -1) {
      nextTabPosition = tabPositionToTransferStatus.length - 1;
    }
    TabLayout.Tab tab = tabLayout.getTabAt(nextTabPosition);
    if (tab != null) {
      tab.select();
    }
  }

  /**
   * Switches the shown tab. The current list is filtered immediately on the main thread for instant
   * feedback, then a refresh is triggered to get the complete, sorted list.
   *
   * @param status the transfer category to show
   */
  public void selectStatusTab(TransferStatus status) {
    selectedStatus = status;
    // Provide instant visual feedback by filtering the current list immediately on main thread
    // Then trigger background refresh for proper sorting and state capture
    if (adapter != null) {
      List<Transfer> currentList = adapter.getList();
      if (!currentList.isEmpty()) {
        List<Transfer> filtered = filter(currentList, status);
        adapter.updateList(filtered);
      }
    }
    // Trigger background refresh to ensure proper sorting and complete state
    onTime();
  }

  private TransfersNoSeedsView.Mode handlePossibleSeedingSuggestions(List<Transfer> transfers) {
    if (transfers.isEmpty()) {
      return TransfersNoSeedsView.Mode.INACTIVE;
    }
    boolean isNotSeeding = !ConfigurationManager.instance().isSeedFinishedTorrents();
    if (isNotSeeding) {
      return TransfersNoSeedsView.Mode.SEEDING_DISABLED;
    } else if (someTransfersFinished(transfers) && noTransfersSeeding(transfers)) {
      return TransfersNoSeedsView.Mode.SEED_ALL_FINISHED;
    } else {
      return TransfersNoSeedsView.Mode.INACTIVE;
    }
  }

  /**
   * NOTE: (Fragment) isVisible() will return false at this point in time. Use
   * onHiddenChange(hidden)
   */
  @Override
  public void onShow() {
    if (firstTimeShown) {
      firstTimeShown = false;
      if (!NetworkManager.instance().isTunnelUp()) {
        showVPNRichToast();
      }
    }
  }

  /** When onShown() is called the fragment is still not returning isVisible()==true */
  @Override
  public void onHiddenChanged(boolean hidden) {
    super.onHiddenChanged(hidden);
  }

  private void showVPNRichToast() {
    vpnRichToast.setVisibility(View.VISIBLE);
    long VPN_NOTIFICATION_DURATION = 10000;
    vpnRichToastHandler.postDelayed(
        () -> vpnRichToast.setVisibility(View.GONE), VPN_NOTIFICATION_DURATION);
  }

  @Override
  protected void initComponents(View v, Bundle savedInstanceState) {
    tabLayout = findView(v, R.id.fragment_transfers_layout_tab_layout);
    tabLayout.addOnTabSelectedListener(
        new TabLayout.OnTabSelectedListener() {
          @Override
          public void onTabSelected(TabLayout.Tab tab) {
            selectStatusTab(tabPositionToTransferStatus[tab.getPosition()]);
          }

          @Override
          public void onTabUnselected(TabLayout.Tab tab) {}

          @Override
          public void onTabReselected(TabLayout.Tab tab) {
            selectStatusTab(tabPositionToTransferStatus[tab.getPosition()]);
          }
        });
    list = findView(v, R.id.fragment_transfers_list);
    recyclerViewLayoutManager = new LinearLayoutManager(this.getActivity());
    // TODO: had to comment this out when I switched to RecyclerView
    // list.setOnScrollListener(new ScrollListeners.FastScrollDisabledWhenIdleOnScrollListener());
    SwipeLayout swipe = findView(v, R.id.fragment_transfers_swipe);
    swipe.setOnSwipeListener(
        new SwipeLayout.OnSwipeListener() {
          @Override
          public void onSwipeLeft() {
            selectStatusTabToThe(true);
          }

          @Override
          public void onSwipeRight() {
            selectStatusTabToThe(false);
          }
        });
    textDHTPeers = findView(v, R.id.fragment_transfers_dht_peers);
    textDHTPeers.setVisibility(View.INVISIBLE);
    textDHTPeers.setOnClickListener(
        v12 -> {
          Context ctx = v12.getContext();
          Intent i = new Intent(ctx, SettingsActivity.class);
          if (showTorrentSettingsOnClick) {
            i.putExtra(
                SettingsActivity.EXTRA_SHOW_FRAGMENT, TorrentPreferenceFragment.class.getName());
            i.putExtra(
                SettingsActivity.EXTRA_SHOW_FRAGMENT_TITLE,
                getString(R.string.torrent_preferences_header));
          }
          ctx.startActivity(i);
        });
    textI2pStatus = findView(v, R.id.fragment_transfers_i2p_status);
    textI2pStatus.setOnClickListener(
        v13 -> {
          Context ctx = v13.getContext();
          Intent i = new Intent(ctx, SettingsActivity.class);
          i.putExtra(SettingsActivity.EXTRA_SHOW_FRAGMENT, I2pPreferenceFragment.class.getName());
          i.putExtra(SettingsActivity.EXTRA_SHOW_FRAGMENT_TITLE, getString(R.string.i2p_settings));
          ctx.startActivity(i);
        });
    textDownloads = findView(v, R.id.fragment_transfers_text_downloads);
    textUploads = findView(v, R.id.fragment_transfers_text_uploads);
    vpnRichToast = findView(v, R.id.fragment_transfers_vpn_notification);
    vpnRichToast.setVisibility(View.GONE);
    vpnRichToast.setOnClickListener(v1 -> vpnRichToast.setVisibility(View.GONE));
    initVPNStatusButton(v);
    transfersNoSeedsView = findView(v, R.id.fragment_transfers_no_seeds_view);
    supportBanner = findView(v, R.id.fragment_transfers_support_banner);
    if (supportBanner != null) {
      supportBanner.setCompactMode(true);
      supportBanner.loadMaxBanner();
    }
    headerBanner = findView(v, R.id.fragment_header_banner);
  }

  private void initVPNStatusButton(View v) {
    vpnStatusIcon = findView(v, R.id.fragment_transfers_status_vpn_icon);
    vpnStatusIcon.setOnClickListener(
        v1 -> {
          Context ctx = v1.getContext();
          Intent i = new Intent(ctx, VPNStatusDetailActivity.class);
          i.setAction(
                  isVPNactive
                      ? Constants.ACTION_SHOW_VPN_STATUS_PROTECTED
                      : Constants.ACTION_SHOW_VPN_STATUS_UNPROTECTED)
              .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_CLEAR_TASK);
          i.putExtra("from", "transfers");
          ctx.startActivity(i);
        });
  }

  private void setupAdapter(Context context) {
    if (context == null) {
      return;
    }
    List<Transfer> transfers = filter(TransferManager.instance().getTransfers(), selectedStatus);
    transfers.sort(transferComparator);
    adapter = new TransferListAdapter(context, transfers);
    list.setLayoutManager(recyclerViewLayoutManager);
    list.setAdapter(adapter);
  }

  private List<Transfer> filter(List<Transfer> transfers, TransferStatus status) {
    if (status == TransferStatus.ALL) {
      return transfers;
    }
    ArrayList<Transfer> filtered = new ArrayList<>(0);
    for (Transfer transfer : transfers) {
      if ((status == TransferStatus.DOWNLOADING && isDownloading(transfer))
          || (status == TransferStatus.SEEDING && isSeeding(transfer)
              || (status == TransferStatus.COMPLETED && isCompleted(transfer)))) {
        filtered.add(transfer);
      }
    }
    return filtered;
  }

  private boolean isDownloading(Transfer transfer) {
    TransferState state = transfer.getState();
    return state == TransferState.CHECKING
        || state == TransferState.DOWNLOADING
        || state == TransferState.DEMUXING
        || state == TransferState.DOWNLOADING_METADATA
        || state == TransferState.DOWNLOADING_TORRENT
        || state == TransferState.FINISHING
        || state == TransferState.PAUSING
        || state == TransferState.PAUSED
        || state == TransferState.WAITING_FOR_I2P
        || (transfer instanceof UIBittorrentDownload ui && ui.isStoppedByError());
  }

  private boolean isSeeding(Transfer transfer) {
    return transfer.getState() == TransferState.SEEDING;
  }

  private boolean isCompleted(Transfer transfer) {
    TransferState state = transfer.getState();
    return state == TransferState.FINISHED || state == TransferState.COMPLETE;
  }

  private boolean someTransfersFinished(final List<Transfer> transfers) {
    if (transfers == null || transfers.isEmpty()) {
      return false;
    }
    for (Transfer t : transfers) {
      if (t.getState() == TransferState.FINISHED) {
        return true;
      }
    }
    return false;
  }

  private boolean noTransfersSeeding(final List<Transfer> transfers) {
    if (transfers == null || transfers.isEmpty()) {
      return true;
    }
    for (Transfer t : transfers) {
      if (t.getState() == TransferState.SEEDING) {
        return false;
      }
    }
    return true;
  }

  private boolean someTransfersInactive(final List<Transfer> transfers) {
    for (Transfer t : transfers) {
      TransferState state = t.getState();
      switch (state) {
        case PAUSED:
        case FINISHED:
        case ERROR:
        case CANCELED:
        case STOPPED:
          return true;
      }
    }
    return false;
  }

  private boolean someTransfersComplete(final List<Transfer> transfers) {
    for (Transfer t : transfers) {
      if (t == null) {
        continue;
      }
      if (t.isComplete()) {
        return true;
      }
    }
    return false;
  }

  private boolean someTransfersSeeding(final List<Transfer> transfers) {
    for (Transfer t : transfers) {
      if (t == null) {
        continue;
      }
      if (t.getState() == TransferState.SEEDING) {
        return true;
      }
    }
    return false;
  }

  private boolean someTransfersActive(List<Transfer> transfers) {
    for (Transfer t : transfers) {
      if (t == null) {
        continue;
      }
      TransferState state = t.getState();
      if (state == TransferState.DOWNLOADING) {
        return true;
      }
    }
    return false;
  }

  private boolean someTransfersErrored(List<Transfer> transfers) {
    for (Transfer t : transfers) {
      if (t == null) {
        continue;
      }
      if (UIBittorrentDownload.isOver(t)) {
        return true;
      }
    }
    return false;
  }

  private void startTransferFromURL() {
    // magnets and urls
    // are automatically started if found on the clipboard by autoPasteMagnetOrURL
    String url = addTransferUrlTextView.getText();
    url = url == null ? null : url.trim();
    if (!StringUtils.isNullOrEmpty(url)
        && (UrlUtils.isTorrentLink(url) || url.startsWith("http"))) {
      toggleAddTransferControls();
      if (url.startsWith("http") && (url.contains("soundcloud.com/"))) {
        startCloudTransfer(url);
      } else if (UrlUtils.isTorrentLink(url)) {
        // Any valid magnet form, not only "magnet:?xt=urn:btih:..." (frostwire/frostwire#1513).
        TransferManager.instance()
            .downloadTorrent(
                UrlUtils.normalizeTorrentLink(url),
                new HandpickedTorrentDownloadDialogOnFetch(
                    (AppCompatActivity) getActivity(), true));
        UIUtils.showLongMessage(getActivity(), R.string.torrent_url_added);
      } else if (url.startsWith("http")) {
        if (MainActivity.instance() != null && SearchFragment.instance() != null) {
          MainActivity.instance().switchContent(SearchFragment.instance());
          SearchFragment.instance().performTellurideSearch(url);
        }
      }
      addTransferUrlTextView.setText("");
    } else {
      UIUtils.showLongMessage(getActivity(), R.string.please_enter_valid_url);
    }
  }

  private void startCloudTransfer(String text) {
    if (text.contains("soundcloud.com/")) {
      new AsyncDownloadSoundcloudFromUrl(getActivity(), text.trim());
    } else {
      UIUtils.showLongMessage(getActivity(), R.string.cloud_downloads_coming);
    }
  }

  private void toggleAddTransferControls() {
    if (addTransferUrlTextView.getVisibility() == View.GONE) {
      addTransferUrlTextView.setVisibility(View.VISIBLE);
      UIUtils.autoPasteMagnetOrURL(getContext(), addTransferUrlTextView);
      showAddTransfersKeyboard();
    } else {
      addTransferUrlTextView.setVisibility(View.GONE);
      addTransferUrlTextView.setText("");
      hideAddTransfersKeyboard();
    }
  }

  private void showAddTransfersKeyboard() {
    if (addTransferUrlTextView.getVisibility() == View.VISIBLE
        && (addTransferUrlTextView.getText().startsWith("http")
            || addTransferUrlTextView.getText().isEmpty())) {
      UIUtils.showKeyboard(
          addTransferUrlTextView.getAutoCompleteTextView().getContext(),
          addTransferUrlTextView.getAutoCompleteTextView());
    }
  }

  private void hideAddTransfersKeyboard() {
    InputMethodManager imm =
        (InputMethodManager)
            addTransferUrlTextView.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
    if (imm != null) {
      imm.hideSoftInputFromWindow(addTransferUrlTextView.getWindowToken(), 0);
    }
  }

  private static final class TransferComparator implements Comparator<Transfer> {
    public int compare(Transfer lhs, Transfer rhs) {
      try {
        return -lhs.getCreated().compareTo(rhs.getCreated());
      } catch (Throwable e) {
        // ignore, not really super important
      }
      return 0;
    }
  }

  /** Category of transfers shown by one of the Transfers tabs. */
  public enum TransferStatus {
    /** Every transfer, unfiltered. */
    ALL,
    /**
     * Transfers still being fetched or processed: checking, downloading, demuxing, fetching
     * metadata or the torrent, finishing, pausing, and also paused ones.
     */
    DOWNLOADING,
    /** Transfers in the finished or complete state. */
    COMPLETED,
    /** Transfers in the seeding state. */
    SEEDING
  }

  /**
   * Shows or hides the controls for adding a transfer from a URL.
   *
   * @param f the fragment whose controls are toggled
   */
  public void onClick(TransfersFragment f) {
    f.toggleAddTransferControls();
  }

  private static final class AddTransferTextListener extends ClickAdapter<TransfersFragment> {

    AddTransferTextListener(TransfersFragment owner) {
      super(owner);
    }

    @Override
    public boolean onKey(TransfersFragment owner, View v, int keyCode, KeyEvent event) {
      if (keyCode == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_UP) {
        owner.startTransferFromURL();
        return true;
      }
      return false;
    }
  }
}
