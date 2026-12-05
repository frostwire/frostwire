/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.updates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.limegroup.gnutella.util.FrostWireUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** What the update popup and the Tools menu ask: is there a newer build. */
class UpdateMediatorTest {

  @AfterEach
  void forgetTheMessage() {
    UpdateMediator.instance().setUpdateMessage(null);
  }

  private static UpdateMessage update(String version, String build) {
    UpdateMessage m = new UpdateMessage("update", "text");
    m.setVersion(version);
    m.setBuild(build);
    return m;
  }

  /** The current version with the service number raised by {@code delta}. */
  private static String versionAhead(int delta) {
    String[] parts = FrostWireUtils.getFrostWireVersion().split("\\.");
    return parts[0] + "." + parts[1] + "." + (Integer.parseInt(parts[2]) + delta);
  }

  @Test
  void withoutAMessageNothingIsUpdated() {
    UpdateMediator mediator = UpdateMediator.instance();
    mediator.setUpdateMessage(null);
    assertFalse(mediator.isUpdated());
    assertEquals("", mediator.getLatestVersion());
  }

  @Test
  void frostWireIsUpdatedWhenTheLatestVersionIsNotNewerThanThisOne() {
    UpdateMediator mediator = UpdateMediator.instance();
    mediator.setUpdateMessage(update(FrostWireUtils.getFrostWireVersion(), null));
    assertTrue(mediator.isUpdated());
    assertEquals(FrostWireUtils.getFrostWireVersion(), mediator.getLatestVersion());

    mediator.setUpdateMessage(update(versionAhead(1), null));
    assertFalse(mediator.isUpdated(), "a newer version is out");
    assertEquals(versionAhead(1), mediator.getLatestVersion());
  }

  @Test
  void aMessageWithoutAVersionNeverCountsAsUpdated() {
    UpdateMediator.instance().setUpdateMessage(update(null, null));
    assertFalse(UpdateMediator.instance().isUpdated());
    assertNull(UpdateMediator.instance().getLatestVersion());
  }

  @Test
  void checkingBuildsAndVersionsDecidesIfFrostWireIsOld() {
    assertTrue(
        UpdateManager.isFrostWireOld(update(null, "" + (FrostWireUtils.getBuildNumber() + 1))));
    assertFalse(UpdateManager.isFrostWireOld(update(null, "" + FrostWireUtils.getBuildNumber())));
    assertFalse(
        UpdateManager.isFrostWireOld(update(null, "" + (FrostWireUtils.getBuildNumber() - 1))));
    assertTrue(UpdateManager.isFrostWireOld(update("999.0.0", null)));
    assertTrue(UpdateManager.isFrostWireOld(update(versionAhead(1), null)));
    assertFalse(UpdateManager.isFrostWireOld(update(FrostWireUtils.getFrostWireVersion(), null)));
    assertFalse(UpdateManager.isFrostWireOld(update("0.0.1", null)));
    assertFalse(UpdateManager.isFrostWireOld(update(null, null)));
    assertFalse(UpdateManager.isFrostWireOld(update("seven", null)), "unreadable means not old");
    assertFalse(UpdateManager.isFrostWireOld(update("7.1", null)), "too few parts");
  }

  @Test
  void aNewerMajorOrReleaseNumberIsNewerEvenWithALowerServiceNumber() {
    String[] parts = FrostWireUtils.getFrostWireVersion().split("\\.");
    int major = Integer.parseInt(parts[0]);
    int release = Integer.parseInt(parts[1]);
    assertTrue(UpdateManager.isFrostWireOld(update((major + 1) + ".0.0", null)));
    assertTrue(UpdateManager.isFrostWireOld(update(major + "." + (release + 1) + ".0", null)));
    assertFalse(UpdateManager.isFrostWireOld(update((major - 1) + ".99.99", null)));
  }

  @Test
  void anUnreadableBuildFallsBackToTheVersion() {
    assertTrue(UpdateManager.isFrostWireOld(update("999.0.0", "abc")));
    assertFalse(UpdateManager.isFrostWireOld(update("0.0.1", "abc")));
  }
}
