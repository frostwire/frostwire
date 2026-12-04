package com.limegroup.gnutella;

/**
 * Contains mostly all references to singletons within LimeWire. This class should only be used if
 * it is not possible to inject the correct values into what you're using. In most cases, it should
 * be possible to just get the injector and call injector.injectMembers(myObject), which is still a
 * superior option to retrieving the individual objects from this class.
 */
public class LimeWireCore {
  private static LimeWireCore INSTANCE;

  private LimeWireCore() {}

  /** Returns the shared facade, creating it on first use (not synchronized). */
  public static LimeWireCore instance() {
    if (INSTANCE == null) {
      INSTANCE = new LimeWireCore();
    }
    return INSTANCE;
  }

  /** Returns the process-wide download manager. */
  public DownloadManager getDownloadManager() {
    return LimeWireCoreModule.instance().getDownloadManager();
  }

  /** Returns the process-wide lifecycle manager used to start and shut the core down. */
  public LifecycleManager getLifecycleManager() {
    return LimeWireCoreModule.instance().getLifecycleManager();
  }

  /** Returns the local control channel, bound to the GUI's activity callback. */
  public ExternalControl getExternalControl() {
    return ExternalControl.instance(LimeWireCoreModule.instance().getActivityCallback());
  }

  /** Returns the glue that wires the core during startup. */
  public LimeCoreGlue getLimeCoreGlue() {
    return LimeCoreGlue.instance();
  }
}
