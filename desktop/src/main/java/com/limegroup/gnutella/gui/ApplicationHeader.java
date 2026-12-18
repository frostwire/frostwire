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

import static com.frostwire.gui.searchfield.GoogleSearchField.CLOUD_SEARCH_FIELD_HINT_TEXT;

import com.frostwire.gui.library.LibraryMediator;
import com.frostwire.gui.searchfield.GoogleSearchField;
import com.frostwire.gui.searchfield.JXSearchField;
import com.frostwire.gui.searchfield.SearchField;
import com.frostwire.gui.tabs.LibraryTab;
import com.frostwire.gui.tabs.Tab;
import com.frostwire.gui.theme.PlatformFonts;
import com.frostwire.gui.theme.SkinApplicationHeaderUI;
import com.frostwire.gui.theme.ThemeMediator;
import com.limegroup.gnutella.gui.GUIMediator.Tabs;
import com.limegroup.gnutella.settings.SearchSettings;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import javax.swing.plaf.ComponentUI;
import javax.swing.text.BadLocationException;
import net.miginfocom.swing.MigLayout;

/**
 * Top strip of the main window: the FrostWire logo, the row of tab buttons and the cloud and
 * library search fields. Builds its Swing components in the constructor, so create and use it on
 * the EDT.
 *
 * @author gubatron
 * @author aldenml
 */
public final class ApplicationHeader extends JPanel {
  private static final String CLOUD_SEARCH_FIELD = "cloud_search_field";
  private static final String LIBRARY_SEARCH_FIELD = "library_search_field";

  /** The clicker forwarder. */
  private MouseListener CLICK_FORWARDER = null;

  private MouseListener getClickForwarder() {
    if (CLICK_FORWARDER == null) {
      CLICK_FORWARDER = new Clicker();
    }
    return CLICK_FORWARDER;
  }

  private GoogleSearchField cloudSearchField;
  private final JPanel searchPanels;
  private SearchField librarySearchField;
  private JPanel tabButtonContainer;

  ApplicationHeader(Map<Tabs, Tab> tabs) {
    setMinimumSize(new Dimension(1000, 62));
    setLayout(new MigLayout("ins 0 8 0 16, ay 50%, filly,", "[][][grow]", "[center, pref!]"));

    // Setup the program logo
    JPanel logoPanelContainer = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
    logoPanelContainer.setOpaque(false);
    logoPanelContainer.add(new LogoPanel());
    JLabel wordmark = new JLabel("FrostWire");
    wordmark.setFont(wordmark.getFont().deriveFont(Font.BOLD, 18f));
    wordmark.setForeground(Color.WHITE);
    logoPanelContainer.add(wordmark);
    add(logoPanelContainer, "gapright 10");

    // Placeholder for tab buttons - will be replaced with actual buttons in deferred initialization
    tabButtonContainer = new JPanel(new MigLayout("insets 0, gap 0"));
    tabButtonContainer.setOpaque(false);
    add(tabButtonContainer, "");

    // Setup the search field
    searchPanels = createSearchPanel();
    searchPanels.setOpaque(false);
    add(searchPanels, "pushx, growx, ay 50%");

    // Media player removed - now using OS default audio player

    final ActionListener schemaListener = new SchemaListener();
    // Defer expensive initialization to avoid EDT violation
    // Tab button creation (JRadioButton), GoogleSearchField, and SchemaListener all trigger class
    // loading
    SwingUtilities.invokeLater(
        () -> {
          addTabButtons(tabs);
          initializeSearchFields(schemaListener);
        });
  }

  private void initializeSearchFields(ActionListener schemaListener) {
    cloudSearchField = new GoogleSearchField();
    cloudSearchField.getAccessibleContext().setAccessibleName(I18n.tr("Search"));
    styleHeaderSearch(cloudSearchField);
    CardLayout cl = (CardLayout) searchPanels.getLayout();
    searchPanels.add(cloudSearchField, CLOUD_SEARCH_FIELD);
    cl.show(searchPanels, CLOUD_SEARCH_FIELD);
    searchPanels.revalidate();
    searchPanels.repaint();

    // Defer LibraryMediator access to avoid EDT violation from static initializers
    SwingUtilities.invokeLater(
        () -> {
          // The Library's search field is created after the Library search is, and the Library is
          // now built when first shown, so it may not exist yet (Icebase #c90f930e756a).
          LibraryMediator.instance()
              .getLibrarySearch()
              .whenSearchFieldReady(
                  field -> {
                    librarySearchField = field;
                    librarySearchField
                        .getAccessibleContext()
                        .setAccessibleName(I18n.tr("Search in Library"));
                    styleHeaderSearch(field);
                    searchPanels.add(librarySearchField, LIBRARY_SEARCH_FIELD);
                    searchPanels.revalidate();
                    searchPanels.repaint();
                  });
        });

    schemaListener.actionPerformed(null);
  }

  private static void styleHeaderSearch(SearchField field) {
    JXSearchField.applyModernStyle(field, 38);
  }

  private JPanel createSearchPanel() {
    JPanel panel =
        new JPanel(new VisibleCardLayout()) {
          @Override
          public Dimension getMaximumSize() {
            Dimension pref = getPreferredSize();
            return new Dimension(Integer.MAX_VALUE, pref.height);
          }

          @Override
          public Dimension getPreferredSize() {
            Dimension pref = super.getPreferredSize();
            // Ensure the panel can grow to fill available width
            return new Dimension(Math.max(pref.width, 100), pref.height);
          }
        };
    // CloudSearchField and LibrarySearchField will be added in deferred initialization
    // to avoid EDT violation from SearchField class loading and initialization
    createLibrarySearchField(panel);
    return panel;
  }

  private void createLibrarySearchField(JPanel panel) {
    // LibrarySearch field will be initialized later in initializeSearchFields
    // to avoid EDT violation from LibraryMediator and SearchField initialization
  }

  private void addTabButtons(final Map<Tabs, Tab> tabs) {
    JPanel buttonContainer = buildTabButtonContainer(tabs);
    replaceTabButtonContainer(buttonContainer);
  }

  private JPanel buildTabButtonContainer(final Map<Tabs, Tab> tabs) {
    JPanel buttonContainer = new JPanel(new MigLayout("insets 0, gap 0"));
    buttonContainer.setOpaque(false);
    ButtonGroup group = new ButtonGroup();

    for (Tabs t : GUIMediator.Tabs.values()) {
      final Tabs finalTab = t; // java...
      if (tabs.get(t) == null || !t.isEnabled()) {
        continue;
      }
      AbstractButton button = createTabButton(t, tabs.get(t));
      // Defer font loading to avoid EDT violation
      SwingUtilities.invokeLater(() -> button.setFont(PlatformFonts.sansSerif(Font.BOLD, 12)));
      button.addActionListener(
          new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
              onMainApplicationHeaderTabActionPerformed(tabs, finalTab);
            }

            private void onMainApplicationHeaderTabActionPerformed(
                final Map<Tabs, Tab> tabs, final Tabs tab) {
              prepareSearchTabAsSearchTrigger(tab);
              showSearchField(tabs.get(tab));
              GUIMediator.instance().setWindow(tab);
            }

            void prepareSearchTabAsSearchTrigger(final Tabs tab) {
              if (cloudSearchField == null || librarySearchField == null) {
                return;
              }
              String query = null;
              if (tab == Tabs.SEARCH || tab == Tabs.SEARCH_TRANSFERS) {
                if (!cloudSearchField.getText().isEmpty()) {
                  query = cloudSearchField.getText();
                } else if (cloudSearchField.getText().isEmpty()
                    && !librarySearchField.getText().isEmpty()) {
                  // they want internet search while on the library
                  query = librarySearchField.getText();
                  librarySearchField.setText("");
                  cloudSearchField.setText(query);
                }
                if (query != null) {
                  cloudSearchField.getActionListeners()[0].actionPerformed(null);
                }
              }
            }
          });
      group.add(button);
      buttonContainer.add(button);
      button.setSelected(t.equals(GUIMediator.Tabs.SEARCH));
    }
    return buttonContainer;
  }

  private void replaceTabButtonContainer(JPanel newContainer) {
    tabButtonContainer.removeAll();
    Component[] components = newContainer.getComponents();
    for (Component c : components) {
      tabButtonContainer.add(c);
    }
    revalidate();
    repaint();
  }

  void refreshTabButtons(Map<Tabs, Tab> tabs) {
    addTabButtons(tabs);
  }

  /**
   * Given a Tab mark that button as selected
   *
   * <p>Since we don't keep explicit references to the buttons this method walks over the components
   * in the ApplicationHeader until it finds the AbstractButton that has the Tab object as a client
   * property named "tab"
   *
   * @see MainFrame#setSelectedTab(Tabs)
   */
  void selectTab(Tab t) {
    if (tabButtonContainer == null) {
      return;
    }
    Component[] buttons = tabButtonContainer.getComponents();
    for (Component c : buttons) {
      if (c instanceof AbstractButton) {
        AbstractButton b = (AbstractButton) c;
        if (b.getClientProperty("tab").equals(t)) {
          b.setSelected(true);
          return;
        }
      }
    }
  }

  private static final Color ACTIVE_TAB = new Color(0x305470);
  private static final Color ACTIVE_TAB_DARK = new Color(0x2F3B47);
  private static final Color HOVER_TAB = new Color(255, 255, 255, 18);
  private static final Color PRESSED_TAB = new Color(0, 0, 0, 44);
  private static final Color TAB_ACCENT = new Color(0x77DFFF);

  private AbstractButton createTabButton(Tabs key, Tab t) {
    DesktopGlyph glyph =
        switch (key) {
          case SEARCH, SEARCH_TRANSFERS -> DesktopGlyph.SEARCH;
          case TRANSFERS -> DesktopGlyph.TRANSFERS;
          case LIBRARY -> DesktopGlyph.LIBRARY;
        };
    final JRadioButton button =
        new JRadioButton(I18n.tr(t.getTitle())) {
          protected void paintComponent(Graphics g) {
            ButtonModel model = getModel();
            int w = getWidth();
            int h = getHeight();
            if (model.isPressed() && model.isArmed()) {
              g.setColor(PRESSED_TAB);
              g.fillRect(0, 0, w, h);
            } else if (isSelected() || model.isRollover()) {
              g.setColor(
                  !isSelected()
                      ? HOVER_TAB
                      : ThemeMediator.isDarkLafThemeOn() ? ACTIVE_TAB_DARK : ACTIVE_TAB);
              g.fillRect(0, 0, w, h);
            }
            if (isSelected()) {
              g.setColor(TAB_ACCENT);
              g.fillRect(0, h - 3, w, 3);
            }
            if (hasFocus()) {
              g.setColor(Color.WHITE);
              g.drawRect(2, 2, w - 5, h - 7);
            }
            super.paintComponent(g);
          }
        };
    button.putClientProperty("tab", t);
    button.setIcon(glyph.navigation(false));
    button.setSelectedIcon(glyph.navigation(true));
    button.setRolloverIcon(glyph.navigation(true));
    button.setPressedIcon(glyph.navigation(true));
    button.setIconTextGap(3);
    button.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));
    button.setRolloverEnabled(true);
    button.setBorderPainted(false);
    button.setFocusPainted(false);
    button.setContentAreaFilled(false);
    button.setOpaque(false);
    button.addMouseListener(getClickForwarder());
    button.setToolTipText(t.getToolTip());
    button.setHorizontalTextPosition(SwingConstants.CENTER);
    button.setVerticalTextPosition(SwingConstants.BOTTOM);
    button.setHorizontalAlignment(SwingConstants.CENTER);
    button.setForeground(ThemeMediator.TAB_BUTTON_FOREGROUND_COLOR);
    Dimension buttonDim = new Dimension(92, 62);
    button.setPreferredSize(buttonDim);
    button.setMinimumSize(buttonDim);
    button.setMaximumSize(buttonDim);
    button.setSelected(false);
    return button;
  }

  void showSearchField(Tab t) {
    if (cloudSearchField != null) {
      cloudSearchField.setText("");
    }
    if (librarySearchField != null) {
      librarySearchField.setText("");
    }
    CardLayout cl = (CardLayout) (searchPanels.getLayout());
    if (t instanceof LibraryTab) {
      cl.show(searchPanels, LIBRARY_SEARCH_FIELD);
    } else {
      if (cloudSearchField != null) {
        cl.show(searchPanels, CLOUD_SEARCH_FIELD);
      }
    }
  }

  @Override
  public void updateUI() {
    try {
      ComponentUI ui = UIManager.getUI(this);
      if (ui == null) {
        ui = new SkinApplicationHeaderUI();
      }
      setUI(ui);
    } catch (Throwable ignored) {
      ignored.printStackTrace();
    }
  }

  @Override
  public String getUIClassID() {
    return "ApplicationHeaderUI";
  }

  private void requestSearchFocusImmediately() {
    if (cloudSearchField != null) {
      cloudSearchField.setPrompt(CLOUD_SEARCH_FIELD_HINT_TEXT);
      cloudSearchField.selectAll();
      cloudSearchField.requestFocus();
    }
  }

  /**
   * Schedules, with {@code SwingUtilities.invokeLater}, a task that restores the hint text of the
   * cloud search field, selects its content and gives it keyboard focus. Safe to call from any
   * thread; the focus change itself happens later on the EDT.
   */
  public void requestSearchFocus() {
    // Workaround for bug manifested on Java 1.3 where FocusEvents
    // are improperly posted, causing BasicTabbedPaneUI to throw an
    // ArrayIndexOutOfBoundsException.
    // See:
    // http://developer.java.sun.com/developer/bugParade/bugs/4523606.html
    // http://developer.java.sun.com/developer/bugParade/bugs/4379600.html
    // http://developer.java.sun.com/developer/bugParade/bugs/4128120.html
    // for related problems.
    SwingUtilities.invokeLater(this::requestSearchFocusImmediately);
  }

  void startSearch(String query) {
    if (cloudSearchField != null) {
      cloudSearchField.setText(query);
      cloudSearchField.getActionListeners()[0].actionPerformed(null);
    }
  }

  /** Forwards click events from a panel to the panel's component. */
  private static class Clicker extends MouseAdapter {
    public void mouseClicked(MouseEvent e) {
      JComponent c = (JComponent) e.getSource();
      if (!(c instanceof AbstractButton)) {
        AbstractButton b = (AbstractButton) c.getComponent(0);
        b.doClick();
      }
    }
  }

  /**
   * Every theme image the header reads while it is built, preloaded by {@link #preloadImages} so
   * the EDT finds them cached (frostwire/frostwire#1494).
   */
  static final List<String> THEME_IMAGES =
      List.of(
          "logo_header",
          // JXSearchFieldAddon asks for the full names when installing UI defaults.
          "searchfield_search.png",
          "searchfield_search_popup.png",
          "searchfield_clear.png",
          "searchfield_clear_rollover.png",
          "searchfield_clear_pressed.png");

  /**
   * Decodes the header's theme images into the theme-image cache. Call it off the EDT, at startup
   * before the main window is built: reading them from the jar on the EDT froze the window.
   */
  public static void preloadImages() {
    DesktopGlyph.preload();
    for (String name : THEME_IMAGES) {
      try {
        ResourceManager.getThemeImage(name);
      } catch (Exception e) {
        e.printStackTrace();
      }
    }
  }

  private class SchemaListener implements ActionListener {
    public void actionPerformed(ActionEvent event) {
      SearchSettings.MAX_QUERY_LENGTH.revertToDefault();
      // Truncate if you have too much text for a Gnutella search
      if (cloudSearchField.getText().length() > SearchSettings.MAX_QUERY_LENGTH.getValue()) {
        try {
          cloudSearchField.setText(
              cloudSearchField.getText(0, SearchSettings.MAX_QUERY_LENGTH.getValue()));
        } catch (BadLocationException ignored) {
        }
      }
      requestSearchFocus();
    }
  }
}
