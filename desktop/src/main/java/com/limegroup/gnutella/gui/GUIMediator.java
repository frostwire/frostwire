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

import com.frostwire.concurrent.concurrent.ThreadExecutor;
import com.frostwire.gui.HideExitDialog;
import com.frostwire.gui.bittorrent.BTDownload;
import com.frostwire.gui.bittorrent.BTDownloadMediator;
import com.frostwire.gui.components.slides.Slide;
import com.frostwire.gui.library.LibraryMediator;
import com.frostwire.gui.tabs.Tab;
import com.frostwire.gui.tabs.TransfersTab;
import com.frostwire.search.soundcloud.SoundcloudSearchResult;
import com.frostwire.search.torrent.TorrentSearchResult;
import com.frostwire.service.ErrorService;
import com.frostwire.service.Switch;
import com.frostwire.util.MediaSource;
import com.frostwire.util.OSUtils;
import com.frostwire.util.ThreadPool;
import com.limegroup.gnutella.gui.actions.AbstractAction;
import com.limegroup.gnutella.gui.bugs.FatalBugManager;
import com.limegroup.gnutella.gui.notify.NotifyUserProxy;
import com.limegroup.gnutella.gui.options.OptionsMediator;
import com.limegroup.gnutella.gui.search.SearchMediator;
import com.limegroup.gnutella.gui.shell.FrostAssociations;
import com.limegroup.gnutella.gui.shell.ShellAssociationManager;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.gui.util.BackgroundSettingsSave;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import com.limegroup.gnutella.settings.ApplicationSettings;
import com.limegroup.gnutella.settings.LibrarySettings;
import com.limegroup.gnutella.settings.QuestionsHandler;
import com.limegroup.gnutella.settings.StartupSettings;
import com.limegroup.gnutella.util.LaunchException;
import com.limegroup.gnutella.util.Launcher;
import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.lang.reflect.InvocationTargetException;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.*;
import org.limewire.setting.IntSetting;
import org.limewire.util.StringUtils;

/**
 * This class acts as a central point of access for all gui components, a sort of "hub" for the
 * frontend. This should be the only common class that all frontend components have access to,
 * reducing the overall dependencies and therefore increasing the modularity of the code.
 *
 * <p>Any functions or services that should be accessible to multiple classes should be added to
 * this class. These currently include such functions as easily displaying standardly-formatted
 * messages to the user, obtaining locale-specific strings, and obtaining image resources, among
 * others.
 *
 * <p>All of the methods in this class should be called from the event- dispatch (Swing) thread.
 */
public final class GUIMediator {
  private static final ThreadPool pool =
      new ThreadPool("GUIMediator-background-pool", 1, 1, 60, new LinkedBlockingQueue<>(), true);

  /** Message key for the disconnected message */
  private static final String DISCONNECTED_MESSAGE =
      I18n.tr(
          "Your machine does not appear to have an active Internet connection or a firewall is blocking FrostWire from accessing the internet. FrostWire will automatically keep trying to connect you to the network unless you select \"Disconnect\" from the File menu.");

  /** `List` of `RefreshListener` classes to notify of UI refresh events. Tests set it aside. */
  static final List<RefreshListener> REFRESH_LIST = new ArrayList<>();

  /** String to be displayed in title bar of LW client. */
  private static final String APP_TITLE = I18n.tr("FrostWire: Share Big Files");

  /**
   * Flag for whether or not a message has been displayed to the user -- useful in deciding whether
   * or not to display other dialogues.
   */
  private static boolean _displayedMessage;

  /** Singleton for easy access to the mediator. */
  private static GUIMediator _instance;

  /** The main `JFrame` for the application. */
  private static JFrame FRAME;

  /** The popup menu on the icon in the system tray. */
  private static PopupMenu TRAY_MENU;

  /**
   * Handle to the `OptionsMediator` class that is responsible for displaying customizable options
   * to the user.
   */
  private static OptionsMediator OPTIONS_MEDIATOR;

  /** The shell association manager. */
  private static ShellAssociationManager ASSOCIATION_MANAGER;

  private static final Object ASSOCIATION_MANAGER_LOCK = new Object();

  /** Flag for whether the app has ever been made visible during this session. */
  private static boolean _visibleOnce = false;

  /** Flag for whether the app is allowed to become visible. */
  private static boolean _allowVisible = false;

  private static final StartupRestore RESTORE = new StartupRestore();

  /**
   * External control accepts requests before the startup thread installs the tray icon. Remember
   * one restore without letting the EDT initialize NotifyUserProxy (Icebase #2e87df49c191).
   */
  static final class StartupRestore {
    private boolean ready;
    private boolean pending;

    /** Returns whether startup will replay this request. */
    synchronized boolean defer() {
      if (ready) return false;
      pending = true;
      return true;
    }

    /** Allows subsequent restores through and consumes any early request exactly once. */
    synchronized boolean finish() {
      ready = true;
      boolean restore = pending;
      pending = false;
      return restore;
    }
  }

  private final RefreshTimer timer;
  private boolean _remoteDownloadsAllowed;

  /**
   * Constant handle to the `MainFrame` instance that handles constructing all of the primary gui
   * components.
   */
  private final MainFrame MAIN_FRAME;

  /**
   * Constant handle to the `DownloadMediator` class that is responsible for displaying active
   * downloads to the user.
   */
  private BTDownloadMediator BT_DOWNLOAD_MEDIATOR;

  /**
   * Constant handle to the `DownloadView` class that is responsible for displaying the status of
   * the network and connectivity to the user.
   */
  private StatusLine STATUS_LINE;

  private long _lastConnectivityCheckTimestamp;
  private boolean _wasInternetReachable;

  /** Private constructor to ensure that this class cannot be constructed from another class. */
  private GUIMediator() {
    MAIN_FRAME = new MainFrame(getAppFrame());
    OPTIONS_MEDIATOR = MAIN_FRAME.getOptionsMediator();
    _remoteDownloadsAllowed = true;
    this.timer = new RefreshTimer();
  }

  /**
   * Singleton accessor for this class.
   *
   * @return the `GUIMediator` instance
   */
  public static synchronized GUIMediator instance() {
    if (_instance == null) _instance = new GUIMediator();
    return _instance;
  }

  /** Accessor for whether or not the GUIMediator has been constructed yet. */
  public static boolean isConstructed() {
    return instanceIfConstructed() != null;
  }

  /**
   * The mediator, or null when it was never built. For the exit paths: {@link #instance()} would
   * build the whole main window there when the start failed before building it.
   */
  static synchronized GUIMediator instanceIfConstructed() {
    return _instance;
  }

  /**
   * Returns a boolean specifying whether or not the wrapped `JFrame` is visible or not.
   *
   * @return `true` if the `JFrame` is visible, `false` otherwise
   */
  public static boolean isAppVisible() {
    return getAppFrame().isShowing();
  }

  /**
   * Specifies whether or not the main application window should be visible or not.
   *
   * @param visible specifies whether or not the application should be made visible or not
   */
  static void setAppVisible(final boolean visible) {
    safeInvokeLater(
        () -> {
          try {
            if (visible) getAppFrame().toFront();
            getAppFrame().setVisible(visible);
          } catch (NullPointerException npe) {
            System.out.println("GUIMediator - NULL POINTER EXCEPTION HAPPENED");
            if (visible) FatalBugManager.handleFatalBug(npe);
            else ErrorService.error(npe);
          } catch (Throwable t) {
            if (visible) FatalBugManager.handleFatalBug(t);
            else ErrorService.error(t);
          }
          if (visible) {
            // No forced invalidate and validate of the content pane here: it worked around Java
            // 1.5 not validating a frame made visible, and on current Java it laid the whole
            // window out a second time on the EDT (Icebase #bf6bd56df8f5, #0079a1281dda,
            // frostwire/frostwire#1552).
            SearchMediator.requestSearchFocus();
          }
          // If the app has already been made visible, don't display extra
          // dialogs. We could display the pro dialog here, but it causes
          // some odd issues when LimeWire is brought back up from the
          // tray
          if (visible && !_visibleOnce) {
            // Show the startup dialogs in the swing thread.
            showDialogsForFirstVisibility();
            _visibleOnce = true;
          }
          if (visible && ShellFolderWarmUp.isStartupDeferred() && getAppFrame().isShowing()) {
            // Like JdkWarmUp in Initializer, wait through the show event's queued
            // revalidation and paint work before giving the shell worker anything to do.
            // This also covers a first show from the tray, without intercepting paint itself.
            SwingUtilities.invokeLater(
                () -> SwingUtilities.invokeLater(ShellFolderWarmUp::resumeDeferredStartup));
          }
        });
  }

  /**
   * Displays various dialog boxes that should only be shown the first time the application is made
   * visible.
   */
  private static void showDialogsForFirstVisibility() {
    if (_displayedMessage) return;
    _displayedMessage = true;
    // Building the manager and the registry I/O off the EDT; only the question to the user runs on
    // it (frostwire/frostwire#1378, #1463).
    checkAssociationsInBackground(
        GUIMediator::getAssociationManager,
        BackgroundQueuedExecutorService::schedule,
        GUIMediator::safeInvokeLater);
    if (TipOfTheDayMessages.hasLocalizedMessages() && StartupSettings.SHOW_TOTD.getValue()) {
      ThreadExecutor.startThread(
          () -> {
            // Load the HTML engine and decode the dialog's icon off the EDT; the dialog is built
            // below, on the EDT, once they are ready (GitHub #1462).
            TipOfTheDayMediator.preloadResources();
            try {
              Thread.sleep(500);
            } catch (InterruptedException ignored) {
            }
            SwingUtilities.invokeLater(() -> TipOfTheDayMediator.instance().displayTipWindow());
          },
          "TOTD");
    }
  }

  /**
   * Builds the file-association manager on {@code background} and checks the associations there.
   * Building it loads the platform's association service from the jar, which froze the main window
   * as it first appeared when it ran on the EDT (frostwire/frostwire#1463). Only the question to
   * the user, when another program holds an association, runs on {@code edt}.
   */
  static void checkAssociationsInBackground(
      Supplier<ShellAssociationManager> manager, Executor background, Executor edt) {
    background.execute(() -> manager.get().checkAndGrabInBackground(background, edt));
  }

  /**
   * Closes any dialogues that are displayed at startup and sets the flag to indicate that we've
   * displayed a message.
   */
  static void closeStartupDialogs() {
    if (SplashWindow.instance().isShowing()) SplashWindow.instance().toBack();
    if (TipOfTheDayMediator.isConstructed()) TipOfTheDayMediator.instance().hide();
  }

  /**
   * Returns a `Dimension` instance containing the dimensions of the wrapped JFrame.
   *
   * @return a `Dimension` instance containing the width and height of the wrapped JFrame
   */
  static Dimension getAppSize() {
    return getAppFrame().getSize();
  }

  /**
   * Returns a `Point` instance containing the x, y position of the wrapped `JFrame` on the screen.
   *
   * @return a `Point` instance containing the x, y position of the wrapped JFrame
   */
  static Point getAppLocation() {
    return getAppFrame().getLocation();
  }

  /**
   * Returns the main application `JFrame` instance.
   *
   * @return the main application `JFrame` instance
   */
  public static JFrame getAppFrame() {
    if (FRAME == null) {
      FRAME = new LimeJFrame();
      FRAME.setTitle(APP_TITLE);
    }
    return FRAME;
  }

  /**
   * Returns the popup menu on the icon in the system tray.
   *
   * @return The tray popup menu
   */
  public static PopupMenu getTrayMenu() {
    if (TRAY_MENU == null) {
      TRAY_MENU = new PopupMenu();
    }
    return TRAY_MENU;
  }

  /**
   * Returns whether or not the options window is visible
   *
   * @return `true` if the options window is visible, `false` otherwise
   */
  static boolean isOptionsVisible() {
    return OPTIONS_MEDIATOR != null && OPTIONS_MEDIATOR.isOptionsVisible();
  }

  /**
   * Sets the visibility state of the options window.
   *
   * @param visible the visibility state to set the window to
   */
  public void setOptionsVisible(boolean visible) {
    if (OPTIONS_MEDIATOR == null) return;
    OPTIONS_MEDIATOR.setOptionsVisible(visible);
  }

  /**
   * Gets a handle to the options window main `JComponent` instance.
   *
   * @return the options window main `JComponent`, or `null` if the options window has not yet been
   *     constructed (the window is guaranteed to be constructed if it is visible)
   */
  static Component getMainOptionsComponent() {
    if (OPTIONS_MEDIATOR == null) return null;
    return OPTIONS_MEDIATOR.getMainOptionsComponent();
  }

  /**
   * Returns the shared manager of OS file/protocol associations (.torrent, magnet), building it on
   * first use. It is guarded by its own lock rather than the class lock because building it is slow
   * and the EDT takes the class lock in {@code instance()}; it is therefore called from the
   * background queue and from the setup wizard's page thread.
   *
   * @return the `ShellAssociationManager` instance.
   */
  public static ShellAssociationManager getAssociationManager() {
    // Its own lock, not GUIMediator.class: building it is slow, and the EDT takes the class lock in
    // instance(). Built from the background queue and the setup wizard's page thread (#1463).
    synchronized (ASSOCIATION_MANAGER_LOCK) {
      if (ASSOCIATION_MANAGER == null) {
        ASSOCIATION_MANAGER =
            new ShellAssociationManager(FrostAssociations.getSupportedAssociations());
      }
      return ASSOCIATION_MANAGER;
    }
  }

  /** Determines whether or not the PlaylistMediator is being used this session. */
  static boolean isPlaylistVisible() {
    return true;
  }

  /** Runs the appropriate methods to start LimeWire up hidden. */
  static void startupHidden() {
    // sends us to the system tray on windows, ignored otherwise.
    GUIMediator.showTrayIcon();
    // If on OSX, we must set the frame state appropriately.
    if (OSUtils.isMacOSX()) GUIMediator.hideView();
  }

  /** Notification that visibility is now allowed. */
  static void allowVisibility() {
    _allowVisible = true;
  }

  /** Replay a requested restore after startup has applied the initial window and tray state. */
  static void finishStartupRestore() {
    if (RESTORE.finish()) SwingUtilities.invokeLater(GUIMediator::restoreView);
  }

  /**
   * Handles a 'reopen' event appropriately. Used primarily for allowing LimeWire to be made visible
   * after it was started from system startup on OSX.
   */
  static void handleReopen() {
    // Do not do anything
    // if visibility is not allowed yet, as initialization
    // is not yet finished.
    if (_allowVisible) {
      if (!_visibleOnce) restoreView(); // First make sure it's not minimized
      setAppVisible(true); // Then make it visible
      // Otherwise (if the above operations were reversed), a tiny
      // LimeWire icon would appear in the 'minimized' area of the dock
      // for a split second, and the Console would report strange errors
    }
  }

  /**
   * Hides the GUI by either sending it to the System Tray or minimizing the window. Minimize
   * behavior occurs on platforms which do not support the System Tray.
   *
   * @see GUIMediator#restoreView()
   */
  private static void hideView() {
    getAppFrame().setState(Frame.ICONIFIED);
    if (OSUtils.supportsTray() && ResourceManager.instance().isTrayIconAvailable()) {
      GUIMediator.setAppVisible(false);
    }
  }

  /**
   * Makes the GUI visible by either restoring it from the System Tray or the task bar.
   *
   * @see GUIMediator#hideView()
   */
  public static void restoreView() {
    if (RESTORE.defer()) return;
    // Frame must be visible for setState to work. Make visible
    // before restoring.
    if (OSUtils.supportsTray() && ResourceManager.instance().isTrayIconAvailable()) {
      // below is a little hack to get around odd windowing
      // behavior with the system tray on windows. This enables
      // us to get LimeWire to the foreground after it's run from
      // the startup folder with all the nice little animations
      // that we want
      // cache whether to use our little hack, since setAppVisible
      // changes the value of _visibleOnce
      boolean doHack = !_visibleOnce;
      GUIMediator.setAppVisible(true);
      if (ApplicationSettings.DISPLAY_TRAY_ICON.getValue()) GUIMediator.showTrayIcon();
      else GUIMediator.hideTrayIcon();
      if (doHack) restoreView();
    }
    getAppFrame().setState(Frame.NORMAL);
  }

  /**
   * Determines the appropriate shutdown behavior based on user settings. This implementation
   * decides between exiting the application immediately, or exiting after all file transfers in
   * progress are complete.
   */
  public static void close(boolean fromFrame) {
    // The window can be closed after a start that failed before the mediator was built: exit then,
    // there is nothing to hide to the tray or keep running.
    boolean guiBuilt = isConstructed();
    boolean minimizeToTray = ApplicationSettings.MINIMIZE_TO_TRAY.getValue();
    if (guiBuilt && !OSUtils.isMacOSX() && ApplicationSettings.SHOW_HIDE_EXIT_DIALOG.getValue()) {
      HideExitDialog dlg = new HideExitDialog(getAppFrame());
      dlg.setVisible(true);
      int result = dlg.getResult();
      if (result == HideExitDialog.NONE) {
        return;
      } else {
        minimizeToTray = result == HideExitDialog.HIDE;
      }
    }
    WindowCloseAction action =
        WindowCloseAction.decide(
            guiBuilt,
            minimizeToTray,
            OSUtils.supportsTray() && ResourceManager.instance().isTrayIconAvailable(),
            OSUtils.isMacOSX(),
            fromFrame);
    switch (action) {
      case HIDE_TO_TRAY:
        applyWindowSettings();
        GUIMediator.showTrayIcon();
        hideView();
        break;
      case HIDE_WINDOW:
        // If on OSX, don't close in response to clicking on the 'X'
        // as that's not normal behavior. This can only be done on Java14
        // though, because we need access to the
        // com.apple.eawt.ApplicationListener.handleReOpenApplication event
        // in order to restore the GUI.
        GUIMediator.setAppVisible(false);
        break;
      case SHUTDOWN:
        shutdown();
        break;
      case MINIMIZE:
        getAppFrame().setExtendedState(getAppFrame().getExtendedState() | Frame.ICONIFIED);
        break;
    }
    if (action.savesSettingsInBackground()) {
      BackgroundSettingsSave.request();
    }
  }

  /** Shutdown the program cleanly. */
  public static void shutdown() {
    shutdown(Finalizer::shutdown);
  }

  /**
   * Stops the refresh timer if the mediator was built, then runs {@code finalizerShutdown}. Never
   * builds the mediator: after a start that failed before building it, closing the window built the
   * main window and its menus here, which failed on the half-built splash.
   */
  static void shutdown(Runnable finalizerShutdown) {
    GUIMediator mediator = instanceIfConstructed();
    if (mediator != null) {
      mediator.timer.stopTimer();
    }
    finalizerShutdown.run();
  }

  /**
   * Restarts the application by spawning a new JVM process with the same classpath, main class, and
   * JVM arguments, then shuts down the current instance.
   */
  public static void restart() {
    try {
      List<String> command = buildRestartCommand();
      ProcessBuilder pb = new ProcessBuilder(command);
      pb.inheritIO();
      pb.start();
      shutdown();
    } catch (IOException e) {
      showError(I18n.tr("Failed to restart FrostWire: ") + e.getMessage());
    }
  }

  /**
   * Shows a dialog informing the user that a restart is required and offers a "Restart Now" button.
   */
  public static void showRestartDialog(String message) {
    String[] options = {I18n.tr("Restart Now"), I18n.tr("Restart Later")};
    int choice =
        JOptionPane.showOptionDialog(
            getAppFrame(),
            message,
            I18n.tr("Restart Required"),
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.INFORMATION_MESSAGE,
            null,
            options,
            options[1]);
    if (choice == 0) {
      restart();
    }
  }

  private static List<String> buildRestartCommand() {
    List<String> command = new ArrayList<>();
    String javaHome = System.getProperty("java.home");
    String javaBin = javaHome + File.separator + "bin" + File.separator + "java";
    if (OSUtils.isWindows()) {
      javaBin += ".exe";
    }
    command.add(javaBin);

    RuntimeMXBean runtimeMXBean = ManagementFactory.getRuntimeMXBean();
    for (String arg : runtimeMXBean.getInputArguments()) {
      // Skip debugging/agent arguments that shouldn't be passed to child
      if (arg.startsWith("-agentlib")
          || arg.startsWith("-Xrunjdwp")
          || arg.startsWith("-javaagent")) {
        continue;
      }
      command.add(arg);
    }

    command.add("-cp");
    command.add(System.getProperty("java.class.path"));
    command.add("com.limegroup.gnutella.gui.Main");
    return command;
  }

  /** Shows the "About" menu with more information about the program. */
  public static void showAboutWindow() {
    new AboutWindow().showDialog();
  }

  /**
   * Shows the user notification area. The user notification icon and tooltip created by the
   * NotifyUser object are not modified. Adding the tray icon is a native toolkit call, so it runs
   * on the background queue (frostwire/frostwire#1369); AWT's tray classes are thread-safe.
   */
  private static void showTrayIcon() {
    BackgroundQueuedExecutorService.schedule(() -> NotifyUserProxy.instance().showTrayIcon());
  }

  /** Hides the user notification area, on the background queue like {@link #showTrayIcon()}. */
  private static void hideTrayIcon() {
    // Do not use hideNotify() here, since that will
    // create multiple tray icons.
    BackgroundQueuedExecutorService.schedule(() -> NotifyUserProxy.instance().hideTrayIcon());
  }

  /**
   * Sets the window height, width and location properties to remember the next time the program is
   * started.
   */
  static void applyWindowSettings() {
    ApplicationSettings.RUN_ONCE.setValue(true);
    if (GUIMediator.isAppVisible()) {
      if ((GUIMediator.getAppFrame().getExtendedState() & Frame.MAXIMIZED_BOTH)
          == Frame.MAXIMIZED_BOTH) {
        ApplicationSettings.MAXIMIZE_WINDOW.setValue(true);
      } else {
        // set the screen size and location for the
        // next time the application is run.
        Dimension dim = GUIMediator.getAppSize();
        // only save reasonable sizes to get around a bug on
        // OS X that could make the window permanently
        // invisible
        if ((dim.height > 100) && (dim.width > 100)) {
          Point loc = GUIMediator.getAppLocation();
          ApplicationSettings.APP_WIDTH.setValue(dim.width);
          ApplicationSettings.APP_HEIGHT.setValue(dim.height);
          ApplicationSettings.WINDOW_X.setValue(loc.x);
          ApplicationSettings.WINDOW_Y.setValue(loc.y);
        }
      }
    }
  }

  /**
   * Serves as a single point of access for any icons used in the program.
   *
   * @param name the name of the icon to return without path information, as in "plug"
   * @return the `ImageIcon` object specified in the param string
   */
  public static ImageIcon getThemeImage(final String name) {
    return ResourceManager.getThemeImage(name);
  }

  /** Returns an ImageIcon for the specified resource. */
  public static ImageIcon getImageFromResourcePath(final String loc) {
    return ResourceManager.getImageFromResourcePath(loc);
  }

  static void resetLocale() {
    ResourceManager.resetLocaleOptions();
    GUIUtils.resetLocale();
  }

  /**
   * Acts as a proxy for the `MessageService` class. Displays a locale-specific message to the user
   * in the form of a yes or no question.
   *
   * <p>The `messageKey` parameter must be the key for a locale- specific message `String` and not a
   * hard-coded value.
   *
   * @param message the locale-specific message to display
   * @return an integer indicating a yes or a no response from the user
   */
  public static DialogOption showYesNoMessage(
      final String message, final DialogOption defaultOption) {
    return MessageService.instance().showYesNoMessage(message, defaultOption);
  }

  /**
   * Acts as a proxy for the `MessageService` class. Displays a locale-specific message to the user
   * in the form of a yes or no question.
   *
   * @param message the locale-specific message to display
   * @param title the locale-specific title dialog to display
   * @param msgType type messages example JOptionPane.QUESTION_MESSAGE
   * @return an integer indicating a yes or a no response from the user
   */
  public static DialogOption showYesNoMessage(
      final String message, final String title, final int msgType) {
    return MessageService.instance().showYesNoMessage(message, title, msgType);
  }

  /**
   * Acts as a proxy for the `MessageService` class. Displays a locale-specific message to the user
   * in the form of a yes or no question.
   *
   * <p>The `messageKey` parameter must be the key for a locale- specific message `String` and not a
   * hard-coded value.
   *
   * @param message the locale-specific message to display
   * @param defaultValue the IntSetting to store/retrieve the default value
   * @return an integer indicating a yes or a no response from the user
   */
  public static DialogOption showYesNoMessage(
      final String message, final IntSetting defaultValue, final DialogOption defaultOption) {
    return MessageService.instance().showYesNoMessage(message, defaultValue, defaultOption);
  }

  /**
   * Shows a yes/no question with a window title via the {@code MessageService}.
   *
   * @param message the localized question
   * @param title the localized window title
   * @param defaultOption the option preselected in the dialog
   * @return the option the user chose
   */
  @SuppressWarnings("unused")
  public static DialogOption showYesNoTitledMessage(
      final String message, final String title, final DialogOption defaultOption) {
    return MessageService.instance().showYesNoMessage(message, title, defaultOption);
  }

  /**
   * Displays a locale-specific message to the user in the form of a yes/no/{other} question.
   *
   * <p>The `messageKey` parameter must be the key for a locale- specific message `String` and not a
   * hard-coded value.
   *
   * @param message the locale-specific message to display
   * @param defaultValue the IntSetting to store/retrieve the default value
   * @param otherOptions the name of the other option
   * @return an integer indicating a yes or a no response from the user
   */
  public static DialogOption showYesNoOtherMessage(
      final String message, final IntSetting defaultValue, String otherOptions) {
    return MessageService.instance().showYesNoOtherMessage(message, defaultValue, otherOptions);
  }

  /**
   * Acts as a proxy for the `MessageService` class. Displays a locale-specific message to the user
   * in the form of a yes or no or cancel question.
   *
   * <p>The `messageKey` parameter must be the key for a locale- specific message `String` and not a
   * hard-coded value.
   *
   * @param message the locale-specific message to display
   * @return an integer indicating a yes or a no response from the user
   */
  public static DialogOption showYesNoCancelMessage(final String message) {
    return MessageService.instance().showYesNoCancelMessage(message);
  }

  /**
   * Acts as a proxy for the `MessageService` class. Displays a locale-specific message to the user
   * in the form of a yes or no or cancel question.
   *
   * <p>The `messageKey` parameter must be the key for a locale- specific message `String` and not a
   * hard-coded value.
   *
   * @param message for the locale-specific message to display
   * @param defaultValue the IntSetting to store/retrieve the default value
   * @return an integer indicating a yes or a no response from the user
   */
  @SuppressWarnings("unused")
  public static DialogOption showYesNoCancelMessage(
      final String message, final IntSetting defaultValue) {
    return MessageService.instance().showYesNoCancelMessage(message, defaultValue);
  }

  /**
   * Acts as a proxy for the `MessageService` class. Displays a locale-specific message to the user.
   *
   * <p>The `messageKey` parameter must be the key for a locale- specific message `String` and not a
   * hard-coded value.
   *
   * @param messageKey the key for the locale-specific message to display
   */
  public static void showMessage(final String messageKey) {
    MessageService.instance().showMessage(messageKey);
  }

  /**
   * Acts as a proxy for the `MessageService` class. Displays a locale-specific message to the user.
   *
   * <p>The `messageKey` parameter must be the key for a locale- specific message `String` and not a
   * hard-coded value.
   *
   * @param message the locale-specific message to display
   * @param ignore the BooleanSetting that stores/retrieves whether or not to display this message.
   */
  public static void showMessage(final String message, final Switch ignore) {
    MessageService.instance().showMessage(message, ignore);
  }

  /**
   * Acts as a proxy for the `MessageService` class. Displays a locale-specific disposable message
   * to the user.
   *
   * <p>The `messageKey` parameter must be the key for a locale- specific message `String` and not a
   * hard-coded value.
   *
   * @param messageKey the key for the locale-specific message to display
   * @param ignore the BooleanSetting that stores/retrieves whether or not to display this message.
   * @param msgType The `JOptionPane` message type. @see javax.swing.JOptionPane.
   */
  private static void showDisposableMessage(
      @SuppressWarnings("SameParameterValue") final String messageKey,
      final String message,
      @SuppressWarnings("SameParameterValue") final Switch ignore,
      @SuppressWarnings("SameParameterValue") int msgType) {
    MessageService.instance().showDisposableMessage(messageKey, message, ignore, msgType);
  }

  /**
   * Acts as a proxy for the `MessageService` class. Hides a locale-specific disposable message.
   *
   * <p>The `messageKey` parameter must be the key for a locale- specific message `String` and not a
   * hard-coded value.
   *
   * @param messageKey the key for the locale-specific message to display
   */
  private static void hideDisposableMessage(
      @SuppressWarnings("SameParameterValue") final String messageKey) {
    MessageService.instance().hideDisposableMessage(messageKey);
  }

  /**
   * Acts as a proxy for the `MessageService` class. Displays a locale-specific message to the user.
   *
   * <p>The `messageKey` parameter must be the key for a locale- specific message `String` and not a
   * hard-coded value.
   *
   * @param message the locale-specific message to display.
   */
  public static void showError(final String message) {
    closeStartupDialogs();
    MessageService.instance().showError(message);
  }

  /**
   * Shows an error message written in HTML, for example with a link. Text that isn't ours must go
   * through {@link PlainText#toHtml(String)} first.
   *
   * @param html the message to display
   */
  public static void showHtmlError(final String html) {
    closeStartupDialogs();
    MessageService.instance().showHtmlError(html);
  }

  /**
   * Acts as a proxy for the `MessageService` class. Displays a locale-specific message to the user.
   *
   * <p>The `messageKey` parameter must be the key for a locale- specific message `String` and not a
   * hard-coded value.
   *
   * @param message the key for the locale-specific message to display.
   * @param ignore the BooleanSetting for that stores/retrieves whether or not to display this
   *     message.
   */
  public static void showError(final String message, final Switch ignore) {
    closeStartupDialogs();
    MessageService.instance().showError(message, ignore);
  }

  /**
   * Acts as a proxy for the `MessageService` class. Displays a locale-specific warning message to
   * the user.
   *
   * <p>The `messageKey` parameter must be the key for a locale- specific message `String` and not a
   * hard-coded value.
   *
   * @param message the locale-specific message to display.
   */
  public static void showWarning(final String message) {
    closeStartupDialogs();
    MessageService.instance().showWarning(message);
  }

  /**
   * Acts as a proxy for the Launcher class so that other classes only need to know about this
   * mediator class.
   *
   * <p>Opens a web page or a magnet link; any other kind of address is refused. The browser is
   * started on a background thread; if it cannot be, the error dialog is posted back to the EDT.
   *
   * @param url the url to open
   */
  public static void openURL(String url) {
    Launcher.openURL(url, e -> safeInvokeLater(() -> showOpenURLError(url, e)));
  }

  private static void showOpenURLError(String url, Exception e) {
    if (e instanceof UnsupportedOperationException) {
      if (OSUtils.isLinux()) {
        GUIMediator.showError(
            I18n.tr(
                "Cannot open URLs. Try installing GVFS and restarting FrostWire to solve the issue."));
      } else {
        GUIMediator.showError(I18n.tr("ERROR: Opening URLs isn't supported on this platform!"));
      }
    } else if (e instanceof SecurityException) { // neither a web page nor a magnet link
      GUIMediator.showError(
          I18n.tr("FrostWire will not launch the specified file for security reasons.")
              + "\n"
              + url);
    } else {
      GUIMediator.showError(
          I18n.tr(
              "FrostWire could not locate your web browser to display the following web page: {0}.",
              url));
    }
  }

  /**
   * Acts as a proxy for the Launcher class so that other classes only need to know about this
   * mediator class.
   *
   * <p>Launches the file specified in its associated application. The launch runs on a background
   * thread; if it fails, the error dialog is posted back to the EDT.
   *
   * @param file a `File` instance denoting the abstract pathname of the file to launch
   */
  public static void launchFile(File file) {
    Launcher.launchFile(file, GUIMediator::reportLaunchFailure);
  }

  /**
   * Acts as a proxy for the Launcher class so that other classes only need to know about this
   * mediator class.
   *
   * <p>Opens `file` in a platform specific file manager, if it exists. The file manager is started
   * on a background thread; if it cannot be, the error dialog is posted back to the EDT.
   *
   * @param file a `File` instance denoting the abstract pathname of the file to launch
   */
  public static void launchExplorer(File file) {
    Launcher.launchExplorer(file, GUIMediator::reportLaunchFailure);
  }

  /**
   * Opens the file that {@code target} picks in a platform specific file manager, if it exists.
   * {@code target} runs on a background thread, so it may check the file system to pick the file.
   *
   * @param target picks the file to show, off the EDT; may return null to show nothing
   */
  public static void launchExplorer(Supplier<File> target) {
    Launcher.launchExplorer(target, GUIMediator::reportLaunchFailure);
  }

  /** Called on a launcher pool thread: shows the matching error dialog on the EDT. */
  private static void reportLaunchFailure(Exception e) {
    safeInvokeLater(
        () -> {
          if (e instanceof SecurityException) {
            showError(
                I18n.tr("FrostWire will not launch the specified file for security reasons."));
          } else if (e instanceof LaunchException) {
            showError(
                I18n.tr(
                    "FrostWire could not launch the specified file.\n\nExecuted command: {0}.",
                    StringUtils.explode(((LaunchException) e).getCommand(), " ")));
          } else {
            showError(I18n.tr("FrostWire could not launch the specified file."));
          }
        });
  }

  /** Notifies the user that LimeWire is disconnected */
  @SuppressWarnings("unused")
  public static void disconnected() {
    showDisposableMessage(
        DISCONNECTED_MESSAGE,
        I18n.tr(
            "Your machine does not appear to have an active Internet connection or a firewall is blocking FrostWire from accessing the internet. FrostWire will automatically keep trying to connect you to the network unless you select \"Disconnect\" from the File menu."),
        QuestionsHandler.NO_INTERNET_RETRYING,
        JOptionPane.ERROR_MESSAGE);
  }

  /**
   * Modifies the text displayed to the user in the splash screen to provide application loading
   * information.
   *
   * @param text the text to display
   */
  public static void setSplashScreenString(String text) {
    if (!_allowVisible) SplashWindow.instance().setStatusText(text);
    else if (isConstructed()) instance().getStatusLine().setStatusText(text);
  }

  /**
   * Returns the point for the placing the specified component on the center of the screen.
   *
   * @param comp the `Component` to use for getting the relative center point
   * @return the `Point` for centering the specified `Component` on the screen
   */
  static Point getScreenCenterPoint(Component comp) {
    final Dimension COMPONENT_DIMENSION = comp.getSize();
    Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
    int appWidth = Math.min(screenSize.width, COMPONENT_DIMENSION.width);
    // compare against a little bit less than the screen size,
    // as the screen size includes the task bar
    int appHeight = Math.min(screenSize.height - 40, COMPONENT_DIMENSION.height);
    return new Point((screenSize.width - appWidth) / 2, (screenSize.height - appHeight) / 2);
  }

  /**
   * Adds the specified `RefreshListener` instance to the list of listeners to be notified when a UI
   * refresh event occurs.
   *
   * @param listener new `RefreshListener` to add
   */
  public static void addRefreshListener(RefreshListener listener) {
    if (!REFRESH_LIST.contains(listener)) REFRESH_LIST.add(listener);
  }

  /**
   * Returns the `Locale` instance currently in use.
   *
   * @return the `Locale` instance currently in use
   */
  public static Locale getLocale() {
    return ResourceManager.getLocale();
  }

  /** Returns true if the current locale is English. */
  static boolean isEnglishLocale() {
    return LanguageUtils.isEnglishLocale(getLocale());
  }

  /** safely run code synchronously in the event dispatching thread. */
  public static void safeInvokeAndWait(Runnable runnable) {
    if (EventQueue.isDispatchThread()) runnable.run();
    else {
      try {
        SwingUtilities.invokeAndWait(runnable);
      } catch (InvocationTargetException ite) {
        Throwable t = ite.getTargetException();
        if (t instanceof Error) throw (Error) t;
        else if (t instanceof RuntimeException) throw (RuntimeException) t;
        else ErrorService.error(t);
      } catch (InterruptedException ignored) {
      }
    }
  }

  /** InvokesLater if not already in the dispatch thread. */
  public static void safeInvokeLater(Runnable runnable) {
    if (EventQueue.isDispatchThread()) runnable.run();
    else SwingUtilities.invokeLater(runnable);
  }

  /**
   * Opens a URL in the system browser, optionally after a pause. When {@code delay} is positive a
   * new thread sleeps and then opens it, so the call returns immediately.
   *
   * @param link the URL to open
   * @param delay milliseconds to wait before opening; zero or negative opens right away
   */
  public static void openURL(final String link, final long delay) {
    if (delay > 0) {
      new Thread(
              () -> {
                try {
                  Thread.sleep(delay);
                } catch (Throwable e) {
                  // ignore
                }
                openURL(link);
              })
          .start();
    } else {
      openURL(link);
    }
  }

  /**
   * Puts {@code str} on the system clipboard. The write runs on a background worker: on Windows,
   * opening the clipboard waits (with retries) while another program holds it, and callers are menu
   * and button actions on the EDT (Icebase #8e8c062251e8, frostwire/frostwire#1579).
   */
  public static void setClipboardContent(String str) {
    setClipboardContentAsync(str, () -> Toolkit.getDefaultToolkit().getSystemClipboard());
  }

  /** Writes on a worker; the clipboard is looked up there too, its first use loads native code. */
  static void setClipboardContentAsync(String str, Supplier<Clipboard> clipboard) {
    DesktopParallelExecutor.execute(() -> setClipboardContent(str, clipboard.get()));
  }

  /** Writes {@code str} to {@code clipboard} on the calling thread. */
  static void setClipboardContent(String str, Clipboard clipboard) {
    try {
      StringSelection data = new StringSelection(str);
      clipboard.setContents(data, data);
    } catch (Exception e) {
      e.printStackTrace();
    }
  }

  /** Notification that the core has been initialized. */
  void coreInitialized() {
    timer.startTimer();
  }

  /**
   * Returns the `MainFrame` instance. `MainFrame` maintains handles to all of the major gui
   * classes.
   *
   * @return the `MainFrame` instance
   */
  public MainFrame getMainFrame() {
    return MAIN_FRAME;
  }

  /** Returns the status line instance for other classes to access */
  public StatusLine getStatusLine() {
    if (STATUS_LINE == null) {
      STATUS_LINE = getMainFrame().getStatusLine();
    }
    return STATUS_LINE;
  }

  /** Refreshes the various gui components that require refreshing. */
  void refreshGUI() {
    notifyRefreshListeners();
    updateConnectionQualityAsync();
  }

  /** Tells every {@link RefreshListener}; one that throws does not stop the others. */
  static void notifyRefreshListeners() {
    for (RefreshListener listener : REFRESH_LIST) {
      try {
        listener.refresh();
      } catch (Throwable t) {
        // Show the error for each RefreshListener individually
        // so that we continue refreshing the other items.
        ErrorService.error(t);
      }
    }
  }

  private void updateConnectionQualityAsync() {
    pool.execute(
        () -> {
          final int quality = getConnectionQuality();
          safeInvokeLater(
              () -> {
                if (quality != StatusLine.STATUS_DISCONNECTED) {
                  hideDisposableMessage(DISCONNECTED_MESSAGE);
                }
                updateConnectionUI(quality);
              });
        });
  }

  /** Returns the connection quality. */
  private int getConnectionQuality() {
    if (isInternetReachable()) {
      return StatusLine.STATUS_TURBOCHARGED;
    } else {
      return StatusLine.STATUS_DISCONNECTED;
    }
  }

  /**
   * Sets the visibility state of the options window, and sets the selection to a option pane
   * associated with a given key.
   *
   * @param visible the visibility state to set the window to
   * @param key the unique identifying key of the panel to show
   */
  public void setOptionsVisible(boolean visible, final String key) {
    if (OPTIONS_MEDIATOR == null) return;
    OPTIONS_MEDIATOR.setOptionsVisible(visible, key);
  }

  /**
   * Sets the tab pane to display the given tab. Tip: Try to leave this method call last on your
   * actions.
   *
   * @param tabEnum index of the tab to display
   */
  public void setWindow(GUIMediator.Tabs tabEnum) {
    if (tabEnum == Tabs.TRANSFERS || tabEnum == Tabs.SEARCH_TRANSFERS) {
      if (Tabs.TRANSFERS.isEnabled()) {
        tabEnum = Tabs.TRANSFERS;
      } else if (Tabs.SEARCH_TRANSFERS.isEnabled()) {
        tabEnum = Tabs.SEARCH_TRANSFERS;
      }
    }
    getMainFrame().getApplicationHeader().showSearchField(getMainFrame().getTab(tabEnum));
    getMainFrame().setSelectedTab(tabEnum);
    // If we've never selected a directory holder in the library, then we have it select "Default
    // Save Folder"
    if (LibrarySettings.LAST_SELECTED_LIBRARY_DIRECTORY_HOLDER_OFFSET.getValue() == -1) {
      selectDefaultSaveFolderOnLibraryFirstTime(tabEnum);
    } else {
      LibraryMediator.instance()
          .getLibraryExplorer()
          .selectDirectoryHolderAt(
              LibrarySettings.LAST_SELECTED_LIBRARY_DIRECTORY_HOLDER_OFFSET.getValue());
    }
  }

  /**
   * If the window to be shown is the Library tab, we automatically select "Finished Downloads" so
   * the users have a clue of what they can do with the Library, and so that they see their finished
   * downloads in case they came here the first time to see what they downloaded.
   */
  private void selectDefaultSaveFolderOnLibraryFirstTime(GUIMediator.Tabs tab) {
    if (!tab.navigatedTo && tab.equals(GUIMediator.Tabs.LIBRARY)) {
      LibraryMediator.instance().getLibraryExplorer().selectFinishedDownloads();
      tab.navigatedTo = true;
    }
  }

  /** Returns the tab currently displayed by the main window. */
  public GUIMediator.Tabs getSelectedTab() {
    return getMainFrame().getSelectedTab();
  }

  /**
   * Sets the connected/disconnected visual status of the client.
   *
   * @param quality the connected/disconnected status of the client
   */
  private void updateConnectionUI(int quality) {
    getStatusLine().setConnectionQuality(quality);
  }

  /**
   * Returns the total number of currently active uploads.
   *
   * @return the total number of currently active uploads
   */
  int getCurrentUploads() {
    return getBTDownloadMediator().getActiveUploads();
  }

  /**
   * Returns the total number of downloads for this session.
   *
   * @return the total number of downloads for this session
   */
  @SuppressWarnings("unused")
  public int getTotalDownloads() {
    return getBTDownloadMediator().getTotalDownloads();
  }

  int getCurrentDownloads() {
    return getBTDownloadMediator().getActiveDownloads();
  }

  /**
   * Opens a .torrent file for download. Does nothing when the VPN drop guard forbids BitTorrent.
   * The mediator parses the file off the EDT; once it has finished, the Transfers tab is shown and
   * the new download selected in its table.
   *
   * @param torrentFile the .torrent file on disk
   * @param partialSelection true to let the user choose which files of the torrent to download
   */
  public void openTorrentFile(File torrentFile, boolean partialSelection) {
    // Check VPN-Drop protection before opening torrent file
    VPNDropGuard.runIfAllowed(() -> openAllowedTorrentFile(torrentFile, partialSelection));
  }

  private void openAllowedTorrentFile(File torrentFile, boolean partialSelection) {
    BTDownloadMediator btDownloadMediator = getBTDownloadMediator();
    List<BTDownload> downloads = getBTDownloadMediator().getDownloads();
    // The mediator parses the file off the EDT and hands over its info-hash (#1468).
    Consumer<String> onOpened =
        torrentHash -> {
          showTransfers(TransfersTab.FilterMode.ALL);
          for (BTDownload btDownload : downloads) {
            if (torrentHash != null && btDownload.getHash().equals(torrentHash)) {
              btDownloadMediator.selectBTDownload(btDownload);
            }
          }
        };
    btDownloadMediator.openTorrentFile(torrentFile, partialSelection, onOpened);
  }

  /**
   * Adds a torrent whose data is already on disk so it is seeded, and shows the Transfers tab.
   *
   * @param torrentFile the .torrent file describing the data
   * @param saveDir the directory that already contains the torrent's data
   */
  public void openTorrentForSeed(File torrentFile, File saveDir) {
    openTorrentForSeed(torrentFile, saveDir, () -> {});
  }

  /**
   * Like {@link #openTorrentForSeed(File, File)}, and tells when the torrent was added.
   *
   * @param torrentFile the .torrent file describing the data
   * @param saveDir the directory that already contains the torrent's data
   * @param onAdded runs on the EDT once the engine took the torrent without an error
   */
  public void openTorrentForSeed(File torrentFile, File saveDir, Runnable onAdded) {
    getBTDownloadMediator().openTorrentFileForSeed(torrentFile, saveDir, onAdded);
    showTransfers(TransfersTab.FilterMode.ALL);
  }

  /**
   * Starts a download from a magnet link or a .torrent URL and shows the Transfers tab. Does
   * nothing when the VPN drop guard forbids BitTorrent.
   *
   * @param uri the magnet link or .torrent URL
   * @param partialDownload true to let the user choose which files of the torrent to download
   */
  public void openTorrentURI(String uri, boolean partialDownload) {
    // Check VPN-Drop protection before opening torrent URI (magnet link or .torrent URL)
    VPNDropGuard.runIfAllowed(
        () -> {
          showTransfers(TransfersTab.FilterMode.ALL);
          getBTDownloadMediator().openTorrentURI(uri, partialDownload);
        });
  }

  /**
   * Notification that loading is finished. Updates the status line and bumps the AWT thread
   * priority.
   */
  void loadFinished() {
    SwingUtilities.invokeLater(
        () -> {
          Thread awt = Thread.currentThread();
          awt.setPriority(awt.getPriority() + 1);
          getStatusLine().loadFinished();
        });
  }

  /**
   * Switches to the Transfers tab (or to the combined Search and Transfers tab when that is the
   * enabled one) and applies a filter to the transfers table.
   *
   * @param mode which transfers to show
   */
  public void showTransfers(TransfersTab.FilterMode mode) {
    Tabs tabEnum = Tabs.TRANSFERS;
    if (!Tabs.TRANSFERS.isEnabled()) {
      if (Tabs.SEARCH_TRANSFERS.isEnabled()) {
        tabEnum = Tabs.SEARCH_TRANSFERS;
      }
    }
    setWindow(tabEnum);
    ((TransfersTab) getMainFrame().getTab(Tabs.TRANSFERS)).showTransfers(mode);
  }

  /**
   * Returns the view that backs a tab of the main window.
   *
   * @param tabs the tab to look up
   */
  public Tab getTab(Tabs tabs) {
    return MAIN_FRAME.getTab(tabs);
  }

  /**
   * Launches the specified audio/video in the OS default player.
   *
   * @param song - song to play now
   */
  public void launchMedia(MediaSource song) {
    playInOS(song);
  }

  /** Notification that the button state has changed. */
  public void buttonViewChanged() {
    IconManager.instance().wipeButtonIconCache();
    updateButtonView(getAppFrame());
  }

  private void updateButtonView(Component c) {
    if (c instanceof IconButton) {
      ((IconButton) c).updateUI();
    }
    Component[] children = null;
    if (c instanceof Container) {
      children = ((Container) c).getComponents();
    }
    if (children != null) {
      for (Component aChildren : children) {
        updateButtonView(aChildren);
      }
    }
  }

  /**
   * Sets the cursor on FrostWire's frame.
   *
   * @param cursor the cursor that should be shown on the frame and all its child components that
   *     don't have their own cursor set
   */
  public void setFrameCursor(Cursor cursor) {
    getAppFrame().setCursor(cursor);
  }

  /**
   * Returns the mediator of the transfers table, looked up from the main frame and cached on first
   * call.
   */
  public BTDownloadMediator getBTDownloadMediator() {
    if (BT_DOWNLOAD_MEDIATOR == null) {
      BT_DOWNLOAD_MEDIATOR = getMainFrame().getBTDownloadMediator();
    }
    return BT_DOWNLOAD_MEDIATOR;
  }

  private boolean isInternetReachable() {
    long _internetConnectivityInterval = 5000;
    long now = System.currentTimeMillis();
    if (now - _lastConnectivityCheckTimestamp < _internetConnectivityInterval) {
      return _wasInternetReachable;
    }
    _lastConnectivityCheckTimestamp = now;
    try {
      Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
      while (interfaces.hasMoreElements()) {
        NetworkInterface iface = interfaces.nextElement();
        if (iface.isUp() && !iface.isLoopback()) {
          _wasInternetReachable = true;
          return true;
        }
      }
    } catch (Exception e) {
      _wasInternetReachable = false;
      return false;
    }
    _wasInternetReachable = false;
    return false;
  }

  boolean isRemoteDownloadsAllowed() {
    return _remoteDownloadsAllowed;
  }

  /**
   * Sets whether downloads requested by remote peers are accepted; true by default. Read back
   * through {@code VisualConnectionCallback#isRemoteDownloadsAllowed()}.
   *
   * @param remoteDownloadsAllowed the new value
   */
  public void setRemoteDownloadsAllowed(boolean remoteDownloadsAllowed) {
    _remoteDownloadsAllowed = remoteDownloadsAllowed;
  }

  /**
   * Downloads the torrent of a search result via the transfers mediator.
   *
   * @param sr the search result
   * @param partial true to let the user choose which files of the torrent to download
   */
  public void openTorrentSearchResult(TorrentSearchResult sr, boolean partial) {
    getBTDownloadMediator().openTorrentSearchResult(sr, partial);
  }

  /**
   * Shows the Transfers tab and starts the download of a SoundCloud track, given either its page
   * URL or a search result.
   *
   * @param trackUrl the track's URL
   * @param sr the search result for the track
   * @param fromPastedUrl true when the user pasted the URL instead of picking a search result
   */
  public void openSoundcloudTrackUrl(
      String trackUrl, SoundcloudSearchResult sr, boolean fromPastedUrl) {
    showTransfers(TransfersTab.FilterMode.ALL);
    getBTDownloadMediator()
        .downloadSoundcloudFromTrackUrlOrSearchResult(trackUrl, sr, fromPastedUrl);
  }

  /**
   * Starts the download of a promotional slide's torrent and shows the Transfers tab, where an
   * existing download of the same slide is also displayed.
   *
   * @param slide the slide to download
   */
  public void openSlide(Slide slide) {
    getBTDownloadMediator().openSlide(slide);
    // we might already have it, let's show all instead of downloading.
    showTransfers(TransfersTab.FilterMode.ALL);
  }

  /**
   * Shows the Transfers tab and starts a plain HTTP download.
   *
   * @param httpUrl the URL to download
   * @param title the name to display for the transfer
   * @param saveFileAs the file name to save the download as
   * @param fileSize the expected size in bytes
   * @param extractAudioAndDeleteOriginal true to extract the audio track after downloading and
   *     delete the original file
   */
  public void openHttp(
      final String httpUrl,
      final String title,
      final String saveFileAs,
      final long fileSize,
      final boolean extractAudioAndDeleteOriginal) {
    openHttp(httpUrl, title, saveFileAs, fileSize, extractAudioAndDeleteOriginal, null);
  }

  /**
   * Shows the Transfers tab and starts a plain HTTP download that sends extra request headers.
   *
   * @param httpUrl the URL to download
   * @param title the name to display for the transfer
   * @param saveFileAs the file name to save the download as
   * @param fileSize the expected size in bytes
   * @param extractAudioAndDeleteOriginal true to extract the audio track after downloading and
   *     delete the original file
   * @param httpHeaders extra request headers; may be null for none
   */
  public void openHttp(
      final String httpUrl,
      final String title,
      final String saveFileAs,
      final long fileSize,
      final boolean extractAudioAndDeleteOriginal,
      final Map<String, String> httpHeaders) {
    showTransfers(TransfersTab.FilterMode.ALL);
    getBTDownloadMediator()
        .openHttp(httpUrl, title, saveFileAs, fileSize, extractAudioAndDeleteOriginal, httpHeaders);
  }

  /** Has Telluride download {@code pageUrl} itself (just its audio when {@code audioOnly}). */
  public void openTelluride(
      final String pageUrl, final String title, final String saveFileAs, final boolean audioOnly) {
    showTransfers(TransfersTab.FilterMode.ALL);
    getBTDownloadMediator().openTelluride(pageUrl, title, saveFileAs, audioOnly);
  }

  /**
   * Download a DASH video-only result and automatically fetch its hidden m4a sibling, muxing both
   * into the saved file so it plays with sound.
   */
  public void openHttpWithMuxAudio(
      final String httpUrl,
      final String title,
      final String saveFileAs,
      final long fileSize,
      final Map<String, String> httpHeaders,
      final String muxAudioUrl,
      final String muxAudioExt,
      final long muxAudioFilesize,
      final Map<String, String> muxAudioHeaders) {
    showTransfers(TransfersTab.FilterMode.ALL);
    getBTDownloadMediator()
        .openHttpWithMuxAudio(
            httpUrl,
            title,
            saveFileAs,
            fileSize,
            httpHeaders,
            muxAudioUrl,
            muxAudioExt,
            muxAudioFilesize,
            muxAudioHeaders);
  }

  /**
   * Starts a search for {@code query} as if the user typed it in the cloud search field of the main
   * window header and pressed Enter.
   *
   * @param query the search text
   */
  public void startSearch(String query) {
    getMainFrame().getApplicationHeader().startSearch(query);
  }

  /**
   * Plays a media source with the OS default application: opens its file when it has one, otherwise
   * opens its URL in the browser. Does nothing for a null source or one with neither.
   *
   * @param source the media to play, may be null
   */
  public void playInOS(MediaSource source) {
    if (source == null) {
      return;
    }
    if (source.getFile() != null) {
      GUIMediator.launchFile(source.getFile());
    } else if (source.getURL() != null) {
      GUIMediator.openURL(source.getURL());
    }
  }

  /** The tabs of the main window. */
  public enum Tabs {
    /** The search tab of the default layout, where search and transfers are separate tabs. */
    SEARCH(I18n.tr("&Search")),
    /** The transfers tab (downloads and seeding torrents). */
    TRANSFERS(I18n.tr("&Transfers")),
    /**
     * The combined search and transfers tab of the split-view layout, chosen by the {@code
     * UI_SEARCH_TRANSFERS_SPLIT_VIEW} setting; when it is enabled, it stands in for {@link #SEARCH}
     * and {@link #TRANSFERS}.
     */
    SEARCH_TRANSFERS(I18n.tr("&Search")),
    /** The library tab, listing files the user has downloaded or shared. */
    LIBRARY(I18n.tr("&Library"));
    boolean navigatedTo;
    private final Action navAction;

    Tabs(String nameWithAmpersand) {
      navAction =
          new NavigationAction(
              nameWithAmpersand,
              I18n.tr("Display the {0} Screen", GUIUtils.stripAmpersand(nameWithAmpersand)));
    }

    /**
     * Returns whether the navigation action of this tab is enabled, i.e. whether the tab is
     * available in the current layout.
     */
    public boolean isEnabled() {
      return navAction.isEnabled();
    }

    void setEnabled(boolean enabled) {
      navAction.setEnabled(enabled);
    }

    private class NavigationAction extends AbstractAction {
      NavigationAction(String name, String description) {
        super(name);
        putValue(Action.LONG_DESCRIPTION, description);
      }

      public void actionPerformed(ActionEvent e) {
        instance().setWindow(Tabs.this);
      }
    }
  }

  /**
   * Returns the single-threaded pool named {@code GUIMediator-background-pool} (one thread,
   * unbounded queue) that the UI uses to run work off the EDT.
   */
  public ThreadPool uiThreadPool() {
    return pool;
  }
}
