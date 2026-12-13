/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Grzesiek Rzaca (grzesiekrzaca)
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

package com.frostwire.android.gui.fragments.preference;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.preference.CheckBoxPreference;
import androidx.preference.EditTextPreference;
import androidx.preference.Preference;
import androidx.preference.SwitchPreference;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.NetworkManager;
import com.frostwire.android.gui.services.AndroidI2pRouter;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.android.gui.util.I2pSettingsText;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.AbstractPreferenceFragment;
import com.frostwire.android.gui.views.preference.CustomSeekBarPreference;
import com.frostwire.android.gui.views.preference.CustomSeekBarPreference.CustomSeekBarPreferenceDialog;
import com.frostwire.android.gui.views.preference.PortRangePreference;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.i2p.I2pEventLog;
import com.frostwire.i2p.I2pRouterLifecycle;
import com.frostwire.i2p.I2pSamProbe;
import com.frostwire.jlibtorrent.SettingsPack;

/**
 * Settings screen for BitTorrent options: transfer limits and advanced jlibtorrent options,
 * sequential downloads and seeding (seed finished torrents, Wi-Fi only seeding). Changing seeding
 * options suspends or resumes seeding torrents through {@code TransferManager} on the MISC handler
 * thread.
 */
public class TorrentPreferenceFragment extends AbstractPreferenceFragment {

  /**
   * Creates the fragment with the {@code settings_torrent} preferences; required by the
   * FragmentManager.
   */
  public TorrentPreferenceFragment() {
    super(R.xml.settings_torrent);
  }

  @Override
  protected void initComponents() {
    setupTorrentOptions();
    setupAdvancedJlibtorrentOptions();
    setupSeedingOptions();
    setupEmbeddedI2pRouter();
    setupThirdPartyI2pRouter();
    setupI2pLog();
  }

  /** The third-party router settings, applied as soon as they change (they are read on main). */
  private static final String[] THIRD_PARTY_I2P_KEYS = {
    Constants.PREF_KEY_NETWORK_I2P_ENABLED,
    Constants.PREF_KEY_NETWORK_I2P_HOSTNAME,
    Constants.PREF_KEY_NETWORK_I2P_PORT,
    Constants.PREF_KEY_NETWORK_I2P_ALLOW_MIXED,
    Constants.PREF_KEY_NETWORK_I2P_INBOUND_QUANTITY,
    Constants.PREF_KEY_NETWORK_I2P_OUTBOUND_QUANTITY,
    Constants.PREF_KEY_NETWORK_I2P_INBOUND_LENGTH,
    Constants.PREF_KEY_NETWORK_I2P_OUTBOUND_LENGTH
  };

  private void setupThirdPartyI2pRouter() {
    for (String key : THIRD_PARTY_I2P_KEYS) {
      Preference p = findPreference(key);
      if (p != null) {
        p.setOnPreferenceChangeListener(
            (preference, newValue) -> {
              // Posted: the new value is stored only after this listener returns.
              SystemUtils.postToUIThread(AndroidI2pRouter::applySavedSettingsUnlessBuiltinInUse);
              return true;
            });
      }
    }
    Preference test = findPreference(Constants.PREF_KEY_NETWORK_I2P_TEST_CONNECTION);
    if (test != null) {
      test.setOnPreferenceClickListener(
          preference -> {
            testI2pConnection(preference);
            return true;
          });
    }
  }

  private void testI2pConnection(Preference preference) {
    ConfigurationManager cm = ConfigurationManager.instance();
    String host = cm.getString(Constants.PREF_KEY_NETWORK_I2P_HOSTNAME);
    int port = AndroidI2pRouter.parseInt(cm.getString(Constants.PREF_KEY_NETWORK_I2P_PORT), 7656);
    preference.setSummary(R.string.i2p_test_testing);
    preference.setEnabled(false);
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          I2pSamProbe.Result result =
              I2pSamProbe.probe(host == null ? "" : host.trim(), port, 4000);
          SystemUtils.postToUIThread(
              () -> {
                if (isAdded()) {
                  preference.setEnabled(true);
                  preference.setSummary(I2pSettingsText.testResultRes(result.outcome()));
                }
              });
        });
  }

  private void setupI2pLog() {
    Preference log = findPreference(Constants.PREF_KEY_NETWORK_I2P_LOG);
    if (log != null) {
      log.setOnPreferenceClickListener(
          preference -> {
            showI2pLog();
            return true;
          });
    }
  }

  private void showI2pLog() {
    Context context = requireContext();
    String text =
        I2pSettingsText.log(I2pEventLog.instance().snapshot(), I2pSettingsText.MAX_LOG_LINES);
    TextView body = new TextView(context);
    body.setText(text.isEmpty() ? getString(R.string.i2p_log_empty) : text);
    body.setTextIsSelectable(true);
    body.setTypeface(Typeface.MONOSPACE);
    body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    int pad =
        (int)
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 16, getResources().getDisplayMetrics());
    body.setPadding(pad, pad, pad, pad);
    ScrollView scroll = new ScrollView(context);
    scroll.addView(body);
    AlertDialog.Builder builder =
        new AlertDialog.Builder(context)
            .setTitle(R.string.i2p_log)
            .setView(scroll)
            .setPositiveButton(R.string.ok, null);
    if (!text.isEmpty()) {
      builder.setNeutralButton(
          R.string.i2p_log_copy,
          (dialog, which) -> {
            ClipboardManager clipboard =
                (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
              clipboard.setPrimaryClip(ClipData.newPlainText("I2P log", text));
              UIUtils.showShortMessage(context, R.string.i2p_log_copied);
            }
          });
    }
    builder.show();
  }

  /** Receives the router's state changes while this screen is up; removed in onDestroyView. */
  private I2pRouterLifecycle.Listener routerListener;

  private I2pRouterLifecycle routerLifecycle;

  /**
   * The router the switch drives: creating it only builds objects (nothing starts), a test returns
   * none.
   */
  AndroidI2pRouter currentI2pRouter() {
    return AndroidI2pRouter.instance(requireContext());
  }

  private void setupEmbeddedI2pRouter() {
    final SwitchPreference toggle = findPreference(Constants.PREF_KEY_NETWORK_I2P_BUILTIN_ROUTER);
    final AndroidI2pRouter router = toggle != null ? currentI2pRouter() : null;
    if (toggle == null || router == null) {
      return;
    }
    routerLifecycle = router.lifecycle();
    toggle.setOnPreferenceChangeListener(
        (preference, newValue) -> {
          if ((boolean) newValue) {
            router.turnOn();
          } else {
            router.turnOff();
          }
          // The switch follows the router's real state, not the tap: it turns on only when the
          // router has started to start, and a failed start turns it back off with the reason.
          renderI2pRouter(toggle, routerLifecycle.getState(), routerLifecycle.getLastError());
          return false;
        });
    routerListener =
        (state, error) -> {
          if (isAdded() && getActivity() != null) {
            requireActivity().runOnUiThread(() -> renderI2pRouter(toggle, state, error));
          }
        };
    routerLifecycle.addListener(routerListener);
    renderI2pRouter(toggle, routerLifecycle.getState(), routerLifecycle.getLastError());
  }

  private void renderI2pRouter(
      SwitchPreference toggle, I2pRouterLifecycle.State state, String error) {
    I2pRouterPreferenceState view = I2pRouterPreferenceState.of(state, error);
    toggle.setChecked(view.checked);
    toggle.setEnabled(view.enabled);
    toggle.setSummary(
        view.error == null
            ? getString(view.summaryResId)
            : getString(view.summaryResId, view.error));
  }

  @Override
  public void onDestroyView() {
    if (routerLifecycle != null && routerListener != null) {
      routerLifecycle.removeListener(routerListener);
    }
    routerListener = null;
    routerLifecycle = null;
    super.onDestroyView();
  }

  private void setupSeedingOptions() {
    final CheckBoxPreference preferenceSeeding =
        findPreference(Constants.PREF_KEY_TORRENT_SEED_FINISHED_TORRENTS);
    final CheckBoxPreference preferenceSeedingWifiOnly =
        findPreference(Constants.PREF_KEY_TORRENT_SEED_FINISHED_TORRENTS_WIFI_ONLY);

    if (preferenceSeeding != null) {
      preferenceSeeding.setOnPreferenceChangeListener(
          (preference, newValue) -> {
            boolean newVal = (Boolean) newValue;
            if (!newVal) { // not seeding at all
              SystemUtils.postToHandler(
                  SystemUtils.HandlerThreadName.MISC,
                  () -> TransferManager.instance().suspendSeedingTorrents());
              UIUtils.showShortMessage(getView(), R.string.seeding_has_been_turned_off);
            } else {
              SystemUtils.postToHandler(
                  SystemUtils.HandlerThreadName.MISC,
                  () -> TransferManager.instance().resumePolicySuspendedSeeding());
            }
            if (preferenceSeedingWifiOnly != null) {
              preferenceSeedingWifiOnly.setEnabled(newVal);
            }
            return true;
          });
    }

    if (preferenceSeedingWifiOnly != null) {
      preferenceSeedingWifiOnly.setOnPreferenceChangeListener(
          (preference, newValue) -> {
            boolean newVal = (Boolean) newValue;
            if (newVal && !NetworkManager.instance().isDataWIFIUp()) { // not seeding on mobile data
              SystemUtils.postToHandler(
                  SystemUtils.HandlerThreadName.MISC,
                  () -> TransferManager.instance().suspendSeedingTorrents());
              UIUtils.showShortMessage(getView(), R.string.wifi_seeding_has_been_turned_off);
            } else {
              SystemUtils.postToHandler(
                  SystemUtils.HandlerThreadName.MISC,
                  () -> TransferManager.instance().resumePolicySuspendedSeeding());
            }
            return true;
          });
    }

    if (preferenceSeeding != null && preferenceSeedingWifiOnly != null) {
      preferenceSeedingWifiOnly.setEnabled(preferenceSeeding.isChecked());
    }
  }

  private void setupTorrentOptions() {
    SwitchPreference prefEnableDHT = findPreference(Constants.PREF_KEY_NETWORK_ENABLE_DHT);
    if (prefEnableDHT != null) {
      prefEnableDHT.setOnPreferenceChangeListener(
          (preference, newValue) -> {
            boolean newStatus = (boolean) newValue;
            SystemUtils.postToHandler(
                SystemUtils.HandlerThreadName.MISC,
                () -> {
                  if (newStatus) {
                    BTEngine.getInstance().startDht();
                  } else {
                    BTEngine.getInstance().stopDht();
                  }
                });
            return true;
          });
    }

    SwitchPreference prefSequentialTransfers =
        findPreference(Constants.PREF_KEY_TORRENT_SEQUENTIAL_TRANSFERS_ENABLED);
    if (prefSequentialTransfers != null) {
      prefSequentialTransfers.setOnPreferenceChangeListener(
          (preference, newValue) -> {
            UIBittorrentDownload.SEQUENTIAL_DOWNLOADS = (boolean) newValue;
            return true;
          });
    }

    final BTEngine e = currentBTEngine();
    setupFWSeekbarPreference(Constants.PREF_KEY_TORRENT_MAX_DOWNLOAD_SPEED, e);
    setupFWSeekbarPreference(Constants.PREF_KEY_TORRENT_MAX_UPLOAD_SPEED, e);
    setupFWSeekbarPreference(Constants.PREF_KEY_TORRENT_MAX_DOWNLOADS, e);
    setupFWSeekbarPreference(Constants.PREF_KEY_TORRENT_MAX_UPLOADS, e);
    setupFWSeekbarPreference(Constants.PREF_KEY_TORRENT_MAX_TOTAL_CONNECTIONS, e);
    setupFWSeekbarPreference(Constants.PREF_KEY_TORRENT_MAX_PEERS, e);
  }

  /** The engine the seekbar options apply to: loading it loads libtorrent, a test returns none. */
  BTEngine currentBTEngine() {
    return BTEngine.getInstance();
  }

  private void setupAdvancedJlibtorrentOptions() {
    SwitchPreference allowMultipleConnections =
        findPreference(Constants.PREF_KEY_NETWORK_ALLOW_MULTIPLE_CONNECTIONS_PER_PID);
    if (allowMultipleConnections != null) {
      allowMultipleConnections.setOnPreferenceChangeListener(
          (preference, newValue) -> {
            boolean allow = (boolean) newValue;
            SystemUtils.postToHandler(
                SystemUtils.HandlerThreadName.MISC,
                () -> {
                  SettingsPack settings = new SettingsPack();
                  settings.allowMultipleConnectionsPerPid(allow);
                  BTEngine.getInstance().applySettings(settings);
                });
            return true;
          });
    }

    EditTextPreference natpmpGateway = findPreference(Constants.PREF_KEY_NETWORK_NATPMP_GATEWAY);
    if (natpmpGateway != null) {
      natpmpGateway.setOnPreferenceChangeListener(
          (preference, newValue) -> {
            String gateway = newValue != null ? newValue.toString().trim() : "";
            SystemUtils.postToHandler(
                SystemUtils.HandlerThreadName.MISC,
                () -> {
                  SettingsPack settings = new SettingsPack();
                  settings.natpmpGateway(gateway);
                  BTEngine.getInstance().applySettings(settings);
                });
            return true;
          });
    }

    EditTextPreference natpmpLeaseDuration =
        findPreference(Constants.PREF_KEY_NETWORK_NATPMP_LEASE_DURATION);
    if (natpmpLeaseDuration != null) {
      natpmpLeaseDuration.setOnPreferenceChangeListener(
          (preference, newValue) -> {
            int leaseDuration = parsePositiveInt(newValue);
            if (leaseDuration <= 0) {
              UIUtils.showShortMessage(getView(), R.string.natpmp_lease_duration_invalid);
              return false;
            }
            SystemUtils.postToHandler(
                SystemUtils.HandlerThreadName.MISC,
                () -> {
                  SettingsPack settings = new SettingsPack();
                  settings.natpmpLeaseDuration(leaseDuration);
                  BTEngine.getInstance().applySettings(settings);
                });
            return true;
          });
    }
  }

  @Override
  public void onDisplayPreferenceDialog(Preference preference) {
    if (preference instanceof CustomSeekBarPreference) {
      DialogFragment fragment =
          CustomSeekBarPreferenceDialog.newInstance((CustomSeekBarPreference) preference);
      showPreferenceDialog(fragment);
    } else if (preference instanceof PortRangePreference) {
      DialogFragment fragment =
          PortRangePreference.PortRangePreferenceDialog.newInstance(preference.getKey());
      showPreferenceDialog(fragment);
    } else {
      super.onDisplayPreferenceDialog(preference);
    }
  }

  private void setupFWSeekbarPreference(final String key, final BTEngine btEngine) {
    final CustomSeekBarPreference pickerPreference = findPreference(key);
    if (pickerPreference != null) {
      pickerPreference.setOnPreferenceChangeListener(
          (preference, newValue) -> {
            if (btEngine != null) {
              int newVal = (int) newValue;
              // BTEngine calls go to libtorrent via JNI — off the main thread.
              SystemUtils.postToHandler(
                  SystemUtils.HandlerThreadName.MISC,
                  () -> executeBTEngineAction(key, btEngine, newVal));
            }
            // Always return true: the preference value is valid (constrained by the
            // seekbar) and we want the framework to persist it regardless of whether
            // the async BTEngine call has run yet.
            return true;
          });
    }
  }

  private void executeBTEngineAction(final String key, final BTEngine btEngine, final int value) {
    switch (key) {
      case Constants.PREF_KEY_TORRENT_MAX_DOWNLOAD_SPEED:
        btEngine.downloadRateLimit(value);
        break;
      case Constants.PREF_KEY_TORRENT_MAX_UPLOAD_SPEED:
        btEngine.uploadRateLimit(value);
        break;
      case Constants.PREF_KEY_TORRENT_MAX_DOWNLOADS:
        btEngine.maxActiveDownloads(value);
        break;
      case Constants.PREF_KEY_TORRENT_MAX_UPLOADS:
        btEngine.maxActiveSeeds(value);
        break;
      case Constants.PREF_KEY_TORRENT_MAX_TOTAL_CONNECTIONS:
        btEngine.maxConnections(value);
        break;
      case Constants.PREF_KEY_TORRENT_MAX_PEERS:
        btEngine.maxPeers(value);
        break;
    }
  }

  private static int parsePositiveInt(Object value) {
    if (value == null) {
      return -1;
    }
    try {
      return Integer.parseInt(value.toString());
    } catch (NumberFormatException ignored) {
      return -1;
    }
  }
}
