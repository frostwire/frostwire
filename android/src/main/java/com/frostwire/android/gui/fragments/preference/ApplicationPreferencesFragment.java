/*
 *     Created by Angel Leon (@gubatron)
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

import android.app.Activity;
import android.app.Dialog;
import android.text.InputType;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.SwitchPreference;
import com.frostwire.android.AndroidPlatform;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.NetworkManager;
import com.frostwire.android.gui.ThemeManager;
import com.frostwire.android.gui.dialogs.YesNoDialog;
import com.frostwire.android.gui.services.Engine;
import com.frostwire.android.gui.transfers.DailyDataLimit;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.AbstractDialog;
import com.frostwire.android.gui.views.AbstractPreferenceFragment;
import com.frostwire.android.offers.SupportOffer;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.util.Logger;
import java.text.MessageFormat;

/**
 * Settings screen for general application options: the BitTorrent connect switch, the VPN
 * requirement, the storage location, mobile data saving (Wi-Fi only), the theme mode and the
 * support preference. Its preferences are set up again on every resume, after the saved theme mode
 * has been loaded.
 *
 * @author gubatron
 * @author aldenml
 */
public final class ApplicationPreferencesFragment extends AbstractPreferenceFragment
    implements AbstractDialog.OnDialogClickListener {

  private static final Logger LOG = Logger.getLogger(ApplicationPreferencesFragment.class);

  private static final String CONFIRM_STOP_HTTP_IN_PROGRESS_DIALOG_TAG =
      "ApplicationPreferencesFragment.DIALOG.stop.http";

  /**
   * Creates the fragment with the {@code settings_application} preferences; required by the
   * FragmentManager.
   */
  public ApplicationPreferencesFragment() {
    super(R.xml.settings_application);
  }

  @Override
  protected void initComponents() {
    setupConnectSwitch();
    setupVPNRequirementOption();
    setupStorageOption();
    setupDataSaving();
    setupDailyDataLimit();
    setupTheme();
    setupSupportPreference();
  }

  @Override
  public void onResume() {
    super.onResume();
    ThemeManager.loadSavedThemeModeAsync(
        themeMode -> {
          LOG.info(
              "ApplicationPreferencesFragment: onResume()->onThemeLoaded(): themeMode="
                  + themeMode);
          initComponents();
        });
  }

  private void setupDataSaving() {
    SwitchPreference preference = findPreference(Constants.PREF_KEY_NETWORK_USE_WIFI_ONLY);
    if (preference == null) {
      LOG.error(
          MessageFormat.format(
              "ApplicationPreferencesFragment.setupDataSaving(): SwitchPreference under key {0} not found",
              Constants.PREF_KEY_NETWORK_USE_WIFI_ONLY));
      return;
    }
    preference.setOnPreferenceChangeListener(
        (preference1, newValue) -> {
          boolean newVal = (Boolean) newValue;
          if (newVal && !NetworkManager.instance().isDataWIFIUp()) {
            if (TransferManager.instance().isHttpDownloadInProgress()) {
              YesNoDialog dlg =
                  YesNoDialog.newInstance(
                      CONFIRM_STOP_HTTP_IN_PROGRESS_DIALOG_TAG,
                      R.string.data_saving_kill_http_warning_title,
                      R.string.data_saving_kill_http_warning,
                      YesNoDialog.FLAG_DISMISS_ON_OK_BEFORE_PERFORM_DIALOG_CLICK);
              dlg.setOnDialogClickListener(ApplicationPreferencesFragment.this);
              dlg.show(getParentFragmentManager(), CONFIRM_STOP_HTTP_IN_PROGRESS_DIALOG_TAG);

              return false;
            }
            turnOffTransfers();
          }
          return true;
        });
    LOG.info("ApplicationPreferencesFragment.setupDataSaving(): preference change listener set");
  }

  /**
   * Wires the daily data limit's megabytes field: digits only, a value that is not a whole number
   * from 1 to 1,000,000 is refused with a toast, and its summary shows the limit and today's count,
   * read off the main thread.
   */
  private void setupDailyDataLimit() {
    EditTextPreference limit = findPreference(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MB);
    if (limit == null) {
      LOG.error(
          "ApplicationPreferencesFragment.setupDailyDataLimit(): preference "
              + Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MB
              + " not found");
      return;
    }
    limit.setOnBindEditTextListener(
        editText -> {
          editText.setInputType(InputType.TYPE_CLASS_NUMBER);
          editText.setSelection(editText.getText() != null ? editText.getText().length() : 0);
        });
    limit.setOnPreferenceChangeListener(
        (preference, newValue) -> {
          long megabytes =
              DailyDataLimit.parseLimitMegabytes(newValue != null ? newValue.toString() : null);
          if (megabytes < 0) {
            UIUtils.showShortMessage(getView(), R.string.daily_data_limit_mb_invalid);
            return false;
          }
          refreshDailyDataLimitSummary(limit, megabytes * DailyDataLimit.BYTES_PER_MB);
          return true;
        });
    refreshDailyDataLimitSummary(limit, -1L);
  }

  /**
   * Shows the limit and today's count in the summary of {@code limit}.
   *
   * @param limitBytes the limit to show, or a negative value to read it from the settings
   */
  private void refreshDailyDataLimitSummary(EditTextPreference limit, long limitBytes) {
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          long bytes =
              limitBytes >= 0
                  ? limitBytes
                  : DailyDataLimit.parseLimitBytes(
                      ConfigurationManager.instance()
                          .getString(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MB));
          long used = DailyDataLimit.instance().usedBytesToday();
          SystemUtils.postToUIThread(
              () -> {
                if (!isAdded()) {
                  return;
                }
                limit.setSummary(
                    getString(
                        R.string.daily_data_limit_mb_summary,
                        bytes / DailyDataLimit.BYTES_PER_MB,
                        UIUtils.getBytesInHuman(used)));
              });
        });
  }

  /**
   * Wires the theme mode list preference: choosing a value saves it asynchronously, applies it
   * immediately and updates the summary. The currently saved mode is loaded on the CONFIG_MANAGER
   * handler thread and then shown as the selected value. Logs an error and does nothing if the
   * preference is missing.
   */
  public void setupTheme() {
    ListPreference listPreference = findPreference(Constants.PREF_KEY_GUI_THEME_MODE);
    if (listPreference == null) {
      LOG.error(
          MessageFormat.format(
              "ApplicationPreferencesFragment.setupTheme(): ListPreference under key {0} not found",
              Constants.PREF_KEY_GUI_THEME_MODE));
      return;
    }
    listPreference.setOnPreferenceChangeListener(
        (listPreferenceCalled, newThemeModeStringValue) -> {
          ThemeManager.saveThemeModeAsync((String) newThemeModeStringValue);
          ThemeManager.applyThemeMode((String) newThemeModeStringValue);
          listPreferenceCalled.setSummary(
              listPreference
                  .getEntries()[listPreference.findIndexOfValue((String) newThemeModeStringValue)]);
          return true;
        });
    LOG.info("ApplicationPreferencesFragment.setupTheme(): about to setupThemeAsync()");
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.CONFIG_MANAGER, () -> loadTheme(listPreference));
  }

  /**
   * Load the last saved theme mode in a background thread, when done update the Preference List
   * with the loaded value
   */
  private void loadTheme(ListPreference listPreference) {
    ThemeManager.loadSavedThemeModeAsync(
        themeMode -> {
          LOG.info("loadTheme()->onThemeLoaded(): themeMode=" + themeMode);
          String themeModeStringValue = ThemeManager.getThemeEntryFromMode(themeMode);
          String themeModeStringLabel =
              listPreference.getEntries()[listPreference.findIndexOfValue(themeModeStringValue)]
                  .toString();
          listPreference.setValue(themeModeStringValue);
          listPreference.setSummary(themeModeStringLabel);
        });
  }

  @Override
  public void onDialogClick(String tag, int which) {
    if (CONFIRM_STOP_HTTP_IN_PROGRESS_DIALOG_TAG.equals(tag) && Dialog.BUTTON_POSITIVE == which) {
      turnOffTransfers();
      setChecked(findPreference(Constants.PREF_KEY_NETWORK_USE_WIFI_ONLY), true, false);
    }
  }

  private void turnOffTransfers() {
    TransferManager.instance().stopHttpTransfers();
    TransferManager.instance().pauseTorrents();
    UIUtils.showShortMessage(getView(), R.string.data_saving_turn_off_transfers);
  }

  private void setupVPNRequirementOption() {
    SwitchPreference preference = findPreference(Constants.PREF_KEY_NETWORK_BITTORRENT_ON_VPN_ONLY);
    if (preference == null) {
      LOG.error(
          MessageFormat.format(
              "ApplicationPreferencesFragment::setupVPNRequirementOption() Preference with key {0} not found.",
              Constants.PREF_KEY_NETWORK_BITTORRENT_ON_VPN_ONLY));
      return; // Safeguard to prevent crashes
    }
    preference.setOnPreferenceChangeListener(
        (preference1, newValue) -> {
          boolean newVal = (boolean) newValue;
          ConfigurationManager.instance()
              .setBoolean(Constants.PREF_KEY_NETWORK_BITTORRENT_ON_VPN_ONLY, newVal);
          if (newVal && TransferManager.instance().isBittorrentOnVpnOnlyAndNoVpn()) {
            SystemUtils.postToHandler(
                SystemUtils.HandlerThreadName.DOWNLOADER,
                () -> TransferManager.instance().suspendTorrentsForPolicy());
            UIUtils.showShortMessage(getView(), R.string.switch_off_engine_without_vpn);
          } else if (!newVal) {
            SystemUtils.postToHandler(
                SystemUtils.HandlerThreadName.DOWNLOADER,
                () -> {
                  TransferManager.instance().resumeResumableTransfers();
                  TransferManager.instance().seedFinishedTransfers();
                });
          }
          return true;
        });
  }

  private void setupConnectSwitch() {
    SwitchPreference preference = findPreference("frostwire.prefs.internal.connect_disconnect");
    if (preference == null) {
      LOG.error(
          "ApplicationPreferencesFragment::setupConnectSwitch() Preference with key 'frostwire.prefs.internal.connect_disconnect' not found.");
      return; // Safeguard to prevent crashes
    }

    preference.setOnPreferenceChangeListener(
        (preference1, newValue) -> {
          boolean newStatus = (boolean) newValue;
          Engine e = Engine.instance();
          if (e.isStarted() && !newStatus) {
            disconnect();
            UIUtils.showShortMessage(getView(), R.string.toast_on_disconnect);
          } else if (newStatus && (e.isStopped() || e.isDisconnected())) {
            NetworkManager networkManager = NetworkManager.instance();
            if (ConfigurationManager.instance()
                    .getBoolean(Constants.PREF_KEY_NETWORK_BITTORRENT_ON_VPN_ONLY)
                && !networkManager.isTunnelUp()) {
              UIUtils.showShortMessage(getView(), R.string.cannot_start_engine_without_vpn);
              return false;
            } else if (ConfigurationManager.instance()
                    .getBoolean(Constants.PREF_KEY_NETWORK_USE_WIFI_ONLY)
                && networkManager.isDataMobileUp()) {
              UIUtils.showShortMessage(getView(), R.string.wifi_network_unavailable);
              return false;
            } else {
              connect();
            }
          }
          return true;
        });

    updateConnectSwitchStatus();
  }

  private void setupStorageOption() {
    // intentional repetition of preference value here
    String kitkatKey = "frostwire.prefs.storage.path";
    String lollipopKey = "frostwire.prefs.storage.path_asf";

    PreferenceCategory category = findPreference("frostwire.prefs.general");

    if (AndroidPlatform.saf()) {
      // make sure this won't be saved for kitkat
      Preference p = findPreference(kitkatKey);
      if (p != null) {
        category.removePreference(p);
      }
      p = findPreference(lollipopKey);
      if (p != null) {
        p.setOnPreferenceChangeListener(
            (preference, newValue) -> {
              updateStorageOptionSummary(newValue.toString());
              return true;
            });
        updateStorageOptionSummary(ConfigurationManager.instance().getStoragePath());
      }
    } else {
      Preference p = findPreference(lollipopKey);
      if (p != null) {
        category.removePreference(p);
      }
    }
  }

  private void updateConnectSwitchStatus() {
    SwitchPreference preference = findPreference("frostwire.prefs.internal.connect_disconnect");
    Engine e = Engine.instance();
    if (e.isStarted()) {
      setChecked(preference, true, false);
    } else if (e.isStopped() || e.isDisconnected()) {
      setChecked(preference, false, false);
    }
  }

  private void connect() {
    Engine.instance().startServices(); // internally this is an async call in libtorrent
    updateConnectSwitchStatus();
  }

  private void disconnect() {
    Engine.instance().stopServices(true); // internally this is an async call in libtorrent
    updateConnectSwitchStatus();
  }

  private void updateStorageOptionSummary(String newPath) {
    // intentional repetition of preference value here
    String lollipopKey = "frostwire.prefs.storage.path_asf";
    if (AndroidPlatform.saf()) {
      Preference p = findPreference(lollipopKey);
      if (p != null) {
        p.setSummary(newPath);
      }
    }
  }

  private void setupSupportPreference() {
    Preference preference = findPreference("frostwire.prefs.offers.buy_no_ads");
    if (preference == null) {
      return;
    }
    SupportOffer offer = SupportOffer.random();
    preference.setTitle(offer.titleRes);
    preference.setSummary(offer.messageRes);
    preference.setOnPreferenceClickListener(
        pref -> {
          Activity activity = getActivity();
          if (activity != null) {
            offer.open(activity);
          }
          return true;
        });
  }
}
