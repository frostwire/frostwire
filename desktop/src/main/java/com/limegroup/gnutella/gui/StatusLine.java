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

import com.formdev.flatlaf.FlatLaf;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.gui.bittorrent.BTDownloadMediator;
import com.frostwire.gui.theme.IconRepainter;
import com.frostwire.gui.theme.SkinCheckBoxMenuItem;
import com.frostwire.gui.theme.SkinPopupMenu;
import com.frostwire.gui.theme.ThemeMediator;
import com.frostwire.gui.theme.ToolTipText;
import com.frostwire.util.Logger;
import com.limegroup.gnutella.gui.actions.LimeAction;
import com.limegroup.gnutella.gui.options.OptionsConstructor;
import com.limegroup.gnutella.gui.options.OptionsMediator;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import com.limegroup.gnutella.gui.util.SwingDebouncer;
import com.limegroup.gnutella.settings.ApplicationSettings;
import com.limegroup.gnutella.settings.SharingSettings;
import com.limegroup.gnutella.settings.StatusBarSettings;
import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
import javax.swing.border.Border;
import org.limewire.setting.BooleanSetting;

/**
 * The component for the space at the bottom of the main application window, including the connected
 * status and the media player.
 */
public final class StatusLine {
  private static final Logger LOG = Logger.getLogger(StatusLine.class);

  /** Quiet period after the last window resize event before the bar is rebuilt. */
  private static final int RESIZE_REFRESH_DELAY_MS = 200;

  /** The different connection status possibilities. */
  static final int STATUS_DISCONNECTED = 0;

  static final int STATUS_TURBOCHARGED = 1;
  private final ImageIcon[] _connectionQualityMeterIcons = new ImageIcon[7];
  private VPNStatusRefresher vpnStatusRefresher;
  private VPNStatusButton vpnStatusButton;
  private I2PStatusButton i2pStatusButton;
  private VPNDropProtectionCheckbox vpnDropProtectionCheckbox;

  /** The main container for the status line component. */
  private JPanel BAR;

  /**
   * The left most panel containing the connection quality. The switcher changes the actual
   * ImageIcons on this panel.
   */
  private JLabel connectionQualityMeter;

  /** The button for the current language flag to allow language switching */
  private LanguageButton languageButton;

  /** The label with the firewall status. */
  private JLabel firewallStatus;

  /** The labels for displaying the bandwidth usage. */
  private JLabel bandwidthUsageDown;

  private JLabel bandwidthUsageUp;

  /** The right-click listener for the status bar. */
  private final MouseAdapter STATUS_BAR_LISTENER =
      new MouseAdapter() {
        public void mousePressed(MouseEvent me) {
          processMouseEvent(me);
        }

        public void mouseReleased(MouseEvent me) {
          processMouseEvent(me);
        }

        public void mouseClicked(MouseEvent me) {
          processMouseEvent(me);
        }

        void processMouseEvent(MouseEvent me) {
          final Component clickedComponent = me.getComponent();
          if (me.isPopupTrigger()) {
            JPopupMenu jpm = new SkinPopupMenu();
            //  add 'Show Connection Quality' menu item
            JCheckBoxMenuItem jcbmi = new SkinCheckBoxMenuItem(new ShowConnectionQualityAction());
            jcbmi.setState(StatusBarSettings.CONNECTION_QUALITY_DISPLAY_ENABLED.getValue());
            jpm.add(jcbmi);
            jcbmi = new SkinCheckBoxMenuItem(new ShowVPNAction());
            jcbmi.setState(StatusBarSettings.VPN_DISPLAY_ENABLED.getValue());
            jpm.add(jcbmi);
            jcbmi = new SkinCheckBoxMenuItem(new ShowI2PAction());
            jcbmi.setState(StatusBarSettings.I2P_DISPLAY_ENABLED.getValue());
            jpm.add(jcbmi);
            jcbmi = new SkinCheckBoxMenuItem(new ShowVPNDropProtectionAction());
            jcbmi.setState(StatusBarSettings.VPN_DROP_PROTECTION_DISPLAY_ENABLED.getValue());
            jpm.add(jcbmi);
            //  add 'Show International Localization' menu item
            jcbmi = new SkinCheckBoxMenuItem(new ShowLanguageStatusAction());
            jcbmi.setState(getLanguageSetting().getValue());
            jpm.add(jcbmi);
            //  add 'Show Firewall Status' menu item
            jcbmi = new SkinCheckBoxMenuItem(new ShowFirewallStatusAction());
            jcbmi.setState(StatusBarSettings.FIREWALL_DISPLAY_ENABLED.getValue());
            jpm.add(jcbmi);
            //  add 'Show Bandwidth Consumption' menu item
            jcbmi = new SkinCheckBoxMenuItem(new ShowBandwidthConsumptionAction());
            jcbmi.setState(StatusBarSettings.BANDWIDTH_DISPLAY_ENABLED.getValue());
            jpm.add(jcbmi);

            jpm.pack();
            jpm.show(clickedComponent, me.getX(), me.getY());
          } else {
            // if they click on the speed indicators show them the active transfers.
            if (clickedComponent == bandwidthUsageUp || clickedComponent == bandwidthUsageDown) {
              final GUIMediator.Tabs transfersTab =
                  GUIMediator.Tabs.TRANSFERS.isEnabled()
                      ? GUIMediator.Tabs.TRANSFERS
                      : GUIMediator.Tabs.SEARCH_TRANSFERS;
              GUIMediator.instance().setWindow(transfersTab);
            }
          }
        }
      };

  private IconButton xButton;
  private IconButton facebookButton;
  private IconButton seedingStatusButton;
  private DonationButtons donationButtons;
  private IconButton settingsButton;

  /**
   * Variables for the center portion of the status bar, which can display the StatusComponent
   * (progress bar during program load), the UpdatePanel (notification that a new version of
   * FrostWire is available), and the StatusLinkHandler (ads for going PRO).
   */
  private StatusComponent STATUS_COMPONENT;

  private JPanel centerPanel;

  // ------------------------------------------------------------------------
  //  Construction
  /// ////////////////////////////////////////////////////////////////////////
  private Component centerComponent;

  /** True once loadFinished() replaced the "Preparing FrostWire..." component. */
  private boolean centerPanelReplaced;

  /** The suggestion to try Lite mode while it shows, else null. */
  private Component performanceNotice;

  /** Status bar width the indicators were last laid out for after a resize. */
  private int lastResizeRefreshWidth = -1;

  private final SwingDebouncer resizeRefresh =
      new SwingDebouncer(RESIZE_REFRESH_DELAY_MS, this::refreshAfterResize);

  private long _nextUpdateTime = System.currentTimeMillis();

  private boolean previousSeedingStatus;

  /**
   * The indicator glyphs, see {@link StatusGlyph#rasterize()}, or null until a worker has drawn
   * them; until then the preloaded theme images show. EDT only.
   */
  private Icon[][] glyphs;

  /** The quality and DHT node count the meter shows, -1 before its first update. EDT only. */
  private int shownQuality = -1;

  private long shownDhtNodes = -1;

  /** The last firewall reading, null until the engine has answered. EDT only. */
  private Boolean shownNotFirewalled;

  /** Creates a new status line in the disconnected state. */
  StatusLine() {
    // Create the BAR panel immediately so it can be added to the layout
    getComponent();
    // Draw the indicator glyphs on a worker, never on the EDT; the theme images show meanwhile.
    DesktopParallelExecutor.execute(
        () -> {
          final Icon[][] icons;
          try {
            icons = StatusGlyph.rasterize();
          } catch (RuntimeException e) {
            LOG.warn("Could not draw the status bar glyphs, keeping the theme images", e);
            return;
          }
          SwingUtilities.invokeLater(() -> applyGlyphs(icons));
        });

    // Defer all expensive initialization to avoid EDT violation
    // StatusLine initialization triggers >2 second EDT blocking during startup
    SwingUtilities.invokeLater(
        () -> {
          GUIMediator.setSplashScreenString(I18n.tr("Loading Status Window..."));
          getComponent().addMouseListener(STATUS_BAR_LISTENER);
          // refresh() decides which indicators fit from the bar's width, so re-lay it out when the
          // bar itself is resized: on its first real layout at startup and whenever the window
          // width changes. Live resizes fire many events; rebuild once after they settle.
          getComponent()
              .addComponentListener(
                  new ComponentAdapter() {
                    @Override
                    public void componentResized(ComponentEvent arg0) {
                      resizeRefresh.trigger();
                    }
                  });
          GUIMediator.setSplashScreenString(
              I18n.tr("Creating donation buttons so you can give us a hand..."));
          createDonationButtonsComponent();
          //  make icons and panels for connection quality
          GUIMediator.setSplashScreenString(I18n.tr("Creating Connection Quality Indicator..."));
          createConnectionQualityPanel();
          // VPN status
          vpnStatusButton = new VPNStatusButton();
          i2pStatusButton = new I2PStatusButton();
          vpnStatusRefresher = VPNStatusRefresher.getInstance();
          // The indicator has a fixed footprint. Rebuilding the bar on a VPN result detaches
          // unrelated controls and forces a synchronous layout of every indicator on the EDT.
          vpnStatusRefresher.addRefreshListener(vpnStatusButton);
          // VPN-Drop protection checkbox
          vpnDropProtectionCheckbox = new VPNDropProtectionCheckbox();
          vpnStatusRefresher.addRefreshListener(
              (vpnIsOn) -> {
                if (vpnDropProtectionCheckbox != null) {
                  vpnDropProtectionCheckbox.updateCheckboxState();
                }
              });
          //  make the 'Language' button
          GUIMediator.setSplashScreenString(I18n.tr("Adding flags here and there..."));
          createLanguageButton();
          //  make the 'Firewall Status' label
          GUIMediator.setSplashScreenString(
              I18n.tr("Playing with pixels for the Firewall indicator..."));
          createFirewallLabel();
          //  make the 'Bandwidth Usage' label
          bandwidthUsageDown = new LazyTooltip((ImageIcon) null);
          bandwidthUsageUp = new LazyTooltip((ImageIcon) null);
          createBandwidthLabel();
          // make the social buttons
          GUIMediator.setSplashScreenString(I18n.tr("Learning to socialize on Facebook..."));
          createXButton();
          createFacebookButton();
          createSettingsButton();
          // male Seeding status label
          GUIMediator.setSplashScreenString(I18n.tr("Painting seeding sign..."));
          createSeedingStatusLabel();
          //  make the center panel
          GUIMediator.setSplashScreenString(I18n.tr("Creating center panel..."));
          createCenterPanel();
          // Set the bars to not be connected.
          setConnectionQuality(0);

          /*
           The refresh listener for updating the bandwidth usage every second.
          */
          GUIMediator.addRefreshListener(
              () -> {
                if (StatusBarSettings.BANDWIDTH_DISPLAY_ENABLED.getValue()) {
                  updateBandwidth();
                }
                updateCenterPanel();
              });
          refresh();
        });
  }

  /**
   * Re-applies the last known VPN status to the VPN status button, so its "VPN Off: BitTorrent
   * disabled" warning label reflects a change of the VPN-Drop protection setting. Does nothing
   * before the button is built.
   */
  public void updateVPNDropProtectionLabelState() {
    if (vpnStatusButton != null) {
      vpnStatusButton.onStatusUpdated(vpnStatusButton.getLastVPNStatus());
    }
  }

  /**
   * Sets the status bar VPN-Drop protection checkbox to the current value of the {@code
   * VPN_DROP_PROTECTION} setting. Does nothing before the checkbox is built.
   */
  public void updateVPNDropProtectionCheckboxState() {
    if (vpnDropProtectionCheckbox != null) {
      vpnDropProtectionCheckbox.updateCheckboxState();
    }
  }

  private void createDonationButtonsComponent() {
    donationButtons = new DonationButtons();
  }

  private void createXButton() {
    xButton = new IconButton("X", true);
    initSocialButton(xButton, I18n.tr("Follow us @frostwire"), GUIConstants.X_FROSTWIRE_URL);
  }

  private void createFacebookButton() {
    facebookButton = new IconButton("FACEBOOK", true);
    initSocialButton(
        facebookButton,
        I18n.tr(
            "Like FrostWire on Facebook and stay in touch with the community. Get Help and Help Others."),
        GUIConstants.FACEBOOK_FROSTWIRE_URL);
  }

  private void createSettingsButton() {
    // see icon_mapping.properties for the icon name (settings_gray_large.png)
    settingsButton = new IconButton("STATUS_LINE_SETTINGS_BUTTON", true);
    settingsButton.setAction(new SettingsButtonAction());
  }

  private void initSocialButton(IconButton socialButton, String toolTipText, final String url) {
    socialButton.setToolTipText(I18n.tr(toolTipText));
    socialButton.addActionListener(arg0 -> GUIMediator.openURL(url));
  }

  /**
   * Plain text, a line break between the title and the explanation: the translations carry {@code
   * <b>} and {@code <p>}, and a tooltip that starts with {@code <html>} is parsed and laid out on
   * the EDT each time it is shown.
   */
  static String seedingToolTipText(boolean seeding) {
    return ToolTipText.plain(
        seeding
            ? I18n.tr("<b>Seeding</b><p>completed torrent downloads.</p>")
            : I18n.tr(
                "<b>Not Seeding</b><p>File chunks might be shared only during a torrent download.</p>"));
  }

  private void createSeedingStatusLabel() {
    seedingStatusButton =
        new IconButton("", "SEEDING", true) {
          /** Widest width asked for so far, see {@link SteadyLabel}. */
          private int widest;

          @Override
          public String getToolTipText() {
            return seedingToolTipText(SharingSettings.SEED_FINISHED_TORRENTS.getValue());
          }

          @Override
          public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            widest = Math.max(widest, size.width);
            size.width = widest;
            return size;
          }

          /**
           * A theme switch or the Small Icons toggle puts IconButton's mapped SEEDING icon back:
           * show the current state's icon and rollover again. JButton's constructor calls this
           * before the button is assigned, when there is no state to show yet.
           */
          @Override
          public void updateUI() {
            super.updateUI();
            if (seedingStatusButton == this) {
              showSeedingIcon(previousSeedingStatus);
            }
          }
        };
    seedingStatusButton.setText(I18n.tr("Not Seeding")); // Default text
    showSeedingIcon(false); // after setText, which puts the button's mapped icon back
    previousSeedingStatus = false; // Set default value
    seedingStatusButton.addActionListener(
        e ->
            GUIMediator.instance()
                .setOptionsVisible(true, OptionsConstructor.BITTORRENT_BASIC_KEY));
    ToolTipManager.sharedInstance().registerComponent(seedingStatusButton);
  }

  /**
   * Redraws the status bar based on changes to StatusBarSettings, and makes sure it has room to add
   * an indicator before adding it.
   */
  public void refresh() {
    // System.out.println("StatusLine refresh...");
    if (getComponent() != null) {
      getComponent().removeAll();
      //  figure out remaining width, and do not add indicators if no room
      int sepWidth = DIVIDER_WIDTH;
      int remainingWidth = BAR.getWidth();
      if (remainingWidth <= 0) remainingWidth = ApplicationSettings.APP_WIDTH.getValue();
      //  subtract player as needed
      remainingWidth -= sepWidth;
      remainingWidth -= GUIConstants.SEPARATOR / 2;
      boolean showDonation =
          donationButtons != null && StatusBarSettings.DONATION_BUTTONS_DISPLAY_ENABLED.getValue();
      if (showDonation) {
        remainingWidth -= donationButtons.getPreferredSize().width + GUIConstants.SEPARATOR;
      }
      //  subtract center component
      int indicatorWidth = 0;
      if (centerComponent != null) {
        indicatorWidth = centerComponent.getWidth();
        remainingWidth -= indicatorWidth;
      }
      //  add components to panel, if room
      GridBagConstraints gbc = new GridBagConstraints();
      gbc.insets = new Insets(0, 0, 0, 0);
      gbc.weightx = 0;
      gbc.fill = GridBagConstraints.NONE;
      gbc.anchor = GridBagConstraints.CENTER;
      gbc.gridx = GridBagConstraints.RELATIVE;
      //  add connection quality indicator if there's room
      if (StatusBarSettings.CONNECTION_QUALITY_DISPLAY_ENABLED.getValue()) {
        remainingWidth = addStatusIndicator(connectionQualityMeter, sepWidth, remainingWidth, gbc);
      }
      if (StatusBarSettings.VPN_DISPLAY_ENABLED.getValue()) {
        vpnStatusRefresher.refresh(); // async call
        remainingWidth = addStatusIndicator(vpnStatusButton, sepWidth, remainingWidth, gbc);
      }
      if (StatusBarSettings.I2P_DISPLAY_ENABLED.getValue()) {
        remainingWidth = addStatusIndicator(i2pStatusButton, sepWidth, remainingWidth, gbc);
      }
      //  add VPN-Drop protection checkbox if enabled and there's room
      if (StatusBarSettings.VPN_DROP_PROTECTION_DISPLAY_ENABLED.getValue()
          && vpnDropProtectionCheckbox != null) {
        remainingWidth =
            addStatusIndicator(vpnDropProtectionCheckbox, sepWidth, remainingWidth, gbc);
      }
      //  add the language button if there's room
      if (getLanguageSetting().getValue() && remainingWidth > indicatorWidth) {
        remainingWidth = addStatusIndicator(languageButton, sepWidth, remainingWidth, gbc);
      }
      //  then add firewall display if there's room
      if (StatusBarSettings.FIREWALL_DISPLAY_ENABLED.getValue()) {
        BAR.add(Box.createHorizontalStrut(GUIConstants.SEPARATOR), gbc);
        remainingWidth = addStatusIndicator(firewallStatus, sepWidth, remainingWidth, gbc);
        updateFirewall();
      }
      //  add bandwidth display if there's room
      indicatorWidth =
          GUIConstants.SEPARATOR
              + GUIConstants.SEPARATOR / 2
              + sepWidth
              + Math.max(
                  (int) bandwidthUsageDown.getMinimumSize().getWidth(),
                  bandwidthUsageDown.getWidth())
              + Math.max(
                  (int) bandwidthUsageUp.getMinimumSize().getWidth(), bandwidthUsageUp.getWidth());
      if (StatusBarSettings.BANDWIDTH_DISPLAY_ENABLED.getValue()
          && remainingWidth > indicatorWidth) {
        BAR.add(Box.createHorizontalStrut(GUIConstants.SEPARATOR / 2), gbc);
        BAR.add(bandwidthUsageDown, gbc);
        BAR.add(Box.createHorizontalStrut(GUIConstants.SEPARATOR), gbc);
        BAR.add(bandwidthUsageUp, gbc);
        BAR.add(Box.createHorizontalStrut(GUIConstants.SEPARATOR / 2), gbc);
        BAR.add(createSeparator(), gbc);
        // remainingWidth -= indicatorWidth;
      }
      gbc = new GridBagConstraints();
      gbc.gridx = GridBagConstraints.RELATIVE;
      if (seedingStatusButton != null) {
        BAR.add(seedingStatusButton, gbc);
        BAR.add(Box.createHorizontalStrut(GUIConstants.SEPARATOR / 2), gbc);
        Component sep = createSeparator();
        if (sep != null) {
          BAR.add(sep, gbc);
        }
        updateSeedingStatus();
        BAR.add(Box.createHorizontalStrut(GUIConstants.SEPARATOR), gbc);
      }
      // FrostWire's accounts: X first, then Facebook
      if (xButton != null) {
        BAR.add(xButton, gbc);
        BAR.add(Box.createHorizontalStrut(GUIConstants.SEPARATOR), gbc);
      }
      if (facebookButton != null) {
        BAR.add(facebookButton, gbc);
        BAR.add(Box.createHorizontalStrut(GUIConstants.SEPARATOR), gbc);
      }
      Component sep = createSeparator();
      if (sep != null) {
        BAR.add(sep, gbc);
        BAR.add(Box.createHorizontalStrut(GUIConstants.SEPARATOR), gbc);
      }
      //  make center panel stretchy
      gbc.weightx = 1;
      if (centerPanel != null) {
        BAR.add(centerPanel, gbc);
      }
      gbc.weightx = 0;
      BAR.add(Box.createHorizontalStrut(GUIConstants.SEPARATOR / 2), gbc);
      if (showDonation) {
        BAR.add(donationButtons, gbc);
        BAR.add(Box.createHorizontalStrut(GUIConstants.SEPARATOR), gbc);
      }

      sep = createSeparator();
      if (sep != null) {
        BAR.add(sep, gbc);
      }
      if (settingsButton != null) {
        BAR.add(settingsButton);
      }

      try {
        // some macosx versions are throwing a deep NPE when this is invoked all the way down at
        // sun.lwawt.macosx.LWCToolkit.getScreenResolution(Unknown Source)
        BAR.validate();
      } catch (Throwable ignored) {
      }
      BAR.repaint();
    }
  }

  private int addStatusIndicator(
      JComponent component, int sepWidth, int remainingWidth, GridBagConstraints gbc) {
    int indicatorWidth;
    indicatorWidth =
        GUIConstants.SEPARATOR
            + Math.max((int) component.getMinimumSize().getWidth(), component.getWidth())
            + sepWidth;
    if (remainingWidth > indicatorWidth) {
      BAR.add(Box.createHorizontalStrut(GUIConstants.SEPARATOR / 2), gbc);
      BAR.add(component, gbc);
      BAR.add(Box.createHorizontalStrut(GUIConstants.SEPARATOR / 2), gbc);
      BAR.add(createSeparator(), gbc);
      remainingWidth -= indicatorWidth;
    }
    return remainingWidth;
  }

  private static final int DIVIDER_WIDTH = 2;
  private static final Color DIVIDER = new Color(128, 149, 166, 104);

  /** The dark theme's divider: the light themes' slate disappears into its background. */
  private static final Color DARK_DIVIDER = new Color(255, 255, 255, 46);

  /** Borders are stateless, so every divider of a theme shares one: refresh() builds several. */
  private static final Border DIVIDER_LINE = BorderFactory.createMatteBorder(0, 1, 0, 0, DIVIDER);

  private static final Border DARK_DIVIDER_LINE =
      BorderFactory.createMatteBorder(0, 1, 0, 0, DARK_DIVIDER);

  /** The divider color for the light themes (default and FlatLaf Light) or the dark one. */
  static Color dividerColor(boolean dark) {
    return dark ? DARK_DIVIDER : DIVIDER;
  }

  /** The bar's top line in the divider color with its padding, one per theme like the dividers. */
  private static final Border STATUS_PANEL_BORDER = statusPanelBorder(DIVIDER);

  private static final Border DARK_STATUS_PANEL_BORDER = statusPanelBorder(DARK_DIVIDER);

  private static Border statusPanelBorder(Color line) {
    return BorderFactory.createCompoundBorder(
        BorderFactory.createMatteBorder(1, 0, 0, 0, line),
        BorderFactory.createEmptyBorder(2, 0, 2, 0));
  }

  /**
   * Whether the installed look and feel is dark. A theme switch updates the components' UI before
   * {@link ThemeMediator#getCurrentTheme()} names the new theme, so this asks the look and feel.
   */
  static boolean darkUi() {
    // Calling FlatLaf.isLafDark() initializes its Windows native library even on other themes.
    return UIManager.getLookAndFeel() instanceof FlatLaf flat && flat.isDark();
  }

  static Border dividerLine(boolean dark) {
    return dark ? DARK_DIVIDER_LINE : DIVIDER_LINE;
  }

  static Border statusPanelBorder(boolean dark) {
    return dark ? DARK_STATUS_PANEL_BORDER : STATUS_PANEL_BORDER;
  }

  static Component createSeparator() {
    return createSeparator(darkUi());
  }

  static Component createSeparator(boolean dark) {
    // Preserve the width used by refresh() when fitting indicators into a narrow window.
    Dimension size = new Dimension(DIVIDER_WIDTH, 18);
    Box.Filler divider = new Box.Filler(size, size, size);
    divider.setBorder(dividerLine(dark));
    return divider;
  }

  /**
   * Gives the bar's top line and the dividers it holds the {@code dark} or light color. Struts and
   * indicators are left alone; nothing is added or removed, so no layout follows.
   */
  static void retint(JComponent bar, boolean dark) {
    bar.setBorder(statusPanelBorder(dark));
    Border line = dividerLine(dark);
    for (Component c : bar.getComponents()) {
      if (c instanceof Box.Filler divider) {
        Border border = divider.getBorder();
        if (border == DIVIDER_LINE || border == DARK_DIVIDER_LINE) {
          divider.setBorder(line);
        }
      }
    }
  }

  /** Sets up connectionQualityMeter's icons - defers image loading to avoid EDT blocking */
  private void createConnectionQualityPanel() {
    // Create the label first without images to avoid EDT blocking
    connectionQualityMeter = new SteadyLabel(null);
    connectionQualityMeter.setOpaque(false);
    connectionQualityMeter.setMinimumSize(new Dimension(34, 20));
    connectionQualityMeter.setMaximumSize(new Dimension(90, 30));
    //   add right-click listener
    connectionQualityMeter.addMouseListener(STATUS_BAR_LISTENER);

    // Defer image loading to avoid blocking EDT with file I/O
    SwingUtilities.invokeLater(this::updateTheme);
  }

  /** Sets up the 'Language' button */
  private void createLanguageButton() {
    languageButton = new LanguageButton();
    languageButton.addMouseListener(STATUS_BAR_LISTENER);
    updateLanguage();
  }

  /** Sets up the 'Firewall Status' label. */
  private void createFirewallLabel() {
    firewallStatus = new JLabel();
    firewallStatus.setOpaque(false);
    updateFirewall();
    // don't allow easy clipping
    firewallStatus.setMinimumSize(new Dimension(20, 20));
    // add right-click listener
    firewallStatus.addMouseListener(STATUS_BAR_LISTENER);
  }

  /** _lwsStatus = new JLabel(); Sets up the 'Bandwidth Usage' label. */
  private void createBandwidthLabel() {
    Icon downloadIcon = bandwidthIcon(true);
    Icon uploadIcon = bandwidthIcon(false);

    // Update existing placeholder labels with real icons
    if (bandwidthUsageDown != null) {
      bandwidthUsageDown.setIcon(downloadIcon);
    } else {
      bandwidthUsageDown = new LazyTooltip(downloadIcon);
    }

    if (bandwidthUsageUp != null) {
      bandwidthUsageUp.setIcon(uploadIcon);
    } else {
      bandwidthUsageUp = new LazyTooltip(uploadIcon);
    }

    // updateBandwidth();
    // don't allow easy clipping - increased to accommodate full transfer counts and speeds
    bandwidthUsageDown.setMinimumSize(new Dimension(110, 20));
    bandwidthUsageUp.setMinimumSize(new Dimension(110, 20));
    // add right-click listeners
    if (!bandwidthUsageDown.getMouseListeners().toString().contains("STATUS_BAR_LISTENER")) {
      bandwidthUsageDown.addMouseListener(STATUS_BAR_LISTENER);
    }
    if (!bandwidthUsageUp.getMouseListeners().toString().contains("STATUS_BAR_LISTENER")) {
      bandwidthUsageUp.addMouseListener(STATUS_BAR_LISTENER);
    }

    // Refresh the UI to show the new icons
    refresh();
  }

  /** Sets up the center panel. */
  private void createCenterPanel() {
    STATUS_COMPONENT = new StatusComponent();
    STATUS_COMPONENT.setText(I18n.tr("Preparing FrostWire..."));
    centerComponent = new JLabel();
    centerPanel = new JPanel(new GridBagLayout());
    centerPanel.setOpaque(false);
    STATUS_COMPONENT.setProgressPreferredSize(new Dimension(250, 20));
    GridBagConstraints gbc = new GridBagConstraints();
    gbc.gridx = 0;
    gbc.gridy = 0;
    gbc.weightx = 1;
    gbc.fill = GridBagConstraints.NONE;
    gbc.anchor = GridBagConstraints.CENTER;
    centerPanel.add(STATUS_COMPONENT, gbc);
    //  add right-click listeners
    centerPanel.addMouseListener(STATUS_BAR_LISTENER);
    STATUS_COMPONENT.addMouseListener(STATUS_BAR_LISTENER);
  }

  /**
   * Updates the center panel if non-PRO. Periodically rotates between the update panel and the
   * status link handler.
   */
  private void updateCenterPanel() {
    if (centerPanel == null) {
      return;
    }
    long now = System.currentTimeMillis();
    if (_nextUpdateTime > now) return;
    _nextUpdateTime = now + 1000 * 5; // poll the indicators every 5 seconds
    if (centerPanelReplaced) {
      // Rebuilding the whole bar here every 5s forced a full validate pass (ending in a native
      // cursor update) for nothing; refresh the indicators in place instead.
      refreshIndicators();
      return;
    }
    centerPanelReplaced = true;
    centerPanel.removeAll();
    centerComponent = new JLabel();
    GridBagConstraints gbc = new GridBagConstraints();
    gbc.gridx = 0;
    gbc.gridy = 0;
    gbc.weightx = 0;
    gbc.fill = GridBagConstraints.NONE;
    gbc.anchor = GridBagConstraints.CENTER;
    centerPanel.add(centerComponent, gbc);
    refresh();
  }

  /**
   * Suggests Lite mode in the middle of the bar after repeated UI freezes
   * (frostwire/frostwire#1555): the text opens Options &gt; Advanced &gt; Performance, the button
   * dismisses it for good. It replaces nothing but the bar's empty middle. EDT only.
   */
  public void showPerformanceNotice() {
    if (centerPanel == null || performanceNotice != null) {
      return;
    }
    JLabel link = new JLabel(I18n.tr("FrostWire is pausing often on this computer. Try Lite mode"));
    link.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    link.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            hidePerformanceNotice();
            GUIMediator.instance().setOptionsVisible(true, OptionsConstructor.PERFORMANCE_KEY);
          }
        });
    JButton dismiss = new JButton("\u00d7");
    dismiss.setToolTipText(I18n.tr("Dismiss"));
    dismiss.setBorderPainted(false);
    dismiss.setContentAreaFilled(false);
    dismiss.setFocusable(false);
    dismiss.addActionListener(
        e -> {
          ApplicationSettings.PERFORMANCE_SUGGESTION_DISMISSED.setValue(true);
          hidePerformanceNotice();
        });
    JPanel notice = new JPanel(new FlowLayout(FlowLayout.CENTER, 4, 0));
    notice.setOpaque(false);
    notice.add(link);
    notice.add(dismiss);
    performanceNotice = notice;
    showInCenter(notice);
  }

  /**
   * Tells the user, once, that FrostWire started with the default theme because theirs could not be
   * loaded (frostwire/frostwire#1576). Plain text in the middle of the bar with a dismiss button;
   * it never replaces the Lite mode suggestion. EDT only.
   */
  public void showThemeFallbackNotice(String message) {
    if (centerPanel == null || performanceNotice != null) {
      return;
    }
    JButton dismiss = new JButton("\u00d7");
    dismiss.setToolTipText(I18n.tr("Dismiss"));
    dismiss.setBorderPainted(false);
    dismiss.setContentAreaFilled(false);
    dismiss.setFocusable(false);
    JPanel notice = new JPanel(new FlowLayout(FlowLayout.CENTER, 4, 0));
    notice.setOpaque(false);
    JLabel text = new JLabel(message);
    text.setToolTipText(message);
    notice.add(text);
    notice.add(dismiss);
    dismiss.addActionListener(e -> showInCenter(new JLabel()));
    showInCenter(notice);
  }

  private void hidePerformanceNotice() {
    if (performanceNotice != null) {
      performanceNotice = null;
      showInCenter(new JLabel());
    }
  }

  private void showInCenter(Component component) {
    centerPanelReplaced = true;
    centerPanel.removeAll();
    centerComponent = component;
    GridBagConstraints gbc = new GridBagConstraints();
    gbc.gridx = 0;
    gbc.gridy = 0;
    gbc.weightx = 0;
    gbc.fill = GridBagConstraints.NONE;
    gbc.anchor = GridBagConstraints.CENTER;
    centerPanel.add(component, gbc);
    refresh();
  }

  private void updateSeedingStatus() {
    boolean seedingStatus = SharingSettings.SEED_FINISHED_TORRENTS.getValue();

    // Only update if there's a change in the seeding status
    if (seedingStatus != previousSeedingStatus) {
      // setText and setIcon revalidate and repaint the button when the value changes
      seedingStatusButton.setText(seedingStatus ? I18n.tr("Seeding") : I18n.tr("Not Seeding"));
      // IconButton.setText puts its mapped icon back, so the state's icon goes after it
      showSeedingIcon(seedingStatus);
      previousSeedingStatus = seedingStatus;
    }
  }

  /** Shows the seeding state's icon, also on hover: IconButton's rollover is the mapped icon. */
  private void showSeedingIcon(boolean seeding) {
    Icon icon =
        glyphs != null
            ? glyph(seeding ? StatusGlyph.SEEDING : StatusGlyph.NOT_SEEDING)
            : IconRepainter.brightenIfDarkTheme(
                GUIMediator.getThemeImage(seeding ? "seeding_small" : "not_seeding_small"));
    seedingStatusButton.setIcon(icon);
    seedingStatusButton.setRolloverIcon(icon);
  }

  /** Updates the status text. */
  void setStatusText(final String text) {
    if (STATUS_COMPONENT != null) {
      GUIMediator.safeInvokeAndWait(() -> STATUS_COMPONENT.setText(text));
    }
  }

  /** Updates the firewall text. */
  private void updateFirewallLabel(boolean notFirewalled) {
    shownNotFirewalled = notFirewalled;
    String iconName = "firewall";
    String tooltip = I18n.tr("FrostWire has detected a firewall");
    if (notFirewalled) {
      iconName = "firewall_no";
      tooltip = I18n.tr("FrostWire has not detected a firewall");
    }
    firewallStatus.setIcon(
        glyphs != null
            ? glyph(notFirewalled ? StatusGlyph.NOT_FIREWALLED : StatusGlyph.FIREWALLED)
            : IconRepainter.brightenIfDarkTheme(GUIMediator.getThemeImage(iconName)));
    firewallStatus.setToolTipText(tooltip);
  }

  /** Updates the image on the flag */
  void updateLanguage() {
    languageButton.updateLanguageFlag();
  }

  /** Updates the firewall text. */
  private void updateFirewall() {
    // isFirewalled() queries the libtorrent session synchronously: keep it off the EDT. Don't wait
    // for the engine either, that would park the shared background queue until startup sets it up.
    BackgroundQueuedExecutorService.schedule(
        () -> {
          final boolean notFirewalled;
          try {
            BTEngine engine = BTEngine.getInstanceIfReady();
            if (engine == null) {
              return;
            }
            notFirewalled = !engine.isFirewalled();
          } catch (Throwable ignored) {
            return;
          }
          GUIMediator.safeInvokeLater(() -> updateFirewallLabel(notFirewalled));
        });
  }

  /** Updates the bandwidth statistics. */
  private void updateBandwidth() {
    try {
      //  format strings
      String sDown =
          GUIUtils.rate2speed(
              GUIMediator.instance().getBTDownloadMediator().getDownloadsBandwidth());
      String sUp =
          GUIUtils.rate2speed(GUIMediator.instance().getBTDownloadMediator().getUploadsBandwidth());
      // number of uploads (seeding) and downloads
      int downloads = GUIMediator.instance().getCurrentDownloads();
      int uploads = GUIMediator.instance().getCurrentUploads();
      bandwidthUsageDown.setText(downloads + " @ " + sDown);
      bandwidthUsageUp.setText(uploads + " @ " + sUp);
    } catch (Throwable ignored) {
    }
  }

  /**
   * Notification that loading has finished.
   *
   * <p>The loading label is removed and the update notification component is added. If necessary,
   * the center panel will rotate back and forth between displaying the update notification and
   * displaying the StatusLinkHandler.
   */
  void loadFinished() {
    updateCenterPanel();
    if (centerPanel != null) {
      centerPanel.revalidate();
      centerPanel.repaint();
    }
    refresh();
  }

  /** Load connection quality theme icons - this was deferred to avoid EDT blocking with file I/O */
  private void updateTheme() {
    try {
      _connectionQualityMeterIcons[StatusLine.STATUS_DISCONNECTED] =
          GUIMediator.getThemeImage("connect_small_0");
      _connectionQualityMeterIcons[StatusLine.STATUS_TURBOCHARGED] =
          GUIMediator.getThemeImage("connect_small_6");
      // setConnectionQuality() skips unchanged readings: show the loaded icon for the current one
      if (connectionQualityMeter != null && shownQuality >= 0) {
        connectionQualityMeter.setIcon(connectionIcon(shownQuality));
      }
    } catch (RuntimeException e) {
      LOG.warn("Could not load the connection quality icons", e);
    }
  }

  /**
   * Switches the indicators to the glyphs drawn off the EDT. Labels not built yet pick the glyphs
   * up when they are; the rest show them from their current reading. EDT only.
   */
  private void applyGlyphs(Icon[][] icons) {
    glyphs = icons;
    showIcons();
  }

  /**
   * The look and feel changed (theme switch): gives the top line, the dividers and every indicator
   * the new theme's colors, from the cached glyphs or theme images. Indicators the bar does not
   * show right now are included, so refresh() adds them back in the right colors. EDT only.
   */
  private void applyTheme() {
    retint(BAR, darkUi());
    showIcons();
  }

  /** Shows each built indicator's icon for its current reading and the current theme. */
  private void showIcons() {
    if (bandwidthUsageDown != null) {
      bandwidthUsageDown.setIcon(bandwidthIcon(true));
    }
    if (bandwidthUsageUp != null) {
      bandwidthUsageUp.setIcon(bandwidthIcon(false));
    }
    if (connectionQualityMeter != null && shownQuality >= 0) {
      connectionQualityMeter.setIcon(connectionIcon(shownQuality));
    }
    if (firewallStatus != null && shownNotFirewalled != null) {
      updateFirewallLabel(shownNotFirewalled);
    }
    if (seedingStatusButton != null) {
      showSeedingIcon(previousSeedingStatus);
    }
  }

  /** The glyph's variant for the current theme. Only once {@link #glyphs} is set. */
  private Icon glyph(StatusGlyph glyph) {
    return glyphs[darkUi() ? 1 : 0][glyph.ordinal()];
  }

  /** The glyphs if they are drawn already, else the theme images the startup preload cached. */
  private Icon bandwidthIcon(boolean down) {
    if (glyphs != null) {
      return glyph(down ? StatusGlyph.DOWNLOAD : StatusGlyph.UPLOAD);
    }
    return IconRepainter.brightenIfDarkTheme(
        GUIMediator.getThemeImage(down ? "downloading_small" : "uploading_small"));
  }

  /** The meter's icon for {@code quality}; null until its theme image or glyph is loaded. */
  private Icon connectionIcon(int quality) {
    if (glyphs != null) {
      return glyph(
          quality == STATUS_DISCONNECTED ? StatusGlyph.DISCONNECTED : StatusGlyph.CONNECTED);
    }
    return _connectionQualityMeterIcons[quality];
  }

  /**
   * Alters the displayed connection quality. GUIMediator calls it every second; an unchanged
   * reading changes nothing, so it returns before building the tooltip.
   */
  void setConnectionQuality(int quality) {
    // make sure we don't go over our bounds.
    if (quality >= _connectionQualityMeterIcons.length) {
      quality = _connectionQualityMeterIcons.length - 1;
    }
    long dhtNodes = dhtNodesIfEngineReady();
    if (quality == shownQuality && dhtNodes == shownDhtNodes) {
      return;
    }
    shownQuality = quality;
    shownDhtNodes = dhtNodes;
    connectionQualityMeter.setIcon(connectionIcon(quality));
    String status = null;
    String tip = null;
    switch (quality) {
      case STATUS_DISCONNECTED:
        status = I18n.tr("Disconnected");
        tip = I18n.tr("Check your internet connection, FrostWire can't connect.");
        break;
      case STATUS_TURBOCHARGED:
        status = I18n.tr("Turbo-Charged");
        tip = I18n.tr("Your connection to the network is extremely strong");
        break;
    }
    if (dhtNodes > 0) {
      String updatedToolTip = tip + ". (DHT: " + dhtNodes + " " + I18n.tr("nodes") + ")";
      connectionQualityMeter.setToolTipText(updatedToolTip);
    } else {
      connectionQualityMeter.setToolTipText(tip);
    }
    connectionQualityMeter.setText(status);
  }

  /**
   * DHT node count for the connection tooltip, 0 until the engine is set up. Runs on the EDT, so it
   * must never wait for the engine: the first call comes from the constructor's setup block, which
   * can run before startup has set up BTEngine (Icebase #57095c0f3115).
   */
  static long dhtNodesIfEngineReady() {
    BTEngine engine = EngineReadiness.engineIfReady();
    return engine != null ? engine.dhtNodes() : 0;
  }

  /**
   * Accessor for the `JComponent` instance that contains all of the panels for the status line.
   *
   * @return the `JComponent` instance that contains all of the panels for the status line
   */
  public JComponent getComponent() {
    if (BAR == null) {
      BAR =
          new JPanel(new GridBagLayout()) {
            /**
             * A theme switch updates the bar before its children: recolor what it drew in the old
             * theme. JPanel's constructor calls this before the bar is assigned.
             */
            @Override
            public void updateUI() {
              super.updateUI();
              if (BAR == this) {
                applyTheme();
              }
            }
          };
      BAR.setBorder(statusPanelBorder(darkUi()));
    }
    return BAR;
  }

  private BooleanSetting getLanguageSetting() {
    if (GUIMediator.isEnglishLocale()) {
      return StatusBarSettings.LANGUAGE_DISPLAY_ENGLISH_ENABLED;
    } else {
      return StatusBarSettings.LANGUAGE_DISPLAY_ENABLED;
    }
  }

  private void refreshAfterResize() {
    int width = BAR.getWidth();
    if (width != lastResizeRefreshWidth) {
      lastResizeRefreshWidth = width;
      refresh();
    }
  }

  /** Re-reads the polled indicators without rebuilding the status bar. */
  private void refreshIndicators() {
    if (StatusBarSettings.FIREWALL_DISPLAY_ENABLED.getValue()) {
      updateFirewall();
    }
    if (seedingStatusButton != null) {
      updateSeedingStatus();
    }
    if (StatusBarSettings.VPN_DISPLAY_ENABLED.getValue()) {
      vpnStatusRefresher.refresh(); // async, throttled
    }
  }

  /** Action for the 'Show Connection Quality' menu item. */
  private class ShowConnectionQualityAction extends AbstractAction {
    ShowConnectionQualityAction() {
      putValue(Action.NAME, I18n.tr("Show Connection Quality"));
    }

    public void actionPerformed(ActionEvent e) {
      StatusBarSettings.CONNECTION_QUALITY_DISPLAY_ENABLED.invert();
      refresh();
    }
  }

  /** Action for the 'Show Connection Quality' menu item. */
  private class ShowVPNAction extends AbstractAction {
    ShowVPNAction() {
      putValue(Action.NAME, I18n.tr("Show Connection Privacy Status"));
    }

    public void actionPerformed(ActionEvent e) {
      StatusBarSettings.VPN_DISPLAY_ENABLED.invert();
      refresh();
    }
  }

  /** Action for the 'Show I2P Router Switch' menu item. */
  private class ShowI2PAction extends AbstractAction {
    ShowI2PAction() {
      putValue(Action.NAME, I18n.tr("Show I2P Router Switch"));
    }

    public void actionPerformed(ActionEvent e) {
      StatusBarSettings.I2P_DISPLAY_ENABLED.invert();
      refresh();
    }
  }

  /** Action for the 'Show Firewall Status' menu item. */
  private class ShowLanguageStatusAction extends AbstractAction {
    ShowLanguageStatusAction() {
      putValue(Action.NAME, I18n.tr("Show Language Status"));
    }

    public void actionPerformed(ActionEvent e) {
      BooleanSetting setting = getLanguageSetting();
      setting.invert();
      StatusBarSettings.LANGUAGE_DISPLAY_ENABLED.setValue(setting.getValue());
      StatusBarSettings.LANGUAGE_DISPLAY_ENGLISH_ENABLED.setValue(setting.getValue());
      refresh();
    }
  }

  /** Action for the 'Show Firewall Status' menu item. */
  private class ShowFirewallStatusAction extends AbstractAction {
    ShowFirewallStatusAction() {
      putValue(Action.NAME, I18n.tr("Show Firewall Status"));
    }

    public void actionPerformed(ActionEvent e) {
      StatusBarSettings.FIREWALL_DISPLAY_ENABLED.invert();
      refresh();
    }
  }

  /** Action for the 'Show Bandwidth Consumption' menu item. */
  private class ShowBandwidthConsumptionAction extends AbstractAction {
    ShowBandwidthConsumptionAction() {
      putValue(Action.NAME, I18n.tr("Show Bandwidth Consumption"));
    }

    public void actionPerformed(ActionEvent e) {
      StatusBarSettings.BANDWIDTH_DISPLAY_ENABLED.invert();
      refresh();
    }
  }

  private class ShowDonationButtonsAction extends AbstractAction {
    ShowDonationButtonsAction() {
      putValue(Action.NAME, I18n.tr("Show Donation Buttons"));
    }

    public void actionPerformed(ActionEvent e) {
      StatusBarSettings.DONATION_BUTTONS_DISPLAY_ENABLED.invert();
      refresh();
    }
  }

  /** Action for the 'Show VPN-Drop Protection' menu item. */
  private class ShowVPNDropProtectionAction extends AbstractAction {
    ShowVPNDropProtectionAction() {
      putValue(Action.NAME, I18n.tr("Show VPN-Drop Protection"));
    }

    public void actionPerformed(ActionEvent e) {
      StatusBarSettings.VPN_DROP_PROTECTION_DISPLAY_ENABLED.invert();
      refresh();
    }
  }

  private class SettingsButtonAction extends AbstractAction {
    SettingsButtonAction() {
      putValue(Action.NAME, I18n.tr("Settings"));
      putValue(Action.NAME, I18n.tr("Settings"));
      putValue(LimeAction.SHORT_NAME, I18n.tr("Settings"));
      putValue(Action.SHORT_DESCRIPTION, I18n.tr("Settings"));
      putValue(LimeAction.ICON_NAME, "STATUS_LINE_SETTINGS_BUTTON");
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      OptionsMediator options = OptionsMediator.instance();
      options.setOptionsVisible(!options.isOptionsVisible());
    }
  }

  private static final int BANDWIDTH_RATE_COLUMN = 3;

  /** The bandwidth tooltip's rows, laid out by {@link GridToolTip}. */
  static String bandwidthToolTipText(
      int downloads, String sDown, int uploads, String sUp, String totalDown, String totalUp) {
    return GridToolTip.text(
        new String[] {I18n.tr("Downloads:"), String.valueOf(downloads), "@", sDown},
        new String[] {I18n.tr("Uploads:"), String.valueOf(uploads), "@", sUp},
        new String[] {I18n.tr("Total Downstream:"), totalDown},
        new String[] {I18n.tr("Total Upstream:"), totalUp});
  }

  /**
   * A status label whose width never shrinks: a shorter reading ("0 @ 0 B/s" after "12 @ 1.4 MB/s",
   * "Turbo-Charged" after "Disconnected") would otherwise shift every indicator to its right. The
   * width it has needed is kept and the bar lays out again only when a reading needs more, see
   * {@link SizeStableLabel}.
   */
  static class SteadyLabel extends SizeStableLabel {
    /** Widest preferred width so far; 0 while JLabel's constructor runs. */
    private int widest;

    SteadyLabel(Icon icon) {
      super(icon);
    }

    @Override
    public Dimension getPreferredSize() {
      Dimension size = super.getPreferredSize();
      widest = Math.max(widest, size.width);
      size.width = widest;
      return size;
    }

    /** The UI's maximum is the unwidened preferred size; keep it in step for the layout. */
    @Override
    public Dimension getMaximumSize() {
      return isMaximumSizeSet() ? super.getMaximumSize() : getPreferredSize();
    }
  }

  /** Bandwidth labels: their text changes every second, see {@link SteadyLabel}. */
  private class LazyTooltip extends SteadyLabel {
    LazyTooltip(Icon icon) {
      super(icon);
      setOpaque(false);
      ToolTipManager.sharedInstance().registerComponent(this);
    }

    @Override
    public String getToolTipText() {
      BTDownloadMediator btDownloadMediator = GUIMediator.instance().getBTDownloadMediator();
      String sDown = GUIUtils.rate2speed(btDownloadMediator.getDownloadsBandwidth());
      String sUp = GUIUtils.rate2speed(btDownloadMediator.getUploadsBandwidth());
      String totalDown = GUIUtils.getBytesInHuman(btDownloadMediator.getTotalBytesDownloaded());
      String totalUp = GUIUtils.getBytesInHuman(btDownloadMediator.getTotalBytesUploaded());
      int downloads = GUIMediator.instance().getCurrentDownloads();
      int uploads = GUIMediator.instance().getCurrentUploads();
      return bandwidthToolTipText(downloads, sDown, uploads, sUp, totalDown, totalUp);
    }

    /**
     * A plain grid: the HTML table it replaces was parsed and laid out on the EDT on each hover.
     */
    @Override
    public JToolTip createToolTip() {
      return createBandwidthToolTip(this);
    }
  }

  static JToolTip createBandwidthToolTip(JComponent owner) {
    JToolTip tip = new GridToolTip(BANDWIDTH_RATE_COLUMN);
    tip.setComponent(owner);
    return tip;
  }
}
