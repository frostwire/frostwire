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

package com.limegroup.gnutella.gui.search;

import static com.limegroup.gnutella.gui.I18n.tr;

import com.frostwire.gui.searchfield.GoogleSearchField;
import com.frostwire.gui.searchfield.SearchField;
import com.frostwire.gui.theme.PlatformFonts;
import com.frostwire.gui.theme.ThemeMediator;
import com.frostwire.util.OSUtils;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.HeartIcon;
import com.limegroup.gnutella.gui.I18n;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.border.EmptyBorder;
import net.miginfocom.swing.MigLayout;

/** The scrollable search home shown while there are no result tabs. Construct on the EDT. */
final class SearchWelcomeScreen extends JPanel {
  SearchWelcomeScreen(Component slideShowPanel) {
    super(new BorderLayout());
    if (ThemeMediator.isDarkLafThemeOn()) {
      putClientProperty(ThemeMediator.SKIN_PROPERTY_DARK_BOX_BACKGROUND, Boolean.TRUE);
    }

    // Search Box
    GoogleSearchField searchBox = new GoogleSearchField();
    searchBox.setPrompt(
        I18n.tr(
            "Search something or paste a torrent URL, magnet URL or video page URL. (Search hints provided by Google)"));
    SearchField.applyModernStyle(searchBox, WELCOME_SEARCH_BOX_HEIGHT);

    // The link bar: Support FrostWire, then FrostWire Android, FrostWire CLI and Telluride CLI
    WelcomePanel centerPanel =
        createWelcomePanel(
            slideShowPanel,
            searchBox,
            createWelcomeLinks(
                url -> () -> GUIMediator.openURL(url), !OSUtils.isWindowsAppStoreInstall()));

    SwingUtilities.invokeLater(
        () -> {
          add(createWelcomeScrollPane(centerPanel), BorderLayout.CENTER);
          revalidate();
          repaint();
        });
  }

  /**
   * The welcome search box: 570px wide when there is room, shrinking to 280px so it never pushes
   * past the edge of a small (800x480) window.
   */
  static final String WELCOME_SEARCH_BOX_CONSTRAINTS = "center, w 280:570:570, growx 0";

  /** Target height of the welcome search box, the same as the header search box. */
  static final int WELCOME_SEARCH_BOX_HEIGHT = 38;

  /** Background of the welcome link bar; white text on it has a 5.5:1 contrast ratio. */
  static final Color WELCOME_BAR_BACKGROUND = new Color(26, 111, 160);

  /** The divider between two links of the welcome bar: white at 55% opacity. */
  static final Color WELCOME_BAR_DIVIDER = new Color(255, 255, 255, 140);

  /** Where Support FrostWire leads: the donation page. */
  static final String SUPPORT_URL = "https://www.frostwire.com/give";

  /** Where FrostWire Android leads: the Android page. */
  static final String ANDROID_URL = "https://www.frostwire.com/android";

  /** Where FrostWire CLI leads: its section of the downloads page. */
  static final String FROSTWIRE_CLI_URL = "https://www.frostwire.com/downloads#fw";

  /** Where Telluride CLI leads: its section of the downloads page. */
  static final String TELLURIDE_CLI_URL = "https://www.frostwire.com/downloads#telluride";

  static final Border WELCOME_LINK_BORDER = new EmptyBorder(5, 20, 5, 20);

  /** Same insets as {@link #WELCOME_LINK_BORDER}, drawn with a white focus ring. */
  static final Border WELCOME_LINK_FOCUSED_BORDER =
      BorderFactory.createCompoundBorder(
          BorderFactory.createLineBorder(Color.WHITE, 2), new EmptyBorder(3, 18, 3, 18));

  /** Action map key of the keyboard action that opens a welcome link. */
  static final String WELCOME_LINK_OPEN = "welcomeLinkOpen";

  /**
   * Scrolls a welcome control into view when it gets the keyboard focus, and rings focused links.
   */
  static final FocusListener WELCOME_FOCUS =
      new FocusAdapter() {
        @Override
        public void focusGained(FocusEvent e) {
          JComponent c = (JComponent) e.getComponent();
          if (c instanceof JLabel) {
            c.setBorder(WELCOME_LINK_FOCUSED_BORDER);
          }
          // Ask the parent: JTextField overrides scrollRectToVisible to scroll its own text, so
          // calling it on the field would never move the enclosing viewport.
          if (c.getParent() instanceof JComponent parent) {
            parent.scrollRectToVisible(c.getBounds());
          } else {
            c.scrollRectToVisible(new Rectangle(c.getWidth(), c.getHeight()));
          }
        }

        @Override
        public void focusLost(FocusEvent e) {
          if (e.getComponent() instanceof JLabel) {
            ((JLabel) e.getComponent()).setBorder(WELCOME_LINK_BORDER);
          }
        }
      };

  /**
   * Lays out the welcome screen: the slideshow, the search box under it and, docked at the bottom,
   * one bar with {@code links} from the left, a divider between two links. Call on the EDT.
   */
  static WelcomePanel createWelcomePanel(
      Component slideshow, JComponent searchBox, List<? extends JComponent> links) {
    WelcomePanel centerPanel = new WelcomePanel();
    centerPanel.add(slideshow, "center");
    searchBox.addFocusListener(WELCOME_FOCUS);
    centerPanel.add(searchBox, WELCOME_SEARCH_BOX_CONSTRAINTS);
    centerPanel.searchBox = searchBox;
    JPanel bar = new JPanel(new MigLayout("ins 0, gap 0, fillx", "", "[fill]"));
    bar.setOpaque(true);
    bar.setBackground(WELCOME_BAR_BACKGROUND);
    for (int i = 0; i < links.size(); i++) {
      if (i > 0) {
        bar.add(welcomeBarDivider());
      }
      bar.add(links.get(i));
    }
    bar.add(Box.createHorizontalGlue(), "pushx, growx");
    centerPanel.add(bar, "south");
    return centerPanel;
  }

  /** A thin, decorative divider between two links of the welcome bar. */
  private static JLabel welcomeBarDivider() {
    JLabel divider = new JLabel("|");
    divider.setForeground(WELCOME_BAR_DIVIDER);
    divider.setBorder(new EmptyBorder(5, 0, 5, 0));
    divider.setFocusable(false);
    return divider;
  }

  /**
   * The welcome bar's links, left to right: Support FrostWire with a heart, FrostWire Android (left
   * out when {@code withAndroid} is false, as in the Microsoft Store build), FrostWire CLI and
   * Telluride CLI. {@code opener} turns a link's URL into what clicking it runs.
   */
  static List<JLabel> createWelcomeLinks(Function<String, Runnable> opener, boolean withAndroid) {
    List<JLabel> links = new ArrayList<>();
    JLabel support =
        welcomeLink(tr("Support FrostWire"), WELCOME_BAR_BACKGROUND, opener.apply(SUPPORT_URL));
    support.setIcon(HeartIcon.filled(14));
    support.setIconTextGap(6);
    links.add(support);
    if (withAndroid) {
      links.add(
          welcomeLink(tr("FrostWire Android"), WELCOME_BAR_BACKGROUND, opener.apply(ANDROID_URL)));
    }
    links.add(
        welcomeLink(tr("FrostWire CLI"), WELCOME_BAR_BACKGROUND, opener.apply(FROSTWIRE_CLI_URL)));
    links.add(
        welcomeLink(tr("Telluride CLI"), WELCOME_BAR_BACKGROUND, opener.apply(TELLURIDE_CLI_URL)));
    return links;
  }

  /**
   * Wraps the welcome screen in a transparent scroll pane that shows scroll bars only when the
   * window is too small for it. Creating a JScrollPane can be slow on first use, so startup calls
   * this from a deferred EDT task.
   */
  static JScrollPane createWelcomeScrollPane(WelcomePanel centerPanel) {
    JScrollPane scrollPane = new JScrollPane(centerPanel);
    scrollPane.setOpaque(false);
    scrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
    scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
    scrollPane.getViewport().setOpaque(false);
    scrollPane.getViewport().setBackground(Color.WHITE);
    scrollPane.setBorder(BorderFactory.createEmptyBorder(28, 10, 4, 10));
    return scrollPane;
  }

  /**
   * The welcome screen's content. It follows the viewport's width down to its minimum width, so the
   * search box and links shrink first, and fills the viewport's height when it fits; below those
   * sizes the scroll pane scrolls it instead of clipping it.
   */
  static final class WelcomePanel extends JPanel implements Scrollable {
    private static final int UNIT_INCREMENT = 16;

    /** Space kept free on each side of the search box when it is narrowed to the viewport. */
    private static final int SEARCH_BOX_VIEWPORT_MARGIN = 8;

    /**
     * Narrowest and widest search box, as in {@link
     * SearchWelcomeScreen#WELCOME_SEARCH_BOX_CONSTRAINTS}.
     */
    private static final int SEARCH_BOX_MIN_WIDTH = 280;

    private static final int SEARCH_BOX_MAX_WIDTH = 570;

    /** The welcome search box, kept within the visible width; {@code null} until it is added. */
    private JComponent searchBox;

    WelcomePanel() {
      super(new MigLayout("fill, wrap"));
      setOpaque(false);
    }

    /**
     * Lays the panel out, then narrows the search box to the viewport's visible width (never below
     * 280px), centered where the layout put it. When the slides make the panel wider than the
     * viewport, the whole box then fits on screen and focusing it scrolls all of it into view.
     */
    @Override
    public void doLayout() {
      super.doLayout();
      JComponent box = searchBox;
      Container parent = SwingUtilities.getUnwrappedParent(this);
      if (box == null || box.getParent() != this || !(parent instanceof JViewport)) {
        return;
      }
      int visible = parent.getWidth() - 2 * SEARCH_BOX_VIEWPORT_MARGIN;
      int target = Math.max(SEARCH_BOX_MIN_WIDTH, Math.min(SEARCH_BOX_MAX_WIDTH, visible));
      int width = box.getWidth();
      if (width > target) {
        box.setBounds(box.getX() + (width - target) / 2, box.getY(), target, box.getHeight());
      }
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
      return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
      return UNIT_INCREMENT;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
      int extent = orientation == SwingConstants.VERTICAL ? visibleRect.height : visibleRect.width;
      return Math.max(UNIT_INCREMENT, extent - UNIT_INCREMENT);
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
      Container parent = SwingUtilities.getUnwrappedParent(this);
      return parent instanceof JViewport && parent.getWidth() >= getMinimumSize().width;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
      Container parent = SwingUtilities.getUnwrappedParent(this);
      return parent instanceof JViewport && parent.getHeight() >= getPreferredSize().height;
    }
  }

  /**
   * A colored welcome-screen link that shows a hand cursor and opens {@code url} when clicked. Its
   * own background keeps it readable on every theme.
   */
  static JLabel welcomeLink(String text, Color background, String url) {
    return welcomeLink(text, background, () -> GUIMediator.openURL(url));
  }

  /**
   * A colored welcome-screen link that runs {@code open} when clicked, or when Enter or Space is
   * pressed while it has the keyboard focus. Tab reaches it, and a white ring shows its focus.
   */
  static JLabel welcomeLink(String text, Color background, Runnable open) {
    JLabel link = new JLabel(text);
    link.setBackground(background);
    link.setForeground(Color.WHITE);
    link.setOpaque(true);
    link.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    // Defer font loading to avoid EDT violation
    SwingUtilities.invokeLater(() -> link.setFont(PlatformFonts.sansSerif(Font.BOLD, 12)));
    link.setBorder(WELCOME_LINK_BORDER);
    link.setFocusable(true);
    link.getAccessibleContext().setAccessibleName(text);
    link.addFocusListener(WELCOME_FOCUS);
    link.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            open.run();
          }
        });
    InputMap keys = link.getInputMap(JComponent.WHEN_FOCUSED);
    keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), WELCOME_LINK_OPEN);
    keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), WELCOME_LINK_OPEN);
    link.getActionMap()
        .put(
            WELCOME_LINK_OPEN,
            new javax.swing.AbstractAction() {
              @Override
              public void actionPerformed(ActionEvent e) {
                open.run();
              }
            });
    return link;
  }
}
