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

package com.frostwire.i2p;

import com.limegroup.gnutella.gui.I18n;

/**
 * What the desktop tells the user about a {@link I2pSamProbe} result: what is wrong and what to do
 * about it, translated. The probe itself lives in common/, shared with Android and the engine.
 */
public final class I2pRouterProbe {

  private I2pRouterProbe() {}

  /**
   * The sentence the user reads for a result: what is wrong and what to do about it.
   *
   * @param result a probe result
   * @param host the address that was probed
   * @param port the port that was probed
   * @return a one or two sentence text
   */
  public static String describe(I2pSamProbe.Result result, String host, int port) {
    switch (result.outcome()) {
      case SAM_OK:
        return I18n.tr(
            "Connected: the I2P router answers on its SAM bridge. FrostWire can use it.");
      case SAM_OFF_CONSOLE_UP:
        return I18n.tr(
            "The I2P router is running but its SAM bridge is off. In the router's console open Client Configuration, tick Run at Startup for SAM application bridge and click Start.");
      case CLOSED:
        return I18n.tr(
            "Nothing answers at this address and port. Start your I2P router and check that its SAM bridge is switched on, and that the address and port are right.");
      case NOT_SAM:
        return I18n.tr(
            "Something answers at this address and port, but it is not an I2P SAM bridge. The SAM port of an I2P router is 7656 unless you changed it.");
      default:
        return I18n.tr(
            "The address did not answer. Check the address, the port and any firewall between FrostWire and the router.");
    }
  }
}
