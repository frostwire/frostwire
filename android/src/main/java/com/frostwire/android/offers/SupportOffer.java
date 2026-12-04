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

package com.frostwire.android.offers;

import android.content.Context;
import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.util.UIUtils;
import java.util.Random;

/** Encapsulates the metadata required to render and act on a FrostWire support offer. */
public final class SupportOffer {

  private static final Random RANDOM = new Random();

  /** Kind of support offer. */
  public enum Type {
    /**
     * Asks the user to donate to FrostWire; opens the give page with the {@code android} source
     * suffix.
     */
    DONATION,
    /** Promotes the FrostWire VPN offer ({@code Constants.FROSTWIRE_VPN_URL}). */
    VPN
  }

  /** The kind of this offer. */
  public final Type type;

  /** String resource id of the banner title. */
  @StringRes public final int titleRes;

  /** String resource id of the banner message text. */
  @StringRes public final int messageRes;

  /** String resource id of the action button label. */
  @StringRes public final int actionTextRes;

  /** String resource id of the small badge label. */
  @StringRes public final int badgeTextRes;

  /** Drawable resource id of the offer icon. */
  @DrawableRes public final int iconRes;

  private final String url;

  private SupportOffer(
      Type type,
      @StringRes int titleRes,
      @StringRes int messageRes,
      @StringRes int actionTextRes,
      @StringRes int badgeTextRes,
      @DrawableRes int iconRes,
      String url) {
    this.type = type;
    this.titleRes = titleRes;
    this.messageRes = messageRes;
    this.actionTextRes = actionTextRes;
    this.badgeTextRes = badgeTextRes;
    this.iconRes = iconRes;
    this.url = url;
  }

  /**
   * Picks an offer type at random, weighted by the {@code PREF_KEY_GUI_SUPPORT_VPN_THRESHOLD}
   * preference (percent chance of a VPN offer, clamped to 0..100, default 50), and builds it.
   *
   * @return a new offer, never null
   */
  public static SupportOffer random() {
    return forType(pickType());
  }

  /**
   * Builds the offer of the given type with its strings, icon and destination URL.
   *
   * @param type the offer type; anything other than {@link Type#VPN} yields a donation offer
   * @return a new offer, never null
   */
  public static SupportOffer forType(Type type) {
    if (type == Type.VPN) {
      return new SupportOffer(
          Type.VPN,
          R.string.support_offer_vpn_title,
          R.string.support_offer_vpn_message,
          R.string.support_offer_vpn_action,
          R.string.support_offer_vpn_badge,
          R.drawable.notification_vpn_on,
          Constants.FROSTWIRE_VPN_URL);
    }
    return new SupportOffer(
        Type.DONATION,
        R.string.support_offer_donation_title,
        R.string.support_offer_donation_message,
        R.string.support_offer_donation_action,
        R.string.support_offer_donation_badge,
        R.drawable.contextmenu_icon_donation_fiat,
        Constants.FROSTWIRE_GIVE_URL + "android");
  }

  private static Type pickType() {
    ConfigurationManager cm = ConfigurationManager.instance();
    int threshold = cm.getInt(Constants.PREF_KEY_GUI_SUPPORT_VPN_THRESHOLD, 50);
    if (threshold < 0) {
      threshold = 0;
    } else if (threshold > 100) {
      threshold = 100;
    }
    int roll = RANDOM.nextInt(100);
    return roll < threshold ? Type.VPN : Type.DONATION;
  }

  /**
   * Opens the offer's URL in the browser.
   *
   * @param context the context used to start the browser
   */
  public void open(Context context) {
    UIUtils.openURL(context, url);
  }

  /**
   * Returns the web page this offer leads to.
   *
   * @return the destination URL, never null
   */
  public String getUrl() {
    return url;
  }
}
