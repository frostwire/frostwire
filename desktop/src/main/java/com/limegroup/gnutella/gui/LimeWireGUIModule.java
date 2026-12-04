package com.limegroup.gnutella.gui;

/**
 * Singleton entry point to the GUI-side object graph, a hand-written replacement for the
 * dependency-injection module of the original LimeWire code base.
 */
public class LimeWireGUIModule {
  private static LimeWireGUIModule INSTANCE;

  private LimeWireGUIModule() {}

  /** Returns the singleton, creating it on first call. The lazy creation is not synchronized. */
  public static LimeWireGUIModule instance() {
    if (INSTANCE == null) {
      INSTANCE = new LimeWireGUIModule();
    }
    return INSTANCE;
  }

  /** Returns the {@link LimeWireGUI} singleton. */
  public LimeWireGUI getLimeWireGUI() {
    return LimeWireGUI.instance();
  }
}
