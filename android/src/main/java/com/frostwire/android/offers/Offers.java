/*
 *     Created by the FrostWire Android team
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

package com.frostwire.android.offers;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import com.frostwire.android.gui.activities.MainActivity;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.util.Logger;

/**
 * Minimal offer manager used to coordinate the display of in-house support banners. Third-party ad
 * networks have been removed, so the class now acts as a central toggle for enabling/disabling
 * support promotions and for honoring legacy shutdown behaviour.
 */
public final class Offers {

  private static final Logger LOG = Logger.getLogger(Offers.class);

  /** Maintained for backwards compatibility with existing debug tooling. */
  public static final boolean DEBUG_MODE = false;

  /**
   * Placement name that callers pass to {@link #showInterstitial(Activity, String, boolean,
   * boolean)} for the main interstitial; only logged now.
   */
  public static final String PLACEMENT_INTERSTITIAL_MAIN = "interstitial_main";

  private static boolean forcedDisabled = false;

  private Offers() {}

  /**
   * Entry point called at startup. Does nothing but log, since third-party ad networks were
   * removed.
   *
   * @param activity the calling activity, unused
   */
  public static void initAdNetworks(Activity activity) {
    LOG.info("Support offers initialized");
  }

  /**
   * Counterpart of {@link #initAdNetworks(Activity)}; only logs.
   *
   * @param context unused
   */
  public static void stopAdNetworks(Context context) {
    LOG.info("Support offers stopped");
  }

  /**
   * No ad is shown any more. Only runs the follow-up the caller asked for: finishes the activity
   * and/or shuts the app down.
   *
   * @param activity the activity to finish or shut down from, null does nothing
   * @param placement the placement name, only logged
   * @param shutdownAfterward true to shut FrostWire down (through {@code MainActivity.shutdown()}
   *     when the activity is the main one, otherwise with a shutdown intent)
   * @param dismissAfterward true to call {@code finish()} on the activity
   */
  public static void showInterstitial(
      Activity activity, String placement, boolean shutdownAfterward, boolean dismissAfterward) {
    LOG.info("showInterstitial(placement=" + placement + ") invoked with in-house offers disabled");
    handlePostInterstitialFlow(activity, shutdownAfterward, dismissAfterward, null);
  }

  /**
   * Delegates to {@link #showInterstitial(Activity, String, boolean, boolean)}; {@code
   * ignoreStartedTransfers} is no longer used.
   *
   * @param activity the activity to finish or shut down from
   * @param placement the placement name
   * @param shutdownAfterwards true to shut FrostWire down afterwards
   * @param dismissAfterwards true to finish the activity afterwards
   * @param ignoreStartedTransfers ignored
   */
  public static void showInterstitialOfferIfNecessary(
      Activity activity,
      String placement,
      boolean shutdownAfterwards,
      boolean dismissAfterwards,
      boolean ignoreStartedTransfers) {
    showInterstitial(activity, placement, shutdownAfterwards, dismissAfterwards);
  }

  /**
   * Returns true once {@link #forceDisabledAds(Context)} has been called in this process; banners
   * check it to hide themselves.
   *
   * @return whether support banners are disabled
   */
  public static boolean disabledAds() {
    return forcedDisabled;
  }

  /**
   * Disables the support banners for the rest of the process and calls {@link
   * #stopAdNetworks(Context)}.
   *
   * @param context passed on to {@code stopAdNetworks}
   */
  public static void forceDisabledAds(Context context) {
    forcedDisabled = true;
    stopAdNetworks(context);
  }

  /**
   * Returns whether the "remove ads" purchase offer is available; always false since in-app
   * purchases for ad removal no longer exist.
   *
   * @return always false
   */
  public static boolean removeAdsOffersEnabled() {
    return false;
  }

  private static void handlePostInterstitialFlow(
      Activity activity,
      boolean shutdownAfterward,
      boolean dismissAfterward,
      Application fallbackContext) {
    if (activity != null) {
      if (dismissAfterward) {
        activity.finish();
      }
      if (shutdownAfterward) {
        if (activity instanceof MainActivity) {
          ((MainActivity) activity).shutdown();
        } else {
          UIUtils.sendShutdownIntent(activity);
        }
      }
    } else if (shutdownAfterward && fallbackContext != null) {
      UIUtils.sendShutdownIntent(fallbackContext);
    }
  }
}
