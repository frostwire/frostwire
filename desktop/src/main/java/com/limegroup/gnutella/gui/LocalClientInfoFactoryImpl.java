package com.limegroup.gnutella.gui;

import com.limegroup.gnutella.gui.bugs.LocalClientInfo;

/** A factory for creating LocalClientInfo objects. */
public class LocalClientInfoFactoryImpl implements LocalClientInfoFactory {
  private static LocalClientInfoFactoryImpl INSTANCE;

  private LocalClientInfoFactoryImpl() {}

  /** Returns the singleton, creating it on first call. The lazy creation is not synchronized. */
  public static LocalClientInfoFactoryImpl instance() {
    if (INSTANCE == null) {
      INSTANCE = new LocalClientInfoFactoryImpl();
    }
    return INSTANCE;
  }

  /* (non-Javadoc)
   * @see com.limegroup.gnutella.gui.LocalClientInfoFactory#createLocalClientInfo(java.lang.Throwable, java.lang.String, java.lang.String, boolean)
   */
  /**
   * Creates the client information for a bug report.
   *
   * @param bug the throwable that was caught
   * @param threadName the name of the thread on which it happened
   * @param detail extra text describing the context, may be null
   * @param fatal true when the application cannot continue after this error
   */
  public LocalClientInfo createLocalClientInfo(
      Throwable bug, String threadName, String detail, boolean fatal) {
    return new LocalClientInfo(bug, threadName, detail, fatal);
  }
}
