/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.i2p.I2pAvailability.Phase;
import org.junit.jupiter.api.Test;

/**
 * When the I2P router FrostWire uses (built-in or third-party) counts as usable for I2P only
 * transfers: only after positive evidence held for a while, never merely because a router is
 * configured or started, and with a growing wait when it keeps flapping.
 */
class I2pAvailabilityTest {

  private static final long CONFIRM = 10_000;
  private static final String BRIDGE = "127.0.0.1:7656";

  private final I2pAvailability a = new I2pAvailability();

  @Test
  void nothingIsUsableBeforeARouterIsConfigured() {
    assertEquals(Phase.NOT_CONFIGURED, a.phase());
    assertFalse(a.isUsable());
    assertFalse(a.check(true, true, CONFIRM, 0), "no bridge: a check means nothing");
    assertEquals(Phase.NOT_CONFIGURED, a.phase());
  }

  @Test
  void aConfiguredRouterIsNotUsableUntilItHasBeenReadyForTheConfirmTime() {
    assertFalse(a.bridge(BRIDGE, 0));
    assertEquals(Phase.UNAVAILABLE, a.phase(), "configured is not usable");

    assertFalse(a.check(true, true, CONFIRM, 1_000));
    assertEquals(Phase.CONFIRMING, a.phase());
    assertFalse(a.check(true, true, CONFIRM, 10_999));
    assertFalse(a.isUsable());

    assertTrue(a.check(true, true, CONFIRM, 11_000), "usable changed");
    assertTrue(a.isUsable());
  }

  @Test
  void aStartedRouterWhoseTunnelsAreNotReadyIsGettingReadyNotUsable() {
    a.bridge(BRIDGE, 0);
    for (long t = 0; t < 120_000; t += 5_000) {
      assertFalse(a.check(true, false, CONFIRM, t));
    }
    assertEquals(Phase.UNAVAILABLE, a.phase());
    assertTrue(a.isGettingReady(), "the router answers, its tunnels are being built");
  }

  @Test
  void aFailureDuringTheConfirmTimeStartsItOver() {
    a.bridge(BRIDGE, 0);
    a.check(true, true, CONFIRM, 0);
    a.failure("session create failed", 5_000);
    assertEquals(Phase.UNAVAILABLE, a.phase());
    assertFalse(a.isGettingReady(), "a failure is not getting ready");
    assertFalse(a.check(true, true, CONFIRM, 12_000), "the old confirm start does not count");
  }

  @Test
  void aLibtorrentFailureDropsAUsableRouterAtOnce() {
    usableAt(11_000);
    assertTrue(a.failure("Connection refused", 200_000));
    assertFalse(a.isUsable());
    assertEquals("Connection refused", a.lastFailure());
  }

  @Test
  void oneFailedCheckIsNotEnoughToDropAUsableRouterTwoAre() {
    usableAt(11_000);
    assertFalse(a.check(false, false, CONFIRM, 200_000), "one miss is tolerated");
    assertTrue(a.isUsable());
    assertTrue(a.check(false, false, CONFIRM, 205_000), "two in a row drop it");
    assertFalse(a.isUsable());
  }

  @Test
  void aSuccessfulCheckForgivesAnEarlierMiss() {
    usableAt(11_000);
    a.check(false, false, CONFIRM, 200_000);
    a.check(true, true, CONFIRM, 205_000);
    assertFalse(a.check(false, false, CONFIRM, 210_000));
    assertTrue(a.isUsable());
  }

  @Test
  void afterALibtorrentFailureTheRouterAnsweringAsksForOneReconnectBeforeConfirming() {
    usableAt(11_000);
    a.failure("End of file", 200_000);
    assertFalse(a.takeReconnect(), "nothing to reconnect to while the router is gone");

    a.check(false, false, CONFIRM, 205_000);
    assertFalse(a.takeReconnect());

    a.check(true, true, CONFIRM, 210_000); // the router is back
    assertTrue(a.takeReconnect(), "libtorrent does not reconnect by itself: tell it to");
    assertFalse(a.takeReconnect(), "once");
    assertEquals(Phase.CONFIRMING, a.phase(), "confirming starts with the reconnect");
  }

  @Test
  void aRouterThatWentSilentGetsAReconnectWhenItAnswersAgain() {
    usableAt(11_000);
    a.check(false, false, CONFIRM, 200_000);
    assertTrue(a.isUsable(), "one miss");
    a.check(false, false, CONFIRM, 205_000);
    assertFalse(a.isUsable());
    a.check(true, true, CONFIRM, 300_000);
    assertTrue(a.takeReconnect(), "libtorrent's session died with the router");
  }

  @Test
  void aSlowAnswerFromAUsableRouterDoesNotReconnectAHealthySession() {
    usableAt(11_000);
    a.check(false, false, CONFIRM, 200_000);
    a.check(true, true, CONFIRM, 205_000);
    assertFalse(a.takeReconnect());
    assertTrue(a.isUsable());
  }

  @Test
  void aBuiltInRouterBuildingItsTunnelsIsNotReconnected() {
    a.bridge(BRIDGE, 0);
    a.check(true, false, CONFIRM, 1_000);
    a.check(true, false, CONFIRM, 6_000);
    a.check(true, true, CONFIRM, 11_000);
    assertFalse(a.takeReconnect(), "it answers all along: libtorrent's session is being set up");
  }

  @Test
  void withoutALibtorrentFailureNoReconnectIsAsked() {
    a.bridge(BRIDGE, 0);
    a.check(true, true, CONFIRM, 0);
    assertFalse(a.takeReconnect(), "libtorrent connects to a new bridge by itself");
  }

  @Test
  void reconnectsAreSpacedOut() {
    a.bridge(BRIDGE, 0);
    a.failure("refused", 0);
    a.check(true, true, CONFIRM, 1_000);
    assertTrue(a.takeReconnect());
    a.failure("session create failed", 2_000); // the router answers HELLO but cannot make sessions
    a.check(true, true, CONFIRM, 3_000);
    assertFalse(a.takeReconnect(), "not again right away");
    assertEquals(Phase.UNAVAILABLE, a.phase(), "not confirmed while libtorrent waits to reconnect");
    a.check(true, true, CONFIRM, 1_000 + I2pAvailability.RECONNECT_GAP_MS * 2);
    assertTrue(a.takeReconnect(), "after the (doubled) gap");
  }

  @Test
  void aRouterThatKeepsFlappingWaitsLongerEachTimeBeforeItCountsAsUsable() {
    a.bridge(BRIDGE, 0);
    long t = 0;
    long previousWait = 0;
    for (int round = 0; round < 4; round++) {
      a.check(true, true, CONFIRM, t);
      long confirmStart = t;
      while (!a.check(true, true, CONFIRM, t)) {
        t += 1_000;
      }
      long wait = t - confirmStart;
      assertTrue(wait > previousWait, "round " + round + " waited " + wait);
      previousWait = wait;
      t += 1_000; // usable for one second only, then it drops again
      a.check(false, false, CONFIRM, t);
      a.check(false, false, CONFIRM, t + 1);
      assertFalse(a.isUsable());
      t += 2;
    }
  }

  @Test
  void theWaitNeverGrowsPastTheCap() {
    assertEquals(CONFIRM, a.confirmDelayMs(CONFIRM));
    a.bridge(BRIDGE, 0);
    long t = 0;
    for (int round = 0; round < 20; round++) {
      a.check(true, true, CONFIRM, t);
      t += a.confirmDelayMs(CONFIRM);
      a.check(true, true, CONFIRM, t);
      t += 1;
      a.failure("flap", t);
      t += 1;
    }
    assertEquals(I2pAvailability.MAX_CONFIRM_MS, a.confirmDelayMs(CONFIRM));
  }

  @Test
  void aRouterThatStaysUpLongEnoughIsForgivenItsFlapping() {
    a.bridge(BRIDGE, 0);
    a.check(true, true, CONFIRM, 0);
    a.check(true, true, CONFIRM, CONFIRM);
    a.failure("flap", CONFIRM + 1);
    assertEquals(2 * CONFIRM, a.confirmDelayMs(CONFIRM));
    long t = CONFIRM + 2;
    a.check(true, true, CONFIRM, t);
    t += 2 * CONFIRM;
    assertTrue(a.check(true, true, CONFIRM, t));
    a.check(true, true, CONFIRM, t + I2pAvailability.FLAP_WINDOW_MS);
    assertEquals(CONFIRM, a.confirmDelayMs(CONFIRM), "stable for the flap window");
  }

  @Test
  void anotherBridgeStartsFreshAndNoBridgeIsNotConfigured() {
    usableAt(11_000);
    a.failure("flap", 12_000);
    assertFalse(a.bridge("10.0.0.2:7656", 13_000), "it was not usable already");
    assertEquals(Phase.UNAVAILABLE, a.phase());
    assertEquals(CONFIRM, a.confirmDelayMs(CONFIRM), "a new bridge is not punished");
    assertEquals(null, a.lastFailure());

    usableAt2(30_000);
    assertTrue(a.bridge(null, 40_000), "usable changed");
    assertEquals(Phase.NOT_CONFIGURED, a.phase());
  }

  @Test
  void theSameBridgeAgainChangesNothing() {
    usableAt(11_000);
    assertFalse(a.bridge(BRIDGE, 12_000));
    assertTrue(a.isUsable());
  }

  @Test
  void anAcceptFailureRightAfterABridgeChangeOrReconnectIsOursAndIgnored() {
    usableAt(11_000);
    a.bridge("10.0.0.2:7656", 100_000);
    a.check(true, true, CONFIRM, 100_000);
    assertFalse(a.acceptFailure("End of file", 101_000), "the old session's accept closing");
    assertEquals(Phase.CONFIRMING, a.phase());
    assertTrue(a.check(true, true, CONFIRM, 110_000), "usable once confirmed");
    assertTrue(a.acceptFailure("End of file", 200_000), "later it means the router went away");
    assertFalse(a.isUsable());
  }

  private void usableAt(long t) {
    a.bridge(BRIDGE, 0);
    a.check(true, true, CONFIRM, t - CONFIRM);
    assertTrue(a.check(true, true, CONFIRM, t));
  }

  private void usableAt2(long t) {
    a.check(true, true, CONFIRM, t - CONFIRM);
    assertTrue(a.check(true, true, CONFIRM, t));
  }
}
