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

package com.limegroup.gnutella.gui.options;

import com.frostwire.bittorrent.BTEngine;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.gui.util.BackgroundSettingsSave;
import com.limegroup.gnutella.settings.ApplicationSettings;
import com.limegroup.gnutella.settings.LibrarySettings;
import java.io.IOException;
import javax.swing.*;
import org.limewire.setting.SettingsGroupManager;

/**
 * This class acts as a mediator for the different components of the options window. This class
 * maintains references to the `OptionsTreeManager` and `OptionsPaneManager`, the two primary
 * classes that it delegates to.
 */
public final class OptionsMediator {
  /** Constant for the key for the root node in the tree. */
  static final String ROOT_NODE_KEY = "OPTIONS_ROOT_NODE";

  /** Singleton constant for easy access to the options mediator. */
  private static final OptionsMediator INSTANCE = new OptionsMediator();

  /**
   * Constant for the class that manages the current options pane displayed to the user. (It is fine
   * to construct this here since they do not reference this class.)
   */
  private static OptionsPaneManager _paneManager = null;

  /**
   * Constant for the class that manages the current options tree displayed to the user. (It is fine
   * to construct this here since they do not reference this class.)
   */
  private static OptionsTreeManager _treeManager = null;

  /** Class that handles constructing all of the elements of the options windows. */
  private static OptionsConstructor _constructor = null;

  /**
   * Private constructor to ensure that this class cannot be constructed from another class. The
   * constructor does very little to alleviate construction conflicts with classes that may use the
   * mediator.
   */
  private OptionsMediator() {
    GUIMediator.setSplashScreenString(I18n.tr("Loading Options Window..."));
  }

  /**
   * Singleton accessor for this class.
   *
   * @return the `OptionsMediator` instance
   */
  public static synchronized OptionsMediator instance() {
    return INSTANCE;
  }

  /**
   * Makes the options window either visible or not visible depending on the boolean argument.
   *
   * @param visible `boolean` value specifying whether the options window should be made visible or
   *     not visible
   * @param key the unique identifying key of the panel to show
   */
  public final void setOptionsVisible(boolean visible, final String key) {
    if (_constructor == null) {
      if (!visible) return;
      updateTheme();
    }
    _paneManager.initOptions();
    _constructor.setOptionsVisible(visible, key);
  }

  /**
   * Basically the inverse operation to {@link #updateTheme()}.
   *
   * <p>Is called from OptionsConstructor when the dialog is disposed.
   */
  final void disposeOptions() {
    _constructor = null;
    _paneManager = null;
    _treeManager = null;
  }

  /**
   * Returns true if the Options Box is visible.
   *
   * @return true if the Options Box is visible.
   */
  public final boolean isOptionsVisible() {
    if (_constructor == null) return false;
    return _constructor.isOptionsVisible();
  }

  /**
   * Makes the options window either visible or not visible depending on the boolean argument.
   *
   * @param visible `boolean` value specifying whether the options window should be made visible or
   *     not visible
   */
  public final void setOptionsVisible(boolean visible) {
    setOptionsVisible(visible, null);
  }

  /**
   * Handles the selection of a new panel as the currently visible panel.
   *
   * @param node the node of the panel to show
   */
  public final void handleSelection(final OptionsTreeNode node) {
    // A tree click can still be dispatched after the dialog was disposed (a modal dialog's
    // nested event loop keeps delivering events): there is no pane left to show (#1594).
    OptionsPaneManager paneManager = _paneManager;
    OptionsConstructor constructor = _constructor;
    if (paneManager == null || constructor == null) {
      return;
    }
    paneManager.show(node);
    if (constructor.isOptionsVisible()) {
      ApplicationSettings.OPTIONS_LAST_SELECTED_KEY.setValue(node.getTitleKey());
    }
  }

  /**
   * Applies the current settings in the options windows, storing them to disk. This method
   * delegates to the `OptionsPaneManager`.
   *
   * @throws IOException if the options could not be fully applied
   */
  public final void applyOptions() throws IOException {
    // An OK or Apply click can still be dispatched after the dialog was disposed (a second click
    // on a slow computer, or one queued behind the first): there are no panes left to apply, and
    // the first click already saved them (Icebase #687d12d4a0f9).
    OptionsPaneManager paneManager = _paneManager;
    if (paneManager == null) {
      return;
    }
    paneManager.applyOptions();
    BackgroundSettingsSave.request();
  }

  /** Determines if any of the settings are dirty. */
  public final boolean isDirty() {
    if (_paneManager == null) return false;
    return _paneManager.isDirty();
  }

  /** Reverts options to their defaults. */
  final void revertOptions() {
    SettingsGroupManager.instance().revertToDefault();
    // libtorrent's session can take seconds to answer: never wait for it on the EDT (#1568)
    BackgroundQueuedExecutorService.schedule(
        () -> BTEngine.getInstance().revertToDefaultConfiguration());
    LibrarySettings.setupInitialLibraryFolders();
    GUIMediator.showRestartDialog(
        I18n.tr("One or more options will take effect the next time FrostWire is restarted."));
  }

  /**
   * Returns the main `JDialog` instance for the options window, allowing other components to
   * position themselves accordingly.
   *
   * @return the main options `JDialog` window
   */
  public JDialog getMainOptionsComponent() {
    if (_constructor == null) updateTheme();
    return _constructor.getMainOptionsComponent();
  }

  // Implements ThemeObserver interface
  private void updateTheme() {
    _paneManager = new OptionsPaneManager();
    _treeManager = new OptionsTreeManager();
    _constructor = new OptionsConstructor(_treeManager, _paneManager);
  }

  /**
   * Reloads the controls of one options pane from the saved settings, discarding unsaved edits in
   * it.
   *
   * <p>Does nothing when the options window's panes have not been built yet or no pane has the key.
   *
   * @param paneKey the options tree node key of the pane, such as {@link
   *     OptionsConstructor#LIBRARY_KEY}
   */
  public void reinitPane(String paneKey) {
    OptionsPaneManager paneManager = _paneManager;
    if (paneManager == null) {
      return;
    }
    paneManager.reinitPane(paneKey);
  }
}
