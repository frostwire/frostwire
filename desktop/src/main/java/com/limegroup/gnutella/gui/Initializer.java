/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.limegroup.gnutella.gui;

import com.frostwire.bittorrent.BTContext;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.gui.PerformanceMode;
import com.frostwire.gui.PerformanceSuggestion;
import com.frostwire.gui.bittorrent.TorrentNetworkChoice;
import com.frostwire.gui.theme.MacLogicalFonts;
import com.frostwire.gui.theme.ThemeFallbackNotice;
import com.frostwire.gui.theme.ThemeMediator;
import com.frostwire.search.OldCrawlCache;
import com.frostwire.search.relay.BTEngineListenerChain;
import com.frostwire.search.relay.BlockHeaderSource;
import com.frostwire.search.relay.CompositePeerDiscoverySource;
import com.frostwire.search.relay.DhtAdvertiser;
import com.frostwire.search.relay.DhtKarmaChainSource;
import com.frostwire.search.relay.DhtPeerDiscoverySource;
import com.frostwire.search.relay.HostCachePeerDiscoverySource;
import com.frostwire.search.relay.HostCacheTrackingProber;
import com.frostwire.search.relay.HttpBlockHeaderFetcher;
import com.frostwire.search.relay.IdentityKeys;
import com.frostwire.search.relay.IdentityRecordEnrichingProber;
import com.frostwire.search.relay.IdentityRecordPublisher;
import com.frostwire.search.relay.IndexAnnouncementPublisher;
import com.frostwire.search.relay.KarmaChainCommitScheduler;
import com.frostwire.search.relay.KarmaChainPublisher;
import com.frostwire.search.relay.KarmaChainTable;
import com.frostwire.search.relay.KarmaChainWriter;
import com.frostwire.search.relay.KarmaEndorsementTrigger;
import com.frostwire.search.relay.LanPeerBeacon;
import com.frostwire.search.relay.LocalIndex;
import com.frostwire.search.relay.LocalIndexTable;
import com.frostwire.search.relay.PeerDirectory;
import com.frostwire.search.relay.PeerDiscovery;
import com.frostwire.search.relay.PeerDiscoveryScheduler;
import com.frostwire.search.relay.PeerDiscoverySource;
import com.frostwire.search.relay.PeerKarmaCache;
import com.frostwire.search.relay.PeerProber;
import com.frostwire.search.relay.RelaySearchService;
import com.frostwire.search.relay.RemoteKarmaChainFetcher;
import com.frostwire.search.relay.RudpPeerProber;
import com.frostwire.search.relay.SharedTorrentIndexerInstaller;
import com.frostwire.search.relay.icebridge.IceBridgeHostCache;
import com.frostwire.search.relay.icebridge.client.IceBridgeClient;
import com.frostwire.search.relay.icebridge.client.IceBridgeProcessLauncher;
import com.frostwire.search.relay.icebridge.client.IceBridgeSearchTransport;
import com.frostwire.search.relay.icebridge.client.IncomingSearchRequestHandler;
import com.frostwire.search.relay.icebridge.client.PeerRegistrySync;
import com.frostwire.search.relay.icebridge.client.RelayPrograms;
import com.frostwire.service.ErrorService;
import com.frostwire.util.JdkWarmUp;
import com.frostwire.util.MacNativeLibraries;
import com.frostwire.util.OSUtils;
import com.frostwire.util.UserAgentGenerator;
import com.limegroup.gnutella.ExternalControl;
import com.limegroup.gnutella.LimeCoreGlue;
import com.limegroup.gnutella.LimeCoreGlue.InstallFailedException;
import com.limegroup.gnutella.LimeWireCore;
import com.limegroup.gnutella.gui.bugs.BugManager;
import com.limegroup.gnutella.gui.init.SetupManager;
import com.limegroup.gnutella.gui.notify.NotifyUserProxy;
import com.limegroup.gnutella.gui.options.panes.ipfilter.SavedIPFilter;
import com.limegroup.gnutella.gui.search.DistributedSearchEngineWire;
import com.limegroup.gnutella.gui.search.IceBridgeUrlHandler;
import com.limegroup.gnutella.gui.search.LocalSearchEngineWire;
import com.limegroup.gnutella.gui.search.NamedMediaType;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import com.limegroup.gnutella.settings.*;
import com.limegroup.gnutella.settings.ApplicationSettings;
import com.limegroup.gnutella.util.FrostWireUtils;
import com.limegroup.gnutella.util.MacOSXUtils;
import java.awt.*;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.function.Consumer;
import javax.swing.*;
import org.limewire.util.CodeLocation;
import org.limewire.util.CommonUtils;
import org.limewire.util.I18NConvert;
import org.limewire.util.NetworkUtils;

/** Initializes (creates, starts, & displays) the LimeWire Core & UI. */
final class Initializer {
  /** True if is running from a system startup. */
  private volatile boolean isStartup = false;

  private final java.util.List<AutoCloseable> relayResources = new java.util.ArrayList<>();
  private KarmaChainTable relayKarmaTable;
  private volatile DeferredRelayIdentity relayIdentity;
  private final DesktopRelayLifecycle relayLifecycle =
      new DesktopRelayLifecycle(this::closeRelayResources, this::closeRelayStore);

  Initializer() {}

  /**
   * Initializes all of the necessary application classes.
   *
   * <p>If this throws any exceptions, then LimeWire was not able to construct properly and must be
   * shut down.
   */
  void initialize(String[] args, Frame awtSplash) {
    // ** THE VERY BEGINNING -- DO NOT ADD THINGS BEFORE THIS **
    preinit();
    // Full or Lite for this session, decided here off the EDT (it may read the machine's memory)
    // and before the look and feel and the warm-up, which both depend on it.
    PerformanceMode.resolveAtStartup();
    // On this thread, before the splash window loads the look and feel's library on the EDT.
    MacNativeLibraries.loadFrom(CommonUtils.getUserSettingsDir());
    // Apply the theme the user chose last time (falls back to DEFAULT)
    // IMPORTANT: Due to the introduction of the new light theme and
    // internal changes in ThemeMediator.ThemeEnum, we need to perform some
    // migration for old theme names to prevent crashes
    String uiThemeValue = UISettings.UI_THEME.getValue();
    if (uiThemeValue.equals("DARK")) {
      uiThemeValue = "DARK_FLAT_LAF";
      UISettings.UI_THEME.setValue(uiThemeValue);
    } else if (uiThemeValue.equals("DARK_LAF")) {
      uiThemeValue = "DARK_FLAT_LAF";
      UISettings.UI_THEME.setValue(uiThemeValue);
    } else if (uiThemeValue.equals("LIGHT_LAF")) {
      uiThemeValue = "LIGHT_FLAT_LAF";
      UISettings.UI_THEME.setValue(uiThemeValue);
    }

    // Safely parse theme enum with fallback to DEFAULT to prevent crashes
    // when user has unknown theme names from newer/older versions
    ThemeMediator.ThemeEnum saved;
    try {
      saved = ThemeMediator.ThemeEnum.valueOf(uiThemeValue);
    } catch (IllegalArgumentException e) {
      // Unknown theme enum, fallback to DEFAULT and update settings
      saved = ThemeMediator.ThemeEnum.DEFAULT;
      UISettings.UI_THEME.setValue(saved.name());
    }
    System.out.println("Initializer.initialize() applying theme: " + saved);
    // On a Mac whose Lucida Grande font is missing or disabled the JDK has no logical fonts, and
    // the first text measured would crash (frostwire/frostwire#1484); rebuild them before the look
    // and feel and the splash use any font.
    MacLogicalFonts.repairIfMissing();
    ThemeMediator.loadThemeAtStartup(saved);
    // Pay the JDK's one-time costs (font files and character maps read from disk, HarfBuzz shaper
    // init, drag-and-drop cursors) off the EDT as soon as the look and feel's fonts are known; on
    // slow machines the first text measured on the EDT, the splash window's, stalled it for over 5
    // seconds when this started only after the splash was up.
    // Lite skips the warm-up's font sweep after the main window shows (frostwire/frostwire#1555).
    JdkWarmUp.startInBackground(
        EarlyWindowText::sample,
        PerformanceMode::warmUpJdkStepsFinished,
        !PerformanceMode.isLite());
    // Various startup tasks...
    // System.out.println("Initializer.initialize() setup callbacks and listeners");
    setupCallbacksAndListeners();
    validateStartup(args);
    // Creates LimeWire itself.
    // System.out.println("Initializer.initialize() create Limewire");
    LimeWireGUI limewireGUI = createLimeWire();
    LimeWireCore limeWireCore = limewireGUI.getLimeWireCore();
    // Various tasks that can be done after core is glued & started.
    // System.out.println("Initializer.initialize() glue core");
    glueCore(limeWireCore);
    // Validate any arguments or properties outside of the LW environment.
    // System.out.println("Initializer.initialize() run external checks");
    runExternalChecks(limeWireCore, args);
    // External requests can show Transfers before initializeEarlyUI runs. Prepare both the toolbar
    // and the table on this thread before the server can dispatch showDownloads to the EDT.
    DesktopGlyph.preload();
    ResourceManager.preloadTransferRendererImages();
    limeWireCore.getExternalControl().startServer();
    // Starts some system monitoring for deadlocks.
    // System.out.println("Initializer.initialize() monitor deadlocks");
    DeadlockSupport.startDeadlockMonitoring();
    // stopwatch.resetAndLog("Start deadlock monitor");
    // Installs properties & resources.
    // System.out.println("Initializer.initialize() install properties");
    installProperties();
    installResources();
    // Construct the SetupManager, which may or may not be shown.
    final SetupManager setupManager = new SetupManager();
    // stopwatch.resetAndLog("construct SetupManager");
    // Move from the AWT splash to the Swing splash & start early core.
    // System.out.println("Initializer.initialize() switch splashes");
    switchSplashes(awtSplash);
    startEarlyCore(limeWireCore);
    // Initialize early UI components, display the setup manager (if necessary),
    // and ensure the save directory is valid.
    // System.out.println("Initializer.initialize() init early UI");
    initializeEarlyUI();
    startSetupManager(setupManager);
    startBittorrentCore();
    // Before the UI, so the first search doesn't build the engine list on the EDT (#1573).
    com.limegroup.gnutella.gui.search.DesktopSearchEngines.prepare(
        DesktopParallelExecutor::execute);
    com.frostwire.mcp.desktop.MCPStartupHook.initialize();
    // Load the UI, system tray & notification handlers,
    // and hide the splash screen & display the UI.
    // System.out.println("Initializer.initialize() load UI");
    loadUI();
    loadTrayAndNotifications();
    hideSplashAndShowUI();
    // Initialize late tasks, like Icon initialization & install listeners.
    loadLateTasksForUI();
    // Start the core & run any queued control requests, and load DAAP.
    // System.out.println("Initializer.initialize() start core");
    prepareRelayStack();
    IceBridgeUrlHandler.register();
    startCore(limeWireCore);
    runQueuedRequests(limeWireCore);
    if (OSUtils.isMacOSX()) {
      MacEventHandler.instance();
    }
    // Run any after-init tasks.
    postinit();
    // Last of all, and never before: the identity is mined in the background only once the UI is
    // up and the saved downloads are loaded (frostwire/frostwire#1534).
    startRelayIdentityLoading();
    showThemeFallbackNotice();
  }

  /**
   * After the main window is up, tells the user once that their theme could not be loaded and the
   * default one is running (frostwire/frostwire#1576). Queued after startup, never on the way to
   * the window; shows nothing when no fallback happened.
   */
  private void showThemeFallbackNotice() {
    String message = ThemeFallbackNotice.takeMessage();
    if (message == null) {
      return;
    }
    GUIMediator.safeInvokeLater(
        () -> {
          if (GUIMediator.isConstructed()) {
            GUIMediator.instance().getStatusLine().showThemeFallbackNotice(message);
          }
        });
  }

  /** Initializes the very early things. */
  /*
   * DO NOT CHANGE THIS WITHOUT KNOWING WHAT YOU'RE DOING.
   * PREINSTALL MUST BE DONE BEFORE ANYTHING ELSE IS REFERENCED.
   * (Because it sets the preference directory in CommonUtils.)
   */
  private void preinit() {
    // Make sure the settings directory is set.
    try {
      LimeCoreGlue.preinstall();
    } catch (InstallFailedException ife) {
      failPreferencesPermissions();
    }
  }

  /** Installs all callbacks & listeners. */
  private void setupCallbacksAndListeners() {
    CrashReportSpooler.start();
    LivePresenceHeartbeat.start();
    // In Full, a session that keeps freezing suggests Lite in the status bar (#1555).
    PerformanceSuggestion.install(
        ApplicationSettings.PERFORMANCE_SUGGESTION_DISMISSED::getValue,
        () ->
            GUIMediator.safeInvokeLater(
                () -> {
                  if (GUIMediator.isConstructed()) {
                    GUIMediator.instance().getStatusLine().showPerformanceNotice();
                  }
                }));
    // Set the error handler so we can receive core errors.
    ErrorService.setErrorCallback(new ErrorHandler());
    // Set the messaging handler so we can receive core messages
    com.frostwire.service.MessageService.setCallback(new MessageHandler());
    // Set the default event error handler so we can receive uncaught
    // AWT errors.
    DefaultErrorCatcher.install();
  }

  /**
   * Ensures this should continue running, by checking for expiration failures or startup settings.
   */
  private void validateStartup(String[] args) {
    // Yield so any other events can be run to determine
    // startup status, but only if we're going to possibly
    // be starting...
    if (StartupSettings.RUN_ON_STARTUP.getValue()) {
      Thread.yield();
    }
    if (OSUtils.isMacOSX()) {
      try {
        MacOSXUtils.setLoginStatus(StartupSettings.RUN_ON_STARTUP.getValue());
      } catch (Throwable ignored) {
        ignored.printStackTrace();
      }
    }
    if (args.length >= 1 && "-startup".equals(args[0])) isStartup = true;
    if (isStartup) {
      // if the user doesn't want to start on system startup, exit the
      // JVM immediately
      if (!StartupSettings.RUN_ON_STARTUP.getValue()) System.exit(0);
    }
  }

  /** Wires together LimeWire. */
  private LimeWireGUI createLimeWire() {
    return LimeWireModule.instance().getLimeWireGUIModule().getLimeWireGUI();
  }

  /** Wires together remaining non-Guiced pieces. */
  private void glueCore(LimeWireCore limeWireCore) {
    limeWireCore.getLimeCoreGlue().install();
  }

  /**
   * Initializes any code that is dependent on external controls. Specifically, MacEventHandler on
   * OS X, ensuring that multiple LimeWire's can't run at once, and processing any arguments that
   * were passed to LimeWire.
   */
  private void runExternalChecks(LimeWireCore limeWireCore, String[] args) {
    ExternalControl externalControl = limeWireCore.getExternalControl();
    // Test for preexisting FrostWire and pass it a magnet URL if one
    // has been passed in.
    if (args.length > 0 && !args[0].equals("-startup")) {
      String arg = externalControl.preprocessArgs(args);
      externalControl.checkForActiveFrostWire(arg);
      externalControl.enqueueControlRequest(arg);
    } else if (!StartupSettings.ALLOW_MULTIPLE_INSTANCES.getValue()) {
      // if we don't want multiple instances, we need to check if
      // frostwire is already active.
      externalControl.checkForActiveFrostWire();
    }
  }

  /** Installs any system properties. */
  private void installProperties() {
    System.setProperty("http.agent", UserAgentGenerator.getUserAgent());
    if (OSUtils.isMacOSX()) {
      System.setProperty("apple.laf.useScreenMenuBar", "true");
    }
  }

  /** Sets up ResourceManager. */
  private void installResources() {
    GUIMediator.safeInvokeAndWait(ResourceManager::instance);
  }

  /** Starts any early core-related functionality. */
  private void startEarlyCore(LimeWireCore limeWireCore) {
    // Add this running program to the Windows Firewall Exceptions list
    boolean inFirewallException = FirewallUtils.addToFirewall();
    // stopwatch.resetAndLog("add firewall exception");
    if (!inFirewallException) {
      limeWireCore.getLifecycleManager().loadBackgroundTasks();
      // stopwatch.resetAndLog("load background tasks");
    }
  }

  /** Switches from the AWT splash to the Swing splash. */
  private void switchSplashes(Frame awtSplash) {
    if (!isStartup) {
      // Decode the splash image on this thread, not on the EDT while it builds the splash; a lookup
      // when the AWT splash already decoded it.
      Main.getChosenSplashImage();
      // The splash shows that image in an ImageIcon: initialize the class here too (#1323).
      JdkWarmUp.initializeSplashClasses();
    }
    try {
      GUIMediator.safeInvokeAndWait(
          () -> {
            // Show the splash screen if we're not starting automatically on
            // system startup
            if (!isStartup) {
              SplashWindow.instance().begin();
              // stopwatch.resetAndLog("begin splash window");
            }
          });
    } finally {
      // JdkWarmUp held its bulk app class loading until now so it did not compete with the EDT
      // building the splash.
      JdkWarmUp.splashShown();
    }
    if (awtSplash != null) {
      awtSplash.dispose();
      // stopwatch.resetAndLog("dispose AWT splash");
    }
  }

  /** Initializes any early UI tasks, such as HTML loading and the Bug Manager. */
  private void initializeEarlyUI() {
    // The six media-type icons first: PNGs decoded from the jar, off the EDT (#1616). The Library
    // tree and the search panel's SchemaBox (built with the first search tab) ask for the same six,
    // and this thread used to get to them only after the locales and the flag of every one of them:
    // on a 2-CPU machine the EDT reached the SchemaBox first and decoded the PNGs itself (Icebase
    // #7e027a9f130e and #e623f2f7e124, build 339).
    NamedMediaType.preloadLibraryIcons();
    // The executors that start a thread in their static initializer: start them here, not on the
    // EDT that first touches them, the setup wizard or the main window (frostwire/frostwire#1700).
    JdkWarmUp.initializeExecutorHolders();
    // Pre-load locales to avoid EDT violations when locales are later accessed on the EDT.
    // This must be done before SetupManager creates the LanguagePanel
    LanguageUtils.preloadLocales();
    // Pre-load flag images for all locales to avoid blocking the EDT during combo box layout
    LanguageFlagFactory.preloadFlags(LanguageUtils.getLocales(null));
    // Pre-load header button background images to avoid MediaTracker blocking the EDT during
    // MainFrame construction
    ApplicationHeader.preloadImages();
    // The settings groups whose static initializers touch the disk (the header's schema listener
    // initialized SearchSettings on the EDT, Icebase #362158dad9ae).
    JdkWarmUp.initializeSettingsGroups();
    // The animated GIF icons wait for the image fetcher thread too (the Transfers tab's seeding
    // spinner, the search tab's spinner), and the status bar's icons are first set from refreshes
    // on the EDT.
    ResourceManager.preloadStartupThemeImages();
    // Start the chooser's worker here, never on the EDT (#1411). On low-core Windows in Lite mode
    // it waits until the first main-window paint before asking the shell (#1552).
    ShellFolderWarmUp.prepareAtStartup();

    // Load up the HTML engine (DTD, default style sheet) on this thread: parsing the DTD for a
    // throwaway HTML label on the EDT stalled it for seconds on slow machines.
    GUIMediator.setSplashScreenString(I18n.tr("Loading HTML Engine..."));
    JdkWarmUp.loadHtmlEngine();
    // Initialize the bug manager
    BugManager.instance();
    // stopwatch.resetAndLog("BugManager instance");
  }

  /** Starts the SetupManager, if necessary. */
  private void startSetupManager(final SetupManager setupManager) {
    // Run through the initialization sequence -- this must always be
    // called before GUIMediator constructs the LibraryTree!
    // Decide the pages here: that reads files and the registry, which must not happen on the EDT.
    setupManager.decidePages();
    GUIMediator.safeInvokeAndWait(setupManager::createIfNeeded);
    // The wizard shows from a later EDT event; startup continues only once it has closed.
    setupManager.awaitClosed();
  }

  /** Loads the UI. */
  private void loadUI() {
    GUIMediator.setSplashScreenString(I18n.tr("Loading User Interface..."));
    // SearchMediator's executor, started here and not on the EDT (frostwire/frostwire#1700); it
    // waits for the wizard because its static strings are translated when it is initialized.
    JdkWarmUp.initializeTranslatedExecutorHolders();
    JdkWarmUp.initializeMainWindowHelpers();
    GUIMediator.safeInvokeAndWait(GUIMediator::instance);
    GUIMediator.setSplashScreenString(I18n.tr("Loading Core Components..."));
  }

  /** Loads the system tray & other notifications. */
  private void loadTrayAndNotifications() {
    loadTrayAndNotifications(
        () -> {
          NotifyUserProxy.instance();
          if (!ApplicationSettings.DISPLAY_TRAY_ICON.getValue())
            NotifyUserProxy.instance().hideTrayIcon();
        },
        SettingsWarningManager::checkSettingsLoadSaveFailure,
        GUIMediator::safeInvokeAndWait);
  }

  /**
   * Creates the user desktop notifier, which adds the tray icon, on the calling startup thread,
   * then runs {@code onEdt} on the EDT through {@code invokeAndWait}. Adding the tray icon is a
   * native toolkit call (SystemTray.add) that stalled the EDT at startup
   * (frostwire/frostwire#1369); AWT's tray classes are thread-safe. It must happen before the GUI
   * is made visible, otherwise the user can close it and not see the tray icon.
   */
  static void loadTrayAndNotifications(
      Runnable addTrayIcon, Runnable onEdt, Consumer<Runnable> invokeAndWait) {
    addTrayIcon.run();
    invokeAndWait.accept(onEdt);
  }

  /** Hides the splash screen and sets the UI for allowing viz. */
  private void hideSplashAndShowUI() {
    // Hide the splash screen and recycle its memory.
    if (!isStartup) {
      SplashWindow.instance().dispose();
    }
    GUIMediator.allowVisibility();
    // Make the GUI visible.
    if (!isStartup) {
      GUIMediator.setAppVisible(true);
    } else {
      GUIMediator.startupHidden();
    }
    GUIMediator.finishStartupRestore();
    // The warm-up loads every other fallback font file only now, under the JDK's global font lock
    // the EDT waited for while building the main window (#1544). setAppVisible shows the window
    // from an EDT event, which queues its revalidation and first paint: the second hop runs after
    // them.
    GUIMediator.safeInvokeLater(() -> SwingUtilities.invokeLater(JdkWarmUp::mainWindowShown));
  }

  /** Runs any late UI tasks, such as initializing Icons, I18n support. */
  private void loadLateTasksForUI() {
    // Initialize IconManager on the main thread to avoid EDT blocking.
    // IconManager constructor is lightweight (creates BasicFileIconController
    // and defers native icon loading via invokeLater).
    GUIMediator.setSplashScreenString(I18n.tr("Loading Icons..."));
    IconManager.instance();
    // The search tab's media-type buttons filter their icons; do it before the first search tab.
    DesktopParallelExecutor.execute(com.limegroup.gnutella.gui.search.SchemaBox::prepareIcons);
    // The first date cell builds the date format for the app's language; do that off the EDT.
    DesktopParallelExecutor.execute(GUIUtils::warmUpDateTimeFormat);
    // The file choosers start in the last directory; find out off the EDT that it still exists.
    DesktopParallelExecutor.execute(FileChooserHandler::getLastInputDirectory);
    DesktopParallelExecutor.execute(() -> deleteOldCrawlCache(CommonUtils.getUserSettingsDir()));
    GUIMediator.safeInvokeAndWait(
        () -> {
          GUIMediator.setSplashScreenString(I18n.tr("Loading Internationalization Support..."));
        });
    I18NConvert.instance();
  }

  /**
   * Deletes the databases in which older versions kept a search cache that no search used, up to
   * 250 MB. Works on the disk, so call it off the EDT.
   */
  static void deleteOldCrawlCache(File userSettingsDir) {
    File databases = ApplicationSettings.APP_DATABASES_PATH.getValue();
    OldCrawlCache.delete(
        new File(databases, "crawldb.1"),
        new File(databases, "crawldb.2"),
        new File(userSettingsDir, "crawldb"));
  }

  /** Starts the core. */
  private void startCore(LimeWireCore limeWireCore) {
    // Start the backend threads.  Note that the GUI is not yet visible,
    // but it needs to be constructed at this point
    limeWireCore.getLifecycleManager().start();
    // Instruct the gui to perform tasks that can only be performed
    // after the backend has been constructed.
    GUIMediator.instance().coreInitialized();
    GUIMediator.setSplashScreenString(I18n.tr("Loading Old Downloads..."));
    limeWireCore.getDownloadManager().loadSavedDownloadsAndScheduleWriting();
  }

  /**
   * Opens the local index. The identity is NOT loaded here: on a first run it is mined, which takes
   * minutes on a single-CPU computer, so {@link #startRelayIdentityLoading()} does it after startup
   * is over (frostwire/frostwire#1534). Saved downloads are restored without the torrent indexer;
   * once the identity is ready {@link #installRelayWithIdentity} installs it and re-indexes them.
   */
  private void prepareRelayStack() {
    com.frostwire.util.Logger relayLog = com.frostwire.util.Logger.getLogger(Initializer.class);
    try {
      File homeDir =
          com.frostwire.search.relay.RelayConstants.relayHomeDir(CommonUtils.getUserSettingsDir());
      relayLog.info("Relay stack home dir: " + homeDir.getAbsolutePath());

      // 1. Open the local torrent index (SQLite + FTS5).
      File dbFile = KarmaChainTable.defaultDbFile(CommonUtils.getUserSettingsDir());
      relayLog.info("Opening local index at: " + dbFile.getAbsolutePath());
      LocalIndexTable localIndex = LocalIndexTable.open(dbFile);
      relayLog.info("Local index opened, size=" + localIndex.size());
      LocalSearchEngineWire.setIndex(localIndex);

      // 2. The node's Ed25519 / X25519 identity, loaded or mined once startup is over.
      File identityFile =
          com.frostwire.search.relay.RelayConstants.identityFile(CommonUtils.getUserSettingsDir());
      relayLog.info("Identity will be loaded from: " + identityFile.getAbsolutePath());
      relayIdentity =
          new DeferredRelayIdentity(
              () -> IdentityKeys.loadOrCreate(identityFile),
              identity -> installRelayWithIdentity(localIndex, identity),
              () -> {
                com.frostwire.util.WarmUpProgress.Snapshot warmUp =
                    com.frostwire.util.JdkWarmUp.progress();
                return warmUp == null || warmUp.done();
              },
              DeferredRelayIdentity.MAX_WARM_UP_WAIT_MS);
    } catch (Exception e) {
      relayLog.warn("Failed to prepare local index; distributed search disabled", e);
    }
  }

  /** Starts loading the identity in the background; call only when startup is over. */
  private void startRelayIdentityLoading() {
    DeferredRelayIdentity pending = relayIdentity;
    if (pending != null) {
      pending.startAfterStartup();
    }
  }

  /**
   * Runs on the identity thread when the identity is ready: installs the auto-indexer, indexes the
   * downloads restored before it existed, and starts the public relay services on a worker.
   */
  private void installRelayWithIdentity(LocalIndex localIndex, IdentityKeys identity) {
    com.frostwire.util.Logger relayLog = com.frostwire.util.Logger.getLogger(Initializer.class);
    relayLog.info("Identity ready, nodeId=" + com.frostwire.util.Hex.encode(identity.nodeId()));
    BTEngine btEngine = BTEngine.getInstance();
    com.frostwire.search.relay.SharedTorrentIndexer indexer =
        SharedTorrentIndexerInstaller.install(
            btEngine, localIndex, identity, LocalSearchEngineWire::indexChanged);
    relayLog.info("SharedTorrentIndexer installed");
    try {
      // Saved downloads were restored before the indexer existed, so their downloadAdded events
      // were missed.
      indexer.indexExisting(com.frostwire.mcp.desktop.adapters.TransferAdapter.getAllDownloads());
    } catch (Throwable t) {
      relayLog.warn("Could not index the restored downloads; new ones are still indexed", t);
    }
    try {
      DesktopParallelExecutor.execute(
          () -> startRelayParticipation(() -> startRelayServices(localIndex, identity)));
    } catch (java.util.concurrent.RejectedExecutionException e) {
      relayLog.warn("Relay startup rejected; distributed search disabled", e);
    }
  }

  static void startRelayParticipation(Runnable start) {
    if (!SearchEnginesSettings.ICEBRIDGE_ENABLED.getValue()) {
      com.frostwire.util.Logger.getLogger(Initializer.class)
          .info("Public relay participation disabled via settings; local index remains available");
      return;
    }
    start.run();
  }

  private void startRelayServices(LocalIndex localIndex, IdentityKeys identity) {
    com.frostwire.util.Logger relayLog = com.frostwire.util.Logger.getLogger(Initializer.class);
    try {
      if (!relayLifecycle.beginStartup(LimeWireCore.instance().getLifecycleManager())) {
        return;
      }
    } catch (RuntimeException e) {
      relayLog.warn("Relay startup refused because shutdown ownership could not be registered", e);
      return;
    }
    try {
      Runtime.getRuntime()
          .addShutdownHook(
              new Thread(
                  () -> {
                    stopRelayServices();
                    try {
                      if (!relayLifecycle.awaitDisposed(5, java.util.concurrent.TimeUnit.SECONDS)) {
                        relayLog.warn(
                            "Relay shutdown still draining; borrowed store has not been disposed");
                      }
                    } catch (InterruptedException e) {
                      Thread.currentThread().interrupt();
                    }
                  },
                  "relay-shutdown"));
      File homeDir =
          com.frostwire.search.relay.RelayConstants.relayHomeDir(CommonUtils.getUserSettingsDir());
      File dbFile = KarmaChainTable.defaultDbFile(CommonUtils.getUserSettingsDir());
      BTEngine btEngine = BTEngine.getInstance();
      if (!relayLifecycle.getAsBoolean()) return;

      // 4. Open the karma chain table and wire download-completion
      //    endorsements to a Bitcoin-anchored chain.
      KarmaChainTable karmaTable = KarmaChainTable.open(dbFile);
      relayKarmaTable = karmaTable;
      if (!relayLifecycle.getAsBoolean()) return;
      File bitcoinCacheDir =
          new File(homeDir, com.frostwire.search.relay.RelayConstants.BITCOIN_HEADER_CACHE_DIR);
      BlockHeaderSource blockSource = new HttpBlockHeaderFetcher(bitcoinCacheDir);
      KarmaChainWriter karmaWriter =
          new KarmaChainWriter(identity, blockSource, karmaTable, relayLifecycle);
      relayLifecycle.own(karmaWriter, karmaWriter::awaitStopped);
      com.limegroup.gnutella.gui.search.DesktopSearchEngines.distributed()
          .karmaChainWriter(karmaWriter);
      relayResources.add(
          () ->
              com.limegroup.gnutella.gui.search.DesktopSearchEngines.distributed()
                  .karmaChainWriter(null));
      if (!relayLifecycle.getAsBoolean()) return;
      KarmaEndorsementTrigger endorsementTrigger =
          new KarmaEndorsementTrigger(
              com.frostwire.search.relay.IdentityLifecycle.ownEd25519Keys(
                  identity,
                  com.frostwire.search.relay.RelayConstants.identityFile(
                      CommonUtils.getUserSettingsDir())),
              karmaWriter,
              relayLifecycle);
      relayLifecycle.own(endorsementTrigger, endorsementTrigger::awaitStopped);
      BTEngineListenerChain.install(btEngine, endorsementTrigger);
      relayResources.add(() -> BTEngineListenerChain.remove(btEngine, endorsementTrigger));
      if (!relayLifecycle.getAsBoolean()) return;

      // 5. Start the periodic commit-and-publish scheduler so the
      //    chain advances and stays visible to peers even when no
      //    downloads are happening.
      KarmaChainPublisher karmaPublisher = new KarmaChainPublisher(karmaWriter, identity);
      KarmaChainCommitScheduler karmaScheduler =
          new KarmaChainCommitScheduler(
              karmaWriter,
              karmaPublisher,
              com.frostwire.search.relay.RelayConstants.KARMA_COMMIT_INTERVAL_SEC,
              () -> btEngine,
              relayLifecycle);
      relayLifecycle.own(karmaScheduler, karmaScheduler::awaitStopped);
      karmaScheduler.start();
      if (!relayLifecycle.getAsBoolean()) return;

      // 6. Wire the karma cache into the LOCAL search engine so
      //    user searches can weight results by the publisher's karma.
      RemoteKarmaChainFetcher karmaFetcher =
          new RemoteKarmaChainFetcher(
              new DhtKarmaChainSource(btEngine),
              new com.frostwire.search.relay.TipCachingBlockHeaderSource(blockSource));
      PeerKarmaCache karmaCache = new PeerKarmaCache(karmaFetcher);
      relayResources.add(karmaCache);
      // Received karma (#1417): this node's own chain, clock, index and first sightings.
      karmaCache.trackLocalNode(identity.ed25519PubRaw(), karmaWriter, localIndex, homeDir);
      LocalSearchEngineWire.setKarmaCache(karmaCache);
      relayResources.add(() -> LocalSearchEngineWire.setKarmaCache(null));
      if (!relayLifecycle.getAsBoolean()) return;

      // Construct the shared directory before discovery. Public listeners and
      // announcements wait until the IceBridge child's effective UDP port is known.
      PeerDirectory directory = new PeerDirectory(karmaCache);

      // Peer discovery needs the IceBridge daemon (candidates are verified with the rUDP identity
      // handshake), so it starts in startIceBridgeSearch once the daemon is healthy.

      // Log IceBridge configuration (from settings) early. This shows what will be used
      // for any IceBridge child process launched this session. Env vars can still override.
      logIceBridgeConfiguration();

      // 11. Launch the local IceBridge daemon (or connect to remote), create the search
      //     transport, and wire the DISTRIBUTED search engine so the
      //     user can search both the local index and authenticated
      //     peers from the normal Search UI.
      startIceBridgeSearch(localIndex, directory, identity, relayLog);
    } catch (Throwable e) {
      // Non-fatal: the relay stack is optional; the app can run without it.
      relayLog.warn("Failed to start relay stack; distributed search disabled", e);
      stopRelayServices();
    } finally {
      relayLifecycle.finishStartup();
    }
  }

  private void stopRelayServices() {
    relayLifecycle.close();
  }

  /** Called only on the cleanup worker, after startup has relinquished resource ownership. */
  private void closeRelayResources() {
    for (int i = relayResources.size() - 1; i >= 0; i--) {
      try {
        relayResources.get(i).close();
      } catch (Exception e) {
        com.frostwire.util.Logger.getLogger(Initializer.class)
            .warn("Failed to close relay resource", e);
      }
    }
    relayResources.clear();
  }

  private void closeRelayStore() {
    if (relayKarmaTable != null) {
      relayKarmaTable.close();
      relayKarmaTable = null;
    }
  }

  /**
   * Logs the current IceBridge configuration from settings (and notes env override potential).
   * Called on startup.
   */
  private static void logIceBridgeConfiguration() {
    com.frostwire.util.Logger log = com.frostwire.util.Logger.getLogger(Initializer.class);
    log.info("=== IceBridge Configuration ===");
    log.info(
        "  ICEBRIDGE_ENABLED             = " + SearchEnginesSettings.ICEBRIDGE_ENABLED.getValue());
    log.info(
        "  ICEBRIDGE_USE_RUST_RELAY      = "
            + SearchEnginesSettings.ICEBRIDGE_USE_RUST_RELAY.getValue());
    log.info(
        "  ICEBRIDGE_USE_REMOTE          = "
            + SearchEnginesSettings.ICEBRIDGE_USE_REMOTE.getValue());
    log.info(
        "  ICEBRIDGE_REMOTE_URL          = "
            + SearchEnginesSettings.ICEBRIDGE_REMOTE_URL.getValue());
    boolean hasRemoteToken =
        !SearchEnginesSettings.ICEBRIDGE_REMOTE_AUTH_TOKEN.getValue().isEmpty();
    log.info("  ICEBRIDGE_REMOTE_AUTH_TOKEN   = " + (hasRemoteToken ? "[set]" : "(empty)"));
    log.info(
        "  ICEBRIDGE_BIND_HOST           = "
            + SearchEnginesSettings.ICEBRIDGE_BIND_HOST.getValue());
    log.info(
        "  ICEBRIDGE_RUDP_PORT           = "
            + SearchEnginesSettings.ICEBRIDGE_RUDP_PORT.getValue());
    log.info(
        "  ICEBRIDGE_ROLE                = " + SearchEnginesSettings.ICEBRIDGE_ROLE.getValue());
    log.info(
        "  ICEBRIDGE_CONTROL_HTTP_PORT   = "
            + SearchEnginesSettings.ICEBRIDGE_CONTROL_HTTP_PORT.getValue());
    log.info("  (Env vars ICEBRIDGE_* can override some of the above at process launch time)");
    log.info("===============================");
  }

  /**
   * Launch the local IceBridge daemon as a subprocess, create the {@link
   * com.frostwire.search.relay.DistributedSearchTransport} that bridges the daemon's HTTP control
   * API to the search engine, register an incoming-request handler so remote peers can search our
   * index, and wire everything into the DISTRIBUTED search engine.
   *
   * <p>If no relay program is found or none of them works, the DISTRIBUTED engine is left un-wired
   * (not ready). Local search remains available; public services are rolled back.
   */
  private void startIceBridgeSearch(
      LocalIndex localIndex,
      PeerDirectory directory,
      IdentityKeys identity,
      com.frostwire.util.Logger relayLog) {
    boolean started = false;
    try {
      if (!relayLifecycle.getAsBoolean()) return;
      IceBridgeClient client;

      // Settings take precedence; env vars allow advanced override (e.g. testing).
      boolean useRemote = SearchEnginesSettings.ICEBRIDGE_USE_REMOTE.getValue();
      String remoteUrl = System.getenv("ICEBRIDGE_REMOTE_URL");
      if (remoteUrl == null || remoteUrl.isEmpty()) {
        remoteUrl = SearchEnginesSettings.ICEBRIDGE_REMOTE_URL.getValue();
      }
      String token = System.getenv("ICEBRIDGE_AUTH_TOKEN");
      if (token == null || token.isEmpty()) {
        token = SearchEnginesSettings.ICEBRIDGE_REMOTE_AUTH_TOKEN.getValue();
      }

      int effectiveRudpPort =
          IceBridgeStartup.requestedPort(
              SearchEnginesSettings.ICEBRIDGE_RUDP_PORT.getValue(),
              System.getenv("ICEBRIDGE_RUDP_PORT"));

      if (useRemote && remoteUrl != null && !remoteUrl.isEmpty()) {
        // Support talking directly to a remote IceBridge relay (e.g. standalone launched
        // separately).
        // Desktop will use the remote as its IceBridge backend instead of forking a local daemon.
        client = new IceBridgeClient(remoteUrl);
        relayResources.add(client);
        if (token != null && !token.isEmpty()) {
          client.setAuthToken(token);
        }
        // In remote mode the backend, not this process, owns the UDP socket.
        // Prefer its reported endpoint; retain a configured hint for older backends.
        int remoteBoundPort = client.rudpPort(5_000);
        if (remoteBoundPort > 0) {
          effectiveRudpPort = remoteBoundPort;
        }
        relayLog.info("Using remote IceBridge at " + remoteUrl + " (no local subprocess)");
        relayLog.info(
            "  (remote auth token "
                + (token != null && !token.isEmpty() ? "provided" : "not set")
                + ")");
        // Assume user ensures the remote is healthy.
      } else {
        RelayPrograms programs = resolveRelayPrograms(relayLog);
        if (programs.toRun().isEmpty()) {
          relayLog.warn(
              "IceBridge jar not found; distributed search disabled. "
                  + "Run ./gradlew icebridgeJar to build it.");
          return;
        }

        // Share the relay identity with the IceBridge daemon so that
        // the Ed25519 pubkey used for DHT discovery is the same one
        // the daemon uses for rUDP routing.
        File identityFile =
            com.frostwire.search.relay.RelayConstants.identityFile(
                CommonUtils.getUserSettingsDir());

        String bindHost = SearchEnginesSettings.ICEBRIDGE_BIND_HOST.getValue();

        // Respect role from settings
        String role = SearchEnginesSettings.ICEBRIDGE_ROLE.getValue();
        if (role == null || role.isEmpty()) role = "BOTH";

        IceBridgeProcessLauncher launcher =
            new IceBridgeProcessLauncher(
                // relayPort=0: peers are verified over rUDP, the daemon opens no TCP port.
                programs, identityFile, 0, effectiveRudpPort, 0, role, bindHost);
        relayResources.add(launcher);
        effectiveRudpPort =
            IceBridgeStartup.startLocal(
                () -> launcher.startAndAwaitHealthy(15_000, relayLifecycle),
                launcher::rudpPort,
                relayLifecycle);
        if (effectiveRudpPort == 0) {
          relayLog.warn(
              "IceBridge daemon did not become healthy in time; distributed search disabled");
          return;
        }
        if (!relayLifecycle.getAsBoolean()) return;
        relayLog.info("IceBridge daemon (local child) started:");
        relayLog.info("  controlPort=" + launcher.controlPort() + " (auto-assigned)");
        relayLog.info("  rudpPort=" + launcher.rudpPort());
        relayLog.info("  bindHost=" + bindHost + " role=" + role);

        client = launcher.client();

        // Core feature: distributed search/TORRENT_FETCH must still work hours
        // after launch. If the child dies or
        // stops answering /health, the supervisor respawns it — no app restart.
        launcher.startSupervision(10_000);
      }

      // Subscribe to our identity queue before the first poll in both local and remote mode.
      client.setOwnPub(identity.ed25519PubRaw());
      if (!relayLifecycle.getAsBoolean()) return;
      IceBridgeSearchTransport transport = new IceBridgeSearchTransport(client);
      relayResources.add(transport);
      // Attach pipeline metrics so poll/drain saturation and rejected work are visible
      // through the MCP relay metrics tool.
      com.frostwire.search.relay.icebridge.IceBridgeMetrics transportMetrics =
          new com.frostwire.search.relay.icebridge.IceBridgeMetrics();
      transport.setMetrics(transportMetrics);
      com.limegroup.gnutella.gui.search.DesktopSearchEngines.distributed()
          .transportMetrics(transportMetrics);

      // Register an incoming-request handler so remote peers can
      // search our local index through IceBridge.
      RelaySearchService searchService =
          new RelaySearchService(
              localIndex,
              identity,
              com.frostwire.gui.bittorrent.BtTransferShareVisibility.INSTANCE);
      searchService.setSeederEndpointProvider(
          new com.frostwire.search.relay.LibtorrentSeederEndpointProvider());
      IncomingSearchRequestHandler incomingHandler =
          new IncomingSearchRequestHandler(
              transport,
              searchService,
              directory,
              identity,
              localIndex,
              com.frostwire.gui.bittorrent.BtTransferShareVisibility.INSTANCE);
      incomingHandler.setTorrentMetadataProvider(
          new com.frostwire.search.relay.LibtorrentTorrentMetadataProvider(
              com.frostwire.gui.bittorrent.BtTransferShareVisibility.INSTANCE));
      incomingHandler.setCatalogVisibilityPolicy(
          com.frostwire.gui.bittorrent.BtTransferShareVisibility.CATALOG);
      relayResources.add(incomingHandler::stop);
      // Expose the wiring to download paths (TORRENT_FETCH metadata requests).
      com.frostwire.search.relay.MeshRequestContext.init(transport, identity);
      relayResources.add(
          () -> {
            if (com.frostwire.search.relay.MeshRequestContext.transport() == transport) {
              com.frostwire.search.relay.MeshRequestContext.init(null, null);
            }
          });

      // Sync PeerDirectory ↔ IceBridge mesh: push verified peers, pull mesh
      // registry into directory (forwarder-first discovery), register self.
      String advertiseHost = System.getenv("ICEBRIDGE_ADVERTISE_HOST");
      if (advertiseHost == null || advertiseHost.isEmpty()) {
        advertiseHost = System.getProperty("frostwire.icebridge.advertiseHost", "");
      }
      if (advertiseHost == null || advertiseHost.isEmpty()) {
        advertiseHost =
            com.frostwire.search.relay.RelayConstants.RELAY_LISTEN_PORT > 0
                ? firstRoutableIPv4().orElse("127.0.0.1")
                : "127.0.0.1";
      }
      String roleStr = SearchEnginesSettings.ICEBRIDGE_ROLE.getValue();
      com.frostwire.search.relay.icebridge.IceBridgeConfig.Role syncRole =
          com.frostwire.search.relay.icebridge.IceBridgeConfig.Role.BOTH;
      try {
        if (roleStr != null && !roleStr.isEmpty()) {
          syncRole =
              com.frostwire.search.relay.icebridge.IceBridgeConfig.Role.valueOf(
                  roleStr.toUpperCase());
        }
      } catch (IllegalArgumentException ignored) {
      }
      com.frostwire.search.relay.icebridge.IceBridgeTopology.get().applyForRole(syncRole);
      // Gnutella leaf model: CLIENT answers from its local index but never forwards.
      incomingHandler.setForwardingEnabled(
          syncRole != com.frostwire.search.relay.icebridge.IceBridgeConfig.Role.CLIENT);
      // On by default: others can browse what this node seeds unless the user turned it off.
      incomingHandler.setPublicCatalogEnabled(
          SearchEnginesSettings.ICEBRIDGE_PUBLIC_CATALOG.getValue());
      if (!relayLifecycle.getAsBoolean()) return;
      incomingHandler.start();
      transport.start();
      if (!relayLifecycle.getAsBoolean()) return;
      // With no remote endpoint hint, retain directory synchronization without
      // registering a fictional self endpoint (PeerRegistrySync otherwise defaults to 6889).
      PeerRegistrySync peerSync =
          new PeerRegistrySync(
              client,
              directory,
              advertiseHost,
              effectiveRudpPort,
              effectiveRudpPort > 0 ? identity : null,
              syncRole,
              localIndex,
              relayLifecycle);
      relayResources.add(peerSync);
      relayResources.add(LocalSearchEngineWire.bindIndexDigest(peerSync, relayLifecycle));
      IceBridgeStartup.announce(
          effectiveRudpPort,
          relayLifecycle,
          port -> startDhtAdvertiser(BTEngine.getInstance(), identity, localIndex, port),
          port -> peerSync.start());
      if (!relayLifecycle.getAsBoolean()) return;
      if (effectiveRudpPort == 0) peerSync.start();
      startPeerDiscovery(directory, BTEngine.getInstance(), identity, client, effectiveRudpPort);
      if (!relayLifecycle.getAsBoolean()) return;
      relayLog.info(
          "PeerRegistrySync advertiseHost="
              + advertiseHost
              + " rudpPort="
              + effectiveRudpPort
              + " role="
              + syncRole);

      // Wire the DISTRIBUTED search engine.
      DistributedSearchEngineWire.wire(localIndex, directory, identity, transport);
      relayResources.add(() -> DistributedSearchEngineWire.unwire(transport));
      started = true;
      boolean usingRemote = useRemote && remoteUrl != null && !remoteUrl.isEmpty();
      relayLog.info(
          "Relay stack ready; Distributed search engine wired via IceBridge"
              + (usingRemote ? " (remote)" : " (local daemon)"));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      relayLog.warn("IceBridge startup interrupted; distributed search disabled", e);
    } catch (Throwable t) {
      relayLog.warn("Failed to start IceBridge; distributed search disabled", t);
    } finally {
      if (!started) {
        stopRelayServices();
      }
    }
  }

  /**
   * First routable, non-loopback, non-link-local IPv4 address of an active interface. Used to
   * advertise this node to the IceBridge mesh.
   *
   * <p>Deliberately avoids {@code InetAddress.getLocalHost()}: on Ubuntu/Debian the hostname is
   * mapped to 127.0.1.1 in /etc/hosts, so it would advertise an unreachable loopback endpoint.
   */
  private static java.util.Optional<String> firstRoutableIPv4() {
    java.util.Optional<String> defaultRoute = primaryOutboundIPv4();
    if (defaultRoute.isPresent()) {
      return defaultRoute;
    }
    try {
      java.util.Enumeration<java.net.NetworkInterface> nics =
          java.net.NetworkInterface.getNetworkInterfaces();
      while (nics != null && nics.hasMoreElements()) {
        java.net.NetworkInterface nic = nics.nextElement();
        if (!nic.isUp()
            || nic.isLoopback()
            || nic.isVirtual()
            || com.frostwire.util.NetworkAdvertising.isLikelyVirtualInterfaceName(nic.getName())) {
          continue;
        }
        java.util.Enumeration<java.net.InetAddress> addrs = nic.getInetAddresses();
        while (addrs.hasMoreElements()) {
          java.net.InetAddress addr = addrs.nextElement();
          if (addr instanceof java.net.Inet4Address
              && !addr.isLoopbackAddress()
              && !addr.isLinkLocalAddress()
              && !addr.isAnyLocalAddress()) {
            return java.util.Optional.of(addr.getHostAddress());
          }
        }
      }
    } catch (Exception ignored) {
      // fall through to loopback
    }
    return java.util.Optional.empty();
  }

  /**
   * IPv4 address the OS would use to reach the internet (the default route's source address).
   *
   * <p>This is the address peers can actually reach. Interface enumeration is unreliable on hosts
   * with virtual adapters (e.g. macOS UTM/VM bridges), where a bridge address can be listed first
   * and would be advertised to the mesh even though nothing outside that bridge can reach it.
   * Connecting a UDP socket performs no traffic; it only asks the OS to pick the route.
   */
  private static java.util.Optional<String> primaryOutboundIPv4() {
    try (java.net.DatagramSocket socket = new java.net.DatagramSocket()) {
      socket.connect(java.net.InetAddress.getByName("8.8.8.8"), 53);
      java.net.InetAddress local = socket.getLocalAddress();
      if (local instanceof java.net.Inet4Address
          && !local.isAnyLocalAddress()
          && !local.isLoopbackAddress()) {
        return java.util.Optional.of(local.getHostAddress());
      }
    } catch (Throwable ignored) {
      // no route / offline: caller falls back to enumeration
    }
    return java.util.Optional.empty();
  }

  /**
   * The relay programs of this FrostWire. A build from source names its Rust relay in the {@code
   * frostwire.icebridge.relay} system property or the {@code FROSTWIRE_ICEBRIDGE_RELAY} environment
   * variable.
   */
  private static RelayPrograms resolveRelayPrograms(com.frostwire.util.Logger relayLog) {
    boolean useRust = SearchEnginesSettings.ICEBRIDGE_USE_RUST_RELAY.getValue();
    File rust =
        RelayPrograms.rustFile(
            System.getProperty(
                "frostwire.icebridge.relay", System.getenv("FROSTWIRE_ICEBRIDGE_RELAY")),
            FrostWireUtils.getTellurideLauncherFile());
    if (useRust && rust == null) {
      relayLog.warn("No telluride program found, so no Rust relay beside it; using the jar");
    }
    return RelayPrograms.of(useRust, rust, resolveIceBridgeJar());
  }

  /**
   * Resolve the path to the IceBridge fat JAR.
   *
   * <p>Search order:
   *
   * <ol>
   *   <li>{@code frostwire.icebridge.jar} system property
   *   <li>{@code build/libs/icebridge.jar} relative to the working directory (dev mode)
   *   <li>{@code lib/icebridge.jar} beside the installed FrostWire JAR
   *   <li>{@code icebridge.jar} in the user settings directory (production fallback)
   * </ol>
   *
   * @return the jar file, or {@code null} if not found
   */
  private static File resolveIceBridgeJar() {
    String prop = System.getProperty("frostwire.icebridge.jar");
    if (prop != null && !prop.isEmpty()) {
      File f = new File(prop);
      if (f.isFile()) {
        return f;
      }
    }
    File devJar = new File("build/libs/icebridge.jar");
    if (devJar.isFile()) {
      return devJar;
    }
    Path application = CodeLocation.of(Initializer.class);
    // Null under an unusual class loader: fall through to the user settings location.
    if (application != null) {
      File installedJar = application.resolveSibling("icebridge.jar").toFile();
      if (installedJar.isFile()) {
        return installedJar;
      }
    }
    File prodJar = new File(CommonUtils.getUserSettingsDir(), "icebridge.jar");
    if (prodJar.isFile()) {
      return prodJar;
    }
    return null;
  }

  /**
   * Construct a DHT advertiser and start it on a daemon executor. The uTP port we advertise is the
   * rUDP port, and the relay listen port (configurable) so peers can find our TCP endpoint via BEP
   * 5 and our identity record via BEP 46.
   */
  private void startDhtAdvertiser(
      BTEngine btEngine, IdentityKeys identity, LocalIndex localIndex, int rudpPort) {
    try {
      if (!relayLifecycle.getAsBoolean()) return;
      long extraCaps =
          SearchEnginesSettings.ICEBRIDGE_PUBLIC_CATALOG.getValue()
              ? com.frostwire.search.relay.NodeCapabilities.PUBLIC_CATALOG
              : 0L;
      IdentityRecordPublisher publisher =
          new IdentityRecordPublisher(identity, rudpPort, rudpPort, "BOTH", extraCaps);
      IndexAnnouncementPublisher indexPublisher =
          com.frostwire.gui.bittorrent.BtTransferShareVisibility.INSTANCE.createCatalogPublisher(
              localIndex, identity);
      // More aggressive DHT announcements so relayers and peers are found faster.
      DhtAdvertiser advertiser =
          new DhtAdvertiser(
              publisher, indexPublisher, 30, () -> btEngine, true, false, relayLifecycle);
      relayLifecycle.own(advertiser, advertiser::awaitStopped);
      advertiser.start();
    } catch (Throwable t) {
      com.frostwire.util.Logger.getLogger(Initializer.class)
          .warn("Failed to start DHT advertiser; node will not be discoverable", t);
    }
  }

  /**
   * Start the peer discovery scheduler so we can find other FrostWire nodes through the DHT, the
   * local network and the host cache, verify each candidate {@code ip:udpPort} with the rUDP
   * identity handshake that the IceBridge daemon performs, and populate the local {@link
   * PeerDirectory}. No inbound TCP port is involved, so a peer that can be reached over UDP can be
   * found.
   */
  private void startPeerDiscovery(
      PeerDirectory directory,
      BTEngine btEngine,
      IdentityKeys ownIdentity,
      IceBridgeClient client,
      int rudpPort) {
    try {
      if (!relayLifecycle.getAsBoolean()) return;
      IceBridgeHostCache hostCache = IceBridgeHostCache.getInstance();
      PeerProber prober = new RudpPeerProber(client);
      // Settings "Refresh / Ping" verifies cached servers with the same handshake.
      hostCache.setPingProber(prober);
      relayResources.add(
          () -> {
            hostCache.setPingProber(null);
            // Writes are coalesced; persist this run's pings when the relay stops (worker thread).
            hostCache.flush();
          });
      DhtPeerDiscoverySource dhtSource = new DhtPeerDiscoverySource(btEngine);
      // A new peer's signed identity record tells us whether it is a forwarder; failed handshakes
      // count against the host cache so dead entries are evicted instead of retried forever.
      PeerProber trackedProber =
          new HostCacheTrackingProber(
              new IdentityRecordEnrichingProber(
                  prober, dhtSource, pub -> directory.get(pub).isEmpty()),
              hostCache);
      byte[] ownPub = ownIdentity.ed25519PubRaw();
      java.util.List<PeerDiscoverySource> sources = new ArrayList<>();
      // Known servers and the built-in seeds get a fast re-join path; the DHT discovers the rest.
      sources.add(new HostCachePeerDiscoverySource());
      if (rudpPort > 0) {
        // Computers on the same network cannot reach each other through the public address the DHT
        // knows (hairpin NAT), so they announce their rUDP port to the LAN directly.
        LanPeerBeacon lanBeacon = new LanPeerBeacon(rudpPort);
        lanBeacon.start();
        relayResources.add(lanBeacon);
        sources.add(lanBeacon);
      }
      sources.add(dhtSource);
      PeerDiscovery discovery =
          new PeerDiscovery(
              new CompositePeerDiscoverySource(sources), directory, trackedProber, ownPub);
      // Skip our own externally-visible endpoint (multi-homed hosts, VPN egress) the same way
      // Android skips the carrier-NAT hairpin.
      discovery.setSelfEndpoint(
          () -> {
            try {
              return btEngine != null ? btEngine.getExternalIp() : null;
            } catch (Throwable ignored) {
              return null;
            }
          },
          rudpPort);
      // Aggressive discovery for faster mesh formation and seeing relayers.
      PeerDiscoveryScheduler scheduler = new PeerDiscoveryScheduler(discovery, 30);
      relayResources.add(scheduler::stop);
      scheduler.start();
    } catch (Throwable t) {
      com.frostwire.util.Logger.getLogger(Initializer.class)
          .warn("Failed to start peer discovery; will not learn about other peers", t);
    }
  }

  private void startBittorrentCore() {
    SharingSettings.initTorrentDataDirSetting();
    SharingSettings.initTorrentsDirSetting();
    File homeDir =
        com.frostwire.search.relay.RelayConstants.relayHomeDir(CommonUtils.getUserSettingsDir());
    if (!homeDir.exists()) {
      homeDir.mkdirs();
    }
    // We don't save the port we use, just the range, and this is done in
    // RouterConfigurationPaneItem.
    // We use this range to select a random port every time we apply the settings.
    int randomPortInRange =
        NetworkUtils.getPortInRange(
            ConnectionSettings.MANUAL_PORT_RANGE.getValue(),
            ConnectionSettings.PORT_RANGE_0.getDefaultValue(),
            ConnectionSettings.PORT_RANGE_1.getDefaultValue(),
            ConnectionSettings.PORT_RANGE_0.getValue(),
            ConnectionSettings.PORT_RANGE_1.getValue());
    String iface =
        NetworkUtils.getLibtorrentFormattedNetworkInterface(
            ConnectionSettings.USE_CUSTOM_NETWORK_INTERFACE.getValue(),
            "0.0.0.0",
            ConnectionSettings.CUSTOM_INETADRESS_NO_PORT.getValue(),
            randomPortInRange);
    BTContext ctx = new BTContext();
    ctx.homeDir = homeDir;
    ctx.torrentsDir = SharingSettings.TORRENTS_DIR_SETTING.getValue();
    ctx.dataDir = SharingSettings.TORRENT_DATA_DIR_SETTING.getValue();
    ctx.interfaces = iface;
    ctx.retries = 10;
    ctx.enableDht = SharingSettings.ENABLE_DISTRIBUTED_HASH_TABLE.getValue();
    // I2P Configuration
    ctx.i2pEnabled = ConnectionSettings.I2P_ENABLED.getValue();
    ctx.i2pHostname = ConnectionSettings.I2P_HOSTNAME.getValue();
    ctx.i2pPort = ConnectionSettings.I2P_PORT.getValue();
    ctx.i2pAllowMixed = ConnectionSettings.I2P_ALLOW_MIXED.getValue();
    // Asked at every add, so a change in Options > I2P applies to the next torrent
    ctx.newTorrentNetworkMode = TorrentNetworkChoice::newTorrentDefault;
    ctx.i2pInboundQuantity = ConnectionSettings.I2P_INBOUND_QUANTITY.getValue();
    ctx.i2pOutboundQuantity = ConnectionSettings.I2P_OUTBOUND_QUANTITY.getValue();
    ctx.i2pInboundLength = ConnectionSettings.I2P_INBOUND_LENGTH.getValue();
    ctx.i2pOutboundLength = ConnectionSettings.I2P_OUTBOUND_LENGTH.getValue();
    ctx.natpmpGateway = ConnectionSettings.NATPMP_GATEWAY.getValue();
    ctx.natpmpLeaseDuration = ConnectionSettings.NATPMP_LEASE_DURATION.getValue();
    ctx.allowMultipleConnectionsPerPid =
        ConnectionSettings.ALLOW_MULTIPLE_CONNECTIONS_PER_PID.getValue();
    FrostWireUtils.getFrostWireVersionBuild(ctx.version);
    BTEngine.ctx = ctx;
    BTEngine.onCtxSetupComplete();
    EngineReadiness.markReady();
    SavedIPFilter.startEngine(BTEngine.getInstance());
    VPNDropGuard.start(BTEngine.getInstance(), VPNStatusRefresher.getInstance());
  }

  /** Runs control requests that we queued early in initializing. */
  private void runQueuedRequests(LimeWireCore limeWireCore) {
    // Activate a download for magnet URL locally if one exists
    limeWireCore.getExternalControl().runQueuedControlRequest();
  }

  /** Runs post initialization tasks. */
  private void postinit() {
    // Tell the GUI that loading is all done.
    GUIMediator.instance().loadFinished();
  }

  /** Fails because preferences can't be set. */
  private void failPreferencesPermissions() {
    fail(
        I18n.tr(
            "FrostWire could not create a temporary preferences folder.\n\n"
                + "This is generally caused by a lack of permissions.  Please make sure that"
                + " FrostWire (and you) have access to create files/folders on your computer.  If"
                + " the problem persists, please visit www.frostwire.com and click the 'Support'"
                + " link.\n\n"
                + "FrostWire will now exit.  Thank You."));
  }

  /** Shows a msg & fails. */
  private void fail(final String msgKey) {
    try {
      SwingUtilities.invokeAndWait(
          () ->
              JOptionPane.showMessageDialog(
                  null,
                  new MultiLineLabel(I18n.tr(msgKey), 400),
                  I18n.tr("Error"),
                  JOptionPane.ERROR_MESSAGE));
    } catch (InterruptedException ignored) {
    } catch (InvocationTargetException e) {
      Throwable cause = e.getCause();
      if (cause instanceof RuntimeException) throw (RuntimeException) cause;
      if (cause instanceof Error) throw (Error) cause;
      throw new RuntimeException(cause);
    }
    System.exit(1);
  }
}
