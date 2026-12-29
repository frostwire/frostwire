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

package com.frostwire.android.gui.fragments.preference;

import android.app.NotificationManager;
import android.content.Context;
import androidx.preference.CheckBoxPreference;
import com.frostwire.android.R;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.views.AbstractPreferenceFragment;

/**
 * Settings screen for miscellaneous options. Turning off the permanent status notification cancels
 * the notification right away.
 *
 * @author gubatron
 * @author aldenml
 */
public final class OtherFragment extends AbstractPreferenceFragment {

  /**
   * Creates the fragment with the {@code settings_other} preferences; required by the
   * FragmentManager.
   */
  public OtherFragment() {
    super(R.xml.settings_other);
  }

  @Override
  protected void initComponents() {
    setupPermanentStatusNotificationOption();
  }

  private void setupPermanentStatusNotificationOption() {
    CheckBoxPreference cb =
        findPreference(Constants.PREF_KEY_GUI_ENABLE_PERMANENT_STATUS_NOTIFICATION);
    if (cb != null) {
      cb.setOnPreferenceChangeListener(
          (preference, newValue) -> {
            final boolean notificationEnabled = (boolean) newValue;
            if (!notificationEnabled) {
              Context ctx = getActivity();
              NotificationManager notificationService =
                  (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
              if (notificationService != null) {
                try {
                  notificationService.cancel(Constants.NOTIFICATION_FROSTWIRE_STATUS);
                } catch (Throwable t) {
                  // possible java.lang.SecurityException
                }
              }
            }
            return true;
          });
    }
  }
}
