/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire;

import org.limewire.util.CommonUtils;

/** Desktop build-mode constants. */
public final class BuildConfig {
  /**
   * True when the app runs from Gradle or IntelliJ (a development run) instead of from an installed
   * build; evaluated once at class load from {@code CommonUtils}.
   */
  public static final boolean DEBUG =
      CommonUtils.isRunningFromGradle() || CommonUtils.isRunningFromIntelliJ();

  private BuildConfig() {}
}
