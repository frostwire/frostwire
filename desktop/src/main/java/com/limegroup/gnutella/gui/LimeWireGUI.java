package com.limegroup.gnutella.gui;

import com.limegroup.gnutella.LimeWireCore;

/**
 * Holder of the GUI-side singletons: the core and the factory of {@code LocalClientInfo} objects
 * used by bug reports. Reached through {@code LimeWireGUIModule#getLimeWireGUI()}.
 */
public class LimeWireGUI {
  private static LimeWireGUI INSTANCE;
  private final LimeWireCore limewireCore;
  private final LocalClientInfoFactory localClientInfoFactory;

  private LimeWireGUI() {
    limewireCore = LimeWireCore.instance();
    localClientInfoFactory = LocalClientInfoFactoryImpl.instance();
  }

  static LimeWireGUI instance() {
    if (INSTANCE == null) {
      INSTANCE = new LimeWireGUI();
    }
    return INSTANCE;
  }

  /**
   * Returns the shared {@code LimeWireCore} instance that this holder created when it was built.
   */
  public LimeWireCore getLimeWireCore() {
    return limewireCore;
  }

  /** Returns the factory that builds the client information attached to bug reports. */
  public LocalClientInfoFactory getLocalClientInfoFactory() {
    return localClientInfoFactory;
  }
}
