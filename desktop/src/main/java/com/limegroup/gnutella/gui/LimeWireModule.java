package com.limegroup.gnutella.gui;

/** The master LimeWire module. */
public class LimeWireModule {
  private static LimeWireModule INSTANCE;
  private final LimeWireGUIModule limeWireGUIModule;

  private LimeWireModule() {
    limeWireGUIModule = LimeWireGUIModule.instance();
  }

  /** Returns the singleton, creating it on first call. The lazy creation is not synchronized. */
  public static LimeWireModule instance() {
    if (INSTANCE == null) {
      INSTANCE = new LimeWireModule();
    }
    return INSTANCE;
  }

  /** Returns the GUI module singleton that was obtained when this module was created. */
  public LimeWireGUIModule getLimeWireGUIModule() {
    return limeWireGUIModule;
  }
}
