/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class I2pAwarePeerInfoTest {

  @Test
  void theI2pSocketFlagIsLibtorrentsSixteenthBit() {
    assertEquals(1 << 16, I2pAwarePeerInfo.I2P_SOCKET_FLAG);
    assertTrue(I2pAwarePeerInfo.isI2pPeer(1 << 16));
    assertTrue(I2pAwarePeerInfo.isI2pPeer((1 << 16) | (1 << 17) | 1));
    assertFalse(I2pAwarePeerInfo.isI2pPeer(0));
    assertFalse(I2pAwarePeerInfo.isI2pPeer(1 << 15)); // holepunched
    assertFalse(I2pAwarePeerInfo.isI2pPeer(1 << 17)); // uTP
  }

  @Test
  void anI2pPeerShowsItsB32AddressAndNeverAnIpEndpoint() {
    assertEquals(
        "i2p://abc.b32.i2p",
        I2pAwarePeerInfo.addressText(1 << 16, "bt", "0.0.0.0:0", "abc.b32.i2p"));
  }

  @Test
  void anI2pPeerWithoutADestinationSaysSo() {
    assertEquals(
        I2pAwarePeerInfo.DESTINATION_NOT_AVAILABLE,
        I2pAwarePeerInfo.addressText(1 << 16, "bt", "0.0.0.0:0", null));
  }

  @Test
  void aClearnetPeerShowsItsSchemeAndEndpointWhateverTheAddressArgumentIs() {
    assertEquals(
        "uTP://1.2.3.4:6881",
        I2pAwarePeerInfo.addressText(1 << 17, "uTP", "1.2.3.4:6881", "ignored.b32.i2p"));
  }
}
