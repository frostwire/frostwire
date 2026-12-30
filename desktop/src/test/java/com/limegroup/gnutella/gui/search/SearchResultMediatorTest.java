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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.gui.components.slides.MultimediaSlideshowPanel;
import com.frostwire.gui.searchfield.GoogleSearchField;
import com.frostwire.search.engines.SearchEngineID;
import com.limegroup.gnutella.MediaType;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.metal.MetalLookAndFeel;
import net.miginfocom.swing.MigLayout;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** One search's results table: the rows it collects, its identity, and when it stops. */
class SearchResultMediatorTest {
  /** Icebase #79d3723dcf4c sampled URL concatenation on the EDT during the first search. */
  @Test
  void firstSearchDoesNotBuildTheUnusedFeaturedDownloadsUrl() throws IOException {
    try (var bytes = SearchResultMediator.class.getResourceAsStream("SearchResultMediator.class")) {
      assertNotNull(bytes);
      String constants = new String(bytes.readAllBytes(), StandardCharsets.ISO_8859_1);
      assertFalse(constants.contains("featured-downloads/?from=desktop-"));
    }
  }

  private static LookAndFeel previous;

  @BeforeAll
  static void metal() throws Exception {
    System.setProperty("java.awt.headless", "true");
    previous = UIManager.getLookAndFeel();
    UIManager.setLookAndFeel(new MetalLookAndFeel());
  }

  @AfterAll
  static void restore() throws Exception {
    UIManager.setLookAndFeel(previous);
  }

  private static SearchResultMediator mediator(long token, String query) throws Exception {
    SearchResultMediator[] holder = new SearchResultMediator[1];
    SwingUtilities.invokeAndWait(
        () ->
            holder[0] =
                new SearchResultMediator(
                    token,
                    List.of(query.split(" ")),
                    SearchInformation.createKeywordSearch(
                        query, null, MediaType.getAnyTypeMediaType())));
    return holder[0];
  }

  /** A result of an engine the engine filter always lets through. */
  private static StubUISearchResult result(String name, String source) {
    StubUISearchResult r = new StubUISearchResult(name, "mp3", 100, 5, source, "song", 0L);
    r.engine = DesktopSearchEngines.byId(SearchEngineID.YT_ID);
    return r;
  }

  private static void openAllFilters(SearchResultMediator m) {
    for (int depth = 0; depth < 4; depth++) {
      m.filterChanged(AllowFilter.instance(), depth);
    }
  }

  private static void onEdt(Runnable r) throws Exception {
    SwingUtilities.invokeAndWait(r);
  }

  private static int count(Component component, Class<? extends Component> type) {
    int matches = type.isInstance(component) ? 1 : 0;
    if (component instanceof Container container) {
      for (Component child : container.getComponents()) {
        matches += count(child, type);
      }
    }
    return matches;
  }

  @Test
  void welcomeHasOnlyItsOwnScrollPaneAndNoResultControls() throws Exception {
    SearchResultDisplayer[] display = new SearchResultDisplayer[1];
    onEdt(
        () ->
            display[0] =
                new SearchResultDisplayer(new MultimediaSlideshowPanel(List.of()), tab -> {}));
    // Inspect the whole tree, including hidden children, after deferred pane creation.
    onEdt(
        () -> {
          JComponent root = display[0].getComponent();
          assertEquals(1, count(root, GoogleSearchField.class));
          assertEquals(1, count(root, MultimediaSlideshowPanel.class));
          assertEquals(0, count(root, JTable.class), "no results table behind the welcome screen");
          assertEquals(0, count(root, SchemaBox.class));
          assertEquals(0, count(root, SchemaBox.CounterButton.class));
          assertEquals(0, count(root, SearchOptionsPanel.class));
          assertEquals(1, count(root, JScrollPane.class));
        });
  }

  @Test
  void closingTheFirstSearchRestoresTheSameWelcomeScreen() throws Exception {
    MultimediaSlideshowPanel[] slides = new MultimediaSlideshowPanel[1];
    SearchResultDisplayer[] display = new SearchResultDisplayer[1];
    List<SearchResultMediator> closed = new java.util.ArrayList<>();
    onEdt(
        () -> {
          slides[0] = new MultimediaSlideshowPanel(List.of());
          display[0] = new SearchResultDisplayer(slides[0], closed::add);
        });
    onEdt(
        () -> {
          SearchResultDisplayer results = display[0];
          JComponent root = results.getComponent();
          root.setSize(800, SMALL_WINDOW_WELCOME_HEIGHT);
          Welcome.layOut(root);
          Welcome.layOut(root);
          JScrollPane pane =
              (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, slides[0]);
          Container welcomeCard =
              SwingUtilities.getAncestorOfClass(SearchWelcomeScreen.class, slides[0]).getParent();
          assertTrue(welcomeCard.isVisible());
          assertTrue(pane.getVerticalScrollBar().isVisible());
          root.setSize(1280, 800);
          Welcome.layOut(root);
          Welcome.layOut(root);
          assertFalse(pane.getVerticalScrollBar().isVisible());
          assertNull(results.getResultPanelForGUID(0));
          assertNull(results.getSelectedResultPanel());
          SearchResultMediator first =
              results.addResultTab(
                  0,
                  List.of("music"),
                  SearchInformation.createKeywordSearch(
                      "music", null, MediaType.getAnyTypeMediaType()));
          try {
            assertSame(first, results.getSelectedResultPanel());
            assertSame(first, results.getResultPanelForGUID(0));
            assertFalse(welcomeCard.isVisible());
            assertFalse(slides[0].isVisible());
          } finally {
            results.closeCurrentTab();
          }
          assertEquals(List.of(first), closed);
          assertNull(results.getSelectedResultPanel());
          assertNull(results.getResultPanelForGUID(0));
          assertTrue(welcomeCard.isVisible());
          assertTrue(slides[0].isVisible());
          assertTrue(SwingUtilities.isDescendingFrom(slides[0], root));
          assertSame(pane, SwingUtilities.getAncestorOfClass(JScrollPane.class, slides[0]));
        });
  }

  @Test
  void aSearchPanelKnowsItsQueryTitleAndToken() throws Exception {
    SearchResultMediator m = mediator(77L, "free music");
    assertEquals("free music", m.getQuery());
    assertEquals("free music", m.getTitle());
    assertEquals(77L, m.getToken());
    assertTrue(m.matches(77L));
    assertFalse(m.matches(78L));
    assertEquals(List.of("free", "music"), m.getSearchTokens());
    assertNotNull(m.getComponent());
  }

  @Test
  void aNewPanelIsRunningUntilItIsStopped() throws Exception {
    SearchResultMediator m = mediator(1L, "a");
    assertFalse(m.isStopped());
    m.stop();
    assertTrue(m.isStopped());
    m.stop();
    assertTrue(m.isStopped());
  }

  @Test
  void resultsAreCollectedAndDuplicateHashesAreIgnored() throws Exception {
    SearchResultMediator m = mediator(2L, "song");
    onEdt(
        () -> {
          m.add(result("one.mp3", "Archive"));
          m.add(result("two.mp3", "TPB"));
          m.add(result("one.mp3", "Archive"));
          assertEquals(2, m.totalResults(), "shown or filtered out, each result counts once");
          openAllFilters(m);
          assertEquals(2, m.getSize(), "with every filter open both rows show");
          assertEquals(2, m.totalResults());
        });
  }

  @Test
  void sortsLiveEverywhereExceptWhileALiteSearchRuns() {
    assertTrue(SearchResultMediator.sortsLive(true, true));
    assertTrue(SearchResultMediator.sortsLive(false, false));
    assertTrue(SearchResultMediator.sortsLive(true, false));
    assertFalse(SearchResultMediator.sortsLive(false, true));
  }

  /** Lays out a field under the welcome constraints in a panel {@code width} pixels wide. */
  private static int welcomeSearchBoxWidth(int width) throws Exception {
    int[] result = new int[1];
    onEdt(
        () -> {
          JPanel panel = new JPanel(new MigLayout("fill, wrap"));
          JTextField field = new JTextField();
          panel.add(field, SearchWelcomeScreen.WELCOME_SEARCH_BOX_CONSTRAINTS);
          panel.setSize(width, 120);
          panel.doLayout();
          result[0] = field.getWidth();
        });
    return result[0];
  }

  @Test
  void welcomeSearchBoxKeepsItsWidthWhenThereIsRoom() throws Exception {
    assertEquals(570, welcomeSearchBoxWidth(800));
  }

  @Test
  void welcomeSearchBoxShrinksToFitASmallWindow() throws Exception {
    int width = welcomeSearchBoxWidth(420);
    assertTrue(width <= 420, "the box must stay inside the panel, was " + width);
    assertTrue(width >= 280, "the box keeps a usable width, was " + width);
  }

  @Test
  void welcomeLinksShowAHandCursorOnTheirOwnBackground() throws Exception {
    Color background = new Color(6, 76, 92);
    onEdt(
        () -> {
          JLabel link =
              SearchWelcomeScreen.welcomeLink("Link", background, "https://www.frostwire.com/");
          assertEquals(Cursor.HAND_CURSOR, link.getCursor().getType());
          assertTrue(link.isOpaque());
          assertEquals(background, link.getBackground());
          assertEquals(Color.WHITE, link.getForeground());
        });
  }

  /** The welcome screen with a slideshow the size of the real slides, in its real scroll pane. */
  private static final class Welcome {
    final JPanel slideshow = new JPanel();
    final JTextField searchBox = new JTextField();
    final List<String> opened = new java.util.ArrayList<>();
    final JLabel support;
    final JLabel android;
    final JLabel cli;
    final JLabel telluride;
    final SearchWelcomeScreen.WelcomePanel panel;
    final JScrollPane scrollPane;

    Welcome(int width, int height) {
      Dimension slide = new Dimension(717, 380);
      slideshow.setMinimumSize(slide);
      slideshow.setPreferredSize(slide);
      List<JLabel> links =
          SearchWelcomeScreen.createWelcomeLinks(url -> () -> opened.add(url), true);
      support = links.get(0);
      android = links.get(1);
      cli = links.get(2);
      telluride = links.get(3);
      panel = SearchWelcomeScreen.createWelcomePanel(slideshow, searchBox, links);
      scrollPane = SearchWelcomeScreen.createWelcomeScrollPane(panel);
      scrollPane.setSize(width, height);
      // validate() needs a native peer, so lay the tree out by hand, twice to settle scroll bars.
      layOut(scrollPane);
      layOut(scrollPane);
    }

    private static void layOut(Component c) {
      if (c instanceof Container) {
        Container container = (Container) c;
        container.doLayout();
        for (Component child : container.getComponents()) {
          layOut(child);
        }
      }
    }

    /** {@code c}'s bounds in the welcome panel's coordinates. */
    Rectangle boundsInPanel(Component c) {
      return SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), panel);
    }

    void assertInsidePanel(Component c) {
      Rectangle r = boundsInPanel(c);
      assertTrue(r.x >= 0 && r.y >= 0, "starts inside the panel: " + r);
      assertTrue(r.x + r.width <= panel.getWidth(), "not clipped on the right: " + r);
      assertTrue(r.y + r.height <= panel.getHeight(), "not clipped at the bottom: " + r);
    }

    /**
     * Tells the welcome focus listener that {@code c} got the keyboard focus. Only that listener is
     * called: a text field's caret would start blinking and read the system selection.
     */
    void focus(Component c) {
      assertTrue(
          List.of(c.getFocusListeners()).contains(SearchWelcomeScreen.WELCOME_FOCUS),
          c + " listens for the keyboard focus");
      SearchWelcomeScreen.WELCOME_FOCUS.focusGained(new FocusEvent(c, FocusEvent.FOCUS_GAINED));
    }

    void assertVisibleAfterFocus(Component c) {
      focus(c);
      Rectangle view = scrollPane.getViewport().getViewRect();
      assertTrue(view.contains(boundsInPanel(c)), c + " is scrolled into " + view);
    }
  }

  /** The welcome area of an 800x480 window, below the header and tabs and above the status bar. */
  private static final int SMALL_WINDOW_WELCOME_HEIGHT = 330;

  @Test
  void welcomeScreenScrollsVerticallyInAnEightHundredByFourEightyWindow() throws Exception {
    onEdt(
        () -> {
          Welcome w = new Welcome(800, SMALL_WINDOW_WELCOME_HEIGHT);
          JViewport viewport = w.scrollPane.getViewport();
          assertSame(w.panel, viewport.getView());
          assertTrue(w.scrollPane.getVerticalScrollBar().isVisible(), "too short: scrolls");
          assertFalse(w.scrollPane.getHorizontalScrollBar().isVisible(), "wide enough");
          assertEquals(viewport.getExtentSize().width, w.panel.getWidth(), "follows the width");
          assertTrue(w.panel.getHeight() >= w.panel.getPreferredSize().height, "never squeezed");
          assertTrue(w.panel.getHeight() > viewport.getExtentSize().height);
          int field = w.searchBox.getWidth();
          assertTrue(field >= 280 && field <= 570, "search box width " + field);
          for (Component c : new Component[] {w.slideshow, w.searchBox, w.support, w.android}) {
            w.assertInsidePanel(c);
          }
          w.assertVisibleAfterFocus(w.android);
          w.assertVisibleAfterFocus(w.support);
          w.assertVisibleAfterFocus(w.searchBox);
        });
  }

  @Test
  void welcomeScreenScrollsBothWaysInANarrowWindow() throws Exception {
    onEdt(
        () -> {
          Welcome w = new Welcome(420, SMALL_WINDOW_WELCOME_HEIGHT);
          assertTrue(w.scrollPane.getHorizontalScrollBar().isVisible(), "slides do not fit");
          assertTrue(w.scrollPane.getVerticalScrollBar().isVisible());
          assertTrue(w.panel.getWidth() >= w.panel.getMinimumSize().width, "never squeezed");
          assertTrue(w.searchBox.getWidth() >= 280, "search box keeps a usable width");
          for (Component c : new Component[] {w.slideshow, w.searchBox, w.support, w.android}) {
            w.assertInsidePanel(c);
          }
          w.assertVisibleAfterFocus(w.android);
          w.assertVisibleAfterFocus(w.searchBox);
        });
  }

  @Test
  void welcomeScreenFillsALargeWindowWithoutScrollBars() throws Exception {
    onEdt(
        () -> {
          Welcome w = new Welcome(1280, 800);
          JViewport viewport = w.scrollPane.getViewport();
          assertFalse(w.scrollPane.getVerticalScrollBar().isVisible());
          assertFalse(w.scrollPane.getHorizontalScrollBar().isVisible());
          assertEquals(viewport.getExtentSize(), w.panel.getSize(), "fills the viewport");
          assertEquals(570, w.searchBox.getWidth());
          w.assertInsidePanel(w.android);
        });
  }

  @Test
  void welcomeLinksOpenOnClickAndFromTheKeyboard() throws Exception {
    onEdt(
        () -> {
          Welcome w = new Welcome(800, SMALL_WINDOW_WELCOME_HEIGHT);
          assertTrue(w.support.isFocusable(), "Tab reaches the link");
          MouseEvent click =
              new MouseEvent(
                  w.support, MouseEvent.MOUSE_CLICKED, 0L, 0, 4, 4, 1, false, MouseEvent.BUTTON1);
          for (MouseListener l : w.support.getMouseListeners()) {
            l.mouseClicked(click);
          }
          assertEquals(
              List.of(SearchWelcomeScreen.SUPPORT_URL), w.opened, "a click opens the link");
          for (int key : new int[] {KeyEvent.VK_ENTER, KeyEvent.VK_SPACE}) {
            Object name =
                w.android.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(key, 0));
            assertEquals(SearchWelcomeScreen.WELCOME_LINK_OPEN, name);
            w.android
                .getActionMap()
                .get(name)
                .actionPerformed(new ActionEvent(w.android, ActionEvent.ACTION_PERFORMED, ""));
          }
          assertEquals(
              List.of(
                  SearchWelcomeScreen.SUPPORT_URL,
                  SearchWelcomeScreen.ANDROID_URL,
                  SearchWelcomeScreen.ANDROID_URL),
              w.opened,
              "Enter and Space open the link");
        });
  }

  @Test
  void aFocusedWelcomeLinkShowsARingWithoutMoving() throws Exception {
    onEdt(
        () -> {
          Welcome w = new Welcome(800, SMALL_WINDOW_WELCOME_HEIGHT);
          Insets before = w.support.getInsets();
          w.focus(w.support);
          assertSame(SearchWelcomeScreen.WELCOME_LINK_FOCUSED_BORDER, w.support.getBorder());
          assertEquals(before, w.support.getInsets(), "the ring keeps the same insets");
          SearchWelcomeScreen.WELCOME_FOCUS.focusLost(
              new FocusEvent(w.support, FocusEvent.FOCUS_LOST));
          assertSame(SearchWelcomeScreen.WELCOME_LINK_BORDER, w.support.getBorder());
        });
  }

  @Test
  void welcomeLinkTextMeetsTheWcagContrastRatio() {
    for (Color background : new Color[] {SearchWelcomeScreen.WELCOME_BAR_BACKGROUND}) {
      double ratio = contrast(Color.WHITE, background);
      assertTrue(ratio >= 4.5, background + " has a contrast ratio of " + ratio);
    }
  }

  private static double contrast(Color a, Color b) {
    double la = luminance(a);
    double lb = luminance(b);
    return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
  }

  private static double luminance(Color c) {
    return 0.2126 * channel(c.getRed())
        + 0.7152 * channel(c.getGreen())
        + 0.0722 * channel(c.getBlue());
  }

  private static double channel(int value) {
    double v = value / 255.0;
    return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
  }

  @Test
  void selectedLinesAreTheRowsSelectedInTheTable() throws Exception {
    SearchResultMediator m = mediator(3L, "song");
    onEdt(
        () -> {
          m.add(result("one.mp3", "Archive"));
          m.add(result("two.mp3", "TPB"));
          openAllFilters(m);
          assertEquals(0, m.getAllSelectedLines().length);
          m.setSelectedRow(0);
          SearchResultDataLine[] selected = m.getAllSelectedLines();
          assertEquals(1, selected.length);
          assertSame(m.getDataModel().get(0), selected[0]);
        });
  }

  @Test
  void aFilterKeepsTheSelectedRowIfItStillShowsIt() throws Exception {
    SearchResultMediator m = mediator(4L, "song");
    onEdt(
        () -> {
          m.add(result("one.mp3", "Archive"));
          m.add(result("two.mp3", "Archive"));
          m.add(result("three.mp3", "Archive"));
          openAllFilters(m);
          SearchResultDataLine above = m.getDataModel().get(0);
          SearchResultDataLine chosen = m.getDataModel().get(1);
          m.setSelectedRow(1);
          m.filterChanged(line -> line != above, 0);
          assertArrayEquals(new Object[] {chosen}, m.getAllSelectedLines());
          m.filterChanged(line -> line != chosen, 0);
          assertEquals(0, m.getAllSelectedLines().length, "it is hidden now");
        });
  }

  @Test
  void theWelcomeBarListsSupportAndroidCliAndTellurideFromTheLeft() throws Exception {
    onEdt(
        () -> {
          Welcome w = new Welcome(1280, 800);
          JLabel[] order = {w.support, w.android, w.cli, w.telluride};
          List<String> texts = new java.util.ArrayList<>();
          for (int i = 0; i < order.length; i++) {
            texts.add(order[i].getText());
            w.assertInsidePanel(order[i]);
            if (i > 0) {
              assertTrue(
                  w.boundsInPanel(order[i - 1]).getMaxX() <= w.boundsInPanel(order[i]).getX(),
                  order[i - 1].getText() + " comes before " + order[i].getText());
            }
          }
          assertEquals(
              List.of("Support FrostWire", "FrostWire Android", "FrostWire CLI", "Telluride CLI"),
              texts);
          Rectangle bar = w.boundsInPanel(w.support.getParent());
          assertTrue(
              w.boundsInPanel(w.telluride).getMaxX() < bar.getMaxX() - 200,
              "the links sit on the left, the rest of the bar stays free");
          assertTrue(
              w.support.getIcon() instanceof com.limegroup.gnutella.gui.HeartIcon,
              "a heart comes before Support FrostWire");
          assertTrue(w.support.getIcon().getIconWidth() > 0);
        });
  }

  @Test
  void eachWelcomeLinkOpensItsPage() throws Exception {
    List<String> opened = new java.util.ArrayList<>();
    onEdt(
        () -> {
          for (JLabel link :
              SearchWelcomeScreen.createWelcomeLinks(url -> () -> opened.add(url), true)) {
            link.getActionMap()
                .get(SearchWelcomeScreen.WELCOME_LINK_OPEN)
                .actionPerformed(new ActionEvent(link, ActionEvent.ACTION_PERFORMED, ""));
          }
        });
    assertEquals(
        List.of(
            "https://www.frostwire.com/give",
            "https://www.frostwire.com/android",
            "https://www.frostwire.com/downloads#fw",
            "https://www.frostwire.com/downloads#telluride"),
        opened);
  }

  @Test
  void storeInstallsLeaveOutTheAndroidLink() throws Exception {
    List<String> texts = new java.util.ArrayList<>();
    onEdt(
        () -> {
          for (JLabel link : SearchWelcomeScreen.createWelcomeLinks(url -> () -> {}, false)) {
            texts.add(link.getText());
          }
        });
    assertEquals(List.of("Support FrostWire", "FrostWire CLI", "Telluride CLI"), texts);
  }

  /** The first component under {@code c} whose text is {@code text}, or null. */
  private static javax.swing.AbstractButton buttonWithText(Component c, String text) {
    if (c instanceof javax.swing.AbstractButton b && text.equals(b.getText())) return b;
    if (c instanceof Container container) {
      for (Component child : container.getComponents()) {
        javax.swing.AbstractButton found = buttonWithText(child, text);
        if (found != null) return found;
      }
    }
    return null;
  }

  @Test
  void theMediaTypeRowKeepsItsHeightWhileSearchToolsAreHidden() throws Exception {
    SearchResultMediator m = mediator(4L, "george michael");
    onEdt(() -> {}); // the table and the Search tools pane are added on the next EDT turn
    onEdt(
        () -> {
          JComponent main = m.getComponent();
          main.setSize(1400, 800);
          Welcome.layOut(main);
          Welcome.layOut(main);
          javax.swing.AbstractButton tools = buttonWithText(main, "Search tools");
          assertNotNull(tools, "the Search tools toggle is in the panel");
          assertFalse(tools.isSelected(), "Search tools start hidden");
          Container row = tools.getParent();
          assertEquals(
              row.getPreferredSize().height,
              row.getHeight(),
              "the row above the table is no taller than its buttons: no empty band above the results");
        });
  }
}
