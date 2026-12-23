/*
 *     Created by Angel Leon (@gubatron)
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

import com.frostwire.gui.searchfield.SearchField;
import com.frostwire.util.OSUtils;
import com.limegroup.gnutella.gui.*;
import com.limegroup.gnutella.gui.options.panes.*;
import com.limegroup.gnutella.gui.shell.FrostAssociations;
import com.limegroup.gnutella.settings.ApplicationSettings;
import com.limegroup.gnutella.settings.UISettings;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import org.limewire.setting.IntSetting;
import org.limewire.util.CommonUtils;

/**
 * This class constructs the options tree on the left side of the options dialog.
 *
 * <p>The panes that show up when a leaf in the tree is selected are created lazily in {@link
 * OptionsPaneFactory}.
 *
 * <p>If you want to add a new {@link OptionsPane}, add a call to {@link
 * OptionsConstructor#addOption} in the constructor here and add the construction of the pane to
 * {@link OptionsPaneFactory#createOptionsPane(OptionsTreeNode)}.
 */
public final class OptionsConstructor {
  /**
   * Tree node key of the legacy "Shared" options page. No {@code addOption} call in this class
   * registers it, so it is only a name for callers such as the library popup menu.
   */
  public static final String SHARED_KEY = "OPTIONS_SHARED_MAIN_TITLE";

  /**
   * Tree node key of BitTorrent &gt; Basic (save folder, torrent files folder, seeding). It is the
   * default {@code OPTIONS_LAST_SELECTED_KEY} and the page opened from the status bar's BitTorrent
   * items.
   */
  public static final String BITTORRENT_BASIC_KEY = "OPTIONS_BITTORRENT_BASIC_TITLE";

  private static final String BITTORRENT_ADVANCED_KEY = "OPTIONS_BITTORRENT_ADVANCED_TITLE";

  /**
   * Tree node key of the Library page (included folders). Opened when a drop into the library needs
   * the folders changed, and re-initialised after the default save folder changes.
   */
  public static final String LIBRARY_KEY = "OPTIONS_LIBRARY_MAIN_TITLE";

  private static final String BITTORRENT_KEY = "OPTIONS_BITTORRENT_MAIN_TITLE";
  private static final String SHUTDOWN_KEY = "OPTIONS_SHUTDOWN_MAIN_TITLE";
  private static final String STATUS_BAR_KEY = "OPTIONS_STATUS_BAR_MAIN_TITLE";
  private static final String SEARCH_KEY = "OPTIONS_SEARCH_MAIN_TITLE";
  private static final String FILTERS_KEY = "OPTIONS_FILTERS_MAIN_TITLE";
  private static final String IP_FILTER_KEY = "OPTIONS_IP_FILTER_MAIN_TITLE";
  private static final String RESULTS_KEY = "OPTIONS_RESULTS_MAIN_TITLE";
  private static final String ADVANCED_KEY = "OPTIONS_ADVANCED_MAIN_TITLE";
  private static final String CRASH_REPORTS_KEY = "OPTIONS_CRASH_REPORTS_MAIN_TITLE";
  private static final String FIREWALL_KEY = "OPTIONS_FIREWALL_MAIN_TITLE";
  private static final String GUI_KEY = "OPTIONS_GUI_MAIN_TITLE";
  private static final String STARTUP_KEY = "OPTIONS_STARTUP_MAIN_TITLE";
  private static final String PROXY_KEY = "OPTIONS_PROXY_MAIN_TITLE";

  private static final String I2P_GROUP_KEY = "OPTIONS_I2P_GROUP_TITLE";
  private static final String I2P_TORRENTS_KEY = "OPTIONS_I2P_TORRENTS_TITLE";
  private static final String I2P_TUNNELS_KEY = "OPTIONS_I2P_TUNNELS_TITLE";

  /** The key of the Options &gt; I2P &gt; Router page, for opening Options on it. */
  public static final String I2P_KEY = "OPTIONS_I2P_MAIN_TITLE";

  private static final String IPFS_KEY = "OPTIONS_IPFS_MAIN_TITLE";
  private static final String MCP_KEY = "OPTIONS_MCP_MAIN_TITLE";
  private static final String DISTRIBUTED_SEARCH_KEY = "OPTIONS_DISTRIBUTED_SEARCH_MAIN_TITLE";
  private static final String IDENTITY_KEY = "OPTIONS_IDENTITY_MAIN_TITLE";
  private static final String KARMA_KEY = "OPTIONS_KARMA_MAIN_TITLE";
  private static final String PEER_DIRECTORY_KEY = "OPTIONS_PEER_DIRECTORY_MAIN_TITLE";
  private static final String SHARED_TORRENTS_DB_KEY = "OPTIONS_SHARED_TORRENTS_DB_MAIN_TITLE";

  /**
   * Tree node key of Distributed Search &gt; IceBridge, the page that configures the local or
   * remote IceBridge relay.
   */
  public static final String ICEBRIDGE_KEY = "OPTIONS_ICEBRIDGE_MAIN_TITLE";

  private static final String NETWORK_INTERFACE_KEY = "OPTIONS_NETWORK_INTERFACE_MAIN_TITLE";

  /**
   * Tree node key of Advanced &gt; Performance (Automatic, Full or Lite mode), opened from the
   * status bar's Lite indicator.
   */
  public static final String PERFORMANCE_KEY = "OPTIONS_PERFORMANCE_MAIN_TITLE";

  private static final String ASSOCIATIONS_KEY = "OPTIONS_ASSOCIATIONS_MAIN_TITLE";

  /** Handle to the top-level `JDialog</tt window that contains all of the other GUI components. */
  private final JDialog DIALOG;

  /** Stored for convenience to allow using this in helper methods during construction. */
  private final OptionsTreeManager TREE_MANAGER;

  private final SearchField filterTextField;
  private final Map<String, OptionsTreeNode> keysToNodes;

  /**
   * The constructor create all the options windows and their components.
   *
   * @param treeManager the `OptionsTreeManager` instance to use for constructing the main panels
   *     and adding elements
   * @param paneManager the `OptionsPaneManager` instance to use for constructing the main panels
   *     and adding elements
   */
  public OptionsConstructor(
      final OptionsTreeManager treeManager, final OptionsPaneManager paneManager) {
    TREE_MANAGER = treeManager;
    /*
     Stored for convenience to allow using this in helper methods
     during construction.
    */
    keysToNodes = new LinkedHashMap<>();
    final String title = I18n.tr("Options");
    final boolean shouldBeModal = !OSUtils.isMacOSX();
    DIALOG = new JDialog(GUIMediator.getAppFrame(), title, shouldBeModal);
    DIALOG.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
    GUIUtils.addHideAction((JComponent) DIALOG.getContentPane());
    if (UISettings.UI_OPTIONS_DIALOG_HEIGHT.getValue()
        < UISettings.UI_OPTIONS_DIALOG_HEIGHT.getDefaultValue()) {
      UISettings.UI_OPTIONS_DIALOG_HEIGHT.revertToDefault();
    }
    if (UISettings.UI_OPTIONS_DIALOG_WIDTH.getValue()
        < UISettings.UI_OPTIONS_DIALOG_WIDTH.getDefaultValue()) {
      UISettings.UI_OPTIONS_DIALOG_WIDTH.revertToDefault();
    }
    DialogSizeSettingUpdater.install(
        DIALOG, UISettings.UI_OPTIONS_DIALOG_WIDTH, UISettings.UI_OPTIONS_DIALOG_HEIGHT);
    // most Mac users expect changes to be saved when the window
    // is closed, so save them
    DIALOG.addWindowListener(
        new WindowAdapter() {
          public void windowClosing(WindowEvent e) {
            try {
              DialogOption answer = null;
              if (OptionsMediator.instance().isDirty()) {
                answer =
                    GUIMediator.showYesNoCancelMessage(
                        I18n.tr(
                            "You have made changes to some of FrostWire's settings. Would you like to save these changes?"));
                if (answer == DialogOption.YES) {
                  // applyOptions saves the settings off the EDT
                  OptionsMediator.instance().applyOptions();
                }
              }
              if (answer != DialogOption.CANCEL) {
                DIALOG.dispose();
                OptionsMediator.instance().disposeOptions();
              }
            } catch (IOException ioe) {
              // nothing we should do here.  a message should
              // have been displayed to the user with more
              // information
            }
          }
        });
    filterTextField = new SearchField();
    filterTextField.addActionListener(e -> filter());
    DIALOG.getContentPane().add(createContent(filterTextField, treeManager, paneManager));
    OptionsTreeNode node = initializePanels();
    // Measure after the localized nodes exist, including children in collapsed branches.
    TREE_MANAGER.sizeToFitLabels();
    paneManager.show(node);
  }

  static JPanel createContent(
      SearchField filter, OptionsTreeManager tree, OptionsPaneManager panes) {
    filter.setPrompt(I18n.tr("Search here"));
    filter.getAccessibleContext().setAccessibleName(I18n.tr("Search here"));
    filter.putClientProperty("promptForeground", new Color(0x596F80));
    filter.setMargin(new Insets(0, 6, 0, 6));
    int padding = Math.max(0, (34 - filter.getPreferredSize().height) / 2);
    filter.setMargin(new Insets(padding, 6, padding, 6));

    JPanel navigation = new JPanel(new BorderLayout(0, 10));
    navigation.setOpaque(true);
    navigation.setBackground(tree.getComponent().getBackground());
    navigation.setBorder(BorderFactory.createEmptyBorder(14, 12, 12, 12));
    navigation.add(filter, BorderLayout.NORTH);
    navigation.add(tree.getComponent(), BorderLayout.CENTER);

    JScrollPane scroll = new JScrollPane(panes.getComponent());
    scroll.setBorder(BorderFactory.createEmptyBorder());
    scroll.getVerticalScrollBar().setUnitIncrement(16);
    JPanel page = new JPanel(new BorderLayout());
    page.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, DIVIDER));
    page.add(panes.getHeading(), BorderLayout.NORTH);
    page.add(scroll, BorderLayout.CENTER);

    JPanel content = new JPanel(new BorderLayout());
    content.add(navigation, BorderLayout.LINE_START);
    content.add(page, BorderLayout.CENTER);
    content.add(new OptionsButtonPanel().getComponent(), BorderLayout.SOUTH);
    return content;
  }

  static final Color DIVIDER = new Color(128, 149, 166, 86);

  @SuppressWarnings({"unchecked"})
  private OptionsTreeNode initializePanels() {
    // bittorrent
    addGroupTreeNode(OptionsMediator.ROOT_NODE_KEY, BITTORRENT_KEY, I18n.tr("BitTorrent"));
    addOption(
        BITTORRENT_KEY,
        BITTORRENT_BASIC_KEY,
        I18n.tr("Basic"),
        TorrentSaveFolderPaneItem.class,
        TorrentFilesFolderPaneItem.class,
        TorrentSeedingSettingPaneItem.class);
    addOption(
        BITTORRENT_KEY,
        BITTORRENT_ADVANCED_KEY,
        I18n.tr("Advanced"),
        TorrentGlobalSpeedPaneItem.class,
        TorrentConnectionPaneItem.class);
    // library
    // REMOVE:WI-FI
    // addOption(OptionsMediator.ROOT_NODE_KEY, LIBRARY_KEY, I18n.tr("Library"),
    // LibraryFoldersPaneItem.class, WiFiSharingPaneItem.class, LibraryInternetRadioPaneItem.class);
    addOption(
        OptionsMediator.ROOT_NODE_KEY,
        LIBRARY_KEY,
        I18n.tr("Library"),
        LibraryFoldersPaneItem.class);
    // search options
    addOption(
        OptionsMediator.ROOT_NODE_KEY,
        SEARCH_KEY,
        I18n.tr("Searching"),
        SearchEnginesPaneItem.class,
        MaximumSearchesPaneItem.class,
        SmartSearchDBPaneItem.class,
        DetailsPaneItem.class,
        AutoSearchClipboardURLsPaneItem.class);
    // status bar
    addOption(
        OptionsMediator.ROOT_NODE_KEY,
        STATUS_BAR_KEY,
        I18n.tr("Status Bar"),
        StatusBarConnectionQualityPaneItem.class,
        StatusBarFirewallPaneItem.class,
        StatusBarBandwidthPaneItem.class); // Removed Lime Store
    // view options
    if (OSUtils.isWindows()) {
      addOption(
          OptionsMediator.ROOT_NODE_KEY,
          GUI_KEY,
          I18n.tr("View"),
          PopupsPaneItem.class,
          ShowPromoOverlaysPaneItem.class,
          ShowFrostWireRecommendationsPaneItem.class,
          AutoCompletePaneItem.class);
    } else {
      addOption(
          OptionsMediator.ROOT_NODE_KEY,
          GUI_KEY,
          I18n.tr("View"),
          PopupsPaneItem.class,
          ShowPromoOverlaysPaneItem.class,
          AutoCompletePaneItem.class);
    }
    // filter options
    addGroupTreeNode(OptionsMediator.ROOT_NODE_KEY, FILTERS_KEY, I18n.tr("Filters"));
    addOption(FILTERS_KEY, IP_FILTER_KEY, I18n.tr("IP Filter"), IPFilterPaneItem.class);
    addOption(FILTERS_KEY, RESULTS_KEY, I18n.tr("Keywords"), IgnoreResultsPaneItem.class);
    // I2P: its router, how torrents use it, and its tunnels
    addGroupTreeNode(OptionsMediator.ROOT_NODE_KEY, I2P_GROUP_KEY, I18n.tr("I2P"));
    addOption(I2P_GROUP_KEY, I2P_KEY, I18n.tr("Router"), I2PRouterPaneItem.class);
    addOption(I2P_GROUP_KEY, I2P_TORRENTS_KEY, I18n.tr("Torrents"), I2PTorrentsPaneItem.class);
    addOption(I2P_GROUP_KEY, I2P_TUNNELS_KEY, I18n.tr("Tunnels"), I2PTunnelsPaneItem.class);
    addOption(OptionsMediator.ROOT_NODE_KEY, IPFS_KEY, I18n.tr("IPFS"), IpfsPaneItem.class);
    // advanced options
    addGroupTreeNode(OptionsMediator.ROOT_NODE_KEY, ADVANCED_KEY, I18n.tr("Advanced"));
    addOption(
        ADVANCED_KEY,
        CRASH_REPORTS_KEY,
        IcebaseReportsText.optionsNodeTitle(),
        IcebaseReportsPaneItem.class);
    addOption(ADVANCED_KEY, FIREWALL_KEY, I18n.tr("Firewall"), RouterConfigurationPaneItem.class);
    addOption(
        ADVANCED_KEY, PROXY_KEY, I18n.tr("Proxy"), ProxyPaneItem.class, ProxyLoginPaneItem.class);
    addOption(
        ADVANCED_KEY,
        NETWORK_INTERFACE_KEY,
        I18n.tr("Network Interface"),
        NetworkInterfacePaneItem.class);
    addOption(ADVANCED_KEY, PERFORMANCE_KEY, I18n.tr("Performance"), PerformancePaneItem.class);
    if (FrostAssociations.anyAssociationsSupported()) {
      addOption(
          ADVANCED_KEY,
          ASSOCIATIONS_KEY,
          I18n.tr("File Associations"),
          AssociationPreferencePaneItem.class);
    }
    if (!CommonUtils.isPortable() && GUIUtils.shouldShowStartOnStartupWindow()) {
      addOption(ADVANCED_KEY, STARTUP_KEY, I18n.tr("System Boot"), StartupPaneItem.class);
    }
    if (!OSUtils.isAnyMac()) {
      addOption(
          OptionsMediator.ROOT_NODE_KEY,
          SHUTDOWN_KEY,
          I18n.tr("System Tray"),
          ShutdownPaneItem.class);
    }
    addOption(
        OptionsMediator.ROOT_NODE_KEY, MCP_KEY, I18n.tr("MCP Server"), MCPSettingsPaneItem.class);
    addGroupTreeNode(
        OptionsMediator.ROOT_NODE_KEY, DISTRIBUTED_SEARCH_KEY, I18n.tr("Distributed Search"));
    addOption(
        DISTRIBUTED_SEARCH_KEY,
        ICEBRIDGE_KEY,
        I18n.tr("IceBridge"),
        IceBridgeSettingsPaneItem.class);
    addOption(
        DISTRIBUTED_SEARCH_KEY, IDENTITY_KEY, I18n.tr("Identity"), IdentitySettingsPaneItem.class);
    addOption(DISTRIBUTED_SEARCH_KEY, KARMA_KEY, I18n.tr("Karma"), KarmaSettingsPaneItem.class);
    addOption(
        DISTRIBUTED_SEARCH_KEY,
        PEER_DIRECTORY_KEY,
        I18n.tr("Peers"),
        PeerDirectorySettingsPaneItem.class);
    addOption(
        DISTRIBUTED_SEARCH_KEY,
        SHARED_TORRENTS_DB_KEY,
        I18n.tr("Shared Torrents"),
        SharedTorrentsDatabasePaneItem.class);
    OptionsTreeNode node =
        keysToNodes.get(ApplicationSettings.OPTIONS_LAST_SELECTED_KEY.getValue());
    if (node == null) {
      ApplicationSettings.OPTIONS_LAST_SELECTED_KEY.revertToDefault();
      node = keysToNodes.get(ApplicationSettings.OPTIONS_LAST_SELECTED_KEY.getValue());
    }
    return node;
  }

  /**
   * Adds a parent node to the tree. This node serves navigational purposes only, and so has no
   * corresponding `OptionsPane`. This method allows for multiple tiers of parent nodes, not only
   * top-level parents.
   *
   * @param parentKey the key of the parent node to add this parent node to
   * @param childKey the key of the new parent node that is a child of the `parentKey` argument
   */
  private void addGroupTreeNode(final String parentKey, final String childKey, String label) {
    TREE_MANAGER.addNode(parentKey, childKey, label, label);
  }

  /**
   * Adds the specified key and `OptionsPane` to current set of options. This adds this
   * `OptionsPane` to the set of `OptionsPane`s the user can select.
   *
   * @param parentKey the key of the parent node to add the new node to
   */
  @SafeVarargs
  private OptionsTreeNode addOption(
      final String parentKey,
      final String childKey,
      final String label,
      Class<? extends AbstractPaneItem>... clazzes) {
    OptionsTreeNode node =
        TREE_MANAGER.addNode(parentKey, childKey, label, label + " " + extractLabels(clazzes));
    // Copied element by element: handing the varargs array itself on is unchecked.
    List<Class<? extends AbstractPaneItem>> classes = new ArrayList<>(clazzes.length);
    for (Class<? extends AbstractPaneItem> clazz : clazzes) {
      classes.add(clazz);
    }
    node.setClasses(Collections.unmodifiableList(classes));
    keysToNodes.put(childKey, node);
    return node;
  }

  private String extractLabels(Class<?>... clazzes) {
    StringBuilder sb = new StringBuilder();
    for (Class<?> clazz : clazzes) {
      Field[] fields = clazz.getFields();
      for (Field field : fields) {
        if ((field.getModifiers() & Modifier.FINAL) != 0 && field.getType() == String.class) {
          try {
            sb.append(field.get(null));
            sb.append(" ");
          } catch (Exception e) {
            // ignore
          }
        }
      }
    }
    return sb.toString();
  }

  /**
   * Makes the options window either visible or not visible depending on the boolean argument.
   *
   * @param visible `boolean` value specifying whether the options window should be made visible or
   *     not visible
   * @param key the unique identifying key of the panel to show
   */
  void setOptionsVisible(boolean visible, final String key) {
    if (!visible) {
      DIALOG.dispose();
      OptionsMediator.instance().disposeOptions();
    } else {
      GUIUtils.centerOnScreen(DIALOG);
      // Takes no drops: no drag-and-drop registration with the OS when realized (#1471).
      DropTargets.removeAll(DIALOG);
      DIALOG.pack();
      DIALOG.setSize(
          UISettings.UI_OPTIONS_DIALOG_WIDTH.getValue(),
          UISettings.UI_OPTIONS_DIALOG_HEIGHT.getValue());
      //  initial tree selection
      if (key == null) {
        TREE_MANAGER.setSelection(ApplicationSettings.OPTIONS_LAST_SELECTED_KEY.getValue());
      } else {
        TREE_MANAGER.setSelection(key);
      }
      // make tree component the default component instead of the search field
      TREE_MANAGER.getComponent().requestFocusInWindow();
      DIALOG.setVisible(true);
    }
  }

  /**
   * Returns if the Options Box is visible.
   *
   * @return true if the Options Box is visible.
   */
  public boolean isOptionsVisible() {
    return DIALOG.isVisible();
  }

  /**
   * Returns the main `JDialog` instance for the options window, allowing other components to
   * position themselves accordingly.
   *
   * @return the main options `JDialog` window
   */
  JDialog getMainOptionsComponent() {
    return DIALOG;
  }

  private void filter() {
    TREE_MANAGER.setFilterText(filterTextField.getText());
  }

  /**
   * Inner class that computes meaningful default dialog sizes for the options dialog for different
   * font size increments.
   *
   * <p>It also updates the width and height setting if the user changes the dialog size manually.
   */
  static class DialogSizeSettingUpdater {
    static void install(JDialog dialog, IntSetting widthSetting, IntSetting heightSetting) {
      int width = widthSetting.getValue();
      int height = heightSetting.getValue();
      dialog.setSize(width, height);
      dialog.addComponentListener(new SizeChangeListener(widthSetting, heightSetting));
    }

    private static class SizeChangeListener extends ComponentAdapter {
      private final IntSetting widthSetting;
      private final IntSetting heightSetting;

      SizeChangeListener(IntSetting widthSetting, IntSetting heightSetting) {
        this.widthSetting = widthSetting;
        this.heightSetting = heightSetting;
      }

      @Override
      public void componentResized(ComponentEvent e) {
        Component c = e.getComponent();
        if (c.getWidth() != widthSetting.getValue() || c.getHeight() != heightSetting.getValue()) {
          widthSetting.setValue(c.getWidth());
          heightSetting.setValue(c.getHeight());
        }
      }
    }
  }
}
