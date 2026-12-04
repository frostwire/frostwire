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

package com.frostwire.android.gui.views;

/**
 * Immutable holder of which payment options are offered to the user: a one-time payment, a
 * subscription and a rewarded option. The flags are package-private.
 */
public final class PaymentOptionsVisibility {
  final boolean oneTimeOption;
  final boolean subscriptionOption;
  final boolean rewardOption;

  /**
   * Creates the holder.
   *
   * @param oneTime whether the one-time payment option is visible
   * @param subs whether the subscription option is visible
   * @param reward whether the reward option is visible
   */
  public PaymentOptionsVisibility(boolean oneTime, boolean subs, boolean reward) {
    oneTimeOption = oneTime;
    subscriptionOption = subs;
    rewardOption = reward;
  }
}
