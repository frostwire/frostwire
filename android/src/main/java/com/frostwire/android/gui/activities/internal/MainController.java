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

package com.frostwire.android.gui.activities.internal;

import android.app.DownloadManager;
import android.content.Intent;
import androidx.fragment.app.Fragment;
import com.frostwire.android.BuildConfig;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.gui.activities.MainActivity;
import com.frostwire.android.gui.activities.SettingsActivity;
import com.frostwire.android.gui.activities.WizardActivity;
import com.frostwire.android.gui.fragments.TransfersFragment;
import com.frostwire.android.gui.fragments.TransfersFragment.TransferStatus;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.util.Logger;
import com.frostwire.util.Ref;
import java.lang.ref.WeakReference;

/**
 * Navigation helper of {@link MainActivity}, used by the navigation drawer. It holds the activity
 * weakly, so every operation silently does nothing once the activity is gone.
 *
 * @author gubatron
 * @author aldenml
 */
public final class MainController {
  private static final Logger LOG = Logger.getLogger(MainController.class);
  private final WeakReference<MainActivity> activityRef;

  /**
   * Creates a controller for the activity.
   *
   * @param activity held through a weak reference
   */
  public MainController(MainActivity activity) {
    activityRef = Ref.weak(activity);
  }

  /** Returns the activity, or null if it was already garbage collected. */
  public MainActivity getActivity() {
    if (!Ref.alive(activityRef)) {
      return null;
    }
    return activityRef.get();
  }

  /**
   * Shows the fragment bound to a navigation menu item; ignores items that have no fragment.
   *
   * @param itemId a navigation menu item id such as {@code R.id.menu_main_search}
   */
  public void switchFragment(int itemId) {
    if (!Ref.alive(activityRef)) {
      return;
    }
    MainActivity activity = activityRef.get();
    Fragment fragment = activity.getFragmentByNavMenuId(itemId);
    if (fragment != null) {
      activity.switchContent(fragment);
    }
  }

  void showPreferences() {
    if (!Ref.alive(activityRef)) {
      return;
    }
    MainActivity activity = activityRef.get();
    Intent i = new Intent(activity, SettingsActivity.class);
    activity.startActivity(i);
  }

  void launchMyMusic() {
    if (!Ref.alive(activityRef)) {
      return;
    }
    MainActivity activity = activityRef.get();
    Intent i = new Intent(activity, com.andrew.apollo.ui.activities.HomeActivity.class);
    i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
    activity.startActivity(i);
  }

  /**
   * Selects the given status tab and switches to the Transfers fragment, unless it is already the
   * current fragment. The switch is run on the UI thread; in debug builds a failure in it is
   * rethrown, otherwise it is logged.
   *
   * @param status the transfer status tab to select
   */
  public void showTransfers(TransferStatus status) {
    if (!Ref.alive(activityRef)) {
      return;
    }
    MainActivity activity = activityRef.get();
    if (!(activity.getCurrentFragment() instanceof TransfersFragment)) {
      activity.runOnUiThread(
          () -> {
            try {
              TransfersFragment fragment =
                  (TransfersFragment) activity.getFragmentByNavMenuId(R.id.menu_main_transfers);
              fragment.selectStatusTab(status);
              switchFragment(R.id.menu_main_transfers);
              fragment.onTime();
            } catch (Throwable t) {
              if (BuildConfig.DEBUG) {
                throw t;
              }
              LOG.error("showTransfers() " + t.getMessage(), t);
            }
          });
    }
  }

  void openOSFileExplorer() {
    if (!Ref.alive(activityRef)) {
      return;
    }
    // This opens com.google.android.apps.docs but not on the given folder
    Intent intent = new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS);
    intent.setFlags(
        Intent.FLAG_ACTIVITY_NEW_TASK
            | Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
    try {
      activityRef.get().startActivity(intent);
    } catch (Throwable e) {
      // No activity can handle the intent.
      // You can show a user-friendly message or perhaps attempt to open another activity.
      String errorMessage =
          activityRef.get().getString(R.string.error_cannot_open_downloads_folder);
      UIUtils.showShortMessage(activityRef.get(), errorMessage);
    }
  }

  /**
   * Resets the configuration to its defaults and starts the first-run wizard in a new task,
   * clearing the activities above it.
   */
  public void startWizardActivity() {
    if (!Ref.alive(activityRef)) {
      return;
    }
    MainActivity activity = activityRef.get();
    ConfigurationManager.instance().resetToDefaults();
    Intent i = new Intent(activity, WizardActivity.class);
    i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    activity.startActivity(i);
  }

  void showShutdownDialog() {
    if (!Ref.alive(activityRef)) {
      return;
    }
    MainActivity activity = activityRef.get();
    activity.showShutdownDialog();
  }

  void syncNavigationMenu() {
    if (!Ref.alive(activityRef)) {
      return;
    }
    MainActivity activity = activityRef.get();
    activity.syncNavigationMenu();
  }

  /**
   * Sets the activity's title.
   *
   * @param title the new title
   */
  public void setTitle(CharSequence title) {
    if (!Ref.alive(activityRef)) {
      return;
    }
    MainActivity activity = activityRef.get();
    activity.setTitle(title);
  }

  Fragment getFragmentByNavMenuId(int itemId) {
    if (!Ref.alive(activityRef)) {
      return null;
    }
    MainActivity activity = activityRef.get();
    return activity.getFragmentByNavMenuId(itemId);
  }

  void switchContent(Fragment fragment) {
    if (!Ref.alive(activityRef)) {
      return;
    }
    MainActivity activity = activityRef.get();
    activity.switchContent(fragment);
  }
}
