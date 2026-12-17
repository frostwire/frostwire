/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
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
import androidx.preference.Preference;
import androidx.preference.SwitchPreference;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.services.AndroidI2pRouter;
import com.frostwire.android.gui.util.I2pSettingsText;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.AbstractPreferenceFragment;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.i2p.I2pEventLog;
import com.frostwire.i2p.I2pRouterLifecycle;
import com.frostwire.i2p.I2pSamProbe;

/**
 * Settings screen for I2P: the built-in I2P router's on/off switch (it follows the router's real
 * state), the network new torrents use, the I2P log, and the settings of another I2P router reached
 * through its SAM bridge (host, port, connection test, mixed mode and tunnel sizes). Changes to the
 * other router's settings apply at once unless the built-in router is in use.
 */
public class I2pPreferenceFragment extends AbstractPreferenceFragment {

  /**
   * Creates the fragment with the {@code settings_i2p} preferences; required by the
   * FragmentManager.
   */
  public I2pPreferenceFragment() {
    super(R.xml.settings_i2p);
  }

  @Override
  protected void initComponents() {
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
}
