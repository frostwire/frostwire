/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.options;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import org.junit.jupiter.api.Test;

/**
 * Clicks that arrive after the Options dialog was disposed must be ignored: a tree click (#1594)
 * and an OK or Apply click (Icebase #687d12d4a0f9).
 */
class OptionsMediatorTest {

  @Test
  void selectingANodeAfterTheOptionsWereDisposedDoesNothing() {
    OptionsMediator mediator = OptionsMediator.instance();
    mediator.disposeOptions();
    assertDoesNotThrow(() -> mediator.handleSelection(new OptionsTreeNode("KEY", "Name")));
  }

  @Test
  void reinitializingAPaneAfterTheOptionsWereDisposedDoesNothing() {
    OptionsMediator mediator = OptionsMediator.instance();
    mediator.disposeOptions();
    assertDoesNotThrow(() -> mediator.reinitPane("KEY"));
  }

  @Test
  void applyingAfterTheOptionsWereDisposedDoesNothing() {
    OptionsMediator mediator = OptionsMediator.instance();
    mediator.disposeOptions();
    assertDoesNotThrow(mediator::applyOptions);
  }
}
