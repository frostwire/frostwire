/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * The dialog that explains why BitTorrent is held used to say "your VPN is disconnected", which is
 * wrong for a user whose VPN is connected but not recognized (support report on the Discord,
 * 2026-09-15). It says that FrostWire does not detect a VPN, and how to get out of the situation.
 */
class VPNDropGuardExplanationTest {
  private static String source() throws Exception {
    return Files.readString(
            Path.of("src/main/java/com/limegroup/gnutella/gui/VPNDropGuard.java"),
            StandardCharsets.UTF_8)
        .replaceAll("\\s+", "");
  }

  @Test
  void theDialogDoesNotClaimTheVpnIsDisconnected() throws Exception {
    String source = source();
    assertFalse(source.contains("BitTorrentisoffbecauseyourVPNisdisconnected"));
    assertTrue(
        source.contains("BitTorrentisoffbecauseFrostWiredoesnotdetectaVPNconnection"),
        "the dialog must say FrostWire does not detect a VPN");
  }

  @Test
  void theDialogSaysWhatToDoWhenTheVpnIsConnectedButNotRecognized() throws Exception {
    String source = source();
    assertTrue(source.contains("IfyourVPNisconnected,FrostWiremaynotrecognizeit"));
    assertTrue(source.contains("DisableVPN-Dropprotectionbelow"));
    assertTrue(source.contains("turnitonagaininOptions"));
  }

  @Test
  void theDialogButtonTheHintNamesExists() throws Exception {
    assertTrue(source().contains("tr(\"DisableVPN-Dropprotection\")"));
  }
}
